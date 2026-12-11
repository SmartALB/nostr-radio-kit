package de.smartalb.nostrradio

import android.content.Context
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
    val connectionLabel: String = "",
    val isConnecting: Boolean = false,
    val isSending: Boolean = false,
    val activeStationName: String = "",
    val isPlaying: Boolean = false,
    val volumePercent: Int = 35,
    val lastMessage: String = "",
    val lastError: String? = null,
    val stations: List<RadioStation> = RadioStations.defaults,
    val speakers: List<RadioSpeaker> = emptyList(),
    val discoveredDevices: List<DiscoveredBluetoothDevice> = emptyList(),
    val isScanning: Boolean = false,
    val scanStatusMessage: String? = null,
)

class NostrRadioClient(private val context: Context, private val prefs: RadioPrefs) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(RadioUiState())
    val state: StateFlow<RadioUiState> = _state.asStateFlow()

    private var keys: Keys = loadOrCreateKeys()
    private var client: Client? = null
    private var listenerJob: Job? = null
    private var statusJob: Job? = null
    private var speakerPollJob: Job? = null
    private var sendingTimeoutJob: Job? = null
    private var botPubkey: PublicKey? = null
    private val seenEventIds = Collections.synchronizedSet(HashSet<String>())
    @Volatile
    private var sessionStartedSec: Long = System.currentTimeMillis() / 1000L
    @Volatile
    private var receivedAnyBotReply: Boolean = false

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
                connectionLabel = it.connectionLabel.ifBlank { context.getString(R.string.status_not_connected) },
                lastMessage = if (botPubkey == null) {
                    context.getString(R.string.msg_setup_hint)
                } else if (it.lastMessage.isBlank()) {
                    context.getString(R.string.msg_connecting_relays)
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
        receivedAnyBotReply = false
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
                connectionLabel = context.getString(R.string.status_connecting),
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
                        connectionLabel = if (invalidInput) {
                            context.getString(R.string.status_invalid_bot_npub)
                        } else {
                            context.getString(R.string.status_missing_bot_npub)
                        },
                        lastError = if (invalidInput) context.getString(R.string.msg_invalid_bot_npub) else null,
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
                        lastMessage = context.getString(R.string.msg_connected_ready),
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
                    delay(7_000)
                    if (!receivedAnyBotReply && _state.value.connectedRelays > 0) {
                        _state.update { cur ->
                            cur.copy(
                                isSending = false,
                                lastError = context.getString(R.string.msg_no_bot_reply),
                            )
                        }
                    }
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
                            connectionLabel = context.getString(R.string.status_connection_error),
                            lastError = e.message ?: context.getString(R.string.msg_connection_failed),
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
                    connectionLabel = if (connected > 0) {
                        context.getString(R.string.status_relays_connected, connected, total)
                    } else {
                        context.getString(R.string.status_relays_offline, total)
                    },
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
        receivedAnyBotReply = true
        val parsedSpeakers = RadioStations.parseSpeakersFromBotReply(text)
        if (parsedSpeakers.isNotEmpty()) {
            _state.update { current ->
                current.copy(
                    lastError = current.lastError?.takeIf { it.startsWith("❌") || it.startsWith("🔒") },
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
                    lastError = current.lastError?.takeIf { it.startsWith("❌") || it.startsWith("🔒") },
                    stations = parsedStations,
                )
            }
            return
        }

        sendingTimeoutJob?.cancel()

        if (RadioStations.isScanReply(text)) {
            val found = RadioStations.parseDiscoveredDevicesFromBotReply(text)
            _state.update { current ->
                current.copy(
                    isSending = false,
                    isScanning = false,
                    discoveredDevices = found,
                    scanStatusMessage = if (found.isEmpty()) text else null,
                    lastError = null,
                )
            }
            return
        }

        val lower = text.lowercase()
        if (
            lower.contains("lautsprecher gewechselt") ||
            lower.contains("lautsprecher auf") ||
            lower.contains("gekoppelt") ||
            lower.contains("entfernt") ||
            lower.contains("getrennt") ||
            lower.contains("nicht erreichbar") ||
            lower.contains("läuft über") ||
            lower.contains("switched speaker") ||
            lower.contains("paired") ||
            lower.contains("removed") ||
            lower.contains("disconnected") ||
            lower.contains("not reachable") ||
            lower.contains("playing on")
        ) {
            scope.launch {
                delay(400)
                sendRadioCommand("speakers", silentBusy = true)
            }
        }

        val volMatch = Regex("""(?:Lautstärke|Volume):\s*(\d{1,3})\s*%""", RegexOption.IGNORE_CASE).find(text)
        val parsedVol = volMatch?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 100)

        val isStopped = lower.contains("gestoppt") ||
            lower.contains("stopped") ||
            lower.contains("getrennt") ||
            lower.contains("disconnected") ||
            lower.contains("fehler") ||
            lower.contains("error") ||
            lower.contains("nicht erreichbar") ||
            lower.contains("not reachable")
        val isRunning = (lower.contains("läuft") || lower.contains("playing")) && !isStopped

        val currentStations = _state.value.stations
        val matchedStation = RadioStations.matchStationInReply(text, currentStations)?.name

        sendingTimeoutJob?.cancel()
        _state.update { current ->
            current.copy(
                isSending = false,
                isScanning = false,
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

    fun setForegroundActive(active: Boolean) {
        speakerPollJob?.cancel()
        speakerPollJob = null
        if (!active) return

        speakerPollJob = scope.launch {
            if (receivedAnyBotReply && client != null) {
                val cur = _state.value
                if (cur.connectedRelays > 0 && !cur.isSending && !cur.isScanning) {
                    sendRadioCommand("speakers", silentBusy = true)
                }
            }
            while (isActive) {
                delay(30_000)
                val cur = _state.value
                if (client != null && cur.connectedRelays > 0 && !cur.isSending && !cur.isScanning) {
                    sendRadioCommand("speakers", silentBusy = true)
                }
            }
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

    fun scanBluetoothDevices() {
        _state.update {
            it.copy(
                isScanning = true,
                discoveredDevices = emptyList(),
                scanStatusMessage = context.getString(R.string.bt_scanning_hint),
            )
        }
        sendRadioCommand("scan")
    }

    fun pairBluetoothDevice(mac: String, customName: String = "") {
        val cleanMac = mac.trim().uppercase()
        val cleanName = customName.trim()
        val cmd = if (cleanName.isNotEmpty()) "pair $cleanMac $cleanName" else "pair $cleanMac"
        _state.update {
            it.copy(
                isScanning = false,
                scanStatusMessage = null,
                discoveredDevices = it.discoveredDevices.filterNot { d -> d.mac.equals(cleanMac, ignoreCase = true) },
            )
        }
        sendRadioCommand(cmd)
    }

    fun unpairSpeaker(speakerId: String) {
        sendRadioCommand("unpair ${speakerId.trim()}")
    }

    fun clearScanState() {
        _state.update {
            it.copy(
                isScanning = false,
                scanStatusMessage = null,
            )
        }
    }

    private fun replyTimeoutMsFor(subCommand: String): Long {
        val verb = subCommand.trim().substringBefore(' ').lowercase()
        return when (verb) {
            "scan", "pair" -> 45_000L
            "start", "speaker", "prepare" -> 30_000L
            else -> 10_000L
        }
    }

    fun sendRadioCommand(subCommand: String, silentBusy: Boolean = false) {
        val c = client
        val targetBot = botPubkey
        if (targetBot == null) {
            _state.update { it.copy(lastError = context.getString(R.string.msg_enter_bot_npub_first)) }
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
                            lastError = context.getString(R.string.msg_no_relay_ack),
                        )
                    }
                } else if (!silentBusy) {
                    // Bluetooth speaker connection attempts on the backend can take up to ~25s.
                    val timeoutMs = replyTimeoutMsFor(subCommand)
                    sendingTimeoutJob?.cancel()
                    sendingTimeoutJob = scope.launch {
                        delay(timeoutMs)
                        _state.update { cur ->
                            if (cur.isSending) {
                                val timeoutMsg = if (receivedAnyBotReply) {
                                    context.getString(R.string.msg_bot_reply_timeout)
                                } else {
                                    context.getString(R.string.msg_no_bot_reply)
                                }
                                cur.copy(
                                    isSending = false,
                                    isScanning = false,
                                    scanStatusMessage = if (cur.isScanning) timeoutMsg else cur.scanStatusMessage,
                                    lastError = timeoutMsg,
                                )
                            } else {
                                cur
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isSending = false,
                        lastError = context.getString(
                            R.string.msg_send_failed,
                            e.message ?: context.getString(R.string.msg_unknown_error),
                        ),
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
