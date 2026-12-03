package com.example.data

import android.content.Context
import android.os.Build
import com.example.BuildConfig
import com.example.data.api.AccountInfoApiResult
import com.example.data.api.BulkTransmitApiResult
import com.example.data.api.CompanionApiClient
import com.example.data.api.CompanionApiService
import com.example.data.api.CompanionJsonParser
import com.example.data.api.DeleteLogsApiResult
import com.example.data.api.DynamicChannel
import com.example.data.api.LoginApiResult
import com.example.data.api.OutboundSmsPayload
import com.example.data.api.SendersApiResult
import com.example.data.api.TicketListApiResult
import com.example.data.api.TicketReviewApiResult
import com.example.data.api.TicketUpdatesApiResult
import com.example.data.local.CachedServerLogEntity
import com.example.data.local.CompanionDatabase
import com.example.data.local.CompanionPreferencesState
import com.example.data.local.EncryptedTokenStore
import com.example.data.local.PendingSmsEntity
import com.example.data.local.ThemeMode
import com.example.sms.InboxReader
import com.example.sms.InboxSyncWindow
import com.example.sms.OrderNotificationHelper
import com.example.sms.SmsMonitorService
import com.example.worker.SmsSyncScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.ResponseBody
import retrofit2.Response

data class QueueFlushResult(
    val uploadedBatches: Int = 0,
    val createdTotal: Int = 0,
    val duplicatesTotal: Int = 0,
    val errorsTotal: Int = 0,
    val remainingPending: Int = 0,
    val rateLimited: Boolean = false,
    val retryAfterSeconds: Long = 0L,
    val title: String = "",
    val message: String = "",
    val success: Boolean = true,
)

data class InboxSyncSummary(
    val scannedCount: Int = 0,
    val matchedCount: Int = 0,
    val newlyQueuedCount: Int = 0,
    val flushResult: QueueFlushResult? = null,
    val permissionMissing: Boolean = false,
    val noEnabledSenders: Boolean = false,
    val errorMessage: String? = null,
)

class CompanionRepository(
    private val appContext: Context,
    private val api: CompanionApiService = CompanionApiClient.getService(),
    val tokenStore: EncryptedTokenStore = EncryptedTokenStore(appContext),
    private val database: CompanionDatabase = CompanionDatabase.getInstance(appContext),
) {
    private val pendingDao = database.pendingSmsDao()
    private val cachedLogsDao = database.cachedServerLogDao()

    val preferencesFlow: Flow<CompanionPreferencesState> = tokenStore.stateFlow
    val pendingQueueFlow: Flow<List<PendingSmsEntity>> = pendingDao.observePending()
    val pendingCountFlow: Flow<Int> = pendingDao.observePendingCount()
    val cachedServerLogsFlow: Flow<List<CachedServerLogEntity>> = cachedLogsDao.observeAllLogs()

    suspend fun acceptTerms() = tokenStore.acceptTerms()
    suspend fun setThemeMode(mode: ThemeMode) = tokenStore.setThemeMode(mode)
    suspend fun markBatteryPromptSeen() = tokenStore.markBatteryPromptSeen()

    suspend fun setBackgroundServiceEnabled(enabled: Boolean) {
        tokenStore.setBackgroundServiceEnabled(enabled)
        val state = tokenStore.getStateOnce()
        if (enabled && state.isPaired) {
            SmsMonitorService.startOrUpdate(appContext, state.enabledChannelCount)
        } else {
            SmsMonitorService.stop(appContext)
        }
    }

    suspend fun pairDevice(pairingCode: String, deviceName: String): LoginApiResult = withContext(Dispatchers.IO) {
        val cleanCode = pairingCode.trim()
        val cleanName = deviceName.trim().ifEmpty { Build.MODEL ?: "Android Device" }
        if (cleanCode.isEmpty()) {
            return@withContext LoginApiResult(
                success = false,
                title = "Pairing Code Required",
                message = "Enter a valid pairing code or scan the dashboard QR code.",
            )
        }

        val cooldownRemaining = remainingCooldownSeconds()
        if (cooldownRemaining > 0L) {
            return@withContext LoginApiResult(
                success = false,
                title = "Rate Limit Active",
                message = "Too many requests. Please wait ${cooldownRemaining}s and try again.",
                rateLimited = true,
                retryAfterSeconds = cooldownRemaining,
            )
        }

        try {
            val response = api.login(
                pairingCode = cleanCode,
                deviceName = cleanName,
                model = Build.MODEL.orEmpty(),
                androidLevel = Build.VERSION.SDK_INT.toString(),
                appVersion = BuildConfig.VERSION_NAME,
            )
            if (response.code() == 429) {
                val retryAfter = parseRetryAfterSeconds(response)
                tokenStore.setRateLimitCooldown(retryAfter)
                return@withContext LoginApiResult(
                    success = false,
                    title = "Rate Limited",
                    message = "Server requested a cooldown of ${retryAfter}s before retrying.",
                    rateLimited = true,
                    retryAfterSeconds = retryAfter,
                )
            }

            val raw = extractBodyString(response)
            if (raw.isBlank()) {
                return@withContext LoginApiResult(
                    success = false,
                    title = "Connection Error",
                    message = "Server returned an empty response (HTTP ${response.code()}).",
                )
            }

            val parsed = CompanionJsonParser.parseLogin(raw)
            if (parsed.success && !parsed.token.isNullOrBlank()) {
                tokenStore.savePairedSession(
                    token = parsed.token,
                    deviceName = cleanName,
                    initialChannels = parsed.channels,
                )
                // Immediately fetch dynamic senders, initialize ticket cursor (since_id=0), and load summary.
                if (parsed.channels.isEmpty()) {
                    refreshDynamicChannels()
                }
                pollTicketUpdates(notifyNewOrders = false)
                refreshAccountInformation()
                fetchTickets(status = "Pending", limit = 20, offset = 0)
                SmsSyncScheduler.ensurePeriodicSync(appContext)
                val updated = tokenStore.getStateOnce()
                if (updated.backgroundServiceEnabled) {
                    SmsMonitorService.startOrUpdate(appContext, updated.enabledChannelCount)
                }
            }
            parsed
        } catch (e: Exception) {
            LoginApiResult(
                success = false,
                title = "Pairing Error",
                message = e.localizedMessage ?: "Unable to connect to the companion server.",
            )
        }
    }

    suspend fun refreshDynamicChannels(): SendersApiResult = withContext(Dispatchers.IO) {
        val token = tokenStore.getToken()
            ?: return@withContext SendersApiResult(
                success = false,
                title = "Not Paired",
                message = "Pair this device to fetch active sender channels.",
            )

        val cooldownRemaining = remainingCooldownSeconds()
        if (cooldownRemaining > 0L) {
            return@withContext SendersApiResult(
                success = false,
                title = "Rate Limit Active",
                message = "Sync paused for ${cooldownRemaining}s due to server rate limits.",
                rateLimited = true,
                retryAfterSeconds = cooldownRemaining,
            )
        }

        try {
            val response = api.fetchSenders(token = token)
            if (response.code() == 429) {
                val retryAfter = parseRetryAfterSeconds(response)
                tokenStore.setRateLimitCooldown(retryAfter)
                return@withContext SendersApiResult(
                    success = false,
                    title = "Rate Limited",
                    message = "Server rate limit reached. Retries paused for ${retryAfter}s.",
                    rateLimited = true,
                    retryAfterSeconds = retryAfter,
                )
            }

            val raw = extractBodyString(response)
            if (raw.isBlank()) {
                return@withContext SendersApiResult(
                    success = false,
                    title = "Fetch Failed",
                    message = "Empty response from server (HTTP ${response.code()}).",
                )
            }

            val parsed = CompanionJsonParser.parseSenders(raw)
            if (parsed.success) {
                tokenStore.updateServerChannels(parsed.channels)
                val state = tokenStore.getStateOnce()
                if (state.backgroundServiceEnabled && InboxReader.hasReceiveSmsPermission(appContext)) {
                    SmsMonitorService.startOrUpdate(appContext, state.enabledChannelCount)
                }
            }
            parsed
        } catch (e: Exception) {
            SendersApiResult(
                success = false,
                title = "Network Error",
                message = e.localizedMessage ?: "Unable to refresh sender channels.",
            )
        }
    }

    suspend fun setChannelEnabled(channel: DynamicChannel, enabled: Boolean) {
        tokenStore.setChannelEnabled(channel, enabled)
        val state = tokenStore.getStateOnce()
        if (state.isPaired && state.backgroundServiceEnabled && InboxReader.hasReceiveSmsPermission(appContext)) {
            SmsMonitorService.startOrUpdate(appContext, state.enabledChannelCount)
        }
    }

    suspend fun setAllChannelsEnabled(enabled: Boolean) {
        tokenStore.setAllChannelsEnabled(enabled)
        val state = tokenStore.getStateOnce()
        if (state.isPaired && state.backgroundServiceEnabled && InboxReader.hasReceiveSmsPermission(appContext)) {
            SmsMonitorService.startOrUpdate(appContext, state.enabledChannelCount)
        }
    }

    suspend fun refreshAccountInformation(): AccountInfoApiResult = withContext(Dispatchers.IO) {
        val token = tokenStore.getToken()
            ?: return@withContext AccountInfoApiResult(
                success = false,
                title = "Not Paired",
                message = "Device is not paired.",
            )

        val cooldownRemaining = remainingCooldownSeconds()
        if (cooldownRemaining > 0L) {
            return@withContext AccountInfoApiResult(
                success = false,
                title = "Rate Limit Active",
                message = "Cooldown active for ${cooldownRemaining}s.",
                rateLimited = true,
                retryAfterSeconds = cooldownRemaining,
            )
        }

        try {
            val response = api.accountInformation(token = token)
            if (response.code() == 429) {
                val retryAfter = parseRetryAfterSeconds(response)
                tokenStore.setRateLimitCooldown(retryAfter)
                return@withContext AccountInfoApiResult(
                    success = false,
                    title = "Rate Limited",
                    message = "Server rate limit reached. Retries paused for ${retryAfter}s.",
                    rateLimited = true,
                    retryAfterSeconds = retryAfter,
                )
            }

            val raw = extractBodyString(response)
            if (raw.isBlank()) {
                return@withContext AccountInfoApiResult(
                    success = false,
                    title = "Sync Error",
                    message = "Server returned an empty account response (HTTP ${response.code()}).",
                )
            }

            val parsed = CompanionJsonParser.parseAccountInfo(raw)
            if (parsed.success) {
                tokenStore.updateAccountSummary(
                    fullName = parsed.fullName,
                    email = parsed.email,
                    storedCount = parsed.storedCount,
                    usedCount = parsed.usedCount,
                    errorCount = parsed.errorCount,
                )
                val cached = buildList {
                    var order = 0
                    parsed.stored.forEach { log ->
                        add(
                            CachedServerLogEntity(
                                compositeId = "${CachedServerLogEntity.CATEGORY_STORED}_${log.id}_$order",
                                serverId = log.id,
                                category = CachedServerLogEntity.CATEGORY_STORED,
                                sender = log.sender,
                                message = log.message,
                                reason = log.reason,
                                simSlot = log.simSlot,
                                timestamp = log.timestamp,
                                status = log.status,
                                sortOrder = order++,
                            ),
                        )
                    }
                    parsed.used.forEach { log ->
                        add(
                            CachedServerLogEntity(
                                compositeId = "${CachedServerLogEntity.CATEGORY_USED}_${log.id}_$order",
                                serverId = log.id,
                                category = CachedServerLogEntity.CATEGORY_USED,
                                sender = log.sender,
                                message = log.message,
                                reason = log.reason,
                                simSlot = log.simSlot,
                                timestamp = log.timestamp,
                                status = log.status,
                                sortOrder = order++,
                            ),
                        )
                    }
                    parsed.error.forEach { log ->
                        add(
                            CachedServerLogEntity(
                                compositeId = "${CachedServerLogEntity.CATEGORY_ERROR}_${log.id}_$order",
                                serverId = log.id,
                                category = CachedServerLogEntity.CATEGORY_ERROR,
                                sender = log.sender,
                                message = log.message,
                                reason = log.reason,
                                simSlot = log.simSlot,
                                timestamp = log.timestamp,
                                status = log.status,
                                sortOrder = order++,
                            ),
                        )
                    }
                }
                cachedLogsDao.replaceAll(cached)
            }
            parsed
        } catch (e: Exception) {
            AccountInfoApiResult(
                success = false,
                title = "Connection Error",
                message = e.localizedMessage ?: "Unable to fetch account summary.",
            )
        }
    }

    suspend fun flushPendingQueue(): QueueFlushResult = withContext(Dispatchers.IO) {
        val token = tokenStore.getToken()
            ?: return@withContext QueueFlushResult(
                success = false,
                title = "Not Paired",
                message = "Pair this device before syncing messages.",
            )

        val cooldownRemaining = remainingCooldownSeconds()
        if (cooldownRemaining > 0L) {
            return@withContext QueueFlushResult(
                success = false,
                rateLimited = true,
                retryAfterSeconds = cooldownRemaining,
                title = "Rate Limit Active",
                message = "Automatic upload paused for ${cooldownRemaining}s.",
            )
        }

        var uploadedBatches = 0
        var totalCreated = 0
        var totalDuplicates = 0
        var totalErrors = 0
        var lastTitle = ""
        var lastMessage = ""

        while (true) {
            val batch = pendingDao.getBatch(CompanionApiService.MAX_BULK_BATCH_SIZE)
            if (batch.isEmpty()) break

            val payloads = batch.map { item ->
                OutboundSmsPayload(
                    sender = item.sender,
                    message = item.message,
                    simSlot = item.simSlot,
                )
            }
            val jsonPayload = CompanionJsonParser.serializeOutboundSmsList(payloads)

            val apiResult = sendBulkBatch(token, jsonPayload)
            if (apiResult.rateLimited) {
                val ids = batch.map { it.id }
                pendingDao.markBatchFailed(ids, "Rate limited (${apiResult.retryAfterSeconds}s cooldown)")
                return@withContext QueueFlushResult(
                    uploadedBatches = uploadedBatches,
                    createdTotal = totalCreated,
                    duplicatesTotal = totalDuplicates,
                    errorsTotal = totalErrors,
                    remainingPending = pendingDao.getBatch(1).size,
                    rateLimited = true,
                    retryAfterSeconds = apiResult.retryAfterSeconds,
                    title = apiResult.title,
                    message = apiResult.message,
                    success = false,
                )
            }

            if (apiResult.success) {
                pendingDao.deleteByIds(batch.map { it.id })
                uploadedBatches++
                totalCreated += apiResult.created
                totalDuplicates += apiResult.duplicates
                totalErrors += apiResult.errors
                lastTitle = apiResult.title
                lastMessage = apiResult.message
                tokenStore.recordSuccessfulSync()
            } else {
                val ids = batch.map { it.id }
                val errText = apiResult.message.ifBlank { apiResult.title.ifBlank { "Upload failed" } }
                pendingDao.markBatchFailed(ids, errText)
                return@withContext QueueFlushResult(
                    uploadedBatches = uploadedBatches,
                    createdTotal = totalCreated,
                    duplicatesTotal = totalDuplicates,
                    errorsTotal = totalErrors,
                    remainingPending = batch.size,
                    title = apiResult.title,
                    message = errText,
                    success = false,
                )
            }
        }

        if (uploadedBatches > 0) {
            refreshAccountInformation()
        }

        QueueFlushResult(
            uploadedBatches = uploadedBatches,
            createdTotal = totalCreated,
            duplicatesTotal = totalDuplicates,
            errorsTotal = totalErrors,
            remainingPending = 0,
            title = lastTitle,
            message = lastMessage,
            success = true,
        )
    }

    suspend fun syncInboxWindow(window: InboxSyncWindow): InboxSyncSummary = withContext(Dispatchers.IO) {
        val prefs = tokenStore.getStateOnce()
        val readResult = InboxReader.readMatchingInboxMessages(
            context = appContext,
            enabledSendersNormalized = prefs.enabledSendersNormalized,
            window = window,
        )

        if (readResult.permissionMissing) {
            return@withContext InboxSyncSummary(permissionMissing = true)
        }
        if (readResult.noEnabledSenders) {
            return@withContext InboxSyncSummary(noEnabledSenders = true)
        }
        if (readResult.errorMessage != null) {
            return@withContext InboxSyncSummary(errorMessage = readResult.errorMessage)
        }

        val insertedIds = if (readResult.matchedItems.isNotEmpty()) {
            pendingDao.insertAllIgnore(readResult.matchedItems)
        } else {
            emptyList()
        }
        val newlyQueued = insertedIds.count { it != -1L }

        val flushResult = if (readResult.matchedItems.isNotEmpty() || pendingDao.getBatch(1).isNotEmpty()) {
            flushPendingQueue()
        } else {
            null
        }

        InboxSyncSummary(
            scannedCount = readResult.scannedCount,
            matchedCount = readResult.matchedItems.size,
            newlyQueuedCount = newlyQueued,
            flushResult = flushResult,
        )
    }

    suspend fun deleteServerLogs(
        clearStored: Boolean,
        clearUsed: Boolean,
        clearError: Boolean,
    ): DeleteLogsApiResult = withContext(Dispatchers.IO) {
        val token = tokenStore.getToken()
            ?: return@withContext DeleteLogsApiResult(
                success = false,
                title = "Not Paired",
                message = "Device is not paired.",
            )

        if (!clearStored && !clearUsed && !clearError) {
            return@withContext DeleteLogsApiResult(
                success = false,
                title = "Nothing Selected",
                message = "Select at least one log category to clear.",
            )
        }

        val cooldownRemaining = remainingCooldownSeconds()
        if (cooldownRemaining > 0L) {
            return@withContext DeleteLogsApiResult(
                success = false,
                title = "Rate Limit Active",
                message = "Please wait ${cooldownRemaining}s before clearing logs.",
                rateLimited = true,
                retryAfterSeconds = cooldownRemaining,
            )
        }

        try {
            val response = api.deleteSmsData(
                token = token,
                stored = if (clearStored) "yes" else null,
                used = if (clearUsed) "yes" else null,
                error = if (clearError) "yes" else null,
            )
            if (response.code() == 429) {
                val retryAfter = parseRetryAfterSeconds(response)
                tokenStore.setRateLimitCooldown(retryAfter)
                return@withContext DeleteLogsApiResult(
                    success = false,
                    title = "Rate Limited",
                    message = "Server rate limit reached. Try again in ${retryAfter}s.",
                    rateLimited = true,
                    retryAfterSeconds = retryAfter,
                )
            }

            val raw = extractBodyString(response)
            if (raw.isBlank()) {
                return@withContext DeleteLogsApiResult(
                    success = false,
                    title = "Clear Failed",
                    message = "Empty server response (HTTP ${response.code()}).",
                )
            }
            val parsed = CompanionJsonParser.parseDeleteLogs(raw)
            if (parsed.success) {
                refreshAccountInformation()
            }
            parsed
        } catch (e: Exception) {
            DeleteLogsApiResult(
                success = false,
                title = "Network Error",
                message = e.localizedMessage ?: "Unable to clear server logs.",
            )
        }
    }

    suspend fun fetchTickets(
        status: String = "all",
        eventId: Long? = null,
        limit: Int = 100,
        offset: Int = 0,
    ): TicketListApiResult = withContext(Dispatchers.IO) {
        val token = tokenStore.getToken()
            ?: return@withContext TicketListApiResult(
                success = false,
                title = "Not Paired",
                message = "Pair this device to view ticket orders.",
            )

        val cooldownRemaining = remainingCooldownSeconds()
        if (cooldownRemaining > 0L) {
            return@withContext TicketListApiResult(
                success = false,
                title = "Rate Limit Active",
                message = "Please wait ${cooldownRemaining}s before refreshing orders.",
                rateLimited = true,
                retryAfterSeconds = cooldownRemaining,
            )
        }

        try {
            val safeLimit = limit.coerceIn(1, 100)
            val safeOffset = offset.coerceAtLeast(0)
            val response = api.ticketList(
                token = token,
                status = status,
                eventId = eventId,
                limit = safeLimit,
                offset = safeOffset,
            )
            if (response.code() == 429) {
                val retryAfter = parseRetryAfterSeconds(response)
                tokenStore.setRateLimitCooldown(retryAfter)
                return@withContext TicketListApiResult(
                    success = false,
                    title = "Rate Limited",
                    message = "Server rate limit reached. Retries paused for ${retryAfter}s.",
                    rateLimited = true,
                    retryAfterSeconds = retryAfter,
                )
            }

            val raw = extractBodyString(response)
            if (raw.isBlank()) {
                return@withContext TicketListApiResult(
                    success = false,
                    title = "Sync Error",
                    message = "Server returned an empty ticket response (HTTP ${response.code()}).",
                )
            }

            val parsed = CompanionJsonParser.parseTicketList(raw)
            if (parsed.success) {
                tokenStore.updatePendingTicketsCount(parsed.pendingCount)
            }
            parsed
        } catch (e: Exception) {
            TicketListApiResult(
                success = false,
                title = "Connection Error",
                message = e.localizedMessage ?: "Unable to load ticket orders.",
            )
        }
    }

    suspend fun reviewTicket(
        ticketId: Long,
        decision: String,
    ): TicketReviewApiResult = withContext(Dispatchers.IO) {
        val token = tokenStore.getToken()
            ?: return@withContext TicketReviewApiResult(
                success = false,
                title = "Not Paired",
                message = "Pair this device before reviewing orders.",
            )

        val cleanDecision = decision.trim().lowercase()
        if (cleanDecision != "approve" && cleanDecision != "deny") {
            return@withContext TicketReviewApiResult(
                success = false,
                title = "Invalid Action",
                message = "Decision must be approve or deny.",
            )
        }

        val cooldownRemaining = remainingCooldownSeconds()
        if (cooldownRemaining > 0L) {
            return@withContext TicketReviewApiResult(
                success = false,
                title = "Rate Limit Active",
                message = "Please wait ${cooldownRemaining}s before retrying.",
                rateLimited = true,
                retryAfterSeconds = cooldownRemaining,
            )
        }

        try {
            val response = api.ticketReview(
                token = token,
                ticketId = ticketId,
                decision = cleanDecision,
            )
            if (response.code() == 429) {
                val retryAfter = parseRetryAfterSeconds(response)
                tokenStore.setRateLimitCooldown(retryAfter)
                return@withContext TicketReviewApiResult(
                    success = false,
                    title = "Rate Limited",
                    message = "Server rate limit reached. Retries paused for ${retryAfter}s.",
                    rateLimited = true,
                    retryAfterSeconds = retryAfter,
                )
            }

            val raw = extractBodyString(response)
            if (raw.isBlank()) {
                return@withContext TicketReviewApiResult(
                    success = false,
                    title = "Review Failed",
                    message = "Server returned an empty response (HTTP ${response.code()}).",
                )
            }

            CompanionJsonParser.parseTicketReview(raw)
        } catch (e: Exception) {
            TicketReviewApiResult(
                success = false,
                title = "Connection Error",
                message = e.localizedMessage ?: "Unable to submit order decision.",
            )
        }
    }

    suspend fun pollTicketUpdates(notifyNewOrders: Boolean = true): TicketUpdatesApiResult = withContext(Dispatchers.IO) {
        val token = tokenStore.getToken()
            ?: return@withContext TicketUpdatesApiResult(
                success = false,
                title = "Not Paired",
                message = "Device is not paired.",
            )

        val cooldownRemaining = remainingCooldownSeconds()
        if (cooldownRemaining > 0L) {
            return@withContext TicketUpdatesApiResult(
                success = false,
                rateLimited = true,
                retryAfterSeconds = cooldownRemaining,
                title = "Rate Limit Active",
                message = "Polling paused for ${cooldownRemaining}s.",
            )
        }

        val prefs = tokenStore.getStateOnce()
        val isFirstRun = !prefs.hasInitializedTicketId
        val sinceId = if (isFirstRun) 0L else prefs.latestTicketId

        try {
            val response = api.ticketUpdates(token = token, sinceId = sinceId)
            if (response.code() == 429) {
                val retryAfter = parseRetryAfterSeconds(response)
                tokenStore.setRateLimitCooldown(retryAfter)
                return@withContext TicketUpdatesApiResult(
                    success = false,
                    rateLimited = true,
                    retryAfterSeconds = retryAfter,
                    title = "Rate Limited",
                    message = "Polling paused for ${retryAfter}s.",
                )
            }

            val raw = extractBodyString(response)
            if (raw.isBlank()) {
                return@withContext TicketUpdatesApiResult(
                    success = false,
                    title = "Polling Error",
                    message = "Empty response (HTTP ${response.code()}).",
                )
            }

            val parsed = CompanionJsonParser.parseTicketUpdates(raw)
            if (parsed.success) {
                val maxSeen = maxOf(
                    parsed.latestId,
                    parsed.newTickets.maxOfOrNull { it.id } ?: 0L,
                )
                tokenStore.updateLatestTicketId(maxSeen)

                if (!isFirstRun && notifyNewOrders && parsed.newTickets.isNotEmpty()) {
                    OrderNotificationHelper.notifyNewTickets(appContext, parsed.newTickets)
                    val newPendingCount = parsed.newTickets.count { it.status.equals("Pending", ignoreCase = true) }
                    if (newPendingCount > 0) {
                        tokenStore.updatePendingTicketsCount(prefs.pendingTicketsCount + newPendingCount)
                    }
                }
            }
            parsed
        } catch (e: Exception) {
            TicketUpdatesApiResult(
                success = false,
                title = "Network Error",
                message = e.localizedMessage ?: "Unable to poll ticket updates.",
            )
        }
    }

    suspend fun deletePendingItem(id: Long) {
        pendingDao.deleteById(id)
    }

    suspend fun clearPendingQueue() {
        pendingDao.clearAll()
    }

    suspend fun unpairDevice() = withContext(Dispatchers.IO) {
        SmsSyncScheduler.cancelAll(appContext)
        SmsMonitorService.stop(appContext)
        pendingDao.clearAll()
        cachedLogsDao.clearAll()
        tokenStore.clearSessionOnUnpair()
    }

    suspend fun remainingCooldownSeconds(): Long {
        val until = tokenStore.getStateOnce().cooldownUntilMillis
        val diff = until - System.currentTimeMillis()
        return if (diff > 0L) (diff + 999L) / 1_000L else 0L
    }

    private suspend fun sendBulkBatch(token: String, smsListJson: String): BulkTransmitApiResult {
        return try {
            val response = api.transmitBulk(token = token, smsListJson = smsListJson)
            if (response.code() == 429) {
                val retryAfter = parseRetryAfterSeconds(response)
                tokenStore.setRateLimitCooldown(retryAfter)
                return BulkTransmitApiResult(
                    success = false,
                    title = "Rate Limited",
                    message = "Server rate limit reached. Automatic retries paused for ${retryAfter}s.",
                    rateLimited = true,
                    retryAfterSeconds = retryAfter,
                )
            }
            val raw = extractBodyString(response)
            if (raw.isBlank()) {
                return BulkTransmitApiResult(
                    success = false,
                    title = "Upload Error",
                    message = "Empty server response (HTTP ${response.code()}).",
                )
            }
            CompanionJsonParser.parseBulkTransmit(raw)
        } catch (e: Exception) {
            BulkTransmitApiResult(
                success = false,
                title = "Network Error",
                message = e.localizedMessage ?: "Offline — queued messages will sync automatically.",
            )
        }
    }

    private fun extractBodyString(response: Response<ResponseBody>): String {
        val body = if (response.isSuccessful) response.body() else response.errorBody()
        return body?.use { it.string() }.orEmpty()
    }

    private fun parseRetryAfterSeconds(response: Response<*>): Long {
        val header = response.headers()["Retry-After"]?.trim()
        return header?.toLongOrNull()?.coerceIn(15L, 600L) ?: 60L
    }
}
