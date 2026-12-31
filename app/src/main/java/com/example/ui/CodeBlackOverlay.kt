package com.example.ui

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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OrbitronFontFamily
import kotlin.math.min

/**
 * Full-screen crimson Code Black demonstration screen.
 * Deactivation strictly requires 4 taps inside the top-right corner within 3 seconds.
 */
@Composable
fun CodeBlackOverlay(
    tapCount: Int,
    onCornerTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "codeBlack")
    val pulse by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(950, easing = LinearEasing), RepeatMode.Reverse),
        label = "cbPulse"
    )
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
        label = "cbSpin"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF070000))
            .testTag("code_black_overlay")
    ) {
        // Animated crimson pulsing background and warning rings
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseR = min(size.width, size.height) * 0.44f

            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFFBD0000).copy(alpha = 0.45f * pulse), Color(0xFF0C0000)),
                    center = center,
                    radius = size.maxDimension * 0.72f
                )
            )

            rotate(degrees = spin, pivot = center) {
                for (i in 0 until 12) {
                    drawArc(
                        color = Color(0xFFFF2424).copy(alpha = 0.55f),
                        startAngle = i * 30f,
                        sweepAngle = 16f,
                        useCenter = false,
                        topLeft = Offset(center.x - baseR * 0.92f, center.y - baseR * 0.92f),
                        size = Size(baseR * 1.84f, baseR * 1.84f),
                        style = Stroke(width = 5f)
                    )
                }
            }

            rotate(degrees = -spin * 1.35f, pivot = center) {
                drawArc(
                    color = Color(0xFFFF3B3B).copy(alpha = 0.75f),
                    startAngle = 0f,
                    sweepAngle = 95f,
                    useCenter = false,
                    topLeft = Offset(center.x - baseR * 1.12f, center.y - baseR * 1.12f),
                    size = Size(baseR * 2.24f, baseR * 2.24f),
                    style = Stroke(width = 7f)
                )
                drawArc(
                    color = Color(0xFFFF3B3B).copy(alpha = 0.75f),
                    startAngle = 180f,
                    sweepAngle = 95f,
                    useCenter = false,
                    topLeft = Offset(center.x - baseR * 1.12f, center.y - baseR * 1.12f),
                    size = Size(baseR * 2.24f, baseR * 2.24f),
                    style = Stroke(width = 7f)
                )
            }

            drawCircle(
                color = Color(0xFFFF1E1E).copy(alpha = (1f - pulse) * 0.6f),
                radius = baseR * (0.85f + pulse * 0.55f),
                center = center,
                style = Stroke(width = 4f)
            )
        }

        // Exact top-right 4-tap deactivation corner zone
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .size(112.dp)
                .clickable(onClick = onCornerTap)
                .testTag("code_black_exit_corner"),
            contentAlignment = Alignment.TopEnd
        ) {
            Row(
                modifier = Modifier
                    .padding(12.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0x88200000))
                    .border(1.dp, Color(0x66FF3B3B), RoundedCornerShape(999.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                for (i in 1..4) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (i <= tapCount) Color(0xFFFF2B2B) else Color(0x44FF5555))
                    )
                }
            }
        }

        // Center alert stack
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Canvas(modifier = Modifier.size(112.dp)) {
                val path = Path().apply {
                    moveTo(size.width / 2f, size.height * 0.08f)
                    lineTo(size.width * 0.94f, size.height * 0.92f)
                    lineTo(size.width * 0.06f, size.height * 0.92f)
                    close()
                }
                drawPath(path, Color(0x28FF1818))
                drawPath(path, Color(0xFFFF2424), style = Stroke(width = 10f, join = StrokeJoin.Round))
                drawLine(
                    color = Color(0xFFFF2424),
                    start = Offset(size.width / 2f, size.height * 0.34f),
                    end = Offset(size.width / 2f, size.height * 0.64f),
                    strokeWidth = 14f,
                    cap = StrokeCap.Round
                )
                drawCircle(
                    color = Color(0xFFFF2424),
                    radius = 8f,
                    center = Offset(size.width / 2f, size.height * 0.78f)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "CODE BLACK",
                color = Color(0xFFFF2E2E),
                fontFamily = OrbitronFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 36.sp,
                letterSpacing = 5.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "SECURITY ALERT",
                color = Color(0xFFFF9C9C),
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 15.sp,
                letterSpacing = 4.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "NOVEX EMERGENCY MODE ACTIVATED",
                color = Color.White,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 12.sp,
                letterSpacing = 1.6.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0x77900000))
                    .border(1.dp, Color(0xAAFF3B3B), RoundedCornerShape(6.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Visual demonstration mode — not a real emergency alert",
                color = Color(0xCCFFAFAF),
                fontSize = 11.sp,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = "OVERRIDE: TAP TOP-RIGHT ×4 (3s)",
                color = Color(0x99FF7A7A),
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 9.5.sp,
                letterSpacing = 1.4.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}
