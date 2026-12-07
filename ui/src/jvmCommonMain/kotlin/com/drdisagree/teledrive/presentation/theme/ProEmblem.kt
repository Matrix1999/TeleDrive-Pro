package com.drdisagree.teledrive.presentation.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.HomeEmblem

/** Clean, scalable cloud and folded paper plane. No muddy gray backdrop or raster art. */
@Composable
fun ProEmblem(modifier: Modifier = Modifier.size(56.dp), emblem: HomeEmblem = LocalHomeEmblem.current) {
    val accent = when (emblem) {
        HomeEmblem.CRIMSON -> Color(0xFFDC0000)
        HomeEmblem.BLUE -> Color(0xFF22B7FF)
        HomeEmblem.WHITE -> MaterialTheme.colorScheme.onSurface
        HomeEmblem.EMERALD -> Color(0xFF22E692)
        HomeEmblem.VIOLET -> Color(0xFFA855F7)
        HomeEmblem.GOLD -> Color(0xFFFFC857)
    }
    val ink = MaterialTheme.colorScheme.onSurface
    val surface = MaterialTheme.colorScheme.surface
    Canvas(modifier) {
        val unit = minOf(size.width, size.height) / 100f
        translate((size.width - 100 * unit) / 2, (size.height - 100 * unit) / 2) {
            scale(unit, unit, Offset.Zero) {
                val shield = Path().apply {
                    moveTo(50f, 5f); lineTo(91f, 20f); lineTo(87f, 57f)
                    cubicTo(84f, 75f, 68f, 88f, 50f, 96f)
                    cubicTo(32f, 88f, 16f, 75f, 13f, 57f)
                    lineTo(9f, 20f); close()
                }
                val framed = emblem == HomeEmblem.CRIMSON || emblem == HomeEmblem.GOLD
                if (framed) {
                    drawPath(shield, surface)
                    drawPath(shield, accent, style = Stroke(5f, join = StrokeJoin.Round))
                }
                val cloud = Path().apply {
                    moveTo(27f, 70f)
                    cubicTo(7f, 70f, 7f, 43f, 28f, 40f)
                    cubicTo(31f, 19f, 61f, 16f, 71f, 37f)
                    cubicTo(92f, 34f, 98f, 67f, 77f, 70f)
                    lineTo(27f, 70f); close()
                }
                if (emblem == HomeEmblem.VIOLET) {
                    drawOval(accent, Offset(3f, 31f), Size(94f, 46f), style = Stroke(3f))
                }
                val cloudColor = if (emblem == HomeEmblem.CRIMSON) ink else accent
                drawPath(cloud, surface)
                drawPath(cloud, cloudColor, style = Stroke(4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                // Separate solid folds and a cutout seam give the symbol depth at small sizes.
                val plane = Path().apply {
                    moveTo(23f, 49f); lineTo(82f, 29f); lineTo(64f, 82f)
                    lineTo(47f, 66f); lineTo(38f, 77f); lineTo(38f, 58f); close()
                }
                drawPath(plane, accent)
                drawPath(plane, surface, style = Stroke(2.5f, join = StrokeJoin.Round))
                val upperFold = Path().apply {
                    moveTo(23f, 49f); lineTo(82f, 29f); lineTo(38f, 58f); close()
                }
                drawPath(upperFold, ink)
                val lowerFold = Path().apply {
                    moveTo(38f, 58f); lineTo(82f, 29f); lineTo(47f, 66f); lineTo(38f, 77f); close()
                }
                drawPath(lowerFold, surface)
                drawLine(ink, Offset(47f, 66f), Offset(82f, 29f), 1.6f, StrokeCap.Round)
            }
        }
    }
}
