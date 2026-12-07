package de.smartalb.nostrradio

import android.content.Context

class RadioPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("nostr_radio_prefs", Context.MODE_PRIVATE)

    var appNsec: String
        get() = prefs.getString("app_nsec", "") ?: ""
        set(value) = prefs.edit().putString("app_nsec", value.trim()).apply()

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
        const val DEFAULT_RELAYS = "wss://nos.lol, wss://relay.damus.io"
    }
}
