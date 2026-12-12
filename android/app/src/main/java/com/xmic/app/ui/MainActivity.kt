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
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

private enum class ConnectionTab { WIFI_AUTO, WIFI_TCP, USB }

@Composable
private fun LiquidGlassPanel(
    simpleDesign: Boolean,
    glowAccent: Color,
    modifier: Modifier = Modifier,
    cornerRadius: Int = 28,
    content: @Composable ColumnScope.() -> Unit
) {
    if (simpleDesign) {
        Column(
            modifier = modifier
                .clip(RoundedCornerShape(cornerRadius.dp))
                .background(Color(0xFF121620))
                .border(1.dp, Color(0xFF2A3142), RoundedCornerShape(cornerRadius.dp))
                .padding(horizontal = 22.dp, vertical = 22.dp),
            content = content
        )
        return
    }

    val fill = Brush.verticalGradient(
        colors = listOf(
            Color(0x2EFFFFFF),
            Color(0x10FFFFFF),
            glowAccent.copy(alpha = 0.08f)
        )
    )
    val rim = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.55f),
            Color.White.copy(alpha = 0.14f),
            glowAccent.copy(alpha = 0.42f)
        )
    )

    Box(
        modifier = modifier
            .shadow(28.dp, RoundedCornerShape(cornerRadius.dp), ambientColor = Color.Black, spotColor = Color.Black)
            .clip(RoundedCornerShape(cornerRadius.dp))
            .background(Color(0x66060911))
            .background(fill)
            .border(1.dp, rim, RoundedCornerShape(cornerRadius.dp))
    ) {
        // Specular top glass sheen arc
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.14f), Color.Transparent)
                    )
                )
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 22.dp),
            content = content
        )
    }
}

@Composable
private fun PowerToggleGlassButton(
    isOn: Boolean,
    reduceMotion: Boolean,
    simpleDesign: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduceMotion) 0.95f else 1f,
        animationSpec = if (reduceMotion) tween(0) else spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "powerBtnScale"
    )
    val topColor by animateColorAsState(
        targetValue = if (isOn) Color(0xE034C759) else Color(0xE0EF4444),
        animationSpec = tween(if (reduceMotion) 0 else 320),
        label = "pwrTop"
    )
    val botColor by animateColorAsState(
        targetValue = if (isOn) Color(0xE015803D) else Color(0xE0991B1B),
        animationSpec = tween(if (reduceMotion) 0 else 320),
        label = "pwrBot"
    )
    val rimColor by animateColorAsState(
        targetValue = if (isOn) Color(0x9986EFAC) else Color(0x99FCA5A5),
        animationSpec = tween(if (reduceMotion) 0 else 320),
        label = "pwrRim"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .scale(scale)
            .shadow(if (simpleDesign) 0.dp else 18.dp, RoundedCornerShape(18.dp), ambientColor = topColor, spotColor = topColor)
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.verticalGradient(listOf(topColor, botColor)))
            .border(1.dp, rimColor, RoundedCornerShape(18.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (!simpleDesign) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
                    .align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.34f), Color.Transparent)))
            )
        }
        Text(
            text = if (isOn) "Turn Mic Off" else "Turn Mic On",
            color = Color.White,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(vertical = 15.dp)
        )
    }
}

@Composable
private fun ElasticToggle(
    checked: Boolean,
    reduceMotion: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val trackColor by animateColorAsState(
        targetValue = if (checked) Color(0xFF34C759) else Color(0x5C787880),
        animationSpec = tween(if (reduceMotion) 0 else 280),
        label = "trackColor"
    )
    val knobOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 2.dp,
        animationSpec = if (reduceMotion) tween(0) else spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow),
        label = "knobOffset"
    )

    Box(
        modifier = Modifier
            .size(width = 51.dp, height = 31.dp)
            .clip(CircleShape)
            .background(trackColor)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = knobOffset)
                .size(27.dp)
                .shadow(6.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White)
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

    var settingsOpen by remember { mutableStateOf(false) }
    var reduceMotion by remember { mutableStateOf(false) }
    var simpleDesign by remember { mutableStateOf(false) }

    var selectedTab by remember { mutableStateOf(ConnectionTab.WIFI_AUTO) }
    var manualIp by remember { mutableStateOf("192.168.1.100") }
    var manualPort by remember { mutableStateOf(XMicProtocol.DEFAULT_STREAM_PORT.toString()) }

    var sliderPct by remember {
        mutableFloatStateOf(((-micState.sensitivityDb) / 60f * 100f).coerceIn(0f, 100f))
    }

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
        context.startService(
            Intent(context, MicStreamService::class.java).apply {
                action = MicStreamService.ACTION_STOP
            }
        )
    }

    val micIsOn = micState.isStreaming && !micState.isMuted
    val glowColor by animateColorAsState(
        targetValue = if (micIsOn) Color(0xFF22C55E) else Color(0xFFEF4444),
        animationSpec = tween(if (reduceMotion) 0 else 550),
        label = "bottomGlow"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF030508), Color(0xFF090D16), Color(0xFF04060B))
                )
            )
    ) {
        // Bottom Glowing Light (Green when Mic ON, Red when Mic OFF)
        if (!simpleDesign) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .blur(65.dp)
            ) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            glowColor.copy(alpha = 0.72f),
                            glowColor.copy(alpha = 0.28f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.98f),
                        radius = size.width * 0.85f
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.98f),
                    radius = size.width * 0.85f
                )
            }
        }

        // Top-left Floating Mini Glass Pill
        val pulseTransition = rememberInfiniteTransition(label = "dotPulse")
        val dotScale by pulseTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = 0.78f,
            animationSpec = infiniteRepeatable(tween(1000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "dotScale"
        )
        val dotColor = when {
            micState.isMuted -> Color(0xFFFF7B7B)
            micState.isStreaming -> Color(0xFF7DFFB0)
            else -> Color(0xFFEF4444)
        }
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 20.dp, top = 18.dp)
                .shadow(if (simpleDesign) 0.dp else 16.dp, RoundedCornerShape(22.dp))
                .clip(RoundedCornerShape(22.dp))
                .background(if (simpleDesign) Color(0xFF121620) else Color(0x66060911))
                .background(if (simpleDesign) Color.Transparent else Color(0x22FFFFFF))
                .border(1.dp, if (simpleDesign) Color(0xFF2A3142) else Color(0x45FFFFFF), RoundedCornerShape(22.dp))
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .scale(if (micState.isStreaming && !reduceMotion) dotScale else 1f)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = if (micState.isMuted) "Muted" else if (micState.isStreaming) micState.statusText else "Mic Off",
                color = Color.White,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold
            )
        }

        // Sliding Main & Settings Panels
        val slideDur = if (reduceMotion) 0 else 460
        val fadeDur = if (reduceMotion) 0 else 260

        val mainSlideX by animateDpAsState(
            targetValue = if (settingsOpen) (-90).dp else 0.dp,
            animationSpec = tween(slideDur, easing = FastOutSlowInEasing),
            label = "mainX"
        )
        val mainScale by animateFloatAsState(
            targetValue = if (settingsOpen && !reduceMotion) 0.94f else 1f,
            animationSpec = tween(slideDur, easing = FastOutSlowInEasing),
            label = "mainScale"
        )
        val mainAlpha by animateFloatAsState(
            targetValue = if (settingsOpen) 0f else 1f,
            animationSpec = tween(fadeDur),
            label = "mainAlpha"
        )

        val settingsSlideX by animateDpAsState(
            targetValue = if (settingsOpen) 0.dp else 90.dp,
            animationSpec = tween(slideDur, easing = FastOutSlowInEasing),
            label = "settingsX"
        )
        val settingsScale by animateFloatAsState(
            targetValue = if (settingsOpen || reduceMotion) 1f else 0.94f,
            animationSpec = tween(slideDur, easing = FastOutSlowInEasing),
            label = "settingsScale"
        )
        val settingsAlpha by animateFloatAsState(
            targetValue = if (settingsOpen) 1f else 0f,
            animationSpec = tween(fadeDur),
            label = "settingsAlpha"
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            // MAIN CONTROLS PANEL
            if (mainAlpha > 0.01f) {
                LiquidGlassPanel(
                    simpleDesign = simpleDesign,
                    glowAccent = glowColor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(x = mainSlideX)
                        .scale(mainScale)
                        .alpha(mainAlpha)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "X MIC · CONTROLS",
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.6.sp
                        )
                        val foundPc = discoveredReceivers.firstOrNull()
                        Text(
                            text = foundPc?.deviceName ?: "Wi-Fi Ready",
                            color = Color(0xCC7DFFB0),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    // Single Combined Smart Toggle Button (On <-> Off)
                    PowerToggleGlassButton(
                        isOn = micState.isStreaming,
                        reduceMotion = reduceMotion,
                        simpleDesign = simpleDesign,
                        onClick = {
                            if (micState.isStreaming) {
                                stopStream()
                            } else {
                                val port = manualPort.toIntOrNull() ?: XMicProtocol.DEFAULT_STREAM_PORT
                                when (selectedTab) {
                                    ConnectionTab.WIFI_AUTO -> {
                                        val peer = discoveredReceivers.firstOrNull()
                                        startWith(peer?.ip ?: manualIp.trim(), peer?.port ?: port, TransportMode.WIFI_UDP)
                                    }
                                    ConnectionTab.WIFI_TCP -> startWith(manualIp.trim(), port, TransportMode.WIFI_TCP)
                                    ConnectionTab.USB -> startWith("127.0.0.1", port, TransportMode.USB_ADB)
                                }
                            }
                        }
                    )

                    Spacer(Modifier.height(14.dp))

                    // Studio Mode Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Studio mode", color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                            Text("Clean studio acoustics", color = Color.White.copy(alpha = 0.62f), fontSize = 11.5.sp)
                        }
                        ElasticToggle(
                            checked = micState.profile == VoiceProfile.STUDIO_CLEAN,
                            reduceMotion = reduceMotion,
                            onCheckedChange = { on ->
                                MicStreamService.setProfile(if (on) VoiceProfile.STUDIO_CLEAN else VoiceProfile.RAW)
                            }
                        )
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

                    // Noisy Mode Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Noisy mode", color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                            Text("Enhance in loud places", color = Color.White.copy(alpha = 0.62f), fontSize = 11.5.sp)
                        }
                        ElasticToggle(
                            checked = micState.profile == VoiceProfile.NOISY_ROOM,
                            reduceMotion = reduceMotion,
                            onCheckedChange = { on ->
                                MicStreamService.setProfile(if (on) VoiceProfile.NOISY_ROOM else VoiceProfile.STUDIO_CLEAN)
                            }
                        )
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
                    Spacer(Modifier.height(12.dp))

                    // Slider Header + Mute + %
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.82f),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Mic Sensitivity", color = Color.White, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (micState.isMuted) Color(0x38FF5050) else Color(0x1EFFFFFF))
                                    .border(
                                        1.dp,
                                        if (micState.isMuted) Color(0x66FF6464) else Color(0x28FFFFFF),
                                        RoundedCornerShape(10.dp)
                                    )
                                    .clickable {
                                        if (micState.isStreaming) {
                                            context.startService(
                                                Intent(context, MicStreamService::class.java).apply {
                                                    action = MicStreamService.ACTION_TOGGLE_MUTE
                                                }
                                            )
                                        } else {
                                            MicStreamService.setMuted(!micState.isMuted)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (micState.isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = "Mute",
                                    tint = if (micState.isMuted) Color(0xFFFF7B7B) else Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "${sliderPct.roundToInt()}%",
                                color = Color.White.copy(alpha = 0.88f),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    GlossyPillSlider(
                        pct = sliderPct,
                        muted = micState.isMuted,
                        simpleDesign = simpleDesign,
                        onPctChange = { newPct ->
                            sliderPct = newPct
                            val dbThreshold = -(newPct / 100f) * 60f
                            MicStreamService.setSensitivityDb(dbThreshold)
                        }
                    )

                    Spacer(Modifier.height(8.dp))

                    // Live Voice Meter
                    val vuTarget = if (micState.isStreaming && !micState.isMuted) {
                        ((micState.levelDb + 60f) / 60f).coerceIn(0f, 1f)
                    } else 0f
                    val vuNorm by animateFloatAsState(vuTarget, tween(if (reduceMotion) 0 else 75), label = "vu")
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(vuNorm)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        micState.isMuted -> Color(0xFFFF7B7B)
                                        micState.gateOpen -> Color(0xFF7DFFB0)
                                        else -> Color.White.copy(alpha = 0.35f)
                                    }
                                )
                        )
                    }
                }
            }

            // SETTINGS PANEL
            if (settingsAlpha > 0.01f) {
                LiquidGlassPanel(
                    simpleDesign = simpleDesign,
                    glowAccent = glowColor,
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(x = settingsSlideX)
                        .scale(settingsScale)
                        .alpha(settingsAlpha)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.16f))
                                    .clickable { settingsOpen = false },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Back",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "SETTINGS",
                                color = Color.White.copy(alpha = 0.78f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.6.sp
                            )
                        }
                        Text("X Mic v1.0", color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
                    }

                    Spacer(Modifier.height(14.dp))

                    // Connection Mode Segmented Pills
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ConnectionModeChip("Wi-Fi Auto", selectedTab == ConnectionTab.WIFI_AUTO, Modifier.weight(1f)) {
                            selectedTab = ConnectionTab.WIFI_AUTO
                        }
                        ConnectionModeChip("Wi-Fi TCP", selectedTab == ConnectionTab.WIFI_TCP, Modifier.weight(1f)) {
                            selectedTab = ConnectionTab.WIFI_TCP
                        }
                        ConnectionModeChip("USB", selectedTab == ConnectionTab.USB, Modifier.weight(1f)) {
                            selectedTab = ConnectionTab.USB
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = manualIp,
                            onValueChange = { manualIp = it },
                            label = { Text("PC IP", fontSize = 11.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = Color(0xFF6E9BFF),
                                unfocusedBorderColor = Color.White.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier.weight(1.6f)
                        )
                        OutlinedTextField(
                            value = manualPort,
                            onValueChange = { manualPort = it },
                            label = { Text("Port", fontSize = 11.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = Color(0xFF6E9BFF),
                                unfocusedBorderColor = Color.White.copy(alpha = 0.25f)
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

                    // Reduce Motion
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Reduce motion", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("Minimizes UI animations", color = Color.White.copy(alpha = 0.62f), fontSize = 11.5.sp)
                        }
                        ElasticToggle(checked = reduceMotion, reduceMotion = reduceMotion, onCheckedChange = { reduceMotion = it })
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.10f))

                    // Simple Design
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Simple design", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text("Clean flat minimal UI", color = Color.White.copy(alpha = 0.62f), fontSize = 11.5.sp)
                        }
                        ElasticToggle(checked = simpleDesign, reduceMotion = reduceMotion, onCheckedChange = { simpleDesign = it })
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.10f))
                    Spacer(Modifier.height(10.dp))

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Developed by Xyous · Open Source (MIT)",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "IG: @dwv4.life · Discord: @xyous",
                            color = Color(0xFF7DD3FC),
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        // Bottom-Right Floating Glass FAB (+ rotating 135°)
        val fabRotation by animateFloatAsState(
            targetValue = if (settingsOpen) 135f else 0f,
            animationSpec = if (reduceMotion) tween(0) else spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow),
            label = "fabRot"
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 24.dp, bottom = 24.dp)
                .size(58.dp)
                .shadow(if (simpleDesign) 0.dp else 20.dp, CircleShape)
                .clip(CircleShape)
                .background(if (simpleDesign) Color(0xFF121620) else Color(0x66060911))
                .background(if (simpleDesign) Color.Transparent else Color(0x28FFFFFF))
                .border(1.dp, if (simpleDesign) Color(0xFF2A3142) else Color(0x52FFFFFF), CircleShape)
                .clickable { settingsOpen = !settingsOpen },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = "Settings",
                tint = Color.White,
                modifier = Modifier
                    .size(26.dp)
                    .rotate(fabRotation)
            )
        }
    }
}

@Composable
private fun ConnectionModeChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Color(0xBF6E9BFF) else Color(0x18FFFFFF))
            .border(
                1.dp,
                if (selected) Color(0xA6A0BEFF) else Color(0x28FFFFFF),
                RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun GlossyPillSlider(
    pct: Float,
    muted: Boolean,
    simpleDesign: Boolean,
    onPctChange: (Float) -> Unit
) {
    val density = LocalDensity.current
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val widthPx = size.width.toFloat().coerceAtLeast(1f)
                    onPctChange(((offset.x / widthPx) * 100f).coerceIn(0f, 100f))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val widthPx = size.width.toFloat().coerceAtLeast(1f)
                    onPctChange(((change.position.x / widthPx) * 100f).coerceIn(0f, 100f))
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val totalWidthPx = with(density) { maxWidth.toPx() }
        val fraction = (pct / 100f).coerceIn(0f, 1f)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0x54000000))
                .border(BorderStroke(1.dp, Color(0x1AFFFFFF)), RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .alpha(if (muted) 0.35f else 1f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(
                        if (simpleDesign) {
                            Brush.verticalGradient(listOf(Color.White, Color.White))
                        } else {
                            Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFF4F7FB), Color(0xFFDBE3EC)))
                        }
                    )
            ) {
                if (!simpleDesign) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(17.dp)
                            .padding(horizontal = 2.dp, vertical = 2.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color(0xF2FFFFFF), Color(0x4DFFFFFF), Color.Transparent)
                                )
                            )
                    )
                }
            }

            Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = null,
                tint = if (pct > 12f && !muted) Color(0xBF14141E) else Color.White.copy(alpha = if (muted) 0.4f else 0.85f),
                modifier = Modifier
                    .padding(start = 14.dp)
                    .size(18.dp)
            )
        }
        if (totalWidthPx < 0f) Spacer(Modifier.width(0.dp))
    }
}
