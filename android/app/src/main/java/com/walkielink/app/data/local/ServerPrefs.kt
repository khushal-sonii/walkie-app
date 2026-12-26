package com.walkielink.app.data.local

import android.content.Context
import android.os.Build
import com.walkielink.app.data.model.SosAlert
import com.walkielink.app.data.model.SosDeliveryStatus
import com.walkielink.app.data.model.VerifiedUserProfile
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.UUID

class ServerPrefs(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getOrCreateDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) {
            return existing
        }

        val modelPrefix = Build.MODEL
            ?.lowercase()
            ?.replace(Regex("[^a-z0-9]"), "")
            ?.take(8)
            ?.ifBlank { "unit" }
            ?: "unit"
        val suffix = UUID.randomUUID().toString().replace("-", "").take(4)
        val created = "$modelPrefix-$suffix"
        prefs.edit().putString(KEY_DEVICE_ID, created).apply()
        return created
    }

    fun getLastServerAddress(): String {
        return prefs.getString(KEY_SERVER_ADDRESS, "") ?: ""
    }

    fun saveLastServerAddress(address: String) {
        prefs.edit().putString(KEY_SERVER_ADDRESS, address).apply()
    }

    fun getLastZone(): String {
        return prefs.getString(KEY_LAST_ZONE, "") ?: ""
    }

    fun saveLastZone(zone: String) {
        prefs.edit().putString(KEY_LAST_ZONE, zone).apply()
    }

    fun getLastSelectedChannelId(): String {
        return prefs.getString(KEY_LAST_CHANNEL_ID, "general")?.ifBlank { "general" } ?: "general"
    }

    fun saveLastSelectedChannelId(channelId: String) {
        prefs.edit().putString(KEY_LAST_CHANNEL_ID, channelId.ifBlank { "general" }).apply()
    }

    fun loadPendingSosQueue(): List<SosAlert> {
        val raw = prefs.getString(KEY_PENDING_SOS_QUEUE, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val alert = SosAlert.fromServerJson(
                        obj,
                        deliveryStatus = SosDeliveryStatus.QUEUED_OFFLINE
                    )
                    if (alert != null) add(alert)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun savePendingSosQueue(alerts: List<SosAlert>) {
        val arr = JSONArray()
        alerts.forEach { arr.put(it.toFullJson()) }
        prefs.edit().putString(KEY_PENDING_SOS_QUEUE, arr.toString()).apply()
    }

    fun loadReadSosAckMap(): Map<String, Long> {
        val raw = prefs.getString(KEY_READ_SOS_ACKS, null) ?: return emptyMap()
        return try {
            val obj = org.json.JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optLong(k, 0L)
                    if (k.isNotBlank() && v > 0L) put(k, v)
                }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun saveReadSosAckMap(map: Map<String, Long>) {
        val obj = org.json.JSONObject()
        // Keep last 150 entries cleanly bounded
        map.entries
            .sortedByDescending { it.value }
            .take(150)
            .forEach { (k, v) -> obj.put(k, v) }
        prefs.edit().putString(KEY_READ_SOS_ACKS, obj.toString()).apply()
    }

    fun getRadioBodyPresetId(): String {
        return prefs.getString(KEY_RADIO_BODY_PRESET, "industrial_black") ?: "industrial_black"
    }

    fun saveRadioBodyPresetId(presetId: String) {
        prefs.edit().putString(KEY_RADIO_BODY_PRESET, presetId).apply()
    }

    fun getRadioCustomColorArgb(): Int {
        return prefs.getInt(KEY_RADIO_CUSTOM_COLOR, 0xFF4B3B5E.toInt())
    }

    fun saveRadioCustomColorArgb(argb: Int) {
        prefs.edit().putInt(KEY_RADIO_CUSTOM_COLOR, argb).apply()
    }

    fun getChatThemePresetId(): String {
        return prefs.getString(KEY_CHAT_THEME_PRESET, "midnight_dark") ?: "midnight_dark"
    }

    fun saveChatThemePresetId(presetId: String) {
        prefs.edit().putString(KEY_CHAT_THEME_PRESET, presetId).apply()
    }

    fun getOrCreateDeviceSecret(): String {
        val existing = prefs.getString(KEY_DEVICE_SECRET, null)
        if (!existing.isNullOrBlank() && existing.length >= 16) {
            return existing
        }
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        val hex = bytes.joinToString("") { "%02x".format(it) }
        prefs.edit().putString(KEY_DEVICE_SECRET, hex).apply()
        return hex
    }

    fun getAuthToken(): String {
        return prefs.getString(KEY_AUTH_TOKEN, "") ?: ""
    }

    fun saveAuthToken(token: String) {
        prefs.edit().putString(KEY_AUTH_TOKEN, token).apply()
    }

    fun getUserProfile(): VerifiedUserProfile? {
        val raw = prefs.getString(KEY_USER_PROFILE, null) ?: return null
        return try {
            VerifiedUserProfile.fromJson(JSONObject(raw))
        } catch (_: Exception) {
            null
        }
    }

    fun saveUserProfile(profile: VerifiedUserProfile?) {
        if (profile == null) {
            prefs.edit().remove(KEY_USER_PROFILE).apply()
        } else {
            prefs.edit().putString(KEY_USER_PROFILE, profile.toJson().toString()).apply()
        }
    }

    fun clearSession() {
        prefs.edit()
            .remove(KEY_AUTH_TOKEN)
            .remove(KEY_USER_PROFILE)
            .apply()
    }

    fun isLoggedOut(): Boolean {
        return prefs.getBoolean(KEY_IS_LOGGED_OUT, false)
    }

    fun setLoggedOut(loggedOut: Boolean) {
        prefs.edit().putBoolean(KEY_IS_LOGGED_OUT, loggedOut).apply()
    }

    fun isNotificationsEnabled(): Boolean {
        return prefs.getBoolean(KEY_NOTIFICATIONS_ENABLED, true)
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NOTIFICATIONS_ENABLED, enabled).apply()
    }

    fun isSoundEnabled(): Boolean {
        return prefs.getBoolean(KEY_SOUND_ENABLED, true)
    }

    fun setSoundEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SOUND_ENABLED, enabled).apply()
    }

    fun isVibrationEnabled(): Boolean {
        return prefs.getBoolean(KEY_VIBRATION_ENABLED, true)
    }

    fun setVibrationEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_VIBRATION_ENABLED, enabled).apply()
    }

    companion object {
        private const val PREFS_NAME = "walkie_prefs"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_SERVER_ADDRESS = "server_address"
        private const val KEY_LAST_ZONE = "last_factory_zone"
        private const val KEY_LAST_CHANNEL_ID = "last_selected_channel_id"
        private const val KEY_PENDING_SOS_QUEUE = "pending_sos_queue"
        private const val KEY_READ_SOS_ACKS = "read_sos_acks_map"
        private const val KEY_RADIO_BODY_PRESET = "radio_body_preset"
        private const val KEY_RADIO_CUSTOM_COLOR = "radio_custom_color"
        private const val KEY_CHAT_THEME_PRESET = "chat_theme_preset"
        private const val KEY_DEVICE_SECRET = "device_secret"
        private const val KEY_AUTH_TOKEN = "auth_token"
        private const val KEY_USER_PROFILE = "user_profile_json"
        private const val KEY_IS_LOGGED_OUT = "is_logged_out"
        private const val KEY_NOTIFICATIONS_ENABLED = "pref_notifications_enabled"
        private const val KEY_SOUND_ENABLED = "pref_sound_enabled"
        private const val KEY_VIBRATION_ENABLED = "pref_vibration_enabled"
        const val DEFAULT_PORT = 3000

        /**
         * Normalizes user input such as "192.168.1.42" or "http://192.168.1.42:3000/"
         * into a pair of (displayHostPort, fullHttpUrl), or returns null if invalid.
         */
        fun parseServerAddress(rawInput: String): ParsedServerAddress? {
            val cleaned = rawInput
                .trim()
                .removePrefix("http://")
                .removePrefix("https://")
                .trimEnd('/')
                .substringBefore('/')

            if (cleaned.isBlank() || cleaned.contains(' ')) {
                return null
            }

            val parts = cleaned.split(':')
            if (parts.size > 2) {
                return null
            }

            val host = parts[0].trim()
            if (host.isBlank()) {
                return null
            }

            val port = if (parts.size == 2) {
                parts[1].trim().toIntOrNull() ?: return null
            } else {
                DEFAULT_PORT
            }

            if (port !in 1..65535) {
                return null
            }

            val displayAddress = "$host:$port"
            return ParsedServerAddress(
                displayAddress = displayAddress,
                httpUrl = "http://$displayAddress"
            )
        }
    }
}

data class ParsedServerAddress(
    val displayAddress: String,
    val httpUrl: String
)
