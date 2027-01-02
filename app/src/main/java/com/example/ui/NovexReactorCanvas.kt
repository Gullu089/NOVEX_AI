package com.example.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.NovexVoiceState
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NovexBlue
import com.example.ui.theme.NovexCyan
import com.example.ui.theme.NovexCyanBright
import com.example.ui.theme.NovexCyanDeep
import com.example.ui.theme.NovexOfflineRed
import com.example.ui.theme.NovexOfflineRedDim
import com.example.ui.theme.NovexPurple
import com.example.ui.theme.NovexPurpleBright
import com.example.ui.theme.NovexPurpleDeep
import com.example.ui.theme.OrbitronFontFamily
import com.example.util.WeatherLocationSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

data class HudPalette(
    val primary: Color,
    val bright: Color,
    val secondary: Color,
    val deep: Color,
    val dim: Color,
    val surface: Color,
    val text: Color,
    val offline: Color
)

fun paletteForTheme(themeKey: String): HudPalette = when (themeKey) {
    "purple_pulse" -> HudPalette(
        primary = NovexPurple,
        bright = NovexPurpleBright,
        secondary = NovexCyan,
        deep = NovexPurpleDeep,
        dim = Color(0xFFA78BFA),
        surface = Color(0xCC0B0618),
        text = Color(0xFFF3ECFF),
        offline = NovexOfflineRed
    )
    "quantum_blue" -> HudPalette(
        primary = Color(0xFF38BDF8),
        bright = Color(0xFFBAE6FD),
        secondary = Color(0xFF818CF8),
        deep = Color(0xFF0369A1),
        dim = Color(0xFF7DD3FC),
        surface = Color(0xCC040B1A),
        text = Color(0xFFE0F2FE),
        offline = NovexOfflineRed
    )
    else -> HudPalette(
        primary = NovexCyan,
        bright = NovexCyanBright,
        secondary = NovexPurple,
        deep = NovexCyanDeep,
        dim = Color(0xFF7DA8BC),
        surface = Color(0xCC060D1A),
        text = Color(0xFFE6FAFF),
        offline = NovexOfflineRed
    )
}

/**
 * 5 canonical holographic states driven strictly by live engine events:
 *  - OFFLINE:   Dim red core and disconnected status
 *  - IDLE:      Slow rotating cyan holographic core
 *  - LISTENING: Cyan pulsing energy and live audio waveform
 *  - THINKING:  Faster orbital rings with purple energy
 *  - SPEAKING:  Pulsating cyan/purple core synced with audio amplitude
 */
enum class CoreVisualState(val label: String) {
    OFFLINE("OFFLINE"),
    IDLE("IDLE"),
    LISTENING("LISTENING"),
    THINKING("THINKING"),
    SPEAKING("SPEAKING")
}

fun resolveCoreVisualState(
    poweredOn: Boolean,
    voiceState: NovexVoiceState,
    codeBlackActive: Boolean
): CoreVisualState {
    if (codeBlackActive) return CoreVisualState.OFFLINE
    if (!poweredOn) return CoreVisualState.OFFLINE
    return when (voiceState) {
        NovexVoiceState.LISTENING -> CoreVisualState.LISTENING
        NovexVoiceState.PROCESSING -> CoreVisualState.THINKING
        NovexVoiceState.SPEAKING -> CoreVisualState.SPEAKING
        NovexVoiceState.INITIALIZING -> CoreVisualState.IDLE
        NovexVoiceState.OFFLINE -> CoreVisualState.OFFLINE
        NovexVoiceState.CODE_BLACK -> CoreVisualState.OFFLINE
    }
}

private data class Vec3(val x: Float, val y: Float, val z: Float)

private fun rotate3D(p: Vec3, ax: Float, ay: Float, az: Float): Vec3 {
    // Rotate X
    val cosX = cos(ax)
    val sinX = sin(ax)
    val y1 = p.y * cosX - p.z * sinX
    val z1 = p.y * sinX + p.z * cosX
    // Rotate Y
    val cosY = cos(ay)
    val sinY = sin(ay)
    val x2 = p.x * cosY + z1 * sinY
    val z2 = -p.x * sinY + z1 * cosY
    // Rotate Z
    val cosZ = cos(az)
    val sinZ = sin(az)
    val x3 = x2 * cosZ - y1 * sinZ
    val y3 = x2 * sinZ + y1 * cosZ
    return Vec3(x3, y3, z2)
}

private data class OrbitParticle(
    val radiusFactor: Float,
    val inclination: Float,
    val azimuthOffset: Float,
    val speed: Float,
    val size: Float,
    val isSecondary: Boolean
)

/**
 * Pure native GPU 3D-projected holographic energy sphere with geodesic wireframe,
 * depth-sorted energy nodes, 4 tilted multi-axis orbital rings, glowing particles,
 * and audio-reactive filaments. Zero WebView / Chromium crash risk.
 */
@Composable
fun NovexReactorCore(
    poweredOn: Boolean,
    voiceState: NovexVoiceState,
    audioLevel: Float,
    codeBlackActive: Boolean,
    palette: HudPalette,
    reducedMotion: Boolean = false,
    modifier: Modifier = Modifier
) {
    val visualState = resolveCoreVisualState(poweredOn, voiceState, codeBlackActive)

    val phase: Float
    val fastPulse: Float
    if (reducedMotion) {
        phase = 0.4f
        fastPulse = 0.5f
    } else {
        val transition = rememberInfiniteTransition(label = "holoCore")
        val animatedPhase by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(18000, easing = LinearEasing), RepeatMode.Restart),
            label = "phase"
        )
        val animatedPulse by transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
            label = "fastPulse"
        )
        phase = animatedPhase
        fastPulse = animatedPulse
    }

    val speedMul = when (visualState) {
        CoreVisualState.THINKING -> 2.8f
        CoreVisualState.SPEAKING -> 1.85f
        CoreVisualState.LISTENING -> 1.35f
        CoreVisualState.IDLE -> 0.85f
        CoreVisualState.OFFLINE -> 0.35f
    }

    val primaryColor = when {
        codeBlackActive -> Color(0xFFFF2436)
        visualState == CoreVisualState.OFFLINE -> NovexOfflineRed.copy(alpha = 0.78f)
        visualState == CoreVisualState.THINKING -> palette.secondary
        visualState == CoreVisualState.SPEAKING -> lerp(palette.primary, palette.secondary, 0.35f + fastPulse * 0.4f)
        else -> palette.primary
    }

    val secondaryColor = when {
        codeBlackActive -> Color(0xFFFF7A7A)
        visualState == CoreVisualState.OFFLINE -> NovexOfflineRedDim
        visualState == CoreVisualState.THINKING -> palette.primary
        visualState == CoreVisualState.SPEAKING -> palette.secondary
        else -> palette.secondary
    }

    val brightColor = when {
        codeBlackActive -> Color(0xFFFFB3B8)
        visualState == CoreVisualState.OFFLINE -> Color(0xFFFF6B7A).copy(alpha = 0.7f)
        visualState == CoreVisualState.THINKING -> NovexPurpleBright
        else -> palette.bright
    }

    // Precompute geodesic sphere points (Fibonacci sphere for uniform holographic energy nodes)
    val sphereNodes = remember {
        val count = 88
        val golden = PI * (3.0 - kotlin.math.sqrt(5.0))
        List(count) { i ->
            val y = 1f - (i / (count - 1f)) * 2f
            val r = kotlin.math.sqrt((1f - y * y).coerceAtLeast(0f))
            val theta = (golden * i).toFloat()
            Vec3(cos(theta) * r, y, sin(theta) * r)
        }
    }

    // Precompute orbital particles
    val particles = remember {
        List(48) { idx ->
            OrbitParticle(
                radiusFactor = 0.62f + ((idx * 23) % 100) / 170f,
                inclination = ((idx * 37) % 180) * (PI / 180.0).toFloat() - (PI / 2f).toFloat(),
                azimuthOffset = (idx * 2.39996f),
                speed = (0.45f + (idx % 5) * 0.2f) * (if (idx % 2 == 0) 1f else -1f),
                size = 1.4f + (idx % 4) * 0.75f,
                isSecondary = idx % 3 == 0
            )
        }
    }

    // Reusable paths to avoid allocations
    val path = remember { Path() }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val center = Offset(cx, cy)
            val maxR = min(size.width, size.height) * 0.45f
            if (maxR <= 6f) return@Canvas

            val liveAmp = when (visualState) {
                CoreVisualState.SPEAKING -> audioLevel.coerceIn(0f, 1f)
                CoreVisualState.LISTENING -> audioLevel.coerceIn(0f, 1f)
                CoreVisualState.THINKING -> if (reducedMotion) 0.25f else 0.24f + fastPulse * 0.22f
                CoreVisualState.IDLE -> if (reducedMotion) 0.05f else 0.06f + fastPulse * 0.06f
                CoreVisualState.OFFLINE -> 0f
            }

            val sphereR = maxR * (0.50f + liveAmp * 0.11f)
            val fov = maxR * 3.1f
            val t = phase * speedMul

            fun project(p: Vec3): Pair<Offset, Float> {
                val zDist = fov + p.z * maxR
                val scale = (fov / zDist).coerceIn(0.45f, 1.8f)
                return Offset(cx + p.x * scale, cy + p.y * scale) to scale
            }

            // 1. Deep volumetric halo bloom (layered cyan + electric blue + purple)
            val haloAlpha = if (visualState == CoreVisualState.OFFLINE) 0.14f else (0.28f + liveAmp * 0.26f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = haloAlpha),
                        NovexBlue.copy(alpha = if (visualState == CoreVisualState.OFFLINE) 0.05f else haloAlpha * 0.48f),
                        secondaryColor.copy(alpha = haloAlpha * 0.36f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = maxR * 1.24f
                ),
                radius = maxR * 1.24f,
                center = center
            )

            // 1b. Subtle animated radial light rays emanating behind the sphere
            if (visualState != CoreVisualState.OFFLINE) {
                val bgRays = 18
                val rayLen = maxR * (0.95f + liveAmp * 0.18f)
                for (i in 0 until bgRays) {
                    val ang = (i * 2.0 * PI / bgRays) + t * 0.09
                    val rayAlpha = (0.045f + liveAmp * 0.08f) * (if (i % 2 == 0) 1f else 0.55f)
                    val rayColor = when {
                        i % 3 == 0 -> secondaryColor
                        i % 2 == 0 -> primaryColor
                        else -> NovexBlue
                    }
                    drawLine(
                        color = rayColor.copy(alpha = rayAlpha),
                        start = Offset(cx + (cos(ang) * sphereR * 0.55f).toFloat(), cy + (sin(ang) * sphereR * 0.55f).toFloat()),
                        end = Offset(cx + (cos(ang) * rayLen).toFloat(), cy + (sin(ang) * rayLen).toFloat()),
                        strokeWidth = 2.6f,
                        cap = StrokeCap.Round
                    )
                }
            }

            // 2. Subtle outer holographic calibration ring with degree ticks
            val outerR = maxR * 0.99f
            drawCircle(
                color = primaryColor.copy(alpha = if (visualState == CoreVisualState.OFFLINE) 0.12f else 0.24f),
                radius = outerR,
                center = center,
                style = Stroke(width = 1.2f)
            )
            val tickCount = 72
            for (i in 0 until tickCount) {
                val ang = (i * 2.0 * PI / tickCount) + t * 0.12
                val major = i % 6 == 0
                val r1 = outerR * (if (major) 0.92f else 0.96f)
                val r2 = outerR
                val tickCol = if (i % 12 == 0) secondaryColor else primaryColor
                drawLine(
                    color = tickCol.copy(
                        alpha = if (visualState == CoreVisualState.OFFLINE) 0.14f else if (major) 0.65f else 0.22f
                    ),
                    start = Offset(cx + (cos(ang) * r1).toFloat(), cy + (sin(ang) * r1).toFloat()),
                    end = Offset(cx + (cos(ang) * r2).toFloat(), cy + (sin(ang) * r2).toFloat()),
                    strokeWidth = if (major) 2.2f else 1.1f
                )
            }

            // 3. Helper to draw a tilted 3D orbital ring with depth-graded front/back opacity
            fun drawOrbitalRing(
                radius: Float,
                tiltX: Float,
                tiltY: Float,
                spinZ: Float,
                ringColor: Color,
                strokeW: Float,
                dashed: Boolean = false
            ) {
                val segs = 64
                for (i in 0 until segs) {
                    if (dashed && (i / 3) % 2 == 1) continue
                    val a1 = (i * 2.0 * PI / segs).toFloat()
                    val a2 = ((i + 1) * 2.0 * PI / segs).toFloat()
                    val p1 = rotate3D(Vec3(cos(a1) * radius, sin(a1) * radius, 0f), tiltX, tiltY, spinZ)
                    val p2 = rotate3D(Vec3(cos(a2) * radius, sin(a2) * radius, 0f), tiltX, tiltY, spinZ)
                    val (o1, _) = project(p1)
                    val (o2, _) = project(p2)
                    val depthAlpha = ((p1.z / radius) * 0.5f + 0.5f).coerceIn(0.18f, 1f)
                    drawLine(
                        color = ringColor.copy(alpha = depthAlpha * (if (visualState == CoreVisualState.OFFLINE) 0.34f else 0.85f)),
                        start = o1,
                        end = o2,
                        strokeWidth = strokeW * (0.55f + depthAlpha * 0.65f),
                        cap = StrokeCap.Round
                    )
                }
            }

            // 4 multi-axis rotating orbital rings
            drawOrbitalRing(maxR * 0.88f, 1.18f, 0.32f + t * 0.14f, t * 0.45f, primaryColor, 2.6f, dashed = true)
            drawOrbitalRing(maxR * 0.80f, -0.92f + t * 0.1f, 0.65f, -t * 0.72f, secondaryColor, 2.2f, dashed = false)
            drawOrbitalRing(maxR * 0.70f, 0.48f, -1.05f + t * 0.22f, t * 0.95f, brightColor, 1.7f, dashed = true)
            drawOrbitalRing(maxR * 0.61f, 1.38f, -0.45f, -t * 1.1f, primaryColor.copy(alpha = 0.85f), 1.4f, dashed = false)

            // 4. Central 3D holographic wireframe energy sphere (latitudes & longitudes)
            val rotX = 0.36f + sin(t * 0.42f) * 0.22f
            val rotY = t * 0.62f

            // Latitudes
            val latCount = 7
            val segs = 36
            for (li in 1 until latCount) {
                val phi = (-PI / 2.0 + PI * li / latCount).toFloat()
                val ringY = sin(phi) * sphereR
                val ringR = cos(phi) * sphereR
                path.reset()
                for (si in 0..segs) {
                    val theta = (si * 2.0 * PI / segs).toFloat()
                    val v = rotate3D(Vec3(cos(theta) * ringR, ringY, sin(theta) * ringR), rotX, rotY, 0f)
                    val (pt, _) = project(v)
                    if (si == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                }
                val latAlpha = if (visualState == CoreVisualState.OFFLINE) 0.18f else 0.36f + liveAmp * 0.25f
                drawPath(path, color = primaryColor.copy(alpha = latAlpha), style = Stroke(width = 1.2f))
            }

            // Longitudes
            val lonCount = 8
            for (li in 0 until lonCount) {
                val theta = (li * PI / lonCount).toFloat()
                path.reset()
                for (si in 0..segs) {
                    val phi = (si * 2.0 * PI / segs).toFloat()
                    val x = cos(phi) * cos(theta) * sphereR
                    val y = sin(phi) * sphereR
                    val z = cos(phi) * sin(theta) * sphereR
                    val v = rotate3D(Vec3(x, y, z), rotX, rotY, 0f)
                    val (pt, _) = project(v)
                    if (si == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                }
                val lonColor = if (li % 2 == 0) primaryColor else secondaryColor
                val lonAlpha = if (visualState == CoreVisualState.OFFLINE) 0.15f else 0.32f + liveAmp * 0.22f
                drawPath(path, color = lonColor.copy(alpha = lonAlpha), style = Stroke(width = 1.15f))
            }

            // 5. Inner glowing plasma energy core
            val innerR = sphereR * (0.48f + liveAmp * 0.18f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (visualState == CoreVisualState.OFFLINE) 0.22f else 0.65f + liveAmp * 0.25f),
                        brightColor.copy(alpha = if (visualState == CoreVisualState.OFFLINE) 0.28f else 0.62f),
                        primaryColor.copy(alpha = if (visualState == CoreVisualState.OFFLINE) 0.14f else 0.32f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = innerR * 1.65f
                ),
                radius = innerR * 1.65f,
                center = center
            )

            // 6. Depth-graded geodesic energy nodes around the sphere surface
            for ((idx, node) in sphereNodes.withIndex()) {
                val wobble = if (visualState == CoreVisualState.SPEAKING || visualState == CoreVisualState.LISTENING) {
                    1f + sin(t * 5.2f + idx * 0.85f) * (0.04f + liveAmp * 0.12f)
                } else 1f
                val scaled = Vec3(node.x * sphereR * wobble, node.y * sphereR * wobble, node.z * sphereR * wobble)
                val v = rotate3D(scaled, rotX, rotY, t * 0.08f)
                val (pt, sc) = project(v)
                val depth = ((v.z / sphereR) * 0.5f + 0.5f).coerceIn(0.15f, 1f)
                val nodeColor = if (idx % 4 == 0) secondaryColor else brightColor
                val nodeAlpha = depth * (if (visualState == CoreVisualState.OFFLINE) 0.32f else 0.78f + liveAmp * 0.2f)
                drawCircle(
                    color = nodeColor.copy(alpha = nodeAlpha.coerceAtMost(1f)),
                    radius = (1.5f + depth * 2.1f + liveAmp * 1.2f) * sc * 0.9f,
                    center = pt
                )
            }

            // 7. Audio-reactive energy filaments (active during LISTENING, THINKING, SPEAKING)
            if (visualState == CoreVisualState.LISTENING ||
                visualState == CoreVisualState.SPEAKING ||
                visualState == CoreVisualState.THINKING
            ) {
                val rays = 36
                for (i in 0 until rays) {
                    val ang = (i * 2.0 * PI / rays) + t * 0.45
                    val wave = abs(sin(i * 1.45 + t * (if (visualState == CoreVisualState.THINKING) 5.5f else 4.2f))).toFloat()
                    val len = 6f + wave * (14f + liveAmp * 26f)
                    val rStart = sphereR * 1.04f
                    val rEnd = rStart + len
                    val rayCol = if (visualState == CoreVisualState.THINKING) {
                        if (i % 2 == 0) palette.secondary else NovexPurpleBright
                    } else if (i % 3 == 0) {
                        secondaryColor
                    } else {
                        brightColor
                    }
                    drawLine(
                        color = rayCol.copy(alpha = 0.45f + wave * 0.4f),
                        start = Offset(cx + (cos(ang) * rStart).toFloat(), cy + (sin(ang) * rStart).toFloat()),
                        end = Offset(cx + (cos(ang) * rEnd).toFloat(), cy + (sin(ang) * rEnd).toFloat()),
                        strokeWidth = 2.1f,
                        cap = StrokeCap.Round
                    )
                }
            }

            // 8. 3D orbiting particle cloud
            for (p in particles) {
                val pr = maxR * p.radiusFactor
                val a = p.azimuthOffset + t * p.speed * 0.55f
                val v = rotate3D(
                    Vec3(cos(a) * pr, sin(a) * pr * 0.65f, sin(a) * pr),
                    p.inclination,
                    t * 0.22f,
                    0f
                )
                val (pt, sc) = project(v)
                val depth = ((v.z / pr) * 0.5f + 0.5f).coerceIn(0.18f, 1f)
                val pCol = if (p.isSecondary) secondaryColor else brightColor
                drawCircle(
                    color = pCol.copy(alpha = depth * (if (visualState == CoreVisualState.OFFLINE) 0.26f else 0.72f)),
                    radius = p.size * sc * 0.85f,
                    center = pt
                )
            }
        }

        // Floating crisp typography inside core center
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "NOVEX",
                color = if (visualState == CoreVisualState.OFFLINE) Color(0xFFFF8F9B) else Color.White,
                fontFamily = OrbitronFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
                letterSpacing = 5.sp
            )
            Text(
                text = when {
                    codeBlackActive -> "CODE BLACK"
                    visualState == CoreVisualState.OFFLINE -> "DISCONNECTED"
                    else -> visualState.label
                },
                color = brightColor,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp,
                letterSpacing = 2.2.sp
            )
        }
    }
}

private val tileHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()
}

@Composable
fun NovexMiniMapCard(
    weather: WeatherLocationSnapshot,
    palette: HudPalette,
    onOpenMaps: () -> Unit,
    modifier: Modifier = Modifier
) {
    var zoom by remember { mutableIntStateOf(13) }
    var tileBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(weather.available, weather.latitude, weather.longitude, zoom) {
        if (!weather.available || (weather.latitude == 0.0 && weather.longitude == 0.0)) {
            tileBitmap = null
            return@LaunchedEffect
        }
        val lat = weather.latitude
        val lon = weather.longitude
        val z = zoom
        tileBitmap = withContext(Dispatchers.IO) {
            runCatching {
                val n = Math.pow(2.0, z.toDouble())
                val x = floor(((lon + 180.0) / 360.0) * n).toInt()
                val latRad = Math.toRadians(lat)
                val y = floor(((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0) * n).toInt()
                val url = "https://tile.openstreetmap.org/$z/$x/$y.png"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "NOVEX-Android/1.0")
                    .build()
                tileHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val bytes = resp.body?.bytes() ?: return@runCatching null
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }.getOrNull()
        }
    }

    // Neon cyan holographic map tint matrix
    val cyanMatrix = remember {
        ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    0.08f, 0.14f, 0.25f, 0f, 6f,
                    0.22f, 0.56f, 0.42f, 0f, 16f,
                    0.35f, 0.65f, 0.85f, 0f, 24f,
                    0f, 0f, 0f, 0.72f, 0f
                )
            )
        )
    }

    Column(
        modifier = modifier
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
            Text(
                text = "GPS // MAP",
                color = palette.dim,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 8.5.sp,
                letterSpacing = 1.2.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MapZoomChip("+", palette) { zoom = (zoom + 1).coerceAtMost(18) }
                MapZoomChip("−", palette) { zoom = (zoom - 1).coerceAtLeast(4) }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(Color(0xFF040914))
                .border(1.dp, palette.primary.copy(alpha = 0.28f), RoundedCornerShape(7.dp))
                .clickable(onClick = onOpenMaps)
                .testTag("mini_map_box")
        ) {
            tileBitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "GPS map preview",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    colorFilter = cyanMatrix
                )
            }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val grid = palette.primary.copy(alpha = 0.16f)
                val step = 16.dp.toPx()
                var gx = step
                while (gx < size.width) {
                    drawLine(grid, Offset(gx, 0f), Offset(gx, size.height), 1f)
                    gx += step
                }
                var gy = step
                while (gy < size.height) {
                    drawLine(grid, Offset(0f, gy), Offset(size.width, gy), 1f)
                    gy += step
                }
                val c = Offset(size.width / 2f, size.height / 2f)
                drawCircle(palette.primary, radius = 7.dp.toPx(), center = c, style = Stroke(2f))
                drawCircle(palette.secondary, radius = 3.dp.toPx(), center = c, style = Stroke(1.4f))
                drawCircle(Color.White, radius = 1.6.dp.toPx(), center = c)
            }

            Text(
                text = if (weather.available) {
                    String.format(Locale.US, "%.2f, %.2f", weather.latitude, weather.longitude)
                } else "TAP FOR GPS",
                color = palette.bright,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 7.5.sp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(3.dp)
                    .background(Color(0xB002050B), RoundedCornerShape(3.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
    }
}

@Composable
private fun MapZoomChip(symbol: String, palette: HudPalette, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(width = 24.dp, height = 22.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(palette.primary.copy(alpha = 0.14f))
            .border(1.dp, palette.primary.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = symbol,
            color = palette.bright,
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
