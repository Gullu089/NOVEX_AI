package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.example.ui.theme.RajdhaniFontFamily
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun NovexHudScreen(
    state: NovexRuntimeState,
    prefs: SecurePreferences,
    toastMessage: String?,
    onTogglePower: () -> Unit,
    onSendMessage: (String) -> Unit,
    onRefreshWeather: () -> Unit,
    onOpenMaps: () -> Unit,
    onSaveBrain: (apiKey: String, model: String, endpoint: String, lang: String) -> Unit,
    onSaveVoice: (provider: String, apiKey: String, voiceId: String, model: String, speed: Float, stability: Float, style: Float, sensitivity: Int) -> Unit,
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
    var themeKey by remember { mutableStateOf(prefs.hudTheme) }
    val palette = remember(themeKey) { paletteForTheme(themeKey) }

    var activeSettingsTab by remember { mutableStateOf<SettingsTab?>(null) }
    var transcriptOpen by remember { mutableStateOf(false) }
    var draftMessage by remember { mutableStateOf("") }
    var clockText by remember { mutableStateOf("00:00:00") }
    var dateText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        val dateFmt = SimpleDateFormat("EEE, dd MMM yyyy", Locale.US)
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NovexBlack)
    ) {
        // Subtle OLED holographic grid background (native GPU, zero Chromium!)
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(palette.primary.copy(alpha = 0.11f), Color.Transparent),
                    center = Offset(size.width / 2f, size.height * 0.46f),
                    radius = size.maxDimension * 0.55f
                )
            )
            val lineColor = palette.primary.copy(alpha = 0.045f)
            val step = 34.dp.toPx()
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
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // TOP BAR: Clock/Date + 4 Quick Icons (48dp touch targets)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .border(width = 0.dp, color = Color.Transparent)
                        .background(
                            Brush.horizontalGradient(
                                listOf(palette.primary.copy(alpha = 0.14f), Color.Transparent)
                            )
                        )
                        .padding(start = 8.dp, top = 4.dp, bottom = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(
                                    if (state.poweredOn) palette.bright else palette.dim.copy(alpha = 0.55f)
                                )
                        )
                        Text(
                            text = if (state.poweredOn) state.voiceState.name else "STANDBY",
                            color = palette.bright,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 9.sp,
                            letterSpacing = 1.4.sp
                        )
                        Text(
                            text = if (prefs.languageMode == "auto") "${state.detectedLanguage.uppercase()} / AUTO" else "${prefs.languageMode.uppercase()} LOCK",
                            color = palette.dim,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 8.sp,
                            modifier = Modifier
                                .border(1.dp, palette.primary.copy(alpha = 0.3f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                    Text(
                        text = clockText,
                        color = palette.bright,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        letterSpacing = 1.4.sp
                    )
                    Text(
                        text = dateText,
                        color = palette.dim,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 9.5.sp,
                        letterSpacing = 0.9.sp
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    HudTopIconButton(Icons.Rounded.Psychology, "AI Brain", palette, "top_btn_brain") {
                        activeSettingsTab = SettingsTab.BRAIN
                    }
                    HudTopIconButton(Icons.Rounded.Mic, "Voice Config", palette, "top_btn_voice") {
                        activeSettingsTab = SettingsTab.VOICE
                    }
                    HudTopIconButton(Icons.Rounded.Memory, "System Info", palette, "top_btn_system") {
                        activeSettingsTab = SettingsTab.SYSTEM
                    }
                    HudTopIconButton(Icons.Rounded.Settings, "Settings", palette, "top_btn_settings") {
                        activeSettingsTab = SettingsTab.BRAIN
                    }
                }
            }

            // WEATHER + MINI GPS MAP
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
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
                        .weight(1.12f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.surface)
                        .border(1.dp, palette.primary.copy(alpha = 0.34f), RoundedCornerShape(10.dp))
                        .clickable(onClick = onRefreshWeather)
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                        .testTag("weather_panel"),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("ENV // GPS", color = palette.dim, fontFamily = JetBrainsMonoFontFamily, fontSize = 9.sp, letterSpacing = 1.2.sp)
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh weather", tint = palette.bright, modifier = Modifier.size(16.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = when (w.conditionIcon) {
                                "sun" -> "☀"
                                "moon" -> "☾"
                                "rain" -> "🌧"
                                "snow" -> "❄"
                                "storm" -> "⚡"
                                "cloud", "partly_cloudy" -> "☁"
                                else -> "◎"
                            },
                            fontSize = 21.sp,
                            color = palette.bright
                        )
                        Column {
                            Text(tempDisplay, color = palette.text, fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Text(w.conditionText.uppercase(), color = palette.primary, fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Text(w.locationLabel, color = palette.dim, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(if (w.available) "HUM ${w.humidityPercent}%" else "HUM --%", color = palette.dim, fontFamily = JetBrainsMonoFontFamily, fontSize = 8.5.sp)
                        Text(if (w.available) "WND ${w.windKmh.roundToInt()} km/h" else "WND --", color = palette.dim, fontFamily = JetBrainsMonoFontFamily, fontSize = 8.5.sp)
                    }
                }

                NovexMiniMapCard(
                    weather = w,
                    palette = palette,
                    onOpenMaps = onOpenMaps,
                    modifier = Modifier.weight(1f)
                )
            }

            // REAL ANDROID HARDWARE TELEMETRY GAUGES
            val t = state.telemetry
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TelemetryGauge("CPU", t?.cpuPercent ?: 0, palette, Modifier.weight(1f))
                TelemetryGauge("RAM", t?.ramPercent ?: 0, palette, Modifier.weight(1f))
                TelemetryGauge(if (t?.isCharging == true) "BATT ⚡" else "BATT", t?.batteryPercent ?: 0, palette, Modifier.weight(1f))
            }

            // CENTRAL ANIMATED HOLOGRAPHIC ARC REACTOR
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
                    modifier = Modifier.fillMaxSize()
                )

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
                    )
                }

                val shortModel = prefs.openRouterModel.substringAfter("/")
                Text(
                    text = shortModel,
                    color = palette.dim,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 9.sp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 2.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xBB0E0802))
                        .border(1.dp, palette.primary.copy(alpha = 0.25f), RoundedCornerShape(999.dp))
                        .clickable { activeSettingsTab = SettingsTab.BRAIN }
                        .padding(horizontal = 10.dp, vertical = 2.dp)
                )
            }

            // COLLAPSIBLE CONVERSATION TRANSCRIPT
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.surface)
                    .border(1.dp, palette.primary.copy(alpha = 0.34f), RoundedCornerShape(10.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { transcriptOpen = !transcriptOpen }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("COMM LOG", color = palette.primary, fontFamily = JetBrainsMonoFontFamily, fontSize = 9.sp, letterSpacing = 1.2.sp)
                    Text(
                        text = state.messages.lastOrNull()?.content ?: "Press POWER ON to initialize NOVEX.",
                        color = palette.dim,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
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
                            .border(1.dp, palette.primary.copy(alpha = 0.16f))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(126.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (state.messages.isEmpty()) {
                                item {
                                    Text(
                                        "Ready. Tap POWER ON for continuous voice or enter a command below.",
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
                                            color = if (isSystem) Color(0xFFFF8F8F) else palette.text,
                                            fontSize = 12.sp,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(
                                                    when {
                                                        isUser -> palette.primary.copy(alpha = 0.2f)
                                                        isSystem -> Color(0x447A0000)
                                                        else -> Color(0xCC0D0702)
                                                    }
                                                )
                                                .border(
                                                    1.dp,
                                                    if (isSystem) Color(0x88FF3030) else palette.primary.copy(alpha = 0.30f),
                                                    RoundedCornerShape(8.dp)
                                                )
                                                .padding(horizontal = 9.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("Open YouTube", "Open Chrome", "Open Camera", "Open Google Maps", "Open Settings").forEach { cmd ->
                                QuickChip(cmd.removePrefix("Open "), palette) { onSendMessage(cmd) }
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0x28FF1E1E))
                                    .border(1.dp, Color(0x88FF3B3B), RoundedCornerShape(999.dp))
                                    .clickable(onClick = onActivateCodeBlack)
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text("Code Black", color = Color(0xFFFF8B8B), fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp)
                            }
                        }
                    }
                }
            }

            // BOTTOM VOICE STATUS + CHAT INPUT + LARGE POWER BUTTON
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VoiceBarsMini(
                        active = state.voiceState == NovexVoiceState.LISTENING || state.voiceState == NovexVoiceState.SPEAKING,
                        audioLevel = state.audioLevel,
                        palette = palette
                    )
                    Text(
                        text = state.statusDetail,
                        color = palette.bright,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = t?.networkType ?: "NET",
                        color = palette.dim,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 8.5.sp,
                        modifier = Modifier
                            .border(1.dp, palette.primary.copy(alpha = 0.25f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xEE0F0802))
                            .border(1.dp, palette.primary.copy(alpha = 0.36f), RoundedCornerShape(14.dp))
                            .padding(start = 12.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (draftMessage.isEmpty()) {
                                Text(
                                    text = "Command NOVEX (EN / नेपाली)…",
                                    color = palette.dim.copy(alpha = 0.65f),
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
                                cursorBrush = SolidColor(palette.bright),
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

                    // Large Arc-Reactor Power ON/OFF button
                    Box(
                        modifier = Modifier
                            .size(62.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    if (state.poweredOn) listOf(palette.primary.copy(alpha = 0.68f), Color(0xFF4A1E00))
                                    else listOf(palette.primary.copy(alpha = 0.22f), Color(0xFF100701))
                                )
                            )
                            .border(
                                width = 2.dp,
                                color = if (state.poweredOn) palette.bright else palette.primary.copy(alpha = 0.42f),
                                shape = CircleShape
                            )
                            .clickable(onClick = onTogglePower)
                            .testTag("power_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Rounded.PowerSettingsNew,
                                contentDescription = if (state.poweredOn) "Power off NOVEX" else "Power on NOVEX",
                                tint = if (state.poweredOn) Color(0xFFFFF6DC) else palette.primary,
                                modifier = Modifier.size(24.dp)
                            )
                            Text(
                                text = if (state.poweredOn) "OFF" else "ON",
                                color = if (state.poweredOn) Color(0xFFFFF6DC) else palette.primary,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 8.5.sp
                            )
                        }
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
                onTestVoice = onTestVoice,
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
                    .padding(top = 62.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xEE180B02))
                    .border(1.dp, palette.primary, RoundedCornerShape(999.dp))
                    .padding(horizontal = 16.dp, vertical = 7.dp)
            ) {
                Text(toastMessage, color = palette.bright, fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun HudTopIconButton(
    icon: ImageVector,
    description: String,
    palette: HudPalette,
    tag: String,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x10FF9500))
            .border(1.dp, palette.primary.copy(alpha = 0.34f), RoundedCornerShape(10.dp))
            .testTag(tag)
    ) {
        Icon(icon, contentDescription = description, tint = palette.primary, modifier = Modifier.size(21.dp))
    }
}

@Composable
private fun TelemetryGauge(
    label: String,
    percent: Int,
    palette: HudPalette,
    modifier: Modifier = Modifier
) {
    val clamped = percent.coerceIn(0, 100)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(7.dp))
            .background(Color(0x0DFF9500))
            .border(1.dp, palette.primary.copy(alpha = 0.22f), RoundedCornerShape(7.dp))
            .padding(horizontal = 7.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = palette.dim, fontFamily = JetBrainsMonoFontFamily, fontSize = 8.5.sp)
            Text("$clamped%", color = palette.bright, fontFamily = JetBrainsMonoFontFamily, fontSize = 8.5.sp)
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(palette.primary.copy(alpha = 0.16f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction = (clamped / 100f).coerceAtLeast(0.03f))
                    .background(Brush.horizontalGradient(listOf(palette.deep, palette.bright)))
            )
        }
    }
}

@Composable
private fun QuickChip(label: String, palette: HudPalette, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(palette.primary.copy(alpha = 0.12f))
            .border(1.dp, palette.primary.copy(alpha = 0.34f), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(label, color = palette.bright, fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp)
    }
}

@Composable
private fun VoiceBarsMini(active: Boolean, audioLevel: Float, palette: HudPalette) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(14.dp)
    ) {
        val heights = if (active) {
            listOf(6, 12, 8, 13, 7).map { (it * (0.45f + audioLevel.coerceIn(0f, 1f) * 0.55f)).dp }
        } else {
            listOf(4.dp, 4.dp, 4.dp, 4.dp, 4.dp)
        }
        heights.forEach { h ->
            Box(
                modifier = Modifier
                    .width(2.5.dp)
                    .height(h)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (active) palette.bright else palette.primary.copy(alpha = 0.65f))
            )
        }
    }
}
