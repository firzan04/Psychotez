package com.assessforge.proedge

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The colours of the brief. Black pixels are off on an AMOLED screen. */
object Palette {
    val VoidBlack = Color(0xFF000000)
    val ObsidianSurface = Color(0xFF0B0F19)
    val ElevatedCard = Color(0xFF141C2B)
    val CardBorder = Color(0xFF26334A)
    val MintSuccess = Color(0xFF00E396)
    val ElectricCyan = Color(0xFF22D3EE)
    val SolarAmber = Color(0xFFFBBF24)
    val CrimsonAlert = Color(0xFFFF3B5C)
    val IceWhite = Color(0xFFF8FAFC)
    val SlateMuted = Color(0xFF94A3B8)
}

private val colors = darkColorScheme(
    primary = Palette.ElectricCyan, onPrimary = Palette.VoidBlack,
    secondary = Palette.MintSuccess, onSecondary = Palette.VoidBlack,
    secondaryContainer = Palette.CardBorder, onSecondaryContainer = Palette.IceWhite,
    tertiary = Palette.SolarAmber, onTertiary = Palette.VoidBlack,
    error = Palette.CrimsonAlert, onError = Palette.VoidBlack,
    background = Palette.VoidBlack, onBackground = Palette.IceWhite,
    surface = Palette.VoidBlack, onSurface = Palette.IceWhite, onSurfaceVariant = Palette.SlateMuted,
    surfaceVariant = Palette.CardBorder,
    surfaceContainerLow = Palette.ObsidianSurface, surfaceContainer = Palette.ObsidianSurface,
    surfaceContainerHigh = Palette.ElevatedCard, surfaceContainerHighest = Palette.ElevatedCard,
    outline = Palette.SlateMuted, outlineVariant = Palette.CardBorder,
)

@Composable
fun AssessForgeTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = colors, content = content)
