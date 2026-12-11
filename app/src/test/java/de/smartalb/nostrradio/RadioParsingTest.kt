package de.smartalb.nostrradio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioParsingTest {
    private val sampleStationReply = """
        📻 Verfügbare Sender

        Regional:
        • kiepenkerl – Radio Kiepenkerl
        • wmw – Radio WMW
        • antennemuenster – Antenne Münster

        WDR & Information:
        • 1live – 1LIVE
        • wdr2 – WDR 2 Münsterland
        • dlf – Deutschlandfunk
        • dlfkultur – Deutschlandfunk Kultur
        • 1livediggi – 1LIVE DIGGI
        • dlfnova – Deutschlandfunk Nova

        Rock:
        • radiobob – Radio BOB!
        • rockantenne – ROCK ANTENNE
        • rockantennemetal – ROCK ANTENNE Heavy Metal

        Start: radio <Sender>
    """.trimIndent()

    @Test
    fun parsesCategorizedStationsFromBotReply() {
        val stations = RadioStations.parseFromBotReply(sampleStationReply)
        assertEquals(12, stations.size)
        assertEquals("Regional", stations.first { it.id == "antennemuenster" }.category)
        assertEquals("Antenne Münster", stations.first { it.id == "antennemuenster" }.name)
        assertEquals("Rock", stations.first { it.id == "rockantennemetal" }.category)
    }

    @Test
    fun disambiguatesOverlappingStationNames() {
        val stations = RadioStations.parseFromBotReply(sampleStationReply)

        val diggi = RadioStations.matchStationInReply(
            "📻 Radio: läuft (1LIVE DIGGI)\n🔊 Tubulus Sonorus Maior: verbunden",
            stations,
        )
        assertNotNull(diggi)
        assertEquals("1livediggi", diggi!!.id)

        val nova = RadioStations.matchStationInReply(
            "📻 Deutschlandfunk Nova läuft über Tubulus Sonorus Minor.",
            stations,
        )
        assertNotNull(nova)
        assertEquals("dlfnova", nova!!.id)

        val metal = RadioStations.matchStationInReply(
            "📻 ROCK ANTENNE Heavy Metal läuft über Tubulus Sonorus Maior.",
            stations,
        )
        assertNotNull(metal)
        assertEquals("rockantennemetal", metal!!.id)
    }

    @Test
    fun parsesSpeakersListAndSelection() {
        val reply = """
            🔊 Konfigurierte Lautsprecher:
            • minor – Tubulus Sonorus Minor (90:F2:60:65:37:E7) [offline]
            • maior – Tubulus Sonorus Maior (40:C1:F6:8B:3A:D7) [verbunden] ✓

            Wechseln: radio speaker <Name>
        """.trimIndent()

        val speakers = RadioStations.parseSpeakersFromBotReply(reply)
        assertEquals(2, speakers.size)

        assertEquals("minor", speakers[0].id)
        assertEquals("Tubulus Sonorus Minor", speakers[0].name)
        assertFalse(speakers[0].connected)
        assertFalse(speakers[0].selected)

        assertEquals("maior", speakers[1].id)
        assertEquals("Tubulus Sonorus Maior", speakers[1].name)
        assertTrue(speakers[1].connected)
        assertTrue(speakers[1].selected)
    }

    @Test
    fun parsesEnglishSpeakersAndStationsReplies() {
        val enSpeakers = """
            🔊 Configured speakers:
            • livingroom – Living Room Speaker (AA:BB:CC:11:22:33) [connected] ✓
            • kitchen – Kitchen Speaker (AA:BB:CC:44:55:66) [offline]
        """.trimIndent()

        val parsed = RadioStations.parseSpeakersFromBotReply(enSpeakers)
        assertEquals(2, parsed.size)
        assertTrue(parsed[0].connected)
        assertTrue(parsed[0].selected)
        assertFalse(parsed[1].connected)
    }

    @Test
    fun parsesDiscoveredBluetoothDevicesFromScanReply() {
        val reply = """
            🔍 Gefundene Bluetooth-Geräte:
            • AA:BB:CC:11:22:33 – JBL Flip 6
            • de:ad:be:ef:00:01 - Bose SoundLink Mini

            Koppeln: radio pair <MAC> [Name]
        """.trimIndent()

        assertTrue(RadioStations.isScanReply(reply))
        val devices = RadioStations.parseDiscoveredDevicesFromBotReply(reply)
        assertEquals(2, devices.size)
        assertEquals("AA:BB:CC:11:22:33", devices[0].mac)
        assertEquals("JBL Flip 6", devices[0].name)
        assertEquals("DE:AD:BE:EF:00:01", devices[1].mac)
        assertEquals("Bose SoundLink Mini", devices[1].name)

        val emptyReply = "🔍 Keine neuen Bluetooth-Geräte gefunden.\nBitte den Lautsprecher in den Pairing-Modus setzen."
        assertTrue(RadioStations.isScanReply(emptyReply))
        assertTrue(RadioStations.parseDiscoveredDevicesFromBotReply(emptyReply).isEmpty())
    }
}
