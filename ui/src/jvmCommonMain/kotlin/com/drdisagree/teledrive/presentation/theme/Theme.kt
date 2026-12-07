package com.drdisagree.teledrive.presentation.theme

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.drdisagree.teledrive.domain.model.AppTheme
import com.drdisagree.teledrive.domain.model.HomeEmblem

val LocalAppTheme = staticCompositionLocalOf { AppTheme.SYSTEM }
val LocalHomeEmblem = staticCompositionLocalOf { HomeEmblem.CRIMSON }

fun themePalette(theme: AppTheme, systemDark: Boolean = false): ColorScheme {
    if (theme == AppTheme.LIGHT || (theme == AppTheme.SYSTEM && !systemDark)) return GlacierLightColorScheme.copy(
        background = Color(0xFFF8FAFC), surface = Color(0xFFF8FAFC),
        surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFF1F5F9),
        surfaceContainerHigh = Color(0xFFE2E8F0), surfaceContainerHighest = Color(0xFFDBEAFE)
    )
    if (theme == AppTheme.CRIMSON) {
        val red = Color(0xFFDC0000)
        val black = Color.Black
        val white = Color.White
        return darkColorScheme(
            primary = red, onPrimary = white, primaryContainer = black, onPrimaryContainer = white,
            secondary = red, onSecondary = white, secondaryContainer = black, onSecondaryContainer = white,
            tertiary = red, onTertiary = white, tertiaryContainer = black, onTertiaryContainer = white,
            background = black, onBackground = white, surface = black, onSurface = white,
            surfaceVariant = black, onSurfaceVariant = white, surfaceTint = black,
            surfaceContainerLowest = black, surfaceContainerLow = black, surfaceContainer = black,
            surfaceContainerHigh = black, surfaceContainerHighest = black, surfaceBright = black, surfaceDim = black,
            outline = red, outlineVariant = red, scrim = black,
            inverseSurface = black, inverseOnSurface = white, inversePrimary = red,
            error = red, onError = white, errorContainer = black, onErrorContainer = white,
            primaryFixed = red, primaryFixedDim = red, onPrimaryFixed = white, onPrimaryFixedVariant = white,
            secondaryFixed = red, secondaryFixedDim = red, onSecondaryFixed = white, onSecondaryFixedVariant = white,
            tertiaryFixed = red, tertiaryFixedDim = red, onTertiaryFixed = white, onTertiaryFixedVariant = white
        )
    }
    val (base, accent, card) = when (theme) {
        AppTheme.CRIMSON -> error("Handled above")
        AppTheme.OCEAN -> Triple(0xFF020617, 0xFF0EA5E9, 0xFF0C1B30)
        AppTheme.EMERALD -> Triple(0xFF022019, 0xFF10B981, 0xFF0D3128)
        AppTheme.VIOLET -> Triple(0xFF160B29, 0xFFA78BFA, 0xFF24143E)
        AppTheme.GOLD -> Triple(0xFF111111, 0xFFFBBF24, 0xFF242016)
        AppTheme.ROSE -> Triple(0xFF240914, 0xFFF472B6, 0xFF381321)
        else -> Triple(0xFF0F172A, 0xFF60A5FA, 0xFF1E293B)
    }
    val background = Color(base)
    val primary = Color(accent)
    val surface = Color(card)
    val contrast = if (theme == AppTheme.CRIMSON) Color.White else Color(0xFF101010)
    return darkColorScheme(
        primary = primary, onPrimary = contrast,
        primaryContainer = primary.copy(alpha = 1f).let { androidx.compose.ui.graphics.lerp(surface, it, .24f) },
        onPrimaryContainer = Color.White,
        secondary = primary, onSecondary = contrast,
        secondaryContainer = androidx.compose.ui.graphics.lerp(surface, primary, .24f),
        onSecondaryContainer = Color.White,
        tertiary = primary, onTertiary = contrast,
        background = background, onBackground = Color.White,
        surface = background, onSurface = Color.White,
        surfaceVariant = surface, onSurfaceVariant = Color(0xFFBFBFBF),
        surfaceContainerLowest = background, surfaceContainerLow = surface,
        surfaceContainer = surface, surfaceContainerHigh = androidx.compose.ui.graphics.lerp(surface, Color.White, .05f),
        surfaceContainerHighest = androidx.compose.ui.graphics.lerp(surface, Color.White, .09f),
        outline = Color(0xFF777777), outlineVariant = Color(0xFF505050),
        surfaceBright = surface, surfaceDim = background,
        inverseSurface = Color(0xFFF8FAFC), inverseOnSurface = Color(0xFF111111),
        inversePrimary = primary, error = Color(0xFFFF8787)
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TeleDriveTheme(
    theme: AppTheme = LocalAppTheme.current,
    emblem: HomeEmblem = LocalHomeEmblem.current,
    content: @Composable () -> Unit
) {
    val dark = theme != AppTheme.LIGHT && (theme != AppTheme.SYSTEM || systemDarkTheme())
    PlatformThemeSideEffects(darkTheme = dark)
    CompositionLocalProvider(LocalAppTheme provides theme, LocalHomeEmblem provides emblem) {
        MaterialExpressiveTheme(
            colorScheme = themePalette(theme, dark),
            motionScheme = MotionScheme.expressive(),
            typography = TeleDriveTypography,
            shapes = TeleDriveShapes,
            content = content
        )
    }
}
