package de.smartalb.nostrradio

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.nostrdevkit.sdk.Client
import org.nostrdevkit.sdk.ClientNotification
import org.nostrdevkit.sdk.EventBuilder
import org.nostrdevkit.sdk.Filter
import org.nostrdevkit.sdk.Keys
import org.nostrdevkit.sdk.Kind
import org.nostrdevkit.sdk.PublicKey
import org.nostrdevkit.sdk.RelayUrl
import org.nostrdevkit.sdk.ReqTarget
import org.nostrdevkit.sdk.Tag
import org.nostrdevkit.sdk.Timestamp
import org.nostrdevkit.sdk.UnwrappedGift
import org.nostrdevkit.sdk.nip59MakeGiftWrap
import java.time.Duration
import java.util.Collections

data class RadioUiState(
    val appNpub: String = "",
    val botNpub: String = "",
    val relaysCsv: String = RadioPrefs.DEFAULT_RELAYS,
    val hardwareVolumeKeys: Boolean = true,
    val connectedRelays: Int = 0,
    val totalRelays: Int = 0,
    val connectionLabel: String = "Nicht verbunden",
    val isConnecting: Boolean = false,
    val isSending: Boolean = false,
    val activeStationName: String = "",
    val isPlaying: Boolean = false,
    val volumePercent: Int = 35,
    val lastMessage: String = "Bereit. Bitte zuerst Bot-npub in den Einstellungen hinterlegen.",
    val lastError: String? = null,
    val stations: List<RadioStation> = RadioStations.defaults,
    val speakers: List<RadioSpeaker> = emptyList(),
)

class NostrRadioClient(private val prefs: RadioPrefs) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(RadioUiState())
    val state: StateFlow<RadioUiState> = _state.asStateFlow()

    private var keys: Keys = loadOrCreateKeys()
    private var client: Client? = null
    private var listenerJob: Job? = null
    private var statusJob: Job? = null
    private var sendingTimeoutJob: Job? = null
    private var botPubkey: PublicKey? = null
    private val seenEventIds = Collections.synchronizedSet(HashSet<String>())
    @Volatile
    private var sessionStartedSec: Long = System.currentTimeMillis() / 1000L

    init {
        refreshConfigState()
    }

    private fun loadOrCreateKeys(): Keys {
        val saved = prefs.appNsec
        if (saved.isNotBlank()) {
            try {
                return Keys.parse(saved)
            } catch (_: Exception) {
                // Fall through and generate a fresh keypair.
            }
        }
        val fresh = Keys.generate()
        prefs.appNsec = fresh.secretKey().toBech32()
        return fresh
    }

    private fun refreshConfigState() {
        val appNpub = keys.publicKey().toBech32()
        val savedBot = prefs.botNpub
        botPubkey = try {
            if (savedBot.isNotBlank()) PublicKey.parse(savedBot) else null
        } catch (_: Exception) {
            null
        }
        _state.update {
            it.copy(
                appNpub = appNpub,
                botNpub = savedBot,
                relaysCsv = prefs.relaysCsv,
                hardwareVolumeKeys = prefs.hardwareVolumeKeys,
                stations = prefs.loadCachedStations(),
                lastMessage = if (botPubkey == null) {
                    "Bitte Bot-npub in den Einstellungen (⚙️) eintragen und App-npub im Bot freischalten."
                } else if (it.lastMessage.startsWith("Bereit.")) {
                    "Verbinde mit Nostr-Relays…"
                } else {
                    it.lastMessage
                },
            )
        }
    }

    fun saveSettings(botNpub: String, relaysCsv: String, hardwareVolumeKeys: Boolean) {
        prefs.botNpub = botNpub
        prefs.relaysCsv = relaysCsv.ifBlank { RadioPrefs.DEFAULT_RELAYS }
        prefs.hardwareVolumeKeys = hardwareVolumeKeys
        refreshConfigState()
        connect()
    }

    fun regenerateAppKey() {
        val fresh = Keys.generate()
        prefs.appNsec = fresh.secretKey().toBech32()
        keys = fresh
        seenEventIds.clear()
        refreshConfigState()
        connect()
    }

    fun connect() {
        listenerJob?.cancel()
        statusJob?.cancel()
        val oldClient = client
        client = null

        val relayUrls = prefs.relayList()
        val targetBot = botPubkey
        _state.update {
            it.copy(
                isConnecting = true,
                totalRelays = relayUrls.size,
                connectedRelays = 0,
                connectionLabel = "Verbinde…",
                lastError = null,
            )
        }

        listenerJob = scope.launch {
            try {
                oldClient?.shutdown()
            } catch (_: Exception) {
            }

            if (targetBot == null) {
                val invalidInput = prefs.botNpub.isNotBlank()
                _state.update {
                    it.copy(
                        isConnecting = false,
                        connectionLabel = if (invalidInput) "Ungültiger Bot-npub" else "Bot-npub fehlt",
                        lastError = if (invalidInput) "Der eingetragene Bot-npub ist ungültig." else null,
                    )
                }
                return@launch
            }

            try {
                val c = Client()
                for (url in relayUrls) {
                    try {
                        c.addRelay(RelayUrl.parse(url))
                    } catch (_: Exception) {
                    }
                }
                c.connect(Duration.ofSeconds(6))
                client = c

                sessionStartedSec = (System.currentTimeMillis() / 1000L) - 5L
                // NIP-59 gift wraps randomize outer created_at up to ~2 days in the past.
                val sinceSec = ((System.currentTimeMillis() / 1000L) - 172_800L).coerceAtLeast(0L)
                val filter = Filter()
                    .kind(Kind(1059u))
                    .pubkey(keys.publicKey())
                    .since(Timestamp.fromSecs(sinceSec.toULong()))
                c.subscribe(ReqTarget.auto(listOf(filter)))

                updateRelayStatus(c, relayUrls.size)
                _state.update {
                    it.copy(
                        isConnecting = false,
                        lastMessage = "Verbunden. Tippe auf einen Sender oder Status.",
                    )
                }

                // Periodically refresh relay status indicator.
                statusJob = scope.launch {
                    while (isActive) {
                        delay(5_000)
                        updateRelayStatus(c, relayUrls.size)
                    }
                }

                // Fetch initial status, speaker list, and station list automatically once connected.
                launch {
                    delay(400)
                    sendRadioCommand("status", silentBusy = true)
                    delay(500)
                    sendRadioCommand("speakers", silentBusy = true)
                    delay(500)
                    sendRadioCommand("list", silentBusy = true)
                }

                val notifications = c.notifications()
                while (isActive) {
                    val notif = notifications.next() ?: break
                    if (notif is ClientNotification.NewEvent) {
                        handleGiftWrap(notif.event, targetBot)
                    }
                }
            } catch (e: Exception) {
                if (isActive) {
                    _state.update {
                        it.copy(
                            isConnecting = false,
                            connectionLabel = "Verbindungsfehler",
                            lastError = e.message ?: "Relay-Verbindung fehlgeschlagen",
                        )
                    }
                }
            }
        }
    }

    private suspend fun updateRelayStatus(c: Client, total: Int) {
        try {
            val map = c.relays()
            val connected = map.values.count { relay ->
                val s = relay.status().toString().uppercase()
                s == "CONNECTED" || s.endsWith(".CONNECTED")
            }
            _state.update {
                it.copy(
                    connectedRelays = connected,
                    totalRelays = total,
                    connectionLabel = if (connected > 0) "$connected/$total Relays verbunden" else "Offline (0/$total)",
                )
            }
        } catch (_: Exception) {
        }
    }

    private fun handleGiftWrap(event: org.nostrdevkit.sdk.Event, expectedBot: PublicKey) {
        val eventId = event.id().toHex()
        if (!seenEventIds.add(eventId)) return
        if (event.kind().asU16() != 1059.toUShort()) return

        try {
            val unwrapped = UnwrappedGift.fromGiftWrap(keys, event)
            if (unwrapped.sender().toHex() != expectedBot.toHex()) return
            val rumor = unwrapped.rumor()
            if (rumor.kind().asU16() != 14.toUShort()) return
            val rumorCreated = rumor.createdAt().asSecs().toLong()
            if (rumorCreated < sessionStartedSec) return

            val text = rumor.content().trim()
            if (text.isEmpty()) return
            applyBotReply(text)
        } catch (_: Exception) {
            // Ignore unreadable or non-matching gift wraps.
        }
    }

    private fun applyBotReply(text: String) {
        val parsedSpeakers = RadioStations.parseSpeakersFromBotReply(text)
        if (parsedSpeakers.isNotEmpty()) {
            _state.update { current ->
                current.copy(
                    isSending = false,
                    speakers = parsedSpeakers,
                )
            }
            return
        }

        val parsedStations = RadioStations.parseFromBotReply(text)
        if (parsedStations.isNotEmpty()) {
            prefs.saveCachedStations(parsedStations)
            _state.update { current ->
                current.copy(
                    isSending = false,
                    stations = parsedStations,
                )
            }
            return
        }

        val lower = text.lowercase()
        if (
            lower.contains("lautsprecher gewechselt") ||
            lower.contains("lautsprecher auf") ||
            lower.contains("nicht erreichbar") ||
            lower.contains("läuft über")
        ) {
            scope.launch {
                delay(400)
                sendRadioCommand("speakers", silentBusy = true)
            }
        }

        val volMatch = Regex("""Lautstärke:\s*(\d{1,3})\s*%""").find(text)
        val parsedVol = volMatch?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 100)

        val isStopped = lower.contains("gestoppt") || lower.contains("fehler") || lower.contains("nicht erreichbar")
        val isRunning = lower.contains("läuft") && !isStopped

        val currentStations = _state.value.stations
        val matchedStation = RadioStations.matchStationInReply(text, currentStations)?.name

        sendingTimeoutJob?.cancel()
        _state.update { current ->
            current.copy(
                isSending = false,
                lastMessage = text,
                lastError = if (text.startsWith("❌") || text.startsWith("🔒")) text else null,
                volumePercent = parsedVol ?: current.volumePercent,
                isPlaying = when {
                    isRunning -> true
                    isStopped -> false
                    else -> current.isPlaying
                },
                activeStationName = matchedStation ?: current.activeStationName,
            )
        }
    }

    fun refreshAll() {
        sendRadioCommand("status")
        scope.launch {
            delay(500)
            sendRadioCommand("speakers", silentBusy = true)
            delay(500)
            sendRadioCommand("list", silentBusy = true)
        }
    }

    fun sendRadioCommand(subCommand: String, silentBusy: Boolean = false) {
        val c = client
        val targetBot = botPubkey
        if (targetBot == null) {
            _state.update { it.copy(lastError = "Bitte zuerst den Bot-npub in den Einstellungen eintragen.") }
            return
        }
        if (c == null) {
            connect()
            return
        }

        val fullText = if (subCommand.isBlank()) "radio status" else "radio ${subCommand.trim()}"
        if (!silentBusy) {
            _state.update { it.copy(isSending = true, lastError = null) }
        }

        scope.launch {
            try {
                val rumor = EventBuilder(Kind(14u), fullText)
                    .tags(listOf(Tag.publicKey(targetBot)))
                    .finalizeUnsigned(keys.publicKey())
                val gw = nip59MakeGiftWrap(keys, targetBot, rumor)
                val out = c.sendEvent(gw, okTimeout = Duration.ofSeconds(8))
                if (out.success.isEmpty()) {
                    _state.update {
                        it.copy(
                            isSending = false,
                            lastError = "Kein Relay hat den Befehl bestätigt.",
                        )
                    }
                } else {
                    // Safety fallback: clear spinner if no reply arrives within 12s.
                    sendingTimeoutJob?.cancel()
                    sendingTimeoutJob = scope.launch {
                        delay(12_000)
                        _state.update { cur -> if (cur.isSending) cur.copy(isSending = false) else cur }
                    }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isSending = false,
                        lastError = "Senden fehlgeschlagen: ${e.message ?: "unbekannter Fehler"}",
                    )
                }
            }
        }
    }

    fun close() {
        scope.cancel()
        try {
            client?.close()
        } catch (_: Exception) {
        }
    }
}
