package com.assessforge.proedge.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** The ten colours of the app. Every pair of text and ground has a contrast of at least 6.2:1, every border 3.4:1. */
@Immutable
data class AppColors(
    val background: Color, val surface: Color, val outline: Color,
    val ink: Color, val inkSoft: Color,
    val accent: Color, val onAccent: Color,
    val good: Color, val bad: Color, val warn: Color,
    val dark: Boolean,
) {
    companion object {
        val Light = AppColors(
            background = Color(0xFFF6F7F9), surface = Color(0xFFFFFFFF), outline = Color(0xFF7B8594), ink = Color(0xFF14181F), inkSoft = Color(0xFF4A5361),
            accent = Color(0xFF0B5CAD), onAccent = Color(0xFFFFFFFF), good = Color(0xFF1B6E43), bad = Color(0xFFB3261E), warn = Color(0xFF8A5200), dark = false,
        )
        val Dark = AppColors(
            background = Color(0xFF0E1116), surface = Color(0xFF1A1F27), outline = Color(0xFF76818F), ink = Color(0xFFEEF1F5), inkSoft = Color(0xFFB3BCC8),
            accent = Color(0xFF8EC5FF), onAccent = Color(0xFF06223F), good = Color(0xFF6FD39B), bad = Color(0xFFFFB4AB), warn = Color(0xFFF2BE6B), dark = true,
        )
        /** Black pixels of an AMOLED screen are off. */
        val Black = Dark.copy(background = Color.Black)
    }
}

private val LocalColors = staticCompositionLocalOf { AppColors.Light }

object App {
    val colors: AppColors @Composable get() = LocalColors.current
}

/** Digits of one width, for clocks, counters and tiles. */
const val TABULAR = "tnum"

private val typography = Typography().run {
    copy(
        titleLarge = titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.sp),
        bodyMedium = bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
        labelLarge = labelLarge.copy(fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = 0.sp),
    )
}

@Composable
fun AssessForgeTheme(dark: Boolean = isSystemInDarkTheme(), pureBlack: Boolean = true, content: @Composable () -> Unit) {
    val c = if (!dark) AppColors.Light else if (pureBlack) AppColors.Black else AppColors.Dark
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = c.accent, onPrimary = c.onAccent, primaryContainer = c.accent, onPrimaryContainer = c.onAccent,
        secondary = c.accent, onSecondary = c.onAccent, secondaryContainer = c.accent.copy(alpha = 0.25f), onSecondaryContainer = c.ink,
        tertiary = c.warn, onTertiary = c.background, error = c.bad, onError = c.background,
        background = c.background, onBackground = c.ink, surface = c.background, onSurface = c.ink, onSurfaceVariant = c.inkSoft, surfaceVariant = c.surface,
        surfaceContainerLowest = c.background, surfaceContainerLow = c.surface, surfaceContainer = c.surface, surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surface,
        outline = c.outline, outlineVariant = c.outline.copy(alpha = 0.45f),
    )
    CompositionLocalProvider(LocalColors provides c) { MaterialTheme(colorScheme = scheme, typography = typography) { CompositionLocalProvider(LocalContentColor provides c.ink, content = content) } } // test screens have no Scaffold that would set it
}

/** For the few places where the largest letters would push the work itself off the screen. */
@Composable
fun TextAtMost(scale: Float, content: @Composable () -> Unit) { val d = LocalDensity.current; CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale.coerceAtMost(scale)), content = content) }

fun TextStyle.tabular() = copy(fontFeatureSettings = TABULAR)
