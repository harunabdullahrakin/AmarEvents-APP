package com.example.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CompanionRepository
import com.example.data.api.DynamicChannel
import com.example.data.local.CachedServerLogEntity
import com.example.data.local.CompanionPreferencesState
import com.example.data.local.PendingSmsEntity
import com.example.data.local.ThemeMode
import com.example.sms.BatteryOptimizationHelper
import com.example.sms.InboxReader
import com.example.sms.InboxSyncWindow
import com.example.sms.SmsMonitorService
import com.example.worker.SmsSyncScheduler
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DashboardLogTab(val label: String, val tag: String) {
    PENDING("Pending", "dashboard_tab_pending"),
    STORED("Stored", "dashboard_tab_stored"),
    USED("Used", "dashboard_tab_used"),
    ERRORS("Errors", "dashboard_tab_errors"),
}

data class PermissionStatusSnapshot(
    val hasReceiveSms: Boolean = false,
    val hasReadSms: Boolean = false,
    val hasCamera: Boolean = false,
    val hasPostNotifications: Boolean = true,
    val hasPhoneState: Boolean = false,
    val isBatteryUnrestricted: Boolean = false,
) {
    val hasCoreSmsPermissions: Boolean
        get() = hasReceiveSms && hasReadSms

    val isFullyReadyFor247: Boolean
        get() = hasCoreSmsPermissions && isBatteryUnrestricted && hasPostNotifications
}

data class SenderAnalyticsRow(
    val sender: String,
    val count: Int,
    val shareFraction: Float,
)

data class CompanionAnalyticsSummary(
    val pendingCount: Int = 0,
    val storedCount: Int = 0,
    val usedCount: Int = 0,
    val errorCount: Int = 0,
    val totalCount: Int = 0,
    val topSenders: List<SenderAnalyticsRow> = emptyList(),
)

data class PairingAlert(
    val title: String,
    val message: String,
    val isRateLimited: Boolean = false,
)

data class CompanionUiState(
    val preferencesLoaded: Boolean = false,
    val prefs: CompanionPreferencesState = CompanionPreferencesState(),
    val permissions: PermissionStatusSnapshot = PermissionStatusSnapshot(),
    val pendingQueue: List<PendingSmsEntity> = emptyList(),
    val storedLogs: List<CachedServerLogEntity> = emptyList(),
    val usedLogs: List<CachedServerLogEntity> = emptyList(),
    val errorLogs: List<CachedServerLogEntity> = emptyList(),
    val selectedLogTab: DashboardLogTab = DashboardLogTab.STORED,
    val searchQuery: String = "",
    val selectedInboxWindow: InboxSyncWindow = InboxSyncWindow.LAST_24_HOURS,
    val isPairing: Boolean = false,
    val pairingAlert: PairingAlert? = null,
    val isRefreshingDashboard: Boolean = false,
    val isRefreshingChannels: Boolean = false,
    val isSyncingInbox: Boolean = false,
    val isFlushingQueue: Boolean = false,
    val isClearingLogs: Boolean = false,
    val cooldownSecondsRemaining: Long = 0L,
    val analytics: CompanionAnalyticsSummary = CompanionAnalyticsSummary(),
    val snackbarMessage: String? = null,
)

private data class LoadedCompanionPrefs(
    val loaded: Boolean,
    val prefs: CompanionPreferencesState,
)

private data class TransientUiState(
    val selectedLogTab: DashboardLogTab = DashboardLogTab.STORED,
    val searchQuery: String = "",
    val selectedInboxWindow: InboxSyncWindow = InboxSyncWindow.LAST_24_HOURS,
    val isPairing: Boolean = false,
    val pairingAlert: PairingAlert? = null,
    val isRefreshingDashboard: Boolean = false,
    val isRefreshingChannels: Boolean = false,
    val isSyncingInbox: Boolean = false,
    val isFlushingQueue: Boolean = false,
    val isClearingLogs: Boolean = false,
    val cooldownSecondsRemaining: Long = 0L,
    val snackbarMessage: String? = null,
)

class CompanionViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = CompanionRepository(appContext)

    private val permissionsFlow = MutableStateFlow(readPermissions())
    private val transientFlow = MutableStateFlow(TransientUiState())

    private val loadedPrefsFlow: StateFlow<LoadedCompanionPrefs> = repository.preferencesFlow
        .map { LoadedCompanionPrefs(loaded = true, prefs = it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = LoadedCompanionPrefs(loaded = false, prefs = CompanionPreferencesState()),
        )

    private var didInitialPairedRefresh = false

    val uiState: StateFlow<CompanionUiState> = combine(
        loadedPrefsFlow,
        permissionsFlow,
        repository.pendingQueueFlow,
        repository.cachedServerLogsFlow,
        transientFlow,
    ) { loaded, perms, pending, cachedLogs, ui ->
        val stored = cachedLogs.filter { it.category == CachedServerLogEntity.CATEGORY_STORED }
        val used = cachedLogs.filter { it.category == CachedServerLogEntity.CATEGORY_USED }
        val errors = cachedLogs.filter { it.category == CachedServerLogEntity.CATEGORY_ERROR }

        val storedTotal = maxOf(loaded.prefs.storedCount, stored.size)
        val usedTotal = maxOf(loaded.prefs.usedCount, used.size)
        val errorTotal = maxOf(loaded.prefs.errorCount, errors.size)

        val analytics = computeAnalytics(
            pending = pending,
            storedLogs = stored,
            usedLogs = used,
            errorLogs = errors,
            storedCount = storedTotal,
            usedCount = usedTotal,
            errorCount = errorTotal,
        )

        CompanionUiState(
            preferencesLoaded = loaded.loaded,
            prefs = loaded.prefs,
            permissions = perms,
            pendingQueue = pending,
            storedLogs = stored,
            usedLogs = used,
            errorLogs = errors,
            selectedLogTab = ui.selectedLogTab,
            searchQuery = ui.searchQuery,
            selectedInboxWindow = ui.selectedInboxWindow,
            isPairing = ui.isPairing,
            pairingAlert = ui.pairingAlert,
            isRefreshingDashboard = ui.isRefreshingDashboard,
            isRefreshingChannels = ui.isRefreshingChannels,
            isSyncingInbox = ui.isSyncingInbox,
            isFlushingQueue = ui.isFlushingQueue,
            isClearingLogs = ui.isClearingLogs,
            cooldownSecondsRemaining = ui.cooldownSecondsRemaining,
            analytics = analytics,
            snackbarMessage = ui.snackbarMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = CompanionUiState(permissions = readPermissions()),
    )

    init {
        startCooldownTicker()
    }

    private fun startCooldownTicker() {
        viewModelScope.launch {
            while (true) {
                val until = loadedPrefsFlow.value.prefs.cooldownUntilMillis
                val remaining = ((until - System.currentTimeMillis()) + 999L) / 1_000L
                val safeRemaining = remaining.coerceAtLeast(0L)
                if (transientFlow.value.cooldownSecondsRemaining != safeRemaining) {
                    transientFlow.update { it.copy(cooldownSecondsRemaining = safeRemaining) }
                }
                delay(1_000L)
            }
        }
    }

    fun acceptTerms() {
        viewModelScope.launch {
            repository.acceptTerms()
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            repository.setThemeMode(mode)
        }
    }

    fun markBatteryPromptSeen() {
        viewModelScope.launch {
            repository.markBatteryPromptSeen()
        }
    }

    fun setBackgroundServiceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setBackgroundServiceEnabled(enabled)
            transientFlow.update {
                it.copy(
                    snackbarMessage = if (enabled) {
                        "24/7 background SMS monitor enabled."
                    } else {
                        "24/7 background monitor paused."
                    },
                )
            }
        }
    }

    fun refreshPermissions() {
        val updated = readPermissions()
        permissionsFlow.value = updated
        val prefs = loadedPrefsFlow.value.prefs
        if (prefs.termsAccepted && prefs.isPaired && prefs.backgroundServiceEnabled) {
            SmsMonitorService.startOrUpdate(appContext, prefs.enabledChannelCount)
        }
    }

    fun onPairedHomeLaunched() {
        val prefs = loadedPrefsFlow.value.prefs
        if (!prefs.isPaired) return
        SmsSyncScheduler.ensurePeriodicSync(appContext)
        if (prefs.backgroundServiceEnabled) {
            SmsMonitorService.startOrUpdate(appContext, prefs.enabledChannelCount)
        }
        if (!didInitialPairedRefresh) {
            didInitialPairedRefresh = true
            refreshAllRemoteData(silent = true)
        }
    }

    fun pairDevice(pairingCode: String, deviceName: String) {
        if (transientFlow.value.isPairing) return
        viewModelScope.launch {
            transientFlow.update { it.copy(isPairing = true, pairingAlert = null) }
            val result = repository.pairDevice(pairingCode, deviceName)
            if (result.success) {
                didInitialPairedRefresh = true
                transientFlow.update {
                    it.copy(
                        isPairing = false,
                        pairingAlert = null,
                        snackbarMessage = result.message.ifBlank { "Device paired successfully." },
                    )
                }
            } else {
                transientFlow.update {
                    it.copy(
                        isPairing = false,
                        pairingAlert = PairingAlert(
                            title = result.title.ifBlank { "Pairing Failed" },
                            message = result.message.ifBlank { "Check your pairing code and try again." },
                            isRateLimited = result.rateLimited,
                        ),
                    )
                }
            }
        }
    }

    fun dismissPairingAlert() {
        transientFlow.update { it.copy(pairingAlert = null) }
    }

    fun refreshAllRemoteData(silent: Boolean = false) {
        if (transientFlow.value.isRefreshingDashboard) return
        viewModelScope.launch {
            transientFlow.update { it.copy(isRefreshingDashboard = true) }
            val sendersResult = repository.refreshDynamicChannels()
            val accountResult = repository.refreshAccountInformation()
            if (!loadedPrefsFlow.value.prefs.hasInitializedTicketId) {
                repository.pollTicketUpdates(notifyNewOrders = false)
            }
            repository.fetchTickets(status = "Pending", limit = 20, offset = 0)

            val feedback = when {
                sendersResult.rateLimited || accountResult.rateLimited ->
                    "Rate limit reached. Automatic retries paused briefly."
                !accountResult.success && !silent ->
                    accountResult.message.ifBlank { accountResult.title.ifBlank { "Unable to refresh dashboard." } }
                !sendersResult.success && !silent ->
                    sendersResult.message.ifBlank { sendersResult.title.ifBlank { "Unable to refresh sender channels." } }
                !silent -> "Dashboard & sender channels synced."
                else -> null
            }

            transientFlow.update {
                it.copy(
                    isRefreshingDashboard = false,
                    snackbarMessage = feedback ?: it.snackbarMessage,
                )
            }
        }
    }

    fun refreshChannels() {
        if (transientFlow.value.isRefreshingChannels) return
        viewModelScope.launch {
            transientFlow.update { it.copy(isRefreshingChannels = true) }
            val result = repository.refreshDynamicChannels()
            val msg = when {
                result.rateLimited -> result.message
                result.success -> "Fetched ${result.channels.size} sender channel(s) from server."
                else -> result.message.ifBlank { result.title.ifBlank { "Failed to fetch sender channels." } }
            }
            transientFlow.update {
                it.copy(
                    isRefreshingChannels = false,
                    snackbarMessage = msg,
                )
            }
        }
    }

    fun toggleChannel(channel: DynamicChannel, enabled: Boolean) {
        viewModelScope.launch {
            repository.setChannelEnabled(channel, enabled)
        }
    }

    fun setAllChannelsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setAllChannelsEnabled(enabled)
            transientFlow.update {
                it.copy(
                    snackbarMessage = if (enabled) "All server channels enabled." else "All server channels paused.",
                )
            }
        }
    }

    fun selectLogTab(tab: DashboardLogTab) {
        transientFlow.update { it.copy(selectedLogTab = tab) }
    }

    fun updateSearchQuery(query: String) {
        transientFlow.update { it.copy(searchQuery = query) }
    }

    fun selectInboxWindow(window: InboxSyncWindow) {
        transientFlow.update { it.copy(selectedInboxWindow = window) }
    }

    fun syncInboxNow() {
        if (transientFlow.value.isSyncingInbox) return
        val window = transientFlow.value.selectedInboxWindow
        viewModelScope.launch {
            transientFlow.update { it.copy(isSyncingInbox = true) }
            val summary = repository.syncInboxWindow(window)
            val msg = when {
                summary.permissionMissing -> "Allow Read SMS permission before syncing your inbox."
                summary.noEnabledSenders -> "Enable at least one sender channel before syncing."
                summary.errorMessage != null -> summary.errorMessage
                summary.flushResult?.rateLimited == true ->
                    "Queued ${summary.newlyQueuedCount} SMS. ${summary.flushResult.message}"
                summary.flushResult != null && summary.flushResult.success -> {
                    val flush = summary.flushResult
                    "Inbox synced (${window.label}): ${flush.createdTotal} created, ${flush.duplicatesTotal} duplicates."
                }
                summary.flushResult != null && !summary.flushResult.success ->
                    "Queued ${summary.newlyQueuedCount} SMS locally. ${summary.flushResult.message}"
                else ->
                    "Checked ${summary.scannedCount} SMS (${window.label}) — no matching alerts found."
            }
            transientFlow.update {
                it.copy(
                    isSyncingInbox = false,
                    snackbarMessage = msg,
                )
            }
        }
    }

    fun flushPendingQueue() {
        if (transientFlow.value.isFlushingQueue) return
        viewModelScope.launch {
            transientFlow.update { it.copy(isFlushingQueue = true) }
            val result = repository.flushPendingQueue()
            val msg = when {
                result.rateLimited -> result.message
                result.uploadedBatches == 0 && result.success -> "Pending queue is already empty."
                result.success ->
                    "Synced queue: ${result.createdTotal} created, ${result.duplicatesTotal} duplicates."
                else -> result.message.ifBlank { "Sync failed — items remain queued for retry." }
            }
            transientFlow.update {
                it.copy(
                    isFlushingQueue = false,
                    snackbarMessage = msg,
                )
            }
        }
    }

    fun deletePendingItem(id: Long) {
        viewModelScope.launch {
            repository.deletePendingItem(id)
            transientFlow.update { it.copy(snackbarMessage = "Pending item removed from queue.") }
        }
    }

    fun clearServerLogs(clearStored: Boolean, clearUsed: Boolean, clearError: Boolean) {
        if (transientFlow.value.isClearingLogs) return
        viewModelScope.launch {
            transientFlow.update { it.copy(isClearingLogs = true) }
            val result = repository.deleteServerLogs(
                clearStored = clearStored,
                clearUsed = clearUsed,
                clearError = clearError,
            )
            val msg = when {
                result.rateLimited -> result.message
                result.success -> result.message.ifBlank { result.title.ifBlank { "Selected server logs cleared." } }
                else -> result.message.ifBlank { result.title.ifBlank { "Unable to clear server logs." } }
            }
            transientFlow.update {
                it.copy(
                    isClearingLogs = false,
                    snackbarMessage = msg,
                )
            }
        }
    }

    fun unpairDevice() {
        viewModelScope.launch {
            didInitialPairedRefresh = false
            repository.unpairDevice()
            transientFlow.update {
                it.copy(
                    pairingAlert = null,
                    searchQuery = "",
                    snackbarMessage = "Device unpaired and local queue cleared.",
                )
            }
        }
    }

    fun showMessage(text: String) {
        transientFlow.update { it.copy(snackbarMessage = text) }
    }

    fun consumeSnackbar() {
        transientFlow.update { it.copy(snackbarMessage = null) }
    }

    private fun readPermissions(): PermissionStatusSnapshot {
        return PermissionStatusSnapshot(
            hasReceiveSms = InboxReader.hasReceiveSmsPermission(appContext),
            hasReadSms = InboxReader.hasReadSmsPermission(appContext),
            hasCamera = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.CAMERA,
            ) == PackageManager.PERMISSION_GRANTED,
            hasPostNotifications = BatteryOptimizationHelper.hasPostNotificationsPermission(appContext),
            hasPhoneState = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.READ_PHONE_STATE,
            ) == PackageManager.PERMISSION_GRANTED,
            isBatteryUnrestricted = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(appContext),
        )
    }

    companion object {
        fun computeAnalytics(
            pending: List<PendingSmsEntity>,
            storedLogs: List<CachedServerLogEntity>,
            usedLogs: List<CachedServerLogEntity>,
            errorLogs: List<CachedServerLogEntity>,
            storedCount: Int,
            usedCount: Int,
            errorCount: Int,
        ): CompanionAnalyticsSummary {
            val total = pending.size + storedCount + usedCount + errorCount
            val senderCounts = LinkedHashMap<String, Int>()
            fun record(sender: String) {
                val clean = sender.trim()
                if (clean.isNotEmpty()) {
                    senderCounts[clean] = (senderCounts[clean] ?: 0) + 1
                }
            }
            pending.forEach { record(it.sender) }
            storedLogs.forEach { record(it.sender) }
            usedLogs.forEach { record(it.sender) }
            errorLogs.forEach { record(it.sender) }

            val observedTotal = senderCounts.values.sum().coerceAtLeast(1)
            val topSenders = senderCounts.entries
                .sortedByDescending { it.value }
                .take(8)
                .map { (sender, count) ->
                    SenderAnalyticsRow(
                        sender = sender,
                        count = count,
                        shareFraction = count.toFloat() / observedTotal.toFloat(),
                    )
                }

            return CompanionAnalyticsSummary(
                pendingCount = pending.size,
                storedCount = storedCount,
                usedCount = usedCount,
                errorCount = errorCount,
                totalCount = total,
                topSenders = topSenders,
            )
        }
    }
}
