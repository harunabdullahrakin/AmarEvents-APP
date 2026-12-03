package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Light palette: Crisp Warm Alabaster + Deep Cobalt Signal + Emerald Live + Slate Ink
val SignalCobalt = Color(0xFF1D4ED8)
val SignalCobaltContainer = Color(0xFFDBEAFE)
val SignalOnCobaltContainer = Color(0xFF0A2463)

val VaultEmerald = Color(0xFF047857)
val VaultEmeraldContainer = Color(0xFFD1FAE5)
val VaultOnEmeraldContainer = Color(0xFF022C22)

val AmberHighlight = Color(0xFFB45309)
val AmberHighlightContainer = Color(0xFFFEF3C7)
val AmberOnHighlightContainer = Color(0xFF451A03)

val LightBackground = Color(0xFFF8F9FB)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFEFF2F7)
val LightSurfaceContainerLow = Color(0xFFFCFDFF)
val LightSurfaceContainer = Color(0xFFF1F4F9)
val LightSurfaceContainerHigh = Color(0xFFE5EAF2)
val LightOnSurface = Color(0xFF0F172A)
val LightOnSurfaceVariant = Color(0xFF475569)
val LightOutline = Color(0xFFCBD5E1)
val LightOutlineVariant = Color(0xFFE2E8F0)

// Dark palette: Deep Obsidian Navy + Luminous Cobalt + Mint Emerald
val DarkCobalt = Color(0xFF60A5FA)
val DarkOnCobalt = Color(0xFF082047)
val DarkCobaltContainer = Color(0xFF172D54)
val DarkOnCobaltContainer = Color(0xFFDBEAFE)

val DarkEmerald = Color(0xFF34D399)
val DarkOnEmerald = Color(0xFF022C22)
val DarkEmeraldContainer = Color(0xFF0A3A2E)
val DarkOnEmeraldContainer = Color(0xFFD1FAE5)

val DarkAmber = Color(0xFFFBBF24)
val DarkOnAmber = Color(0xFF451A03)
val DarkAmberContainer = Color(0xFF472C08)
val DarkOnAmberContainer = Color(0xFFFEF3C7)

val DarkBackground = Color(0xFF09111E)
val DarkSurface = Color(0xFF0F1929)
val DarkSurfaceVariant = Color(0xFF1A283F)
val DarkSurfaceContainerLow = Color(0xFF131F33)
val DarkSurfaceContainer = Color(0xFF17253B)
val DarkSurfaceContainerHigh = Color(0xFF1F304B)
val DarkOnSurface = Color(0xFFF1F5F9)
val DarkOnSurfaceVariant = Color(0xFF94A3B8)
val DarkOutline = Color(0xFF334155)
val DarkOutlineVariant = Color(0xFF1E293B)

val ErrorLight = Color(0xFFDC2626)
val ErrorContainerLight = Color(0xFFFEE2E2)
val ErrorDark = Color(0xFFF87171)
val ErrorContainerDark = Color(0xFF450A0A)

// Curated accent swatches for individual brand/number filters
val FilterAccentPaletteLight = listOf(
    Color(0xFF1D4ED8), // Cobalt
    Color(0xFF047857), // Emerald
    Color(0xFFB45309), // Amber
    Color(0xFF0F766E), // Teal
    Color(0xFFBE185D), // Rose
    Color(0xFF4338CA), // Indigo
)

val FilterAccentPaletteDark = listOf(
    Color(0xFF60A5FA), // Sky Cobalt
    Color(0xFF34D399), // Mint Emerald
    Color(0xFFFBBF24), // Warm Amber
    Color(0xFF2DD4BF), // Bright Teal
    Color(0xFFF472B6), // Soft Rose
    Color(0xFF818CF8), // Crisp Indigo
)

fun filterAccentColor(index: Int, darkTheme: Boolean): Color {
    val palette = if (darkTheme) FilterAccentPaletteDark else FilterAccentPaletteLight
    val safeIndex = ((index % palette.size) + palette.size) % palette.size
    return palette[safeIndex]
}
