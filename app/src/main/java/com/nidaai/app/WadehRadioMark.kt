package com.nidaai.app

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp

/** Custom animated handheld-radio emblem for the Wadeh identity. */
@Composable
fun WadehRadioMark(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "wadeh-radio")
    val glow = transition.animateFloat(
        initialValue = 0.24f,
        targetValue = 0.72f,
        animationSpec = infiniteRepeatable(
            animation = tween(1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "radio-glow"
    )
    val wave = transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "radio-wave"
    )

    Canvas(modifier = modifier) {
        val sx = size.width / 64f
        val sy = size.height / 64f
        fun p(x: Float, y: Float) = Offset(x * sx, y * sy)

        // Soft cyan halo.
        drawCircle(
            color = Color(0xFF25CFFF).copy(alpha = glow.value * 0.18f),
            radius = size.minDimension * 0.47f,
            center = p(32f, 34f)
        )

        // Antenna and top tuning knob.
        drawLine(Color(0xFFB8F3FF), p(22f, 17f), p(16f, 4f), strokeWidth = 3.2f * sx, cap = StrokeCap.Round)
        drawLine(Color(0xFF62DFFF), p(16f, 4f), p(13f, 2f), strokeWidth = 2f * sx, cap = StrokeCap.Round)
        drawRoundRect(
            color = Color(0xFFB9D9F4),
            topLeft = p(39f, 8f),
            size = Size(8f * sx, 7f * sy),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f * sx)
        )

        // Radio shell.
        drawRoundRect(
            color = Color(0xFF071B43),
            topLeft = p(12f, 15f),
            size = Size(38f * sx, 45f * sy),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(7f * sx)
        )
        drawRoundRect(
            color = Color(0xFF7EDFFF),
            topLeft = p(12f, 15f),
            size = Size(38f * sx, 45f * sy),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(7f * sx),
            style = Stroke(width = 1.7f * sx)
        )
        // Glowing display.
        drawRoundRect(
            color = Color(0xFF0B5B91),
            topLeft = p(18f, 21f),
            size = Size(26f * sx, 12f * sy),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f * sx)
        )
        drawLine(Color(0xFF9CF5FF), p(21f, 25f), p(35f, 25f), strokeWidth = 1.5f * sx, cap = StrokeCap.Round)
        drawLine(Color(0xFF42D9FF), p(21f, 29f), p(30f, 29f), strokeWidth = 1.2f * sx, cap = StrokeCap.Round)

        // Speaker grille.
        for (row in 0..2) {
            for (col in 0..3) {
                drawCircle(
                    color = Color(0xFFB9EFFF).copy(alpha = 0.85f),
                    radius = 1.05f * sx,
                    center = p(21f + col * 5f, 39f + row * 4f)
                )
            }
        }
        // Side push-to-talk key and lower status light.
        drawRoundRect(
            color = Color(0xFF27D9FF),
            topLeft = p(48f, 27f),
            size = Size(3f * sx, 13f * sy),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5f * sx)
        )
        drawCircle(color = Color(0xFF5BFF9A), radius = 2f * sx, center = p(40f, 55f))

        // Animated transmission waves.
        val alpha = 0.35f + wave.value * 0.55f
        drawArc(
            color = Color(0xFF8BEAFF).copy(alpha = alpha),
            startAngle = -58f,
            sweepAngle = 116f,
            useCenter = false,
            topLeft = p(43f, 18f),
            size = Size(19f * sx, 29f * sy),
            style = Stroke(width = 2f * sx, cap = StrokeCap.Round)
        )
        drawArc(
            color = Color(0xFF8BEAFF).copy(alpha = alpha * 0.7f),
            startAngle = -58f,
            sweepAngle = 116f,
            useCenter = false,
            topLeft = p(48f, 12f),
            size = Size(27f * sx, 41f * sy),
            style = Stroke(width = 1.5f * sx, cap = StrokeCap.Round)
        )
    }
}
