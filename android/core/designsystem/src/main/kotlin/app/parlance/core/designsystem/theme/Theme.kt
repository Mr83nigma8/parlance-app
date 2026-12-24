package app.parlance.core.designsystem.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import app.parlance.core.designsystem.R

// Obsidian & Gold, like the launcher icon. There is no light version: the app is black and gold
// whatever the phone is set to (owner decision, 2026-12-24). Grays are neutral and gold is never
// darkened, because a dark or grayish gold looks brown.
private val Obsidian = Color(0xFF0A0A0A)
private val Gold = Color(0xFFD4AF37)
private val BrightGold = Color(0xFFF5D26A)
private val Champagne = Color(0xFFF5E4A5)
private val GoldLine = Color(0xFFB08D2A)
private val White = Color(0xFFFFFFFF)

internal val ObsidianAndGold = darkColorScheme(
    primary = Gold,
    onPrimary = Obsidian,
    primaryContainer = Gold,
    onPrimaryContainer = Obsidian,
    inversePrimary = Color(0xFF6B5300),
    secondary = BrightGold,
    onSecondary = Obsidian,
    secondaryContainer = Color(0xFF2A2A2A),
    onSecondaryContainer = Champagne,
    tertiary = Champagne,
    onTertiary = Obsidian,
    tertiaryContainer = Color(0xFF242424),
    onTertiaryContainer = BrightGold,
    background = Obsidian,
    onBackground = White,
    surface = Obsidian,
    onSurface = White,
    surfaceVariant = Color(0xFF2A2A2A),
    onSurfaceVariant = Color(0xFFCCCCCC),
    surfaceTint = Gold,
    inverseSurface = Champagne,
    inverseOnSurface = Obsidian,
    error = Color(0xFFFF9E94),
    onError = Color(0xFF3D0003),
    errorContainer = Color(0xFF5C0A14),
    onErrorContainer = Color(0xFFFFDFDC),
    outline = GoldLine,
    outlineVariant = GoldLine,
    scrim = Color.Black,
    surfaceBright = Color(0xFF303030),
    surfaceDim = Obsidian,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF151515),
    surfaceContainer = Color(0xFF1A1A1A),
    surfaceContainerHigh = Color(0xFF222222),
    surfaceContainerHighest = Color(0xFF2A2A2A),
    primaryFixed = Champagne,
    primaryFixedDim = Gold,
    onPrimaryFixed = Obsidian,
    onPrimaryFixedVariant = Color(0xFF242424),
    secondaryFixed = Champagne,
    secondaryFixedDim = BrightGold,
    onSecondaryFixed = Obsidian,
    onSecondaryFixedVariant = Color(0xFF242424),
    tertiaryFixed = Champagne,
    tertiaryFixedDim = BrightGold,
    onTertiaryFixed = Obsidian,
    onTertiaryFixedVariant = Color(0xFF242424),
)

// Only the wordmark and large page titles use a serif. Keep the Material type scale and body fonts.
private val DisplaySerif = FontFamily(Font(R.font.cormorant_garamond_medium, FontWeight.Medium))
private val ParlanceTypography = Typography().let { base ->
    base.copy(
        displaySmall = base.displaySmall.copy(fontFamily = DisplaySerif, fontWeight = FontWeight.Medium),
        titleLarge = base.titleLarge.copy(fontFamily = DisplaySerif, fontWeight = FontWeight.Medium),
    )
}

@Composable
fun ParlanceTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ObsidianAndGold,
        typography = ParlanceTypography,
        content = content,
    )
}
