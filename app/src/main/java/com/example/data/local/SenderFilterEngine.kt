package com.example.data.local

import java.security.MessageDigest

/**
 * Enforces strict local sender filtering against ONLY the user's currently enabled
 * server-provided sender IDs, plus deterministic SHA-256 deduplication hashing.
 */
object SenderFilterEngine {

    fun normalizeSender(sender: String): String = sender.trim().lowercase()

    fun isSenderAllowed(sender: String, enabledSendersNormalized: Set<String>): Boolean {
        if (enabledSendersNormalized.isEmpty()) return false
        val normalized = normalizeSender(sender)
        if (normalized.isEmpty()) return false
        return enabledSendersNormalized.contains(normalized)
    }

    /**
     * Builds a deterministic deduplication hash from sender + normalized body + 1-minute bucket
     * so offline retries and inbox catch-up scans never duplicate the same SMS alert.
     */
    fun buildDedupeHash(sender: String, message: String, timestampMillis: Long): String {
        val normSender = normalizeSender(sender)
        val normBody = message.trim().replace(Regex("\\s+"), " ")
        val timeBucket = timestampMillis / 60_000L
        val payload = "$normSender|$normBody|$timeBucket"
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Extracts a pairing code from either a raw code string, a JSON payload, or a URL query string.
     */
    fun extractPairingCodeFromQr(rawValue: String): String {
        val trimmed = rawValue.trim()
        if (trimmed.isEmpty()) return ""

        // Check URL query params (?onetimepassword=... or ?code=... or ?otp=...)
        if (trimmed.contains("?")) {
            val query = trimmed.substringAfter("?")
            val pairs = query.split("&")
            for (pair in pairs) {
                val key = pair.substringBefore("=").lowercase()
                val value = pair.substringAfter("=", "").trim()
                if (value.isNotEmpty() && key in setOf("onetimepassword", "code", "otp", "pairing_code", "pair")) {
                    return value
                }
            }
        }

        // Check JSON object payload
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            runCatching {
                val json = org.json.JSONObject(trimmed)
                val candidates = listOf("onetimepassword", "code", "otp", "pairing_code")
                for (key in candidates) {
                    val value = json.optString(key, "").trim()
                    if (value.isNotEmpty()) return value
                }
            }
        }

        return trimmed
    }
}
