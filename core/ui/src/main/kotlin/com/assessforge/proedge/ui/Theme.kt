package com.assessforge.proedge.ui

import android.animation.ValueAnimator
import androidx.compose.animation.core.snap
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import id.psychotez.access.Access

/** The ten colours of the app: a strong blue on white, and a light tint of it in the dark. Every pair of text and ground has a contrast of at least 6.2:1, every border 3.4:1. Green and red also differ in lightness, for eyes that mix them up. */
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
            background = Color(0xFFF7F8FD), surface = Color(0xFFFFFFFF), outline = Color(0xFF767D95), ink = Color(0xFF0B0E1F), inkSoft = Color(0xFF454B61),
            accent = Color(0xFF0014DC), onAccent = Color(0xFFFFFFFF), good = Color(0xFF006849), bad = Color(0xFFB3141E), warn = Color(0xFF835000), dark = false,
        )
        val Dark = AppColors(
            background = Color(0xFF0A0D1C), surface = Color(0xFF171B31), outline = Color(0xFF777E9B), ink = Color(0xFFEEF0FA), inkSoft = Color(0xFFB6BCD4),
            accent = Color(0xFFA9B4FF), onAccent = Color(0xFF00084D), good = Color(0xFF7BE8BE), bad = Color(0xFFFF8A80), warn = Color(0xFFF2BE6B), dark = true,
        )
        /** Black pixels of an AMOLED screen are off. */
        val Black = Dark.copy(background = Color.Black)
    }
}

private val LocalColors = staticCompositionLocalOf { AppColors.Light }
private val LocalAccess = staticCompositionLocalOf { Access() }

object App {
    val colors: AppColors @Composable get() = LocalColors.current
    /** How this person wants the app to be. */
    val access: Access @Composable get() = LocalAccess.current
    /** No movement except the one that shows a task. */
    val calm: Boolean @Composable get() = LocalAccess.current.calm ?: phoneIsCalm()
}
/** Whether the phone itself is set to show no animations. */
fun phoneIsCalm() = !ValueAnimator.areAnimatorsEnabled()

/** Things beside each other. For left-handed people the other way round. Only for places where the side itself means nothing. */
@Composable
fun <T> sides(vararg all: T): List<T> = if (App.access.leftHanded) all.reversed() else all.toList()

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

/** A typeface whose letters are hard to mix up. It comes with the app, because no phone has it. */
private val easyFont = FontFamily(listOf(R.font.atkinson_next to FontStyle.Normal, R.font.atkinson_next_italic to FontStyle.Italic).flatMap { (file, style) ->
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { Font(file, it, style, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight))) }
})
private val easyTypography = typography.run {
    fun TextStyle.easy() = copy(fontFamily = easyFont, letterSpacing = 0.05.em, lineHeight = 1.6.em)
    Typography(
        displayLarge.easy(), displayMedium.easy(), displaySmall.easy(), headlineLarge.easy(), headlineMedium.easy(), headlineSmall.easy(), titleLarge.easy(), titleMedium.easy(), titleSmall.easy(),
        bodyLarge.easy(), bodyMedium.easy(), bodySmall.easy(), labelLarge.easy(), labelMedium.easy(), labelSmall.easy(),
    )
}

/** Buttons, switches and bars jump to where they belong. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private object Still : MotionScheme {
    override fun <T> defaultSpatialSpec() = snap<T>(); override fun <T> fastSpatialSpec() = snap<T>(); override fun <T> slowSpatialSpec() = snap<T>()
    override fun <T> defaultEffectsSpec() = snap<T>(); override fun <T> fastEffectsSpec() = snap<T>(); override fun <T> slowEffectsSpec() = snap<T>()
}
private object NoVibration : HapticFeedback { override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AssessForgeTheme(dark: Boolean = isSystemInDarkTheme(), access: Access = Access(), content: @Composable () -> Unit) {
    val c = if (!dark) AppColors.Light else if (access.black) AppColors.Black else AppColors.Dark
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = c.accent, onPrimary = c.onAccent, primaryContainer = c.accent, onPrimaryContainer = c.onAccent,
        secondary = c.accent, onSecondary = c.onAccent, secondaryContainer = c.accent.copy(alpha = 0.25f), onSecondaryContainer = c.ink,
        tertiary = c.warn, onTertiary = c.background, error = c.bad, onError = c.background,
        background = c.background, onBackground = c.ink, surface = c.background, onSurface = c.ink, onSurfaceVariant = c.inkSoft, surfaceVariant = c.surface,
        surfaceContainerLowest = c.background, surfaceContainerLow = c.surface, surfaceContainer = c.surface, surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surface,
        outline = c.outline, outlineVariant = c.outline.copy(alpha = 0.45f),
    )
    CompositionLocalProvider(LocalColors provides c, LocalAccess provides access, LocalHapticFeedback provides if (access.vibration) LocalHapticFeedback.current else NoVibration) {
        MaterialTheme(scheme, if (access.calm ?: phoneIsCalm()) Still else MotionScheme.standard(), MaterialTheme.shapes, if (access.easyReading) easyTypography else typography) { CompositionLocalProvider(LocalContentColor provides c.ink, content = content) } // test screens have no Scaffold that would set it
    }
}

/** For the few places where the largest letters would push the work itself off the screen. */
@Composable
fun TextAtMost(scale: Float, content: @Composable () -> Unit) { val d = LocalDensity.current; CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale.coerceAtMost(scale)), content = content) }

fun TextStyle.tabular() = copy(fontFeatureSettings = TABULAR)
