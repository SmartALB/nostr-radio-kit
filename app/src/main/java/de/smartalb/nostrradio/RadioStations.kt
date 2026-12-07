package de.smartalb.nostrradio

import org.json.JSONArray
import org.json.JSONObject

data class RadioStation(
    val id: String,
    val name: String,
    val category: String,
)

data class RadioSpeaker(
    val id: String,
    val name: String,
    val connected: Boolean,
    val selected: Boolean,
)

object RadioStations {
    val defaults: List<RadioStation> = listOf(
        RadioStation("kiepenkerl", "Radio Kiepenkerl", "Regional"),
        RadioStation("wmw", "Radio WMW", "Regional"),
        RadioStation("1live", "1LIVE", "WDR & Information"),
        RadioStation("wdr2", "WDR 2 Münsterland", "WDR & Information"),
        RadioStation("wdr4", "WDR 4", "WDR & Information"),
        RadioStation("wdr5", "WDR 5", "WDR & Information"),
        RadioStation("cosmo", "COSMO", "WDR & Information"),
        RadioStation("dlf", "Deutschlandfunk", "WDR & Information"),
        RadioStation("dlfkultur", "Deutschlandfunk Kultur", "WDR & Information"),
        RadioStation("radiobob", "Radio BOB!", "Rock"),
        RadioStation("rockantenne", "ROCK ANTENNE", "Rock"),
        RadioStation("starfm", "STAR FM", "Rock"),
        RadioStation("sunshinelive", "SUNSHINE LIVE", "Dance & Elektro"),
        RadioStation("technobase", "TechnoBase.FM", "Dance & Elektro"),
        RadioStation("ilove2dance", "I LOVE 2 DANCE", "Dance & Elektro"),
    )

    private val bulletRegex = Regex("""^[•*-]\s*([A-Za-z0-9_.-]+)\s*[–—-]\s*(.+)$""")
    private val speakerRegex = Regex("""^[•*-]\s*([A-Za-z0-9_.-]+)\s*[–—-]\s*(.+?)\s*\(([0-9A-Fa-f:]{17})\)\s*\[([^\]]+)](\s*✓)?$""")

    fun parseSpeakersFromBotReply(text: String): List<RadioSpeaker> {
        val hasHeader = text.contains("Konfigurierte Lautsprecher", ignoreCase = true) ||
            text.contains("Configured speakers", ignoreCase = true)
        if (!hasHeader) return emptyList()
        val result = mutableListOf<RadioSpeaker>()
        for (rawLine in text.lines()) {
            val line = rawLine.trim()
            val match = speakerRegex.matchEntire(line) ?: continue
            val id = match.groupValues[1].trim()
            val name = match.groupValues[2].trim()
            val statusText = match.groupValues[4].trim().lowercase()
            val selected = match.groupValues[5].contains("✓")
            result.add(
                RadioSpeaker(
                    id = id,
                    name = name,
                    connected = statusText.contains("verbunden") || statusText.contains("connected"),
                    selected = selected,
                ),
            )
        }
        return result
    }

    fun parseFromBotReply(text: String): List<RadioStation> {
        val result = mutableListOf<RadioStation>()
        var currentCategory = "Sender"
        for (rawLine in text.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val match = bulletRegex.matchEntire(line)
            if (match != null) {
                val id = match.groupValues[1].trim()
                val name = match.groupValues[2].trim()
                if (id.isNotEmpty() && name.isNotEmpty()) {
                    result.add(RadioStation(id = id, name = name, category = currentCategory))
                }
                continue
            }
            if (line.endsWith(":") && !line.startsWith("Start", ignoreCase = true) && !line.startsWith("📻")) {
                currentCategory = line.removeSuffix(":").trim().ifEmpty { "Sender" }
            }
        }
        return if (
            result.size >= 2 ||
            text.contains("Verfügbare Sender", ignoreCase = true) ||
            text.contains("Available stations", ignoreCase = true)
        ) result else emptyList()
    }

    fun matchStationInReply(text: String, stations: List<RadioStation>): RadioStation? {
        val lower = text.lowercase()
        // Match longest station name first so "1LIVE DIGGI" beats "1LIVE" and
        // "Deutschlandfunk Nova" beats "Deutschlandfunk".
        val byName = stations
            .sortedByDescending { it.name.length }
            .firstOrNull { lower.contains(it.name.lowercase()) }
        if (byName != null) return byName
        // Fallback: whole-token ID match, longest first.
        return stations
            .sortedByDescending { it.id.length }
            .firstOrNull { st ->
                Regex("""(?<![a-z0-9])${Regex.escape(st.id.lowercase())}(?![a-z0-9])""").containsMatchIn(lower)
            }
    }

    fun toJson(stations: List<RadioStation>): String {
        val arr = JSONArray()
        for (st in stations) {
            arr.put(
                JSONObject()
                    .put("id", st.id)
                    .put("name", st.name)
                    .put("category", st.category),
            )
        }
        return arr.toString()
    }

    fun fromJson(raw: String): List<RadioStation> {
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val name = obj.optString("name").trim()
                    val category = obj.optString("category", "Sender").trim().ifEmpty { "Sender" }
                    if (id.isNotEmpty() && name.isNotEmpty()) {
                        add(RadioStation(id = id, name = name, category = category))
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
