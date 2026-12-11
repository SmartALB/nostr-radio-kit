package de.smartalb.nostrradio

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private val DarkPalette = darkColorScheme(
    primary = Color(0xFF8B6EFF),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF2B2250),
    onPrimaryContainer = Color(0xFFE7DEFF),
    secondary = Color(0xFF4FD1C5),
    background = Color(0xFF0E111A),
    surface = Color(0xFF161B28),
    surfaceVariant = Color(0xFF1F2638),
    onBackground = Color(0xFFEDF0F7),
    onSurface = Color(0xFFEDF0F7),
    onSurfaceVariant = Color(0xFF9BA5BE),
    error = Color(0xFFFF6B6B),
)

class MainActivity : ComponentActivity() {
    private lateinit var prefs: RadioPrefs
    private lateinit var radioClient: NostrRadioClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        prefs = RadioPrefs(applicationContext)
        radioClient = NostrRadioClient(applicationContext, prefs)
        radioClient.connect()

        setContent {
            MaterialTheme(colorScheme = DarkPalette) {
                RadioRemoteScreen(radioClient = radioClient)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val s = radioClient.state.value
        if (s.botNpub.isNotBlank() && s.connectedRelays == 0 && !s.isConnecting) {
            radioClient.connect()
        }
        radioClient.setForegroundActive(true)
    }

    override fun onPause() {
        super.onPause()
        radioClient.setForegroundActive(false)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (prefs.hardwareVolumeKeys && radioClient.state.value.botNpub.isNotBlank()) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    radioClient.sendRadioCommand("louder")
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    radioClient.sendRadioCommand("quieter")
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        super.onDestroy()
        radioClient.close()
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RadioRemoteScreen(radioClient: NostrRadioClient) {
    val ui by radioClient.state.collectAsState()
    val context = LocalContext.current
    var showSettings by remember { mutableStateOf(ui.botNpub.isBlank()) }
    var showPairDialog by remember { mutableStateOf(false) }
    var sliderValue by remember { mutableFloatStateOf(ui.volumePercent.toFloat()) }
    var expandedCategories by remember { mutableStateOf(setOf<String>()) }

    LaunchedEffect(ui.volumePercent) {
        sliderValue = ui.volumePercent.toFloat()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Radio,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                stringResource(R.string.app_name),
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                ui.connectedRelays > 0 -> Color(0xFF4ADE80)
                                                ui.isConnecting -> Color(0xFFFBBF24)
                                                else -> Color(0xFFF87171)
                                            },
                                        ),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = ui.connectionLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { radioClient.refreshAll() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.cd_refresh))
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Rounded.Settings, contentDescription = stringResource(R.string.cd_settings))
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Status / Now Playing Card
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(if (ui.isPlaying) R.string.label_now_playing else R.string.label_status),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (ui.isPlaying) Color(0xFF4ADE80) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = ui.activeStationName.ifBlank { stringResource(R.string.app_name) },
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            val activeStation = ui.stations.firstOrNull {
                                it.name.equals(ui.activeStationName, ignoreCase = true)
                            }
                            Button(
                                onClick = {
                                    if (ui.isPlaying) {
                                        radioClient.sendRadioCommand("stop")
                                    } else {
                                        val cmd = if (activeStation != null) "start ${activeStation.id}" else "start"
                                        radioClient.sendRadioCommand(cmd)
                                    }
                                },
                                colors = if (ui.isPlaying) {
                                    ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF3A1D26),
                                        contentColor = Color(0xFFFF8A9B),
                                    )
                                } else {
                                    ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF173A2B),
                                        contentColor = Color(0xFF4ADE80),
                                    )
                                },
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                            ) {
                                Icon(
                                    imageVector = if (ui.isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(if (ui.isPlaying) R.string.action_stop else R.string.action_start),
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = ui.lastError ?: ui.lastMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (ui.lastError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        if (ui.isSending || ui.isConnecting) {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                            )
                        }

                        if (ui.speakers.isNotEmpty() || ui.botNpub.isNotBlank()) {
                            Spacer(Modifier.height(12.dp))
                            if (ui.speakers.isNotEmpty() && ui.speakers.none { it.connected }) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(bottom = 8.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFFF87171)),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.status_no_speaker_connected),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = Color(0xFFF87171),
                                    )
                                }
                            }
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ui.speakers.forEach { sp ->
                                    val dotColor = when {
                                        sp.connected -> Color(0xFF4ADE80)
                                        sp.selected -> Color(0xFFF87171)
                                        else -> Color(0xFF64748B)
                                    }
                                    val chipBorder = when {
                                        sp.selected && sp.connected -> BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary)
                                        sp.selected && !sp.connected -> BorderStroke(1.2.dp, Color(0xFFF87171).copy(alpha = 0.7f))
                                        else -> null
                                    }
                                    val textColor = when {
                                        sp.selected -> MaterialTheme.colorScheme.onPrimaryContainer
                                        else -> MaterialTheme.colorScheme.onSurface
                                    }.copy(alpha = if (sp.connected) 1f else 0.75f)
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (sp.selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                        border = chipBorder,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                if (sp.connected) {
                                                    radioClient.sendRadioCommand("disconnect ${sp.id}")
                                                } else {
                                                    radioClient.sendRadioCommand("speaker ${sp.id}")
                                                }
                                            },
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(dotColor),
                                            )
                                            Spacer(Modifier.width(7.dp))
                                            Text(
                                                text = sp.name,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (sp.selected) FontWeight.Bold else FontWeight.Medium,
                                                color = textColor,
                                            )
                                        }
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color.Transparent,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { showPairDialog = true },
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.BluetoothSearching,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = stringResource(R.string.bt_pair_chip),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Volume Control Card
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(R.string.label_volume),
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.titleSmall,
                                )
                            }
                            Text(
                                text = "${sliderValue.roundToInt()} %",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            FilledTonalIconButton(
                                onClick = { radioClient.sendRadioCommand("quieter") },
                                modifier = Modifier.size(54.dp),
                            ) {
                                Icon(Icons.Rounded.Remove, contentDescription = stringResource(R.string.cd_quieter), modifier = Modifier.size(28.dp))
                            }

                            Slider(
                                value = sliderValue,
                                onValueChange = { sliderValue = it },
                                onValueChangeFinished = {
                                    val target = sliderValue.roundToInt().coerceIn(0, 100)
                                    radioClient.sendRadioCommand("volume $target")
                                },
                                valueRange = 0f..100f,
                                modifier = Modifier.weight(1f),
                            )

                            FilledTonalIconButton(
                                onClick = { radioClient.sendRadioCommand("louder") },
                                modifier = Modifier.size(54.dp),
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = stringResource(R.string.cd_louder), modifier = Modifier.size(28.dp))
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(15, 25, 40, 60, 80).forEach { pct ->
                                val isPresetSelected = ui.volumePercent == pct
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isPresetSelected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isPresetSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            sliderValue = pct.toFloat()
                                            radioClient.sendRadioCommand("volume $pct")
                                        },
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                                    ) {
                                        Text(
                                            text = "$pct%",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isPresetSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isPresetSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Station Categories (loaded dynamically from `radio list`)
            ui.stations.groupBy { it.category }.forEach { (category, stations) ->
                item(key = "category_$category") {
                    val isExpanded = category in expandedCategories
                    StationCategoryDropdown(
                        category = category,
                        stations = stations,
                        activeStationName = ui.activeStationName,
                        isPlaying = ui.isPlaying,
                        expanded = isExpanded,
                        onToggle = {
                            expandedCategories = if (isExpanded) {
                                expandedCategories - category
                            } else {
                                expandedCategories + category
                            }
                        },
                        onStationClick = { station ->
                            radioClient.sendRadioCommand("start ${station.id}")
                        },
                    )
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (showSettings) {
        SettingsDialog(
            ui = ui,
            onDismiss = { showSettings = false },
            onSave = { bot, relays, hwVol ->
                radioClient.saveSettings(bot, relays, hwVol)
                showSettings = false
            },
            onCopy = { label, value -> copyToClipboard(context, label, value) },
            onRegenerateKey = {
                radioClient.regenerateAppKey()
                Toast.makeText(context, context.getString(R.string.toast_new_key_generated), Toast.LENGTH_LONG).show()
            },
        )
    }

    if (showPairDialog) {
        BluetoothPairDialog(
            ui = ui,
            onDismiss = {
                radioClient.clearScanState()
                showPairDialog = false
            },
            onScan = { radioClient.scanBluetoothDevices() },
            onPair = { mac, customName ->
                radioClient.pairBluetoothDevice(mac, customName)
                showPairDialog = false
            },
            onUnpair = { speakerId ->
                radioClient.unpairSpeaker(speakerId)
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StationCategoryDropdown(
    category: String,
    stations: List<RadioStation>,
    activeStationName: String,
    isPlaying: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onStationClick: (RadioStation) -> Unit,
) {
    val activeStationInCategory = stations.firstOrNull {
        activeStationName.equals(it.name, ignoreCase = true)
    }
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "category_dropdown_arrow",
    )

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = if (activeStationInCategory != null) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
        } else {
            null
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = category,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (activeStationInCategory != null) {
                        Spacer(Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isPlaying) Color(0xFF4ADE80) else MaterialTheme.colorScheme.primary,
                                    ),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = activeStationInCategory.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isPlaying) Color(0xFF4ADE80) else MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Spacer(Modifier.width(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = "${stations.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(22.dp)
                            .rotate(arrowRotation),
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        stations.forEach { station ->
                            val isSelected = activeStationName.equals(station.name, ignoreCase = true)
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                border = if (isSelected) {
                                    BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                                } else {
                                    null
                                },
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onStationClick(station) },
                            ) {
                                Text(
                                    text = station.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsDialog(
    ui: RadioUiState,
    onDismiss: () -> Unit,
    onSave: (botNpub: String, relaysCsv: String, hwVol: Boolean) -> Unit,
    onCopy: (label: String, value: String) -> Unit,
    onRegenerateKey: () -> Unit,
) {
    var botInput by remember(ui.botNpub) { mutableStateOf(ui.botNpub) }
    var relaysInput by remember(ui.relaysCsv) { mutableStateOf(ui.relaysCsv) }
    var hwVol by remember(ui.hardwareVolumeKeys) { mutableStateOf(ui.hardwareVolumeKeys) }

    val appNpubClipLabel = stringResource(R.string.clip_app_npub)
    val botCmdClipLabel = stringResource(R.string.clip_bot_command)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_app_key_hint),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = ui.appNpub,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.padding(10.dp),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = { onCopy(appNpubClipLabel, ui.appNpub) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.settings_copy_npub), style = MaterialTheme.typography.labelMedium)
                    }
                    FilledTonalButton(
                        onClick = { onCopy(botCmdClipLabel, "users add ${ui.appNpub} chat") },
                        modifier = Modifier.weight(1.3f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.settings_copy_users_add), style = MaterialTheme.typography.labelMedium)
                    }
                }

                HorizontalDivider()

                OutlinedTextField(
                    value = botInput,
                    onValueChange = { botInput = it },
                    label = { Text(stringResource(R.string.settings_bot_npub_label)) },
                    placeholder = { Text("npub1...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = relaysInput,
                    onValueChange = { relaysInput = it },
                    label = { Text(stringResource(R.string.settings_relays_label)) },
                    singleLine = false,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(stringResource(R.string.settings_hw_volume_keys), style = MaterialTheme.typography.bodySmall)
                    Switch(checked = hwVol, onCheckedChange = { hwVol = it })
                }

                OutlinedButton(
                    onClick = onRegenerateKey,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.settings_regenerate_key), style = MaterialTheme.typography.labelMedium)
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(botInput, relaysInput, hwVol) }) {
                Text(stringResource(R.string.settings_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.settings_cancel))
            }
        },
    )
}

@Composable
private fun BluetoothPairDialog(
    ui: RadioUiState,
    onDismiss: () -> Unit,
    onScan: () -> Unit,
    onPair: (mac: String, customName: String) -> Unit,
    onUnpair: (speakerId: String) -> Unit,
) {
    var selectedDevice by remember(ui.discoveredDevices) { mutableStateOf<DiscoveredBluetoothDevice?>(null) }
    var customName by remember(selectedDevice) { mutableStateOf(selectedDevice?.name.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.BluetoothSearching,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.bt_dialog_title), fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.bt_dialog_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FilledTonalButton(
                    onClick = onScan,
                    enabled = !ui.isScanning,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.BluetoothSearching, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.bt_scan_button))
                }

                if (ui.isScanning) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(4.dp)),
                    )
                }

                ui.scanStatusMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (ui.discoveredDevices.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.bt_found_devices),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ui.discoveredDevices.forEach { dev ->
                        val isChosen = selectedDevice?.mac == dev.mac
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isChosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            border = if (isChosen) BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary) else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { selectedDevice = dev },
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                                Text(
                                    text = dev.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isChosen) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = dev.mac,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                selectedDevice?.let { chosen ->
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        label = { Text(stringResource(R.string.bt_display_name_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { onPair(chosen.mac, customName) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.bt_pair_button))
                    }
                }

                if (ui.speakers.size > 1) {
                    HorizontalDivider()
                    Text(
                        text = stringResource(R.string.bt_configured_speakers),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ui.speakers.forEach { sp ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = sp.name,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            IconButton(
                                onClick = { onUnpair(sp.id) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.bt_remove_speaker),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.bt_close))
            }
        },
    )
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, context.getString(R.string.toast_copied, label), Toast.LENGTH_SHORT).show()
}
