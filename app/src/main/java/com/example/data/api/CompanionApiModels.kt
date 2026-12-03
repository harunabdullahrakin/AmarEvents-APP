package com.example.data.api

import org.json.JSONArray
import org.json.JSONObject

data class DynamicChannel(
    val key: String,
    val name: String,
    val senders: List<String>,
)

data class LoginApiResult(
    val success: Boolean,
    val token: String? = null,
    val channels: List<DynamicChannel> = emptyList(),
    val title: String = "",
    val message: String = "",
    val rateLimited: Boolean = false,
    val retryAfterSeconds: Long = 0L,
)

data class SendersApiResult(
    val success: Boolean,
    val channels: List<DynamicChannel> = emptyList(),
    val title: String = "",
    val message: String = "",
    val rateLimited: Boolean = false,
    val retryAfterSeconds: Long = 0L,
)

data class BulkTransmitApiResult(
    val success: Boolean,
    val title: String = "",
    val message: String = "",
    val created: Int = 0,
    val duplicates: Int = 0,
    val errors: Int = 0,
    val rateLimited: Boolean = false,
    val retryAfterSeconds: Long = 0L,
)

data class ServerSmsLog(
    val id: String,
    val sender: String,
    val message: String,
    val reason: String,
    val simSlot: String,
    val timestamp: String,
    val status: String,
)

data class AccountInfoApiResult(
    val success: Boolean,
    val fullName: String = "",
    val email: String = "",
    val storedCount: Int = 0,
    val usedCount: Int = 0,
    val errorCount: Int = 0,
    val stored: List<ServerSmsLog> = emptyList(),
    val used: List<ServerSmsLog> = emptyList(),
    val error: List<ServerSmsLog> = emptyList(),
    val title: String = "",
    val message: String = "",
    val rateLimited: Boolean = false,
    val retryAfterSeconds: Long = 0L,
)

data class DeleteLogsApiResult(
    val success: Boolean,
    val title: String = "",
    val message: String = "",
    val rateLimited: Boolean = false,
    val retryAfterSeconds: Long = 0L,
)

data class OutboundSmsPayload(
    val sender: String,
    val message: String,
    val simSlot: String,
)

data class TicketOrder(
    val id: Long,
    val eventId: Long,
    val eventName: String,
    val ticketType: String,
    val name: String,
    val email: String,
    val phone: String,
    val method: String,
    val senderNumber: String,
    val trxId: String,
    val amount: String,
    val status: String,
    val createdAt: String,
)

data class TicketListApiResult(
    val success: Boolean,
    val pendingCount: Int = 0,
    val approvedCount: Int = 0,
    val failedCount: Int = 0,
    val tickets: List<TicketOrder> = emptyList(),
    val title: String = "",
    val message: String = "",
    val rateLimited: Boolean = false,
    val retryAfterSeconds: Long = 0L,
)

data class TicketReviewApiResult(
    val success: Boolean,
    val title: String = "",
    val message: String = "",
    val newStatus: String = "",
    val rateLimited: Boolean = false,
    val retryAfterSeconds: Long = 0L,
)

data class TicketUpdateItem(
    val id: Long,
    val eventId: Long,
    val eventName: String,
    val ticketType: String,
    val name: String,
    val amount: String,
    val status: String,
    val trxId: String,
    val createdAt: String,
)

data class TicketUpdatesApiResult(
    val success: Boolean,
    val latestId: Long = 0L,
    val newTickets: List<TicketUpdateItem> = emptyList(),
    val title: String = "",
    val message: String = "",
    val rateLimited: Boolean = false,
    val retryAfterSeconds: Long = 0L,
)

/**
 * Null-safe JSON parser and serializer for companion backend responses.
 * Handles string "status" ("true"/"false") and both structured "channels" and flat "senders" shapes.
 */
object CompanionJsonParser {

    fun isStatusTrue(json: JSONObject): Boolean {
        val raw = json.opt("status") ?: return false
        return when (raw) {
            is Boolean -> raw
            is String -> raw.equals("true", ignoreCase = true) || raw == "1"
            is Number -> raw.toInt() == 1
            else -> false
        }
    }

    fun parseLogin(rawJson: String): LoginApiResult {
        val obj = JSONObject(rawJson)
        val ok = isStatusTrue(obj)
        val channels = parseDynamicChannels(obj)
        return LoginApiResult(
            success = ok,
            token = obj.optString("token", "").takeIf { it.isNotBlank() },
            channels = channels,
            title = obj.optString("title", if (ok) "Paired" else "Pairing Failed"),
            message = obj.optString("message", ""),
        )
    }

    fun parseSenders(rawJson: String): SendersApiResult {
        val obj = JSONObject(rawJson)
        val ok = isStatusTrue(obj)
        return SendersApiResult(
            success = ok,
            channels = if (ok) parseDynamicChannels(obj) else emptyList(),
            title = obj.optString("title", ""),
            message = obj.optString("message", ""),
        )
    }

    fun parseBulkTransmit(rawJson: String): BulkTransmitApiResult {
        val obj = JSONObject(rawJson)
        val ok = isStatusTrue(obj)
        return BulkTransmitApiResult(
            success = ok,
            title = obj.optString("title", ""),
            message = obj.optString("message", ""),
            created = obj.optInt("created", 0),
            duplicates = obj.optInt("duplicates", 0),
            errors = obj.optInt("errors", 0),
        )
    }

    fun parseAccountInfo(rawJson: String): AccountInfoApiResult {
        val obj = JSONObject(rawJson)
        val ok = isStatusTrue(obj)
        val storedLogs = parseLogArray(obj.optJSONArray("stored"), "stored")
        val usedLogs = parseLogArray(obj.optJSONArray("used"), "used")
        val errorLogs = parseLogArray(obj.optJSONArray("error"), "error")

        return AccountInfoApiResult(
            success = ok,
            fullName = obj.optString("fullname", ""),
            email = obj.optString("email", ""),
            storedCount = obj.optInt("stored_count", storedLogs.size),
            usedCount = obj.optInt("used_count", usedLogs.size),
            errorCount = obj.optInt("error_count", errorLogs.size),
            stored = storedLogs,
            used = usedLogs,
            error = errorLogs,
            title = obj.optString("title", ""),
            message = obj.optString("message", ""),
        )
    }

    fun parseDeleteLogs(rawJson: String): DeleteLogsApiResult {
        val obj = JSONObject(rawJson)
        val ok = isStatusTrue(obj)
        return DeleteLogsApiResult(
            success = ok,
            title = obj.optString("title", ""),
            message = obj.optString("message", ""),
        )
    }

    fun parseTicketList(rawJson: String): TicketListApiResult {
        val obj = JSONObject(rawJson)
        val ok = isStatusTrue(obj)
        val ticketsArr = obj.optJSONArray("tickets")
        val tickets = mutableListOf<TicketOrder>()
        if (ticketsArr != null) {
            for (i in 0 until ticketsArr.length()) {
                val item = ticketsArr.optJSONObject(i) ?: continue
                tickets.add(
                    TicketOrder(
                        id = optLongFlexible(item, "id"),
                        eventId = optLongFlexible(item, "event_id"),
                        eventName = item.optString("event_name", "").trim(),
                        ticketType = item.optString("ticket_type", "").trim(),
                        name = item.optString("name", "").trim(),
                        email = item.optString("email", "").trim(),
                        phone = item.optString("phone", "").trim(),
                        method = item.optString("method", "").trim(),
                        senderNumber = item.optString("sender_number", "").trim(),
                        trxId = item.optString("trx_id", "").trim(),
                        amount = item.optString("amount", "0.00").trim(),
                        status = item.optString("status", "Pending").trim(),
                        createdAt = item.optString("created_at", "").trim(),
                    ),
                )
            }
        }
        return TicketListApiResult(
            success = ok,
            pendingCount = obj.optInt("pending_count", 0),
            approvedCount = obj.optInt("approved_count", 0),
            failedCount = obj.optInt("failed_count", 0),
            tickets = tickets,
            title = obj.optString("title", ""),
            message = obj.optString("message", ""),
        )
    }

    fun parseTicketReview(rawJson: String): TicketReviewApiResult {
        val obj = JSONObject(rawJson)
        val ok = isStatusTrue(obj)
        return TicketReviewApiResult(
            success = ok,
            title = obj.optString("title", if (ok) "Updated" else "Review Failed"),
            message = obj.optString("message", ""),
            newStatus = obj.optString("new_status", "").trim(),
        )
    }

    fun parseTicketUpdates(rawJson: String): TicketUpdatesApiResult {
        val obj = JSONObject(rawJson)
        val ok = isStatusTrue(obj)
        val latestId = optLongFlexible(obj, "latest_id")
        val arr = obj.optJSONArray("new_tickets")
        val newTickets = mutableListOf<TicketUpdateItem>()
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                newTickets.add(
                    TicketUpdateItem(
                        id = optLongFlexible(item, "id"),
                        eventId = optLongFlexible(item, "event_id"),
                        eventName = item.optString("event_name", "").trim(),
                        ticketType = item.optString("ticket_type", "").trim(),
                        name = item.optString("name", "").trim(),
                        amount = item.optString("amount", "0.00").trim(),
                        status = item.optString("status", "Pending").trim(),
                        trxId = item.optString("trx_id", "").trim(),
                        createdAt = item.optString("created_at", "").trim(),
                    ),
                )
            }
        }
        return TicketUpdatesApiResult(
            success = ok,
            latestId = latestId,
            newTickets = newTickets,
            title = obj.optString("title", ""),
            message = obj.optString("message", ""),
        )
    }

    private fun optLongFlexible(obj: JSONObject, key: String): Long {
        val raw = obj.opt(key) ?: return 0L
        return when (raw) {
            is Number -> raw.toLong()
            is String -> raw.trim().toLongOrNull() ?: 0L
            else -> 0L
        }
    }

    /**
     * Parses either:
     * 1) "channels": [{ "key": "...", "name": "...", "senders": ["..."] }]
     * 2) "senders": ["sender_1", "sender_2"]
     */
    fun parseDynamicChannels(obj: JSONObject): List<DynamicChannel> {
        val channelsArr = obj.optJSONArray("channels")
        if (channelsArr != null && channelsArr.length() > 0) {
            val result = mutableListOf<DynamicChannel>()
            for (i in 0 until channelsArr.length()) {
                val item = channelsArr.optJSONObject(i) ?: continue
                val sendersList = mutableListOf<String>()
                val sendersArr = item.optJSONArray("senders")
                if (sendersArr != null) {
                    for (j in 0 until sendersArr.length()) {
                        val s = sendersArr.optString(j, "").trim()
                        if (s.isNotEmpty()) sendersList.add(s)
                    }
                } else {
                    val singleSender = item.optString("sender", "").trim()
                    if (singleSender.isNotEmpty()) sendersList.add(singleSender)
                }
                val name = item.optString("name", "").trim()
                    .ifEmpty { sendersList.firstOrNull().orEmpty() }
                val key = item.optString("key", "").trim()
                    .ifEmpty { name.lowercase().replace(Regex("[^a-z0-9]+"), "_") }
                if (name.isNotEmpty() && sendersList.isNotEmpty()) {
                    result.add(
                        DynamicChannel(
                            key = key,
                            name = name,
                            senders = sendersList.distinct(),
                        ),
                    )
                }
            }
            if (result.isNotEmpty()) return result
        }

        val flatSenders = obj.optJSONArray("senders") ?: return emptyList()
        val result = mutableListOf<DynamicChannel>()
        val seen = HashSet<String>()
        for (i in 0 until flatSenders.length()) {
            val sender = flatSenders.optString(i, "").trim()
            val norm = sender.lowercase()
            if (sender.isNotEmpty() && seen.add(norm)) {
                result.add(
                    DynamicChannel(
                        key = norm,
                        name = sender,
                        senders = listOf(sender),
                    ),
                )
            }
        }
        return result
    }

    fun serializeChannels(channels: List<DynamicChannel>): String {
        val arr = JSONArray()
        for (ch in channels) {
            val sendersArr = JSONArray()
            ch.senders.forEach { sendersArr.put(it) }
            val obj = JSONObject().apply {
                put("key", ch.key)
                put("name", ch.name)
                put("senders", sendersArr)
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    fun deserializeChannels(rawArrayJson: String): List<DynamicChannel> {
        if (rawArrayJson.isBlank()) return emptyList()
        return try {
            val wrapper = JSONObject().apply { put("channels", JSONArray(rawArrayJson)) }
            parseDynamicChannels(wrapper)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun serializeOutboundSmsList(items: List<OutboundSmsPayload>): String {
        val arr = JSONArray()
        for (item in items) {
            val obj = JSONObject().apply {
                put("sender", item.sender)
                put("message", item.message)
                put("simSlot", item.simSlot)
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun parseLogArray(arr: JSONArray?, fallbackStatus: String): List<ServerSmsLog> {
        if (arr == null) return emptyList()
        val result = mutableListOf<ServerSmsLog>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val rawId = obj.optString("id", "").ifBlank { "${fallbackStatus}_$i" }
            val sim = obj.optString("simslot", "").ifBlank { obj.optString("simSlot", "") }
            result.add(
                ServerSmsLog(
                    id = rawId,
                    sender = obj.optString("sender", ""),
                    message = obj.optString("message", ""),
                    reason = obj.optString("reason", "--"),
                    simSlot = sim,
                    timestamp = obj.optString("timestamp", ""),
                    status = obj.optString("status", fallbackStatus).lowercase(),
                ),
            )
        }
        return result
    }
}
