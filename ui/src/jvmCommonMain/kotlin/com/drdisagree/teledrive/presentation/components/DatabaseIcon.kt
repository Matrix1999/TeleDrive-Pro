package com.drdisagree.teledrive.presentation.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Cylindrical disk stack; Icon tint follows the currently selected palette. */
val DatabaseIcon: ImageVector by lazy {
    ImageVector.Builder("Database", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 2f)
            curveTo(7.03f, 2f, 3f, 3.79f, 3f, 6f)
            curveTo(3f, 8.21f, 7.03f, 10f, 12f, 10f)
            curveTo(16.97f, 10f, 21f, 8.21f, 21f, 6f)
            curveTo(21f, 3.79f, 16.97f, 2f, 12f, 2f)
            close()
            moveTo(3f, 8.6f)
            curveTo(5.3f, 10.5f, 8.6f, 11.5f, 12f, 11.5f)
            curveTo(15.4f, 11.5f, 18.7f, 10.5f, 21f, 8.6f)
            lineTo(21f, 12f)
            curveTo(21f, 14.21f, 16.97f, 16f, 12f, 16f)
            curveTo(7.03f, 16f, 3f, 14.21f, 3f, 12f)
            close()
            moveTo(3f, 14.6f)
            curveTo(5.3f, 16.5f, 8.6f, 17.5f, 12f, 17.5f)
            curveTo(15.4f, 17.5f, 18.7f, 16.5f, 21f, 14.6f)
            lineTo(21f, 18f)
            curveTo(21f, 20.21f, 16.97f, 22f, 12f, 22f)
            curveTo(7.03f, 22f, 3f, 20.21f, 3f, 18f)
            close()
        }
    }.build()
}
