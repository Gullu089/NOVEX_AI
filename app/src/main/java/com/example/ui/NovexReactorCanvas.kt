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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.NovexVoiceState
import com.example.ui.theme.JetBrainsMonoFontFamily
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
    val deep: Color,
    val dim: Color,
    val surface: Color,
    val text: Color
)

fun paletteForTheme(themeKey: String): HudPalette = when (themeKey) {
    "solar_gold" -> HudPalette(
        primary = Color(0xFFFFBF00),
        bright = Color(0xFFFFF0A8),
        deep = Color(0xFFFF8C00),
        dim = Color(0xFFC9A64C),
        surface = Color(0xCC141002),
        text = Color(0xFFFFF8DC)
    )
    "ember_deep" -> HudPalette(
        primary = Color(0xFFFF6A1A),
        bright = Color(0xFFFFB070),
        deep = Color(0xFFE03400),
        dim = Color(0xFFC97855),
        surface = Color(0xCC160802),
        text = Color(0xFFFFEAE0)
    )
    else -> HudPalette(
        primary = Color(0xFFFF9500),
        bright = Color(0xFFFFD06B),
        deep = Color(0xFFFF5500),
        dim = Color(0xFFC99755),
        surface = Color(0xCC140B02),
        text = Color(0xFFFFF0D1)
    )
}

@Composable
fun NovexReactorCore(
    poweredOn: Boolean,
    voiceState: NovexVoiceState,
    audioLevel: Float,
    codeBlackActive: Boolean,
    palette: HudPalette,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "reactor")
    val spinSlow by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(26000, easing = LinearEasing), RepeatMode.Restart),
        label = "spinSlow"
    )
    val spinMed by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(11000, easing = LinearEasing), RepeatMode.Restart),
        label = "spinMed"
    )
    val spinFast by transition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(6500, easing = LinearEasing), RepeatMode.Restart),
        label = "spinFast"
    )
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Reverse),
        label = "pulse"
    )

    val mainColor = if (codeBlackActive) Color(0xFFFF2424) else palette.primary
    val brightColor = if (codeBlackActive) Color(0xFFFF9E9E) else palette.bright

    val speedFactor = when (voiceState) {
        NovexVoiceState.PROCESSING -> 2.1f
        NovexVoiceState.SPEAKING -> 1.5f
        NovexVoiceState.LISTENING -> 1.25f
        else -> if (poweredOn) 1f else 0.65f
    }

    val particles = remember {
        List(34) { idx ->
            Triple(
                (idx * 360f / 34f),
                0.46f + ((idx * 17) % 100) / 190f,
                1.4f + (idx % 3) * 0.9f
            )
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val center = Offset(cx, cy)
            val baseR = min(size.width, size.height) * 0.44f
            if (baseR <= 4f) return@Canvas

            val auraAlpha = if (poweredOn) 0.24f + audioLevel * 0.16f + pulse * 0.05f else 0.12f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(mainColor.copy(alpha = auraAlpha), mainColor.copy(alpha = auraAlpha * 0.28f), Color.Transparent),
                    center = center,
                    radius = baseR * 1.15f
                ),
                radius = baseR * 1.15f,
                center = center
            )

            // Radar sweep cone
            rotate(degrees = spinMed * speedFactor, pivot = center) {
                drawArc(
                    brush = Brush.sweepGradient(
                        0f to Color.Transparent,
                        0.08f to mainColor.copy(alpha = if (poweredOn) 0.24f else 0.09f),
                        0.09f to Color.Transparent,
                        center = center
                    ),
                    startAngle = -24f,
                    sweepAngle = 24f,
                    useCenter = true,
                    topLeft = Offset(cx - baseR * 0.96f, cy - baseR * 0.96f),
                    size = Size(baseR * 1.92f, baseR * 1.92f)
                )
            }

            // Degree reticle ticks
            rotate(degrees = spinSlow * 0.45f, pivot = center) {
                val ticks = 60
                for (i in 0 until ticks) {
                    val rad = (i * (2.0 * PI) / ticks)
                    val major = i % 5 == 0
                    val r1 = baseR * (if (major) 0.90f else 0.94f)
                    val r2 = baseR * 1.0f
                    drawLine(
                        color = mainColor.copy(alpha = if (major) 0.72f else 0.26f),
                        start = Offset(cx + (cos(rad) * r1).toFloat(), cy + (sin(rad) * r1).toFloat()),
                        end = Offset(cx + (cos(rad) * r2).toFloat(), cy + (sin(rad) * r2).toFloat()),
                        strokeWidth = if (major) 3f else 1.5f
                    )
                }
            }

            fun drawSegmentedRing(rFactor: Float, stroke: Float, segs: Int, gapDeg: Float, angle: Float, alpha: Float) {
                val r = baseR * rFactor
                val step = 360f / segs
                rotate(degrees = angle, pivot = center) {
                    for (i in 0 until segs) {
                        drawArc(
                            color = mainColor.copy(alpha = alpha),
                            startAngle = i * step + gapDeg * 0.5f,
                            sweepAngle = step - gapDeg,
                            useCenter = false,
                            topLeft = Offset(cx - r, cy - r),
                            size = Size(r * 2f, r * 2f),
                            style = Stroke(width = stroke, cap = StrokeCap.Butt)
                        )
                    }
                }
            }

            drawSegmentedRing(0.84f, 6f, 4, 22f, -spinMed * 0.65f * speedFactor, if (poweredOn) 0.80f else 0.36f)
            drawSegmentedRing(0.75f, 2.5f, 12, 12f, spinMed * speedFactor, if (poweredOn) 0.52f else 0.25f)
            drawSegmentedRing(0.64f, 10f, 3, 28f, spinFast * speedFactor, if (poweredOn) 0.86f else 0.42f)
            drawSegmentedRing(0.54f, 2.2f, 24, 7f, spinSlow * speedFactor, if (poweredOn) 0.48f else 0.22f)

            // Energy core pulse ring
            val coreBoost = when (voiceState) {
                NovexVoiceState.SPEAKING -> pulse * 0.055f + 0.02f
                NovexVoiceState.LISTENING -> audioLevel * 0.09f
                else -> if (poweredOn) pulse * 0.018f else 0f
            }
            val coreR = baseR * (0.45f + coreBoost)
            drawCircle(
                color = mainColor.copy(alpha = if (poweredOn) 0.28f else 0.14f),
                radius = coreR,
                center = center,
                style = Stroke(width = if (poweredOn) 14f else 8f)
            )
            drawCircle(
                color = brightColor.copy(alpha = if (poweredOn) 0.94f else 0.52f),
                radius = coreR,
                center = center,
                style = Stroke(width = if (poweredOn) 4.2f else 2.5f)
            )

            // Crosshair laser lines
            val laserColor = mainColor.copy(alpha = if (poweredOn) 0.30f else 0.14f)
            drawLine(laserColor, Offset(cx - baseR * 1.12f, cy), Offset(cx - coreR * 1.08f, cy), 1.6f)
            drawLine(laserColor, Offset(cx + coreR * 1.08f, cy), Offset(cx + baseR * 1.12f, cy), 1.6f)
            drawLine(laserColor, Offset(cx, cy - baseR * 1.12f), Offset(cx, cy - coreR * 1.08f), 1.6f)
            drawLine(laserColor, Offset(cx, cy + coreR * 1.08f), Offset(cx, cy + baseR * 1.12f), 1.6f)

            // Orbiting particles
            for ((idx, p) in particles.withIndex()) {
                val dir = if (idx % 2 == 0) 1f else -1f
                val rad = ((p.first + spinSlow * dir * 0.6f) * PI / 180.0)
                val pr = baseR * (p.second + 0.02f * sin(rad * 3.0).toFloat())
                drawCircle(
                    color = brightColor.copy(alpha = if (poweredOn) 0.65f else 0.32f),
                    radius = p.third * 1.4f,
                    center = Offset(cx + (cos(rad) * pr).toFloat(), cy + (sin(rad) * pr).toFloat())
                )
            }

            // Live circular equalizer spikes
            if (voiceState == NovexVoiceState.LISTENING || voiceState == NovexVoiceState.SPEAKING) {
                val spikes = 32
                for (i in 0 until spikes) {
                    val rad = (i * (2.0 * PI) / spikes) + (spinMed * PI / 180.0) * 0.3
                    val amp = if (voiceState == NovexVoiceState.SPEAKING) {
                        10f + abs(sin(pulse * 6.0 + i * 0.7)).toFloat() * 18f
                    } else {
                        5f + audioLevel * 28f * abs(sin(i * 1.3 + pulse * 5.0)).toFloat()
                    }
                    val rIn = baseR * 0.49f
                    val rOut = rIn + amp
                    drawLine(
                        color = brightColor.copy(alpha = 0.80f),
                        start = Offset(cx + (cos(rad) * rIn).toFloat(), cy + (sin(rad) * rIn).toFloat()),
                        end = Offset(cx + (cos(rad) * rOut).toFloat(), cy + (sin(rad) * rOut).toFloat()),
                        strokeWidth = 2.6f,
                        cap = StrokeCap.Round
                    )
                }
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "NOVEX",
                color = brightColor,
                fontFamily = OrbitronFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 26.sp,
                letterSpacing = 5.sp
            )
            Text(
                text = when {
                    codeBlackActive -> "ALERT MODE"
                    poweredOn -> voiceState.name
                    else -> "NEURAL CORE"
                },
                color = mainColor,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 9.sp,
                letterSpacing = 2.4.sp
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

    val amberMatrix = remember {
        ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    0.85f, 0.25f, 0.0f, 0f, 18f,
                    0.42f, 0.22f, 0.0f, 0f, 8f,
                    0.05f, 0.05f, 0.0f, 0f, 0f,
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
                text = "SAT // MAP",
                color = palette.dim,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 9.sp,
                letterSpacing = 1.2.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MapZoomChip("+") { zoom = (zoom + 1).coerceAtMost(18) }
                MapZoomChip("−") { zoom = (zoom - 1).coerceAtLeast(4) }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(Color(0xFF0A0501))
                .border(1.dp, palette.primary.copy(alpha = 0.26f), RoundedCornerShape(7.dp))
                .clickable(onClick = onOpenMaps)
                .testTag("mini_map_box")
        ) {
            tileBitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "GPS map preview",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    colorFilter = amberMatrix
                )
            }

            // Crisp tactical grid & center reticle
            Canvas(modifier = Modifier.fillMaxSize()) {
                val grid = palette.primary.copy(alpha = 0.18f)
                val step = 18.dp.toPx()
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
                drawCircle(palette.bright, radius = 8.dp.toPx(), center = c, style = Stroke(2f))
                drawCircle(Color.White, radius = 2.dp.toPx(), center = c)
            }

            Text(
                text = if (weather.available) {
                    String.format(Locale.US, "%.3f, %.3f", weather.latitude, weather.longitude)
                } else "0.00, 0.00",
                color = palette.bright,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 8.sp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(3.dp)
                    .background(Color(0xAA000000), RoundedCornerShape(3.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
    }
}

@Composable
private fun MapZoomChip(symbol: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(width = 24.dp, height = 22.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0x22FF9500))
            .border(1.dp, Color(0x66FF9500), RoundedCornerShape(4.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = symbol,
            color = Color(0xFFFFD06B),
            fontFamily = JetBrainsMonoFontFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
