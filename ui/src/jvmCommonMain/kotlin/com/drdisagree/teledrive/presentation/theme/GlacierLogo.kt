package com.drdisagree.teledrive.presentation.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import kotlin.math.sin

@Composable
fun GlacierLogo(modifier: Modifier = Modifier, animationKey: Int = 0) {
    val progress = remember { Animatable(1f) }
    val blue = MaterialTheme.colorScheme.primary
    val cloud = remember {
        Path().apply {
            moveTo(33f, 77f)
            cubicTo(18f, 77f, 13f, 68f, 15f, 57f)
            cubicTo(16f, 47f, 24f, 42f, 34f, 42f)
            cubicTo(38f, 24f, 61f, 19f, 70f, 38f)
            cubicTo(93f, 38f, 96f, 77f, 72f, 77f)
            close()
        }
    }
    val plane = remember {
        Path().apply {
            moveTo(30f, 54f)
            lineTo(75f, 38f)
            lineTo(59f, 70f)
            lineTo(48f, 60f)
            lineTo(42f, 67f)
            lineTo(42f, 58f)
            close()
        }
    }
    LaunchedEffect(animationKey) {
        if (animationKey > 0) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(850, easing = FastOutSlowInEasing))
        }
    }
    Canvas(modifier) {
        val factor = minOf(size.width, size.height) / 100f
        val origin = Offset((size.width - 100f * factor) / 2, (size.height - 100f * factor) / 2)
        translate(origin.x, origin.y) {
            scale(factor, factor, Offset.Zero) {
                val flight = sin(progress.value * kotlin.math.PI).toFloat().coerceAtLeast(0f)
                drawPath(cloud, blue, style = Stroke(5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                if (flight > 0.01f) {
                    val tail = Offset(45f + 12f * flight, 66f - 13f * flight)
                    drawLine(blue.copy(alpha = flight * .35f), tail - Offset(22f, -17f), tail, 7f, StrokeCap.Round)
                    drawLine(Color(0xFFFF8F32).copy(alpha = flight), tail - Offset(17f, -13f), tail, 3f, StrokeCap.Round)
                    drawCircle(Color(0xFFFFBB57).copy(alpha = flight), 1.8f, tail - Offset(25f, -11f))
                    drawCircle(Color(0xFFFF8F32).copy(alpha = flight), 1.3f, tail - Offset(18f, -20f))
                }
                translate(12f * flight, -13f * flight) {
                    drawPath(plane, blue)
                    drawLine(Color.White.copy(alpha = .75f), Offset(43f, 58f), Offset(66f, 44f), 1.5f)
                }
            }
        }
    }
}
