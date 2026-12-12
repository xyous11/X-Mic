package com.xmic.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.xmic.app.audio.VoiceProfile
import com.xmic.app.net.LanDiscovery
import com.xmic.app.net.XMicProtocol
import com.xmic.app.service.MicStreamService
import com.xmic.app.service.TransportMode
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            XMicTheme {
                XMicScreen()
            }
        }
    }
}

private enum class ConnectionTab { WIFI_AUTO, MANUAL_IP, USB }

@Composable
fun XMicScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val micState by MicStreamService.state.collectAsState()

    val discovery = remember { LanDiscovery() }
    val discoveredReceivers by discovery.receivers.collectAsState()

    DisposableEffect(Unit) {
        discovery.start(scope)
        onDispose { discovery.stop() }
    }

    var selectedTab by remember { mutableStateOf(ConnectionTab.WIFI_AUTO) }
    var manualIp by remember { mutableStateOf("192.168.1.100") }
    var manualPort by remember { mutableStateOf(XMicProtocol.DEFAULT_STREAM_PORT.toString()) }
    var useTcpForManual by remember { mutableStateOf(false) }

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        hasMicPermission = grants[Manifest.permission.RECORD_AUDIO] == true
    }

    fun startWith(ip: String, port: Int, mode: TransportMode) {
        if (!hasMicPermission) {
            val perms = buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }.toTypedArray()
            permissionLauncher.launch(perms)
            return
        }
        val intent = Intent(context, MicStreamService::class.java).apply {
            action = MicStreamService.ACTION_START
            putExtra(MicStreamService.EXTRA_IP, ip)
            putExtra(MicStreamService.EXTRA_PORT, port)
            putExtra(MicStreamService.EXTRA_MODE, mode.name)
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun stopStream() {
        val intent = Intent(context, MicStreamService::class.java).apply {
            action = MicStreamService.ACTION_STOP
        }
        context.startService(intent)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "X Mic",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = micState.statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusBadge(isStreaming = micState.isStreaming, isMuted = micState.isMuted)
            }

            // Live VU Meter + Big Mute Button
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    val muteBg by animateColorAsState(
                        targetValue = when {
                            micState.isMuted -> MaterialTheme.colorScheme.error
                            micState.isStreaming -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        },
                        label = "muteBg"
                    )

                    Box(
                        modifier = Modifier
                            .size(104.dp)
                            .clip(CircleShape)
                            .background(muteBg)
                            .clickable {
                                if (micState.isStreaming) {
                                    val intent = Intent(context, MicStreamService::class.java).apply {
                                        action = MicStreamService.ACTION_TOGGLE_MUTE
                                    }
                                    context.startService(intent)
                                } else {
                                    MicStreamService.setMuted(!micState.isMuted)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (micState.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                            contentDescription = if (micState.isMuted) "Unmute" else "Mute",
                            tint = Color.White,
                            modifier = Modifier.size(44.dp)
                        )
                    }

                    Text(
                        text = if (micState.isMuted) "MUTED (Tap to Unmute)" else "MIC LIVE (Tap to Mute)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (micState.isMuted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                    )

                    VoiceLevelMeter(
                        levelDb = micState.levelDb,
                        sensitivityDb = micState.sensitivityDb,
                        gateOpen = micState.gateOpen,
                        isMuted = micState.isMuted
                    )
                }
            }

            // Voice Sensitivity & Gain Controls
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Voice Sensitivity (Noise Gate)", fontWeight = FontWeight.SemiBold)
                        Text(
                            "${micState.sensitivityDb.roundToInt()} dB",
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Slider(
                        value = micState.sensitivityDb,
                        onValueChange = { MicStreamService.setSensitivityDb(it) },
                        valueRange = -60f..0f
                    )
                    Text(
                        text = "Lower = more sensitive (picks up quiet voice). Higher = blocks background noise.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Mic Gain Boost", fontWeight = FontWeight.SemiBold)
                        Text(
                            String.format("%.1fx", micState.gain),
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Slider(
                        value = micState.gain,
                        onValueChange = { MicStreamService.setGain(it) },
                        valueRange = 0.5f..4.0f
                    )

                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Voice Profile", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = micState.profile == VoiceProfile.STUDIO_CLEAN,
                            onClick = { MicStreamService.setProfile(VoiceProfile.STUDIO_CLEAN) },
                            label = { Text("Studio Clean") }
                        )
                        FilterChip(
                            selected = micState.profile == VoiceProfile.NOISY_ROOM,
                            onClick = { MicStreamService.setProfile(VoiceProfile.NOISY_ROOM) },
                            label = { Text("Noisy Room") }
                        )
                        FilterChip(
                            selected = micState.profile == VoiceProfile.RAW,
                            onClick = { MicStreamService.setProfile(VoiceProfile.RAW) },
                            label = { Text("Raw") }
                        )
                    }
                }
            }

            // Easy Connection Panel
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Connection", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedTab == ConnectionTab.WIFI_AUTO,
                            onClick = { selectedTab = ConnectionTab.WIFI_AUTO },
                            label = { Text("Wi-Fi Auto") },
                            leadingIcon = { Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                        FilterChip(
                            selected = selectedTab == ConnectionTab.MANUAL_IP,
                            onClick = { selectedTab = ConnectionTab.MANUAL_IP },
                            label = { Text("Manual IP") }
                        )
                        FilterChip(
                            selected = selectedTab == ConnectionTab.USB,
                            onClick = { selectedTab = ConnectionTab.USB },
                            label = { Text("USB") },
                            leadingIcon = { Icon(Icons.Rounded.Usb, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                    }

                    when (selectedTab) {
                        ConnectionTab.WIFI_AUTO -> {
                            if (discoveredReceivers.isEmpty()) {
                                Text(
                                    text = "Searching for X Mic PC Receiver on your Wi-Fi network...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                discoveredReceivers.forEach { peer ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                manualIp = peer.ip
                                                manualPort = peer.port.toString()
                                                startWith(peer.ip, peer.port, TransportMode.WIFI_UDP)
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(Icons.Rounded.Computer, contentDescription = null)
                                                Spacer(Modifier.width(12.dp))
                                                Column {
                                                    Text(peer.deviceName, fontWeight = FontWeight.SemiBold)
                                                    Text("${peer.ip}:${peer.port}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                            }
                                            Text("Tap to Connect", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }

                        ConnectionTab.MANUAL_IP -> {
                            OutlinedTextField(
                                value = manualIp,
                                onValueChange = { manualIp = it },
                                label = { Text("PC IP Address") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = manualPort,
                                    onValueChange = { manualPort = it },
                                    label = { Text("Port") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = !useTcpForManual,
                                    onClick = { useTcpForManual = false },
                                    label = { Text("UDP (Fast)") }
                                )
                                FilterChip(
                                    selected = useTcpForManual,
                                    onClick = { useTcpForManual = true },
                                    label = { Text("TCP") }
                                )
                            }
                        }

                        ConnectionTab.USB -> {
                            Text(
                                text = "1. Enable USB Debugging on your phone.\n2. Run on PC: adb forward tcp:5155 tcp:5155\n3. Tap Start Mic below, then connect PC Receiver to 127.0.0.1.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Button(
                        onClick = {
                            if (micState.isStreaming) {
                                stopStream()
                            } else {
                                val port = manualPort.toIntOrNull() ?: XMicProtocol.DEFAULT_STREAM_PORT
                                when (selectedTab) {
                                    ConnectionTab.WIFI_AUTO -> {
                                        val first = discoveredReceivers.firstOrNull()
                                        if (first != null) {
                                            startWith(first.ip, first.port, TransportMode.WIFI_UDP)
                                        } else {
                                            startWith(manualIp.trim(), port, TransportMode.WIFI_UDP)
                                        }
                                    }
                                    ConnectionTab.MANUAL_IP -> {
                                        val mode = if (useTcpForManual) TransportMode.WIFI_TCP else TransportMode.WIFI_UDP
                                        startWith(manualIp.trim(), port, mode)
                                    }
                                    ConnectionTab.USB -> {
                                        startWith("127.0.0.1", port, TransportMode.USB_ADB)
                                    }
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (micState.isStreaming) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        Icon(
                            imageVector = if (micState.isStreaming) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            contentDescription = null
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (micState.isStreaming) "Stop Mic" else "Start Mic",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(isStreaming: Boolean, isMuted: Boolean) {
    val (label, color) = when {
        !isStreaming -> "OFFLINE" to MaterialTheme.colorScheme.surfaceVariant
        isMuted -> "MUTED" to MaterialTheme.colorScheme.error
        else -> "LIVE" to MaterialTheme.colorScheme.secondary
    }
    Surface(
        color = color,
        shape = RoundedCornerShape(50)
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
    }
}

@Composable
private fun VoiceLevelMeter(
    levelDb: Float,
    sensitivityDb: Float,
    gateOpen: Boolean,
    isMuted: Boolean
) {
    val normLevel = ((levelDb + 60f) / 60f).coerceIn(0f, 1f)
    val normThreshold = ((sensitivityDb + 60f) / 60f).coerceIn(0f, 1f)
    val barColor = when {
        isMuted -> Color(0xFFEF4444)
        gateOpen -> Color(0xFF22C55E)
        else -> Color(0xFFF59E0B)
    }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(18.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(Color(0xFF21262D))
        ) {
            drawRect(
                color = barColor,
                size = Size(width = size.width * normLevel, height = size.height)
            )
            // Sensitivity threshold marker
            val markerX = size.width * normThreshold
            drawLine(
                color = Color.White,
                start = Offset(markerX, 0f),
                end = Offset(markerX, size.height),
                strokeWidth = 4f
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Input: ${levelDb.roundToInt()} dB",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (isMuted) "Muted" else if (gateOpen) "Gate Open (Sending)" else "Gate Closed (Silenced)",
                style = MaterialTheme.typography.labelSmall,
                color = barColor
            )
        }
    }
}
