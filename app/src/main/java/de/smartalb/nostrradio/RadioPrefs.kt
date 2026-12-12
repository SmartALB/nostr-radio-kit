package de.smartalb.nostrradio

import android.content.Context

class RadioPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("nostr_radio_prefs", Context.MODE_PRIVATE)
    private val secretCipher = AppSecretCipher()

    var appNsec: String
        get() {
            val encrypted = prefs.getString(KEY_APP_NSEC_ENC, "") ?: ""
            if (encrypted.isNotBlank()) {
                val decrypted = secretCipher.decrypt(encrypted)
                if (!decrypted.isNullOrBlank()) {
                    if (prefs.contains(KEY_APP_NSEC_LEGACY)) {
                        prefs.edit().remove(KEY_APP_NSEC_LEGACY).apply()
                    }
                    return decrypted
                }
                prefs.edit().remove(KEY_APP_NSEC_ENC).apply()
            }

            val legacy = prefs.getString(KEY_APP_NSEC_LEGACY, "")?.trim() ?: ""
            if (legacy.isNotBlank()) {
                try {
                    val migrated = secretCipher.encrypt(legacy)
                    prefs.edit()
                        .putString(KEY_APP_NSEC_ENC, migrated)
                        .remove(KEY_APP_NSEC_LEGACY)
                        .apply()
                } catch (_: Exception) {
                    // Keep legacy value readable if the platform keystore is temporarily unavailable.
                }
                return legacy
            }
            return ""
        }
        set(value) {
            val trimmed = value.trim()
            if (trimmed.isBlank()) {
                prefs.edit()
                    .remove(KEY_APP_NSEC_ENC)
                    .remove(KEY_APP_NSEC_LEGACY)
                    .apply()
                return
            }
            try {
                val encrypted = secretCipher.encrypt(trimmed)
                prefs.edit()
                    .putString(KEY_APP_NSEC_ENC, encrypted)
                    .remove(KEY_APP_NSEC_LEGACY)
                    .apply()
            } catch (_: Exception) {
                prefs.edit()
                    .putString(KEY_APP_NSEC_LEGACY, trimmed)
                    .remove(KEY_APP_NSEC_ENC)
                    .apply()
            }
        }

    var botNpub: String
        get() = prefs.getString("bot_npub", "") ?: ""
        set(value) = prefs.edit().putString("bot_npub", value.trim()).apply()

    var relaysCsv: String
        get() = prefs.getString("relays_csv", DEFAULT_RELAYS) ?: DEFAULT_RELAYS
        set(value) = prefs.edit().putString("relays_csv", value.trim()).apply()

    var hardwareVolumeKeys: Boolean
        get() = prefs.getBoolean("hw_volume_keys", true)
        set(value) = prefs.edit().putBoolean("hw_volume_keys", value).apply()

    fun loadCachedStations(): List<RadioStation> {
        val parsed = RadioStations.fromJson(prefs.getString("cached_stations", "") ?: "")
        return parsed.ifEmpty { RadioStations.defaults }
    }

    fun saveCachedStations(stations: List<RadioStation>) {
        if (stations.isNotEmpty()) {
            prefs.edit().putString("cached_stations", RadioStations.toJson(stations)).apply()
        }
    }

    fun relayList(): List<String> =
        relaysCsv.split(",", "\n", " ")
            .map { it.trim() }
            .filter { it.startsWith("wss://") || it.startsWith("ws://") }
            .ifEmpty { listOf("wss://nos.lol", "wss://relay.damus.io") }

    companion object {
        private const val KEY_APP_NSEC_LEGACY = "app_nsec"
        private const val KEY_APP_NSEC_ENC = "app_nsec_enc"
        const val DEFAULT_RELAYS = "wss://nos.lol, wss://relay.damus.io"
    }
}
