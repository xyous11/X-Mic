package com.xmic.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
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
        enableEdgeToEdge()
        setContent {
            XMicTheme {
                XMicScreen()
            }
        }
    }
}

private enum class ConnectionTab { WIFI_AUTO, MANUAL_IP, USB }

@Composable
private fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val infinite = rememberInfiniteTransition(label = "glassRim")
    val shimmer by infinite.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.55f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "shimmer"
    )

    val glassFill = Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.14f),
            Color.White.copy(alpha = 0.05f)
        )
    )
    val glassBorder = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = shimmer),
            Color.White.copy(alpha = 0.08f),
            Color(0xFF38BDF8).copy(alpha = shimmer * 0.65f)
        )
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(glassFill)
            .border(width = 1.dp, brush = glassBorder, shape = RoundedCornerShape(28.dp))
            .padding(18.dp),
        content = content
    )
}

@Composable
private fun GlassPill(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "pillScale"
    )
    val bg = if (selected) {
        Brush.horizontalGradient(listOf(Color(0xFF4F8BFF), Color(0xFF38BDF8)))
    } else {
        Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.06f)))
    }
    val borderColor = if (selected) Color.White.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.16f)

    Row(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(50))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(50))
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (leadingIcon != null) {
            leadingIcon()
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = Color.White
        )
    }
}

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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF060913), Color(0xFF0E1729), Color(0xFF070B14))
                )
            )
    ) {
        // Ambient Animated Liquid Glass glow orbs
        val orbTransition = rememberInfiniteTransition(label = "orbs")
        val orb1Offset by orbTransition.animateFloat(
            initialValue = 0.12f,
            targetValue = 0.34f,
            animationSpec = infiniteRepeatable(tween(6500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "orb1"
        )
        val orb2Offset by orbTransition.animateFloat(
            initialValue = 0.78f,
            targetValue = 0.56f,
            animationSpec = infiniteRepeatable(tween(7500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "orb2"
        )
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .blur(40.dp)
        ) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x554F8BFF), Color.Transparent),
                    center = Offset(size.width * orb1Offset, size.height * 0.14f),
                    radius = size.width * 0.65f
                ),
                center = Offset(size.width * orb1Offset, size.height * 0.14f),
                radius = size.width * 0.65f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x4438BDF8), Color.Transparent),
                    center = Offset(size.width * 0.85f, size.height * orb2Offset),
                    radius = size.width * 0.7f
                ),
                center = Offset(size.width * 0.85f, size.height * orb2Offset),
                radius = size.width * 0.7f
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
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
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = micState.statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF94A3B8)
                    )
                }
                StatusBadge(isStreaming = micState.isStreaming, isMuted = micState.isMuted)
            }

            // Liquid Glass Live VU Meter + Glowing Mute Orb
            LiquidGlassCard {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    val orbColor by animateColorAsState(
                        targetValue = when {
                            micState.isMuted -> Color(0xFFEF4444)
                            micState.isStreaming -> Color(0xFF4F8BFF)
                            else -> Color(0x33FFFFFF)
                        },
                        label = "orbColor"
                    )

                    val orbInteraction = remember { MutableInteractionSource() }
                    val orbPressed by orbInteraction.collectIsPressedAsState()
                    val orbPressScale by animateFloatAsState(
                        targetValue = if (orbPressed) 0.91f else 1f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                        label = "orbPress"
                    )
                    val voicePulse by animateFloatAsState(
                        targetValue = if (micState.isStreaming && !micState.isMuted && micState.gateOpen) {
                            1.06f + ((micState.levelDb + 50f) / 50f).coerceIn(0f, 1f) * 0.10f
                        } else 1f,
                        animationSpec = spring(stiffness = Spring.StiffnessLow),
                        label = "voicePulse"
                    )

                    Box(
                        modifier = Modifier
                            .size(110.dp)
                            .scale(orbPressScale * voicePulse)
                            .shadow(22.dp, CircleShape, ambientColor = orbColor, spotColor = orbColor)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        orbColor.copy(alpha = 0.95f),
                                        orbColor.copy(alpha = 0.65f)
                                    )
                                )
                            )
                            .border(
                                BorderStroke(
                                    1.5.dp,
                                    Brush.verticalGradient(
                                        listOf(Color.White.copy(0.75f), Color.White.copy(0.15f))
                                    )
                                ),
                                CircleShape
                            )
                            .clickable(interactionSource = orbInteraction, indication = null) {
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
                            modifier = Modifier.size(46.dp)
                        )
                    }

                    Text(
                        text = if (micState.isMuted) "MUTED • Tap to Unmute" else "MIC LIVE • Tap to Mute",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (micState.isMuted) Color(0xFFFCA5A5) else Color.White
                    )

                    VoiceLevelMeter(
                        levelDb = micState.levelDb,
                        sensitivityDb = micState.sensitivityDb,
                        gateOpen = micState.gateOpen,
                        isMuted = micState.isMuted
                    )
                }
            }

            // Voice Sensitivity, Gain & Studio Profile Card
            LiquidGlassCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Voice Sensitivity (Noise Gate)", fontWeight = FontWeight.SemiBold, color = Color.White)
                        Text(
                            "${micState.sensitivityDb.roundToInt()} dB",
                            color = Color(0xFF38BDF8),
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Slider(
                        value = micState.sensitivityDb,
                        onValueChange = { MicStreamService.setSensitivityDb(it) },
                        valueRange = -60f..0f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color(0xFF4F8BFF),
                            inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                        )
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Mic Gain Boost", fontWeight = FontWeight.SemiBold, color = Color.White)
                        Text(
                            String.format("%.1fx", micState.gain),
                            color = Color(0xFF38BDF8),
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Slider(
                        value = micState.gain,
                        onValueChange = { MicStreamService.setGain(it) },
                        valueRange = 0.5f..4.0f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color(0xFF38BDF8),
                            inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                        )
                    )

                    Text("Voice Profile", fontWeight = FontWeight.SemiBold, color = Color.White)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassPill(
                            selected = micState.profile == VoiceProfile.STUDIO_CLEAN,
                            onClick = { MicStreamService.setProfile(VoiceProfile.STUDIO_CLEAN) },
                            label = "Studio Clean"
                        )
                        GlassPill(
                            selected = micState.profile == VoiceProfile.NOISY_ROOM,
                            onClick = { MicStreamService.setProfile(VoiceProfile.NOISY_ROOM) },
                            label = "Noisy Room"
                        )
                        GlassPill(
                            selected = micState.profile == VoiceProfile.RAW,
                            onClick = { MicStreamService.setProfile(VoiceProfile.RAW) },
                            label = "Raw"
                        )
                    }
                }
            }

            // Easy Connection Liquid Glass Card
            LiquidGlassCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Connection", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassPill(
                            selected = selectedTab == ConnectionTab.WIFI_AUTO,
                            onClick = { selectedTab = ConnectionTab.WIFI_AUTO },
                            label = "Wi-Fi Auto",
                            leadingIcon = { Icon(Icons.Rounded.Wifi, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp)) }
                        )
                        GlassPill(
                            selected = selectedTab == ConnectionTab.MANUAL_IP,
                            onClick = { selectedTab = ConnectionTab.MANUAL_IP },
                            label = "Manual IP"
                        )
                        GlassPill(
                            selected = selectedTab == ConnectionTab.USB,
                            onClick = { selectedTab = ConnectionTab.USB },
                            label = "USB",
                            leadingIcon = { Icon(Icons.Rounded.Usb, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp)) }
                        )
                    }

                    when (selectedTab) {
                        ConnectionTab.WIFI_AUTO -> {
                            if (discoveredReceivers.isEmpty()) {
                                Text(
                                    text = "Searching for X Mic PC Receiver on your Wi-Fi...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFF94A3B8)
                                )
                            } else {
                                discoveredReceivers.forEach { peer ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(Color.White.copy(alpha = 0.08f))
                                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                                            .clickable {
                                                manualIp = peer.ip
                                                manualPort = peer.port.toString()
                                                startWith(peer.ip, peer.port, TransportMode.WIFI_UDP)
                                            }
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.Computer, contentDescription = null, tint = Color.White)
                                            Spacer(Modifier.width(12.dp))
                                            Column {
                                                Text(peer.deviceName, fontWeight = FontWeight.SemiBold, color = Color.White)
                                                Text("${peer.ip}:${peer.port}", style = MaterialTheme.typography.bodySmall, color = Color(0xFF94A3B8))
                                            }
                                        }
                                        Text("Connect", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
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
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = Color(0xFF4F8BFF),
                                    unfocusedBorderColor = Color.White.copy(alpha = 0.25f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = manualPort,
                                    onValueChange = { manualPort = it },
                                    label = { Text("Port") },
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White,
                                        focusedBorderColor = Color(0xFF4F8BFF),
                                        unfocusedBorderColor = Color.White.copy(alpha = 0.25f)
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                                GlassPill(
                                    selected = !useTcpForManual,
                                    onClick = { useTcpForManual = false },
                                    label = "UDP"
                                )
                                GlassPill(
                                    selected = useTcpForManual,
                                    onClick = { useTcpForManual = true },
                                    label = "TCP"
                                )
                            }
                        }

                        ConnectionTab.USB -> {
                            Text(
                                text = "Plug in USB with USB Debugging enabled, select USB (ADB) on X Mic PC, and tap Start Mic.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF94A3B8)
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
                            containerColor = if (micState.isStreaming) Color(0xFFEF4444) else Color(0xFF4F8BFF)
                        ),
                        shape = RoundedCornerShape(16.dp),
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

            // Developer Credits Footer
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Developed by Xyous • Open Source (MIT)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.8f)
                )
                Text(
                    text = "IG: @dwv4.life  •  Discord: @xyous",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF38BDF8)
                )
            }
        }
    }
}

@Composable
private fun StatusBadge(isStreaming: Boolean, isMuted: Boolean) {
    val (label, color) = when {
        !isStreaming -> "OFFLINE" to Color.White.copy(alpha = 0.14f)
        isMuted -> "MUTED" to Color(0xFFEF4444)
        else -> "LIVE" to Color(0xFF22C55E)
    }
    Surface(
        color = color,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f))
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
    val targetNorm = ((levelDb + 60f) / 60f).coerceIn(0f, 1f)
    val normLevel by animateFloatAsState(
        targetValue = targetNorm,
        animationSpec = tween(durationMillis = 70),
        label = "meterLevel"
    )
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
                .height(16.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.White.copy(alpha = 0.10f))
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(8.dp))
        ) {
            drawRect(
                color = barColor,
                size = Size(width = size.width * normLevel, height = size.height)
            )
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
                color = Color(0xFF94A3B8)
            )
            Text(
                text = if (isMuted) "Muted" else if (gateOpen) "Gate Open (Sending)" else "Gate Closed (Silenced)",
                style = MaterialTheme.typography.labelSmall,
                color = barColor
            )
        }
    }
}
