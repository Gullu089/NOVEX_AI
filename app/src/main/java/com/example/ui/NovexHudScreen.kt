package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import android.provider.Settings
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.NovexRuntimeState
import com.example.NovexVoiceState
import com.example.data.SecurePreferences
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NovexBlack
import com.example.ui.theme.NovexBlue
import com.example.ui.theme.NovexNavy
import com.example.ui.theme.NovexOfflineRed
import com.example.ui.theme.NovexPurpleBright
import com.example.ui.theme.OrbitronFontFamily
import com.example.ui.theme.RajdhaniFontFamily
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun NovexHudScreen(
    state: NovexRuntimeState,
    prefs: SecurePreferences,
    micPermissionGranted: Boolean,
    toastMessage: String?,
    onTogglePower: () -> Unit,
    onSendMessage: (String) -> Unit,
    onRefreshWeather: () -> Unit,
    onOpenMaps: () -> Unit,
    onSaveBrain: (apiKey: String, model: String, endpoint: String, lang: String) -> Unit,
    onSaveVoice: (profile: String, pitchOffset: Float, deepness: Int, bass: Int, speed: Float, volume: Int, cinematicFx: Boolean, sensitivity: Int) -> Unit,
    onSelectVoiceProfile: (String) -> Unit,
    onPreviewVoice: (profile: String, lang: String) -> Unit,
    onStopVoice: () -> Unit,
    onTestVoice: (lang: String) -> Unit,
    onAddMemory: (category: String, content: String) -> Unit,
    onDeleteMemory: (id: Long) -> Unit,
    onClearMemories: () -> Unit,
    onClearConversation: () -> Unit,
    onSaveSystemFlags: (userName: String, memEnabled: Boolean, unit: String, refreshMin: Int, autoListen: Boolean, wakeLock: Boolean, theme: String, cbSound: Boolean) -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenBatteryOpt: () -> Unit,
    onOpenNotifSettings: () -> Unit,
    onActivateCodeBlack: () -> Unit,
    onCodeBlackCornerTap: () -> Unit,
    onToast: (String) -> Unit
) {
    val context = LocalContext.current
    val reducedMotion = remember {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }

    var themeKey by remember { mutableStateOf(prefs.hudTheme) }
    val palette = remember(themeKey) { paletteForTheme(themeKey) }
    val visualState = resolveCoreVisualState(state.poweredOn, state.voiceState, state.codeBlackActive)

    var activeSettingsTab by remember { mutableStateOf<SettingsTab?>(null) }
    var transcriptOpen by remember { mutableStateOf(false) }
    var draftMessage by remember { mutableStateOf("") }
    var clockText by remember { mutableStateOf("00:00:00") }
    var dateText by remember { mutableStateOf("") }

    // Live scrolling history strictly from real device readings (zero fake seed values)
    val cpuHistory = remember { mutableStateListOf<Float>() }
    val ramHistory = remember { mutableStateListOf<Float>() }
    LaunchedEffect(state.telemetry) {
        state.telemetry?.let { t ->
            if (t.cpuPercent >= 0) {
                cpuHistory.add(t.cpuPercent.toFloat().coerceIn(0f, 100f))
                if (cpuHistory.size > 20) cpuHistory.removeAt(0)
            }
            if (t.ramPercent >= 0) {
                ramHistory.add(t.ramPercent.toFloat().coerceIn(0f, 100f))
                if (ramHistory.size > 20) ramHistory.removeAt(0)
            }
        }
    }

    LaunchedEffect(Unit) {
        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        val dateFmt = SimpleDateFormat("EEE · dd MMM yyyy", Locale.US)
        while (true) {
            val now = Date()
            clockText = timeFmt.format(now)
            dateText = dateFmt.format(now).uppercase(Locale.US)
            delay(1000L)
        }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }

    val stateAccent = when (visualState) {
        CoreVisualState.OFFLINE -> NovexOfflineRed
        CoreVisualState.THINKING -> palette.secondary
        CoreVisualState.SPEAKING -> palette.bright
        CoreVisualState.LISTENING -> palette.primary
        CoreVisualState.IDLE -> palette.primary
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(NovexNavy, NovexBlack, NovexNavy))
            )
    ) {
        // Atmospheric midnight-navy cyan/blue/purple command-center grid background
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Dual ambient radial glow
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(palette.primary.copy(alpha = 0.13f), Color.Transparent),
                    center = Offset(size.width * 0.42f, size.height * 0.46f),
                    radius = size.maxDimension * 0.56f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(NovexBlue.copy(alpha = 0.10f), Color.Transparent),
                    center = Offset(size.width * 0.25f, size.height * 0.22f),
                    radius = size.maxDimension * 0.44f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(palette.secondary.copy(alpha = 0.13f), Color.Transparent),
                    center = Offset(size.width * 0.72f, size.height * 0.34f),
                    radius = size.maxDimension * 0.48f
                )
            )
            val lineColor = palette.primary.copy(alpha = 0.055f)
            val step = 32.dp.toPx()
            var x = 0f
            while (x < size.width) {
                drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), 1f)
                x += step
            }
            var y = 0f
            while (y < size.height) {
                drawLine(lineColor, Offset(0f, y), Offset(size.width, y), 1f)
                y += step
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // =================================================================
            // TOP BAR: NOVEX AI Logo + Status + Battery + Connection + Controls
            // =================================================================
            val t = state.telemetry
            val isOnline = (t?.networkType ?: "OFFLINE") != "OFFLINE"
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.surface)
                    .border(
                        1.dp,
                        Brush.horizontalGradient(
                            listOf(palette.primary.copy(alpha = 0.45f), palette.secondary.copy(alpha = 0.4f))
                        ),
                        RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Brand Mark + Live Status
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    NovexHexLogo(palette = palette, stateColor = stateAccent)
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "NOVEX AI",
                            color = Color.White,
                            fontFamily = OrbitronFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            letterSpacing = 2.sp,
                            maxLines = 1
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(stateAccent)
                            )
                            Text(
                                text = when {
                                    state.codeBlackActive -> "ALERT"
                                    visualState == CoreVisualState.OFFLINE -> "DISCONNECTED"
                                    else -> visualState.label
                                },
                                color = stateAccent,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 8.5.sp,
                                letterSpacing = 1.sp,
                                maxLines = 1
                            )
                        }
                    }
                }

                // Mic, Battery (real-only), Connection & Settings button
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    val micActive = state.poweredOn && state.voiceState == NovexVoiceState.LISTENING
                    val micLabel = when {
                        !micPermissionGranted -> "NO MIC"
                        micActive -> "MIC ON"
                        else -> "READY"
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                when {
                                    !micPermissionGranted -> Color(0x33D62839)
                                    micActive -> Color(0x2800F0FF)
                                    else -> Color(0x182979FF)
                                }
                            )
                            .border(
                                1.dp,
                                when {
                                    !micPermissionGranted -> NovexOfflineRed.copy(alpha = 0.55f)
                                    micActive -> palette.primary.copy(alpha = 0.65f)
                                    else -> NovexBlue.copy(alpha = 0.35f)
                                },
                                RoundedCornerShape(6.dp)
                            )
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = if (micPermissionGranted) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                            contentDescription = "Microphone status",
                            tint = if (!micPermissionGranted) Color(0xFFFF8F9B) else if (micActive) palette.bright else palette.dim,
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = micLabel,
                            color = if (!micPermissionGranted) Color(0xFFFF8F9B) else if (micActive) palette.bright else palette.dim,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 7.5.sp
                        )
                    }

                    // Show battery percentage ONLY if actual device data is available
                    if (t != null && t.batteryPercent >= 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0x2200F0FF))
                                .border(1.dp, palette.primary.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = if (t.isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                                contentDescription = "Battery status",
                                tint = palette.bright,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = "${t.batteryPercent}%",
                                color = palette.bright,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 8.sp
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (isOnline) Color(0x22A855F7) else Color(0x33D62839))
                            .border(
                                1.dp,
                                if (isOnline) palette.secondary.copy(alpha = 0.35f) else NovexOfflineRed.copy(alpha = 0.55f),
                                RoundedCornerShape(6.dp)
                            )
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = if (isOnline) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                            contentDescription = "Connection status",
                            tint = if (isOnline) NovexPurpleBright else Color(0xFFFF8F9B),
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = t?.networkType ?: "OFFLINE",
                            color = if (isOnline) NovexPurpleBright else Color(0xFFFF8F9B),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 7.5.sp
                        )
                    }

                    IconButton(
                        onClick = { activeSettingsTab = SettingsTab.CONFIG },
                        modifier = Modifier.testTag("top_bar_settings_icon")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Open settings",
                            tint = palette.bright,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // 4 Interactive Navigation Sections (48dp touch targets)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CommandIconPill(Icons.Rounded.Psychology, "AI BRAIN", palette, "top_btn_brain", Modifier.weight(1f)) {
                    activeSettingsTab = SettingsTab.BRAIN
                }
                CommandIconPill(Icons.Rounded.GraphicEq, "VOICE LAB", palette, "top_btn_voice", Modifier.weight(1f)) {
                    activeSettingsTab = SettingsTab.VOICE
                }
                CommandIconPill(Icons.Rounded.Memory, "SYSTEM", palette, "top_btn_system", Modifier.weight(1f)) {
                    activeSettingsTab = SettingsTab.SYSTEM
                }
                CommandIconPill(Icons.Rounded.Settings, "CONFIG", palette, "top_btn_settings", Modifier.weight(1f)) {
                    activeSettingsTab = SettingsTab.CONFIG
                }
            }

            // =================================================================
            // LEFT & RIGHT FLOATING HOLOGRAPHIC HUD PANELS (Real Metrics & Clock)
            // =================================================================
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // LEFT PANEL: Real-only CPU / RAM sparkline charts & thermal readout
                val cpuLabel = when {
                    t == null -> "--"
                    t.cpuPercent >= 0 -> "${t.cpuPercent}%"
                    t.cpuSource == "calibrating" -> "CAL"
                    else -> "N/A"
                }
                val ramLabel = if (t != null && t.ramPercent >= 0) "${t.ramPercent}%" else "N/A"
                val tempLabel = if (t != null && t.batteryTempC >= 0f) String.format(Locale.US, "%.1f°C", t.batteryTempC) else "N/A"
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.surface)
                        .border(1.dp, palette.primary.copy(alpha = 0.34f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("SYS // METRICS", color = palette.dim, fontFamily = JetBrainsMonoFontFamily, fontSize = 8.sp, letterSpacing = 1.sp)
                        Text(
                            text = tempLabel,
                            color = if (tempLabel == "N/A") palette.dim else palette.bright,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 8.sp
                        )
                    }
                    SparklineMetricRow("CPU", cpuLabel, cpuHistory, palette.primary)
                    SparklineMetricRow("RAM", ramLabel, ramHistory, palette.secondary)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "VOICE: ${state.activeVoiceProfile.uppercase(Locale.US)}",
                            color = palette.primary,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 7.5.sp
                        )
                        Text(
                            text = if (t != null && t.ramTotalMb > 0L) "${t.ramUsedMb}MB" else "UNAVAIL",
                            color = palette.dim,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 7.5.sp
                        )
                    }
                }

                // RIGHT PANEL: Live Clock, AI Processing Indicator & Weather
                val w = state.weather
                val unit = prefs.weatherUnit
                val tempDisplay = if (!w.available) {
                    if (unit == "F") "--°F" else "--°C"
                } else {
                    val v = if (unit == "F") (w.temperatureC * 9.0 / 5.0 + 32.0).roundToInt() else w.temperatureC.roundToInt()
                    "$v°$unit"
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.surface)
                        .border(1.dp, palette.secondary.copy(alpha = 0.36f), RoundedCornerShape(10.dp))
                        .clickable(onClick = onRefreshWeather)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("weather_panel"),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (prefs.languageMode == "auto") "${state.detectedLanguage.uppercase()} / AUTO" else "${prefs.languageMode.uppercase()} LOCK",
                            color = NovexPurpleBright,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 8.sp
                        )
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh weather", tint = palette.bright, modifier = Modifier.size(13.dp))
                    }
                    Text(
                        text = clockText,
                        color = palette.bright,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.5.sp,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = dateText,
                        color = palette.dim,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 7.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "$tempDisplay · ${w.locationLabel}",
                            color = palette.text,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 8.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // =================================================================
            // CENTRAL 3D HOLOGRAPHIC ENERGY SPHERE
            // =================================================================
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                NovexReactorCore(
                    poweredOn = state.poweredOn,
                    voiceState = state.voiceState,
                    audioLevel = state.audioLevel,
                    codeBlackActive = state.codeBlackActive,
                    palette = palette,
                    reducedMotion = reducedMotion,
                    modifier = Modifier.fillMaxSize()
                )

                // Floating AI processing badge
                val shortModel = prefs.openRouterModel.substringAfter("/")
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 2.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xD8050B16))
                        .border(
                            1.dp,
                            if (visualState == CoreVisualState.THINKING) palette.secondary else palette.primary.copy(alpha = 0.35f),
                            RoundedCornerShape(999.dp)
                        )
                        .clickable { activeSettingsTab = SettingsTab.BRAIN }
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(if (visualState == CoreVisualState.THINKING) palette.secondary else palette.primary)
                    )
                    Text(
                        text = if (visualState == CoreVisualState.THINKING) "PROCESSING · $shortModel" else shortModel,
                        color = if (visualState == CoreVisualState.THINKING) NovexPurpleBright else palette.dim,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 8.5.sp
                    )
                }

                if (state.partialTranscript.isNotBlank()) {
                    Text(
                        text = state.partialTranscript,
                        color = palette.bright,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 26.dp, start = 16.dp, end = 16.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xC8040A14))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // =================================================================
            // ANIMATED AUDIO WAVEFORM VISUALIZER
            // =================================================================
            HoloAudioWaveform(
                visualState = visualState,
                audioLevel = state.audioLevel,
                palette = palette,
                reducedMotion = reducedMotion,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
            )

            // =================================================================
            // COLLAPSIBLE COMM LOG + MINI GPS MAP + DEVICE AUTOMATION CHIPS
            // =================================================================
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.primary.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { transcriptOpen = !transcriptOpen }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("COMM LOG", color = palette.primary, fontFamily = JetBrainsMonoFontFamily, fontSize = 8.5.sp, letterSpacing = 1.2.sp)
                    Text(
                        text = state.messages.lastOrNull()?.content ?: "Tap microphone to activate NOVEX.",
                        color = palette.dim,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (state.voiceState == NovexVoiceState.SPEAKING) {
                        Row(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0x447A0010))
                                .border(1.dp, NovexOfflineRed, RoundedCornerShape(6.dp))
                                .clickable(onClick = onStopVoice)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("hud_stop_speech_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(Icons.Rounded.Stop, contentDescription = "Stop speech", tint = Color(0xFFFFA3AD), modifier = Modifier.size(13.dp))
                            Text("STOP", color = Color(0xFFFFCBD1), fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 8.5.sp)
                        }
                    }
                    if (state.messages.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                onClearConversation()
                                onToast("Conversation cleared.")
                            },
                            modifier = Modifier.testTag("clear_conversation_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = "Clear conversation",
                                tint = palette.dim,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Icon(
                        imageVector = if (transcriptOpen) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp,
                        contentDescription = "Toggle conversation log",
                        tint = palette.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                AnimatedVisibility(visible = transcriptOpen) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, palette.primary.copy(alpha = 0.14f))
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(112.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (state.messages.isEmpty()) {
                                item {
                                    Text(
                                        "Ready. Tap the microphone orb for voice or type a command below.",
                                        color = palette.dim,
                                        fontSize = 12.sp
                                    )
                                }
                            } else {
                                items(state.messages.takeLast(50)) { msg ->
                                    val isUser = msg.role == "user"
                                    val isSystem = msg.role == "system"
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = if (isUser) Arrangement.End else if (isSystem) Arrangement.Center else Arrangement.Start
                                    ) {
                                        Text(
                                            text = msg.content,
                                            color = if (isSystem) Color(0xFFFF9CA6) else palette.text,
                                            fontSize = 12.sp,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(
                                                    when {
                                                        isUser -> palette.primary.copy(alpha = 0.16f)
                                                        isSystem -> Color(0x446E0014)
                                                        else -> palette.secondary.copy(alpha = 0.12f)
                                                    }
                                                )
                                                .border(
                                                    1.dp,
                                                    when {
                                                        isSystem -> NovexOfflineRed.copy(alpha = 0.65f)
                                                        isUser -> palette.primary.copy(alpha = 0.42f)
                                                        else -> palette.secondary.copy(alpha = 0.36f)
                                                    },
                                                    RoundedCornerShape(8.dp)
                                                )
                                                .padding(horizontal = 9.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Compact interactive GPS map inside expanded command drawer
                        NovexMiniMapCard(
                            weather = state.weather,
                            palette = palette,
                            onOpenMaps = onOpenMaps,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // Always-reachable quick app controls & device automation strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("Open YouTube", "Open Chrome", "Open Camera", "Open Google Maps", "Open Settings").forEach { cmd ->
                        QuickChip(cmd.removePrefix("Open "), palette) { onSendMessage(cmd) }
                    }
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0x28D62839))
                            .border(1.dp, NovexOfflineRed.copy(alpha = 0.65f), RoundedCornerShape(999.dp))
                            .clickable(onClick = onActivateCodeBlack)
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text("Code Black", color = Color(0xFFFF9CA6), fontFamily = JetBrainsMonoFontFamily, fontSize = 9.5.sp)
                    }
                }
            }

            // =================================================================
            // BOTTOM COMMAND DECK: Microphone Button + Text Input + Send Button
            // =================================================================
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Large Microphone / Power Orb Button
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                when (visualState) {
                                    CoreVisualState.OFFLINE -> listOf(NovexOfflineRed.copy(alpha = 0.28f), Color(0xFF140407))
                                    CoreVisualState.THINKING -> listOf(palette.secondary.copy(alpha = 0.55f), Color(0xFF1A0936))
                                    else -> listOf(palette.primary.copy(alpha = 0.52f), Color(0xFF041C2B))
                                }
                            )
                        )
                        .border(
                            width = 2.dp,
                            color = when (visualState) {
                                CoreVisualState.OFFLINE -> NovexOfflineRed.copy(alpha = 0.65f)
                                CoreVisualState.THINKING -> palette.secondary
                                else -> palette.primary
                            },
                            shape = CircleShape
                        )
                        .clickable(onClick = onTogglePower)
                        .testTag("power_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (state.poweredOn) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                        contentDescription = if (state.poweredOn) "Stop voice assistant" else "Start voice assistant",
                        tint = if (state.poweredOn) Color.White else Color(0xFFFF9CA6),
                        modifier = Modifier.size(25.dp)
                    )
                }

                // Sleek glass text input + Send button
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xEE060D1C))
                        .border(
                            1.dp,
                            Brush.horizontalGradient(
                                listOf(palette.primary.copy(alpha = 0.45f), palette.secondary.copy(alpha = 0.45f))
                            ),
                            RoundedCornerShape(16.dp)
                        )
                        .padding(start = 14.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (draftMessage.isEmpty()) {
                            Text(
                                text = "Ask NOVEX (EN / नेपाली)…",
                                color = palette.dim.copy(alpha = 0.72f),
                                fontFamily = RajdhaniFontFamily,
                                fontSize = 14.5.sp
                            )
                        }
                        BasicTextField(
                            value = draftMessage,
                            onValueChange = { draftMessage = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = palette.text,
                                fontFamily = RajdhaniFontFamily,
                                fontSize = 15.sp
                            ),
                            cursorBrush = SolidColor(palette.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                if (draftMessage.isNotBlank()) {
                                    onSendMessage(draftMessage)
                                    draftMessage = ""
                                    transcriptOpen = true
                                }
                            }),
                            modifier = Modifier.fillMaxWidth().testTag("chat_input")
                        )
                    }
                    IconButton(
                        onClick = {
                            if (draftMessage.isNotBlank()) {
                                onSendMessage(draftMessage)
                                draftMessage = ""
                                transcriptOpen = true
                            }
                        },
                        modifier = Modifier.testTag("send_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send command", tint = palette.bright)
                    }
                }
            }
        }

        // Settings Console Modal
        activeSettingsTab?.let { tab ->
            NovexSettingsConsole(
                initialTab = tab,
                state = state,
                prefs = prefs,
                palette = palette,
                onClose = { activeSettingsTab = null },
                onSaveBrain = onSaveBrain,
                onSaveVoice = onSaveVoice,
                onSelectVoiceProfile = onSelectVoiceProfile,
                onPreviewVoice = onPreviewVoice,
                onStopVoice = onStopVoice,
                onAddMemory = onAddMemory,
                onDeleteMemory = onDeleteMemory,
                onClearMemories = onClearMemories,
                onClearConversation = onClearConversation,
                onSaveSystemFlags = { name, memEn, unit, refresh, autoL, wakeL, theme, cbS ->
                    themeKey = theme
                    onSaveSystemFlags(name, memEn, unit, refresh, autoL, wakeL, theme, cbS)
                },
                onRequestPermissions = onRequestPermissions,
                onOpenBatteryOpt = onOpenBatteryOpt,
                onOpenNotifSettings = onOpenNotifSettings,
                onTriggerCodeBlack = onActivateCodeBlack,
                onToast = onToast
            )
        }

        // Full-Screen Code Black Overlay
        if (state.codeBlackActive) {
            CodeBlackOverlay(
                tapCount = state.codeBlackTapCount,
                onCornerTap = onCodeBlackCornerTap
            )
        }

        // Holographic Toast Banner
        if (!toastMessage.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = 64.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xEE061022))
                    .border(1.dp, palette.primary, RoundedCornerShape(999.dp))
                    .padding(horizontal = 16.dp, vertical = 7.dp)
            ) {
                Text(toastMessage, color = palette.bright, fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun NovexHexLogo(palette: HudPalette, stateColor: Color) {
    Canvas(modifier = Modifier.size(30.dp)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension * 0.44f
        val hex = Path().apply {
            for (i in 0 until 6) {
                val a = (PI / 3.0 * i - PI / 6.0)
                val x = cx + (kotlin.math.cos(a) * r).toFloat()
                val y = cy + (sin(a) * r).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
        drawPath(hex, color = palette.primary.copy(alpha = 0.16f))
        drawPath(
            hex,
            brush = Brush.linearGradient(listOf(palette.primary, palette.secondary)),
            style = Stroke(width = 2.2f)
        )
        drawCircle(stateColor, radius = r * 0.34f, center = Offset(cx, cy))
        drawCircle(Color.White, radius = r * 0.14f, center = Offset(cx, cy))
    }
}

@Composable
private fun CommandIconPill(
    icon: ImageVector,
    label: String,
    palette: HudPalette,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xB8060E1D))
            .border(1.dp, palette.primary.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp)
            .testTag(tag),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = palette.bright, modifier = Modifier.size(16.dp))
        Text(
            text = " $label",
            color = palette.text,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 8.5.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun SparklineMetricRow(
    label: String,
    valueText: String,
    history: List<Float>,
    color: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(label, color = color, fontFamily = JetBrainsMonoFontFamily, fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
        Canvas(modifier = Modifier.weight(1f).height(14.dp)) {
            if (history.size < 2) return@Canvas
            val w = size.width
            val h = size.height
            val step = w / (history.size - 1)
            val line = Path()
            history.forEachIndexed { idx, v ->
                val x = idx * step
                val y = h - (v.coerceIn(0f, 100f) / 100f) * h
                if (idx == 0) line.moveTo(x, y) else line.lineTo(x, y)
            }
            drawPath(line, color = color, style = Stroke(width = 1.8f, cap = StrokeCap.Round))
            // Subtle baseline
            drawLine(color.copy(alpha = 0.2f), Offset(0f, h), Offset(w, h), 1f)
        }
        Text(valueText, color = Color.White, fontFamily = JetBrainsMonoFontFamily, fontSize = 8.5.sp)
    }
}

@Composable
private fun HoloAudioWaveform(
    visualState: CoreVisualState,
    audioLevel: Float,
    palette: HudPalette,
    reducedMotion: Boolean = false,
    modifier: Modifier = Modifier
) {
    val phase: Float
    if (reducedMotion) {
        phase = 0f
    } else {
        val transition = rememberInfiniteTransition(label = "waveform")
        val animPhase by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
            label = "wavePhase"
        )
        phase = animPhase
    }

    Canvas(modifier = modifier) {
        val barCount = 34
        val w = size.width
        val h = size.height
        val cy = h / 2f
        val slot = w / barCount
        val barW = (slot * 0.52f).coerceAtLeast(2f)

        for (i in 0 until barCount) {
            val centerFactor = 1f - abs((i - (barCount - 1) / 2f) / (barCount / 2f))
            val env = centerFactor * centerFactor
            val wave = when (visualState) {
                CoreVisualState.OFFLINE -> 0.08f
                CoreVisualState.IDLE -> if (reducedMotion) 0.14f else 0.14f + abs(sin(phase + i * 0.35)).toFloat() * 0.18f * env
                CoreVisualState.LISTENING -> 0.12f + audioLevel.coerceIn(0f, 1f) * abs(sin(phase * 1.4 + i * 0.55)).toFloat() * env
                CoreVisualState.THINKING -> if (reducedMotion) 0.28f else 0.22f + abs(sin(phase * 2.2 + i * 0.7)).toFloat() * 0.62f * env
                CoreVisualState.SPEAKING -> 0.12f + audioLevel.coerceIn(0f, 1f) * abs(sin(phase * 1.8 + i * 0.6)).toFloat() * env
            }
            val barH = (wave * h * 0.92f).coerceAtLeast(2.5f)
            val frac = i / (barCount - 1f)
            val col = when (visualState) {
                CoreVisualState.OFFLINE -> NovexOfflineRed.copy(alpha = 0.42f)
                CoreVisualState.THINKING -> lerp(palette.secondary, NovexPurpleBright, frac)
                else -> lerp(palette.primary, palette.secondary, frac)
            }
            val x = i * slot + (slot - barW) / 2f
            drawRoundRect(
                color = col.copy(alpha = if (visualState == CoreVisualState.OFFLINE) 0.4f else 0.88f),
                topLeft = Offset(x, cy - barH / 2f),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

@Composable
private fun QuickChip(label: String, palette: HudPalette, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(999.dp))
            .background(palette.primary.copy(alpha = 0.12f))
            .border(1.dp, palette.primary.copy(alpha = 0.38f), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(label, color = palette.bright, fontFamily = JetBrainsMonoFontFamily, fontSize = 9.5.sp)
    }
}
