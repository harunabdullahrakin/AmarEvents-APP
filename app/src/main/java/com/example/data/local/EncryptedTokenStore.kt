package com.example.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.api.CompanionJsonParser
import com.example.data.api.DynamicChannel
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.companionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "sms_companion_secure_prefs",
)

enum class ThemeMode(val storageKey: String, val label: String) {
    SYSTEM("SYSTEM", "System"),
    LIGHT("LIGHT", "Light"),
    DARK("DARK", "Dark");

    companion object {
        fun fromKey(key: String?): ThemeMode {
            return entries.firstOrNull { it.storageKey == key } ?: SYSTEM
        }
    }
}

data class CompanionPreferencesState(
    val termsAccepted: Boolean = false,
    val termsAcceptedAt: Long = 0L,
    val isPaired: Boolean = false,
    val deviceName: String = "",
    val channels: List<DynamicChannel> = emptyList(),
    val enabledSendersNormalized: Set<String> = emptySet(),
    val hasConfiguredChannels: Boolean = false,
    val orgFullName: String = "",
    val orgEmail: String = "",
    val storedCount: Int = 0,
    val usedCount: Int = 0,
    val errorCount: Int = 0,
    val lastSyncTimestamp: Long = 0L,
    val cooldownUntilMillis: Long = 0L,
    val backgroundServiceEnabled: Boolean = true,
    val batteryPromptSeen: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val latestTicketId: Long = 0L,
    val hasInitializedTicketId: Boolean = false,
    val pendingTicketsCount: Int = 0,
) {
    val enabledChannelCount: Int
        get() = channels.count { ch ->
            ch.senders.any { s -> enabledSendersNormalized.contains(SenderFilterEngine.normalizeSender(s)) }
        }
}

/**
 * Hardware-backed AndroidKeyStore AES-256-GCM encryption for the device pairing token,
 * combined with DataStore persistence for dynamic channel selections and companion state.
 */
class EncryptedTokenStore(private val appContext: Context) {

    private object Keys {
        val TERMS_ACCEPTED = booleanPreferencesKey("terms_accepted")
        val TERMS_ACCEPTED_AT = longPreferencesKey("terms_accepted_at")
        val ENCRYPTED_TOKEN = stringPreferencesKey("encrypted_token")
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val CHANNELS_JSON = stringPreferencesKey("channels_json")
        val ENABLED_SENDERS = stringSetPreferencesKey("enabled_senders")
        val HAS_CONFIGURED_CHANNELS = booleanPreferencesKey("has_configured_channels")
        val ORG_FULL_NAME = stringPreferencesKey("org_full_name")
        val ORG_EMAIL = stringPreferencesKey("org_email")
        val STORED_COUNT = intPreferencesKey("stored_count")
        val USED_COUNT = intPreferencesKey("used_count")
        val ERROR_COUNT = intPreferencesKey("error_count")
        val LAST_SYNC_TS = longPreferencesKey("last_sync_ts")
        val COOLDOWN_UNTIL = longPreferencesKey("cooldown_until")
        val BG_SERVICE_ENABLED = booleanPreferencesKey("bg_service_enabled")
        val BATTERY_PROMPT_SEEN = booleanPreferencesKey("battery_prompt_seen")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LATEST_TICKET_ID = longPreferencesKey("latest_ticket_id")
        val HAS_INITIALIZED_TICKET_ID = booleanPreferencesKey("has_initialized_ticket_id")
        val PENDING_TICKETS_COUNT = intPreferencesKey("pending_tickets_count")
    }

    val stateFlow: Flow<CompanionPreferencesState> = appContext.companionDataStore.data.map { prefs ->
        val encryptedBlob = prefs[Keys.ENCRYPTED_TOKEN].orEmpty()
        val channels = CompanionJsonParser.deserializeChannels(prefs[Keys.CHANNELS_JSON].orEmpty())
        val enabledSenders = (prefs[Keys.ENABLED_SENDERS] ?: emptySet())
            .map { SenderFilterEngine.normalizeSender(it) }
            .filter { it.isNotEmpty() }
            .toSet()

        CompanionPreferencesState(
            termsAccepted = prefs[Keys.TERMS_ACCEPTED] ?: false,
            termsAcceptedAt = prefs[Keys.TERMS_ACCEPTED_AT] ?: 0L,
            isPaired = encryptedBlob.isNotBlank() && decryptToken(encryptedBlob)?.isNotBlank() == true,
            deviceName = prefs[Keys.DEVICE_NAME].orEmpty(),
            channels = channels,
            enabledSendersNormalized = enabledSenders,
            hasConfiguredChannels = prefs[Keys.HAS_CONFIGURED_CHANNELS] ?: false,
            orgFullName = prefs[Keys.ORG_FULL_NAME].orEmpty(),
            orgEmail = prefs[Keys.ORG_EMAIL].orEmpty(),
            storedCount = prefs[Keys.STORED_COUNT] ?: 0,
            usedCount = prefs[Keys.USED_COUNT] ?: 0,
            errorCount = prefs[Keys.ERROR_COUNT] ?: 0,
            lastSyncTimestamp = prefs[Keys.LAST_SYNC_TS] ?: 0L,
            cooldownUntilMillis = prefs[Keys.COOLDOWN_UNTIL] ?: 0L,
            backgroundServiceEnabled = prefs[Keys.BG_SERVICE_ENABLED] ?: true,
            batteryPromptSeen = prefs[Keys.BATTERY_PROMPT_SEEN] ?: false,
            themeMode = ThemeMode.fromKey(prefs[Keys.THEME_MODE]),
            latestTicketId = prefs[Keys.LATEST_TICKET_ID] ?: 0L,
            hasInitializedTicketId = prefs[Keys.HAS_INITIALIZED_TICKET_ID] ?: false,
            pendingTicketsCount = prefs[Keys.PENDING_TICKETS_COUNT] ?: 0,
        )
    }

    suspend fun getStateOnce(): CompanionPreferencesState = stateFlow.first()

    suspend fun getToken(): String? {
        val blob = appContext.companionDataStore.data.first()[Keys.ENCRYPTED_TOKEN].orEmpty()
        if (blob.isBlank()) return null
        return decryptToken(blob)?.takeIf { it.isNotBlank() }
    }

    suspend fun savePairedSession(
        token: String,
        deviceName: String,
        initialChannels: List<DynamicChannel>,
    ) {
        val encrypted = encryptToken(token)
        appContext.companionDataStore.edit { prefs ->
            prefs[Keys.ENCRYPTED_TOKEN] = encrypted
            prefs[Keys.DEVICE_NAME] = deviceName.trim()
            if (initialChannels.isNotEmpty()) {
                prefs[Keys.CHANNELS_JSON] = CompanionJsonParser.serializeChannels(initialChannels)
                val allSenders = initialChannels
                    .flatMap { it.senders }
                    .map { SenderFilterEngine.normalizeSender(it) }
                    .filter { it.isNotEmpty() }
                    .toSet()
                prefs[Keys.ENABLED_SENDERS] = allSenders
                prefs[Keys.HAS_CONFIGURED_CHANNELS] = false
            }
            prefs[Keys.COOLDOWN_UNTIL] = 0L
        }
    }

    suspend fun updateServerChannels(channels: List<DynamicChannel>) {
        val validServerSenders = channels
            .flatMap { it.senders }
            .map { SenderFilterEngine.normalizeSender(it) }
            .filter { it.isNotEmpty() }
            .toSet()

        appContext.companionDataStore.edit { prefs ->
            prefs[Keys.CHANNELS_JSON] = CompanionJsonParser.serializeChannels(channels)
            val alreadyConfigured = prefs[Keys.HAS_CONFIGURED_CHANNELS] ?: false
            val currentEnabled = (prefs[Keys.ENABLED_SENDERS] ?: emptySet())
                .map { SenderFilterEngine.normalizeSender(it) }
                .toSet()

            // First sync enables all server-provided channels by default; subsequent refreshes
            // preserve user toggles while removing any sender deleted on the server.
            val nextEnabled = if (!alreadyConfigured && currentEnabled.isEmpty()) {
                validServerSenders
            } else {
                currentEnabled.intersect(validServerSenders)
            }
            prefs[Keys.ENABLED_SENDERS] = nextEnabled
        }
    }

    suspend fun setChannelEnabled(channel: DynamicChannel, enabled: Boolean) {
        val normalizedChannelSenders = channel.senders
            .map { SenderFilterEngine.normalizeSender(it) }
            .filter { it.isNotEmpty() }
            .toSet()
        if (normalizedChannelSenders.isEmpty()) return

        appContext.companionDataStore.edit { prefs ->
            val current = (prefs[Keys.ENABLED_SENDERS] ?: emptySet()).toMutableSet()
            if (enabled) {
                current.addAll(normalizedChannelSenders)
            } else {
                current.removeAll(normalizedChannelSenders)
            }
            prefs[Keys.ENABLED_SENDERS] = current
            prefs[Keys.HAS_CONFIGURED_CHANNELS] = true
        }
    }

    suspend fun setAllChannelsEnabled(enabled: Boolean) {
        appContext.companionDataStore.edit { prefs ->
            val channels = CompanionJsonParser.deserializeChannels(prefs[Keys.CHANNELS_JSON].orEmpty())
            val next = if (enabled) {
                channels.flatMap { it.senders }
                    .map { SenderFilterEngine.normalizeSender(it) }
                    .filter { it.isNotEmpty() }
                    .toSet()
            } else {
                emptySet()
            }
            prefs[Keys.ENABLED_SENDERS] = next
            prefs[Keys.HAS_CONFIGURED_CHANNELS] = true
        }
    }

    suspend fun updateAccountSummary(
        fullName: String,
        email: String,
        storedCount: Int,
        usedCount: Int,
        errorCount: Int,
    ) {
        appContext.companionDataStore.edit { prefs ->
            prefs[Keys.ORG_FULL_NAME] = fullName
            prefs[Keys.ORG_EMAIL] = email
            prefs[Keys.STORED_COUNT] = storedCount
            prefs[Keys.USED_COUNT] = usedCount
            prefs[Keys.ERROR_COUNT] = errorCount
            prefs[Keys.LAST_SYNC_TS] = System.currentTimeMillis()
        }
    }

    suspend fun recordSuccessfulSync() {
        appContext.companionDataStore.edit { prefs ->
            prefs[Keys.LAST_SYNC_TS] = System.currentTimeMillis()
            prefs[Keys.COOLDOWN_UNTIL] = 0L
        }
    }

    suspend fun setRateLimitCooldown(retryAfterSeconds: Long) {
        val seconds = retryAfterSeconds.coerceIn(15L, 600L)
        appContext.companionDataStore.edit { prefs ->
            prefs[Keys.COOLDOWN_UNTIL] = System.currentTimeMillis() + (seconds * 1_000L)
        }
    }

    suspend fun acceptTerms() {
        appContext.companionDataStore.edit { prefs ->
            prefs[Keys.TERMS_ACCEPTED] = true
            prefs[Keys.TERMS_ACCEPTED_AT] = System.currentTimeMillis()
        }
    }

    suspend fun setBackgroundServiceEnabled(enabled: Boolean) {
        appContext.companionDataStore.edit { prefs ->
            prefs[Keys.BG_SERVICE_ENABLED] = enabled
        }
    }

    suspend fun markBatteryPromptSeen() {
        appContext.companionDataStore.edit { prefs ->
            prefs[Keys.BATTERY_PROMPT_SEEN] = true
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        appContext.companionDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.storageKey
        }
    }

    suspend fun updateLatestTicketId(latestId: Long) {
        appContext.companionDataStore.edit { prefs ->
            val current = prefs[Keys.LATEST_TICKET_ID] ?: 0L
            if (latestId >= current) {
                prefs[Keys.LATEST_TICKET_ID] = latestId
            }
            prefs[Keys.HAS_INITIALIZED_TICKET_ID] = true
        }
    }

    suspend fun updatePendingTicketsCount(count: Int) {
        appContext.companionDataStore.edit { prefs ->
            prefs[Keys.PENDING_TICKETS_COUNT] = count.coerceAtLeast(0)
        }
    }

    suspend fun clearSessionOnUnpair() {
        appContext.companionDataStore.edit { prefs ->
            prefs.remove(Keys.ENCRYPTED_TOKEN)
            prefs.remove(Keys.CHANNELS_JSON)
            prefs.remove(Keys.ENABLED_SENDERS)
            prefs.remove(Keys.HAS_CONFIGURED_CHANNELS)
            prefs.remove(Keys.ORG_FULL_NAME)
            prefs.remove(Keys.ORG_EMAIL)
            prefs.remove(Keys.STORED_COUNT)
            prefs.remove(Keys.USED_COUNT)
            prefs.remove(Keys.ERROR_COUNT)
            prefs.remove(Keys.LAST_SYNC_TS)
            prefs.remove(Keys.COOLDOWN_UNTIL)
            prefs.remove(Keys.LATEST_TICKET_ID)
            prefs.remove(Keys.HAS_INITIALIZED_TICKET_ID)
            prefs.remove(Keys.PENDING_TICKETS_COUNT)
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encryptToken(plainText: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val dataB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
        return "$ivB64:$dataB64"
    }

    private fun decryptToken(blob: String): String? {
        val parts = blob.split(":")
        if (parts.size != 2) return null
        return try {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "sms_companion_device_token_aes_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
