package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.NovexRuntimeState
import com.example.data.SecurePreferences
import com.example.network.OpenRouterClient
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbitronFontFamily
import java.util.Locale

enum class SettingsTab(val label: String, val title: String) {
    BRAIN("AI BRAIN", "AI BRAIN CONFIG"),
    VOICE("VOICE", "VOICE SUBSYSTEM"),
    MEMORY("MEMORY", "MEMORY VAULT"),
    SYSTEM("SYSTEM", "SYSTEM TELEMETRY"),
    SECURITY("SECURITY", "THEME & CODE BLACK")
}

@Composable
fun NovexSettingsConsole(
    initialTab: SettingsTab,
    state: NovexRuntimeState,
    prefs: SecurePreferences,
    palette: HudPalette,
    onClose: () -> Unit,
    onSaveBrain: (apiKey: String, model: String, endpoint: String, lang: String) -> Unit,
    onSaveVoice: (deepness: Int, bass: Int, speed: Float, volume: Int, cinematicFx: Boolean, sensitivity: Int) -> Unit,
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
    onTriggerCodeBlack: () -> Unit,
    onToast: (String) -> Unit
) {
    var activeTab by remember(initialTab) { mutableStateOf(initialTab) }

    // Brain fields
    var orKey by remember { mutableStateOf("") }
    var orModel by remember { mutableStateOf(prefs.openRouterModel) }
    var orEndpoint by remember { mutableStateOf(prefs.openRouterEndpoint) }
    var langMode by remember { mutableStateOf(prefs.languageMode) }

    // DOOM Cinematic Voice fields (zero paid APIs)
    var deepness by remember { mutableIntStateOf(prefs.voiceDeepness) }
    var bass by remember { mutableIntStateOf(prefs.voiceBass) }
    var speed by remember { mutableFloatStateOf(prefs.speechSpeed) }
    var volume by remember { mutableIntStateOf(prefs.voiceVolume) }
    var cinematicFx by remember { mutableStateOf(prefs.cinematicFxEnabled) }
    var sensitivity by remember { mutableIntStateOf(prefs.voiceSensitivity) }

    // Memory / System / Security fields
    var userName by remember { mutableStateOf(prefs.userName) }
    var memEnabled by remember { mutableStateOf(prefs.memoryEnabled) }
    var newMemory by remember { mutableStateOf("") }
    var weatherUnit by remember { mutableStateOf(prefs.weatherUnit) }
    var refreshMin by remember { mutableIntStateOf(prefs.weatherAutoRefreshMinutes) }
    var autoListen by remember { mutableStateOf(prefs.autoStartListeningOnPowerOn) }
    var wakeLock by remember { mutableStateOf(prefs.wakeLockEnabled) }
    var hudTheme by remember { mutableStateOf(prefs.hudTheme) }
    var cbSound by remember { mutableStateOf(prefs.codeBlackSoundEnabled) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = palette.bright,
        unfocusedBorderColor = palette.primary.copy(alpha = 0.4f),
        focusedTextColor = palette.text,
        unfocusedTextColor = palette.text,
        focusedLabelColor = palette.bright,
        unfocusedLabelColor = palette.dim,
        cursorColor = palette.bright,
        focusedContainerColor = palette.primary.copy(alpha = 0.08f),
        unfocusedContainerColor = palette.primary.copy(alpha = 0.04f)
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xEE02040A))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF060B17))
                .border(1.dp, palette.primary.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "NOVEX // CONFIGURATION",
                        color = palette.dim,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 9.sp,
                        letterSpacing = 1.4.sp
                    )
                    Text(
                        text = activeTab.title,
                        color = palette.bright,
                        fontFamily = OrbitronFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        letterSpacing = 1.6.sp
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("settings_close_button")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close Settings", tint = palette.bright)
                }
            }

            // Tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.primary.copy(alpha = 0.06f))
                    .border(1.dp, palette.primary.copy(alpha = 0.2f))
            ) {
                SettingsTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { activeTab = tab }
                            .background(if (selected) palette.primary.copy(alpha = 0.16f) else Color.Transparent)
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tab.label,
                            color = if (selected) palette.bright else palette.dim,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 8.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1
                        )
                    }
                }
            }

            // Body
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (activeTab) {
                    SettingsTab.BRAIN -> {
                        val maskedOr = prefs.maskKey(prefs.openRouterApiKey)
                        OutlinedTextField(
                            value = orKey,
                            onValueChange = { orKey = it },
                            label = { Text(if (maskedOr.isNotEmpty()) "OpenRouter Key (Saved: $maskedOr)" else "OpenRouter API Key") },
                            placeholder = { Text("Paste sk-or-… key") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text("RECOMMENDED MODELS", color = palette.dim, fontFamily = JetBrainsMonoFontFamily, fontSize = 9.5.sp)
                        OpenRouterClient.RECOMMENDED_MODELS.chunked(2).forEach { pair ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                pair.forEach { (id, label) ->
                                    val selected = orModel == id
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (selected) palette.primary.copy(alpha = 0.24f) else palette.primary.copy(alpha = 0.05f))
                                            .border(1.dp, if (selected) palette.bright else palette.primary.copy(alpha = 0.28f), RoundedCornerShape(8.dp))
                                            .clickable { orModel = id }
                                            .padding(horizontal = 10.dp, vertical = 9.dp)
                                    ) {
                                        Text(label, color = if (selected) palette.bright else palette.text, fontSize = 11.sp, maxLines = 1)
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = orModel,
                            onValueChange = { orModel = it },
                            label = { Text("Active Model ID") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = orEndpoint,
                            onValueChange = { orEndpoint = it },
                            label = { Text("HTTPS Endpoint") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text("LANGUAGE MODE (ENGLISH / NEPALI ONLY)", color = palette.dim, fontFamily = JetBrainsMonoFontFamily, fontSize = 9.5.sp)
                        OptionChipRow(
                            options = listOf("auto" to "Auto", "en" to "English", "ne" to "नेपाली"),
                            selected = langMode,
                            palette = palette,
                            onSelect = { langMode = it }
                        )

                        Button(
                            onClick = {
                                onSaveBrain(orKey, orModel, orEndpoint, langMode)
                                orKey = ""
                                onToast("AI Brain settings saved securely.")
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color(0xFF140900)),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text("SAVE AI BRAIN CONFIG", fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                    }

                    SettingsTab.VOICE -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .background(palette.primary.copy(alpha = 0.09f))
                                .border(1.dp, palette.primary.copy(alpha = 0.34f), RoundedCornerShape(9.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "DOOM CINEMATIC VOICE CORE",
                                color = palette.bright,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                letterSpacing = 1.1.sp
                            )
                            Text(
                                text = state.selectedVoiceSummary,
                                color = palette.text,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 10.sp
                            )
                            Text(
                                text = "Local device TTS + DSP · No paid API required · English & नेपाली supported. Male-leaning selection is heuristic and not guaranteed.",
                                color = palette.dim,
                                fontSize = 10.5.sp
                            )
                        }

                        LabeledSlider(
                            label = "DEEPNESS (PITCH)",
                            valueText = "$deepness%",
                            value = deepness.toFloat(),
                            range = 0f..100f,
                            palette = palette
                        ) { deepness = it.toInt() }
                        LabeledSlider(
                            label = "BASS (LOW-SHELF EQ)",
                            valueText = "$bass%",
                            value = bass.toFloat(),
                            range = 0f..100f,
                            palette = palette
                        ) { bass = it.toInt() }
                        LabeledSlider(
                            label = "SPEED",
                            valueText = String.format(Locale.US, "%.2fx", speed),
                            value = speed,
                            range = 0.65f..1.35f,
                            palette = palette
                        ) { speed = it }
                        LabeledSlider(
                            label = "VOLUME",
                            valueText = "$volume%",
                            value = volume.toFloat(),
                            range = 0f..100f,
                            palette = palette
                        ) { volume = it.toInt() }

                        ToggleSettingRow(
                            title = "Cinematic DSP (EQ / Saturation / Comp / Reverb)",
                            checked = cinematicFx,
                            palette = palette
                        ) { cinematicFx = it }

                        LabeledSlider(
                            label = "MIC SENSITIVITY",
                            valueText = sensitivity.toString(),
                            value = sensitivity.toFloat(),
                            range = 1f..10f,
                            palette = palette
                        ) { sensitivity = it.toInt() }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    onSaveVoice(deepness, bass, speed, volume, cinematicFx, sensitivity)
                                    onToast("DOOM voice profile saved.")
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color(0xFF140900)),
                                modifier = Modifier.weight(1f).height(48.dp).testTag("voice_save_button")
                            ) {
                                Text("SAVE VOICE", fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    onStopVoice()
                                    onToast("Speech stopped.")
                                },
                                modifier = Modifier.weight(1f).height(48.dp).testTag("voice_stop_button")
                            ) {
                                Text("STOP SPEECH", color = Color(0xFFFF9C9C), fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp)
                            }
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    onSaveVoice(deepness, bass, speed, volume, cinematicFx, sensitivity)
                                    onTestVoice("en")
                                },
                                modifier = Modifier.weight(1f).height(48.dp).testTag("voice_test_en_button")
                            ) {
                                Text("TEST EN", color = palette.bright, fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    onSaveVoice(deepness, bass, speed, volume, cinematicFx, sensitivity)
                                    onTestVoice("ne")
                                },
                                modifier = Modifier.weight(1f).height(48.dp).testTag("voice_test_ne_button")
                            ) {
                                Text("TEST नेपाली", color = palette.bright, fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp)
                            }
                        }
                    }

                    SettingsTab.MEMORY -> {
                        OutlinedTextField(
                            value = userName,
                            onValueChange = {
                                userName = it
                                onSaveSystemFlags(it, memEnabled, weatherUnit, refreshMin, autoListen, wakeLock, hudTheme, cbSound)
                            },
                            label = { Text("Your Name") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        ToggleSettingRow("Persistent Memory Injection", memEnabled, palette) {
                            memEnabled = it
                            onSaveSystemFlags(userName, it, weatherUnit, refreshMin, autoListen, wakeLock, hudTheme, cbSound)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = newMemory,
                                onValueChange = { newMemory = it },
                                label = { Text("Add Memory") },
                                singleLine = true,
                                colors = fieldColors,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    if (newMemory.isNotBlank()) {
                                        onAddMemory("project", newMemory)
                                        newMemory = ""
                                        onToast("Memory saved.")
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = Color(0xFF140900)),
                                modifier = Modifier.height(50.dp)
                            ) {
                                Text("ADD", fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold)
                            }
                        }

                        if (state.memories.isEmpty()) {
                            Text(
                                "No saved memories yet. Say \"Remember that…\" or add one above.",
                                color = palette.dim,
                                fontSize = 12.sp
                            )
                        } else {
                            state.memories.forEach { mem ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(palette.primary.copy(alpha = 0.06f))
                                        .border(1.dp, palette.primary.copy(alpha = 0.24f), RoundedCornerShape(8.dp))
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(mem.category.uppercase(), color = palette.primary, fontFamily = JetBrainsMonoFontFamily, fontSize = 9.sp)
                                        Text(mem.content, color = palette.text, fontSize = 12.sp)
                                    }
                                    IconButton(onClick = { onDeleteMemory(mem.id) }) {
                                        Icon(Icons.Rounded.Delete, contentDescription = "Delete memory", tint = Color(0xFFFF7A7A), modifier = Modifier.size(19.dp))
                                    }
                                }
                            }
                        }

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    onClearConversation()
                                    onToast("Conversation log cleared.")
                                },
                                modifier = Modifier.weight(1f).height(46.dp)
                            ) {
                                Text("CLEAR LOG", color = palette.bright, fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp)
                            }
                            Button(
                                onClick = {
                                    onClearMemories()
                                    onToast("All memories cleared.")
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4A0A0A), contentColor = Color(0xFFFF9C9C)),
                                modifier = Modifier.weight(1f).height(46.dp)
                            ) {
                                Text("CLEAR MEMORIES", fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp)
                            }
                        }
                    }

                    SettingsTab.SYSTEM -> {
                        val t = state.telemetry
                        val stats = listOf(
                            "DEVICE" to (t?.deviceModel ?: "Android"),
                            "OS" to (t?.androidVersion ?: "-"),
                            "CPU" to "${t?.cpuPercent ?: 0}% (${t?.cpuCores ?: 0} cores)",
                            "RAM" to "${t?.ramUsedMb ?: 0} / ${t?.ramTotalMb ?: 0} MB",
                            "BATTERY" to "${t?.batteryPercent ?: 0}% · ${String.format(Locale.US, "%.1f°C", t?.batteryTempC ?: 0f)}",
                            "STORAGE" to "${t?.storageUsedGb ?: 0f} / ${t?.storageTotalGb ?: 0f} GB",
                            "SERVICE" to if (state.serviceRunning) "ACTIVE (FGS)" else "STOPPED",
                            "BATTERY OPT" to if (t?.ignoringBatteryOptimizations == true) "EXEMPT" else "RESTRICTED"
                        )
                        stats.chunked(2).forEach { pair ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                pair.forEach { (k, v) ->
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(palette.primary.copy(alpha = 0.05f))
                                            .border(1.dp, palette.primary.copy(alpha = 0.22f), RoundedCornerShape(8.dp))
                                            .padding(8.dp)
                                    ) {
                                        Text(k, color = palette.dim, fontFamily = JetBrainsMonoFontFamily, fontSize = 8.5.sp)
                                        Text(v, color = palette.bright, fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp, maxLines = 1)
                                    }
                                }
                            }
                        }

                        Text("WEATHER UNIT", color = palette.dim, fontFamily = JetBrainsMonoFontFamily, fontSize = 9.5.sp)
                        OptionChipRow(
                            options = listOf("C" to "Celsius (°C)", "F" to "Fahrenheit (°F)"),
                            selected = weatherUnit,
                            palette = palette,
                            onSelect = {
                                weatherUnit = it
                                onSaveSystemFlags(userName, memEnabled, it, refreshMin, autoListen, wakeLock, hudTheme, cbSound)
                            }
                        )
                        Text("AUTO-REFRESH INTERVAL", color = palette.dim, fontFamily = JetBrainsMonoFontFamily, fontSize = 9.5.sp)
                        OptionChipRow(
                            options = listOf("5" to "5m", "15" to "15m", "30" to "30m", "60" to "60m"),
                            selected = refreshMin.toString(),
                            palette = palette,
                            onSelect = {
                                val m = it.toIntOrNull() ?: 15
                                refreshMin = m
                                onSaveSystemFlags(userName, memEnabled, weatherUnit, m, autoListen, wakeLock, hudTheme, cbSound)
                            }
                        )
                        ToggleSettingRow("Auto-Listen on Power ON", autoListen, palette) {
                            autoListen = it
                            onSaveSystemFlags(userName, memEnabled, weatherUnit, refreshMin, it, wakeLock, hudTheme, cbSound)
                        }
                        ToggleSettingRow("Screen-Lock Wake Lock", wakeLock, palette) {
                            wakeLock = it
                            onSaveSystemFlags(userName, memEnabled, weatherUnit, refreshMin, autoListen, it, hudTheme, cbSound)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onRequestPermissions, modifier = Modifier.weight(1f).height(46.dp)) {
                                Text("PERMISSIONS", color = palette.bright, fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp)
                            }
                            OutlinedButton(onClick = onOpenBatteryOpt, modifier = Modifier.weight(1f).height(46.dp)) {
                                Text("BATTERY OPT", color = palette.bright, fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp)
                            }
                        }
                        OutlinedButton(onClick = onOpenNotifSettings, modifier = Modifier.fillMaxWidth().height(46.dp)) {
                            Text("NOTIFICATION SETTINGS", color = palette.bright, fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp)
                        }
                    }

                    SettingsTab.SECURITY -> {
                        Text("HUD THEME", color = palette.dim, fontFamily = JetBrainsMonoFontFamily, fontSize = 9.5.sp)
                        OptionChipRow(
                            options = listOf(
                                "cyan_neural" to "Cyan AI",
                                "purple_pulse" to "Purple Pulse",
                                "quantum_blue" to "Quantum"
                            ),
                            selected = if (hudTheme in setOf("cyan_neural", "purple_pulse", "quantum_blue")) hudTheme else "cyan_neural",
                            palette = palette,
                            onSelect = {
                                hudTheme = it
                                onSaveSystemFlags(userName, memEnabled, weatherUnit, refreshMin, autoListen, wakeLock, it, cbSound)
                            }
                        )
                        ToggleSettingRow("Code Black Warning Sound", cbSound, palette) {
                            cbSound = it
                            onSaveSystemFlags(userName, memEnabled, weatherUnit, refreshMin, autoListen, wakeLock, hudTheme, it)
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .background(Color(0x33600000))
                                .border(1.dp, Color(0x66FF3B3B), RoundedCornerShape(9.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("CODE BLACK PROTOCOL", color = Color(0xFFFF8F8F), fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            Text(
                                "Visual demonstration mode. Say \"NOVEX ACTIVATE CODE BLACK\" or use the trigger below. Tap the top-right corner exactly 4 times within 3 seconds to deactivate.",
                                color = Color(0xFFFFD8D8),
                                fontSize = 12.sp
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Button(
                            onClick = {
                                onClose()
                                onTriggerCodeBlack()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6B0B0B), contentColor = Color(0xFFFFB4B4)),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text("ACTIVATE CODE BLACK (DEMO)", fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionChipRow(
    options: List<Pair<String, String>>,
    selected: String,
    palette: HudPalette,
    onSelect: (String) -> Unit
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            val isSelected = selected == value
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSelected) palette.primary.copy(alpha = 0.24f) else palette.primary.copy(alpha = 0.05f))
                    .border(1.dp, if (isSelected) palette.bright else palette.primary.copy(alpha = 0.30f), RoundedCornerShape(8.dp))
                    .clickable { onSelect(value) },
                contentAlignment = Alignment.Center
            ) {
                Text(label, color = if (isSelected) palette.bright else palette.text, fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    palette: HudPalette,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = palette.dim, fontFamily = JetBrainsMonoFontFamily, fontSize = 9.5.sp)
            Text(valueText, color = palette.bright, fontFamily = JetBrainsMonoFontFamily, fontSize = 10.sp)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = palette.bright,
                activeTrackColor = palette.primary,
                inactiveTrackColor = palette.primary.copy(alpha = 0.2f)
            )
        )
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    checked: Boolean,
    palette: HudPalette,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(palette.primary.copy(alpha = 0.05f))
            .border(1.dp, palette.primary.copy(alpha = 0.24f), RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = palette.text, fontFamily = JetBrainsMonoFontFamily, fontSize = 10.5.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.bright,
                checkedTrackColor = palette.primary.copy(alpha = 0.55f)
            )
        )
    }
}
