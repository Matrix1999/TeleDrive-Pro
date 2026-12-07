package com.drdisagree.teledrive.presentation.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.HomeEmblem

@Composable
fun ProEmblem(modifier: Modifier = Modifier.size(56.dp), emblem: HomeEmblem = LocalHomeEmblem.current) {
    val accent = when (emblem) {
        HomeEmblem.CRIMSON -> Color(0xFFFF243C)
        HomeEmblem.BLUE -> Color(0xFF22B7FF)
        HomeEmblem.WHITE -> Color.White
        HomeEmblem.EMERALD -> Color(0xFF22E692)
        HomeEmblem.VIOLET -> Color(0xFFA855F7)
        HomeEmblem.GOLD -> Color(0xFFFFC857)
    }
    Canvas(modifier) {
        val unit = minOf(size.width,size.height)/100f
        translate((size.width-100*unit)/2,(size.height-100*unit)/2) {
            scale(unit,unit,Offset.Zero) {
                drawCircle(Brush.radialGradient(listOf(accent.copy(alpha=.26f),Color(0xFF050509)),Offset(50f,48f),49f),49f,Offset(50f,50f))
                val shield = Path().apply {
                    moveTo(50f,5f); lineTo(91f,19f); lineTo(85f,61f)
                    quadraticTo(77f,83f,50f,96f); quadraticTo(23f,83f,15f,61f)
                    lineTo(9f,19f);close()
                }
                if (emblem == HomeEmblem.CRIMSON || emblem == HomeEmblem.GOLD) {
                    drawPath(shield,Brush.verticalGradient(listOf(Color(0xFF34343A),Color.Black),5f,95f))
                    drawPath(shield,accent.copy(alpha=.3f),style=Stroke(8f,join=StrokeJoin.Round))
                    drawPath(shield,Brush.linearGradient(listOf(Color.White,accent,Color(0xFF323238),accent)),style=Stroke(3.5f,join=StrokeJoin.Round))
                } else {
                    drawCircle(accent.copy(alpha=.6f),47f,Offset(50f,50f),style=Stroke(2f))
                }
                val cloud=Path().apply {
                    moveTo(27f,72f); cubicTo(8f,71f,13f,46f,30f,44f)
                    cubicTo(32f,18f,65f,16f,73f,41f)
                    cubicTo(95f,39f,96f,72f,76f,72f);close()
                }
                drawPath(cloud,Brush.linearGradient(listOf(Color(0xFF20232A),accent.copy(alpha=.32f),Color.Black)))
                drawPath(cloud,accent.copy(alpha=.42f),style=Stroke(8f,join=StrokeJoin.Round))
                drawPath(cloud,Brush.linearGradient(listOf(Color.White,accent,Color(0xFF70747D),accent)),style=Stroke(3.5f,cap=StrokeCap.Round,join=StrokeJoin.Round))
                if(emblem==HomeEmblem.VIOLET) drawOval(accent,Offset(4f,35f),Size(92f,33f),style=Stroke(2f))
                val plane=Path().apply {
                    moveTo(25f,53f);lineTo(82f,31f);lineTo(62f,79f);lineTo(47f,64f);lineTo(39f,73f);lineTo(39f,61f);close()
                }
                drawPath(plane,Brush.linearGradient(listOf(Color.White,accent,Color(0xFF80848D)),Offset(30f,35f),Offset(70f,77f)))
                drawLine(Color.White,Offset(39f,61f),Offset(72f,39f),1.7f,StrokeCap.Round)
            }
        }
    }
}
