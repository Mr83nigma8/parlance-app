package app.parlance.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import app.parlance.core.designsystem.R

// Parlance §4. Keep gold legible on ivory by using a darker gold for light-mode actions.
private val Obsidian = Color(0xFF101010)
private val Gold = Color(0xFFD4AF37)
private val Charcoal = Color(0xFF242424)
private val Champagne = Color(0xFFF5E4A5)
private val AntiqueGold = Color(0xFF705207)
private val Ivory = Color(0xFFFBF7EF)

internal val LightColors = lightColorScheme(
    primary = AntiqueGold,
    onPrimary = Color.White,
    primaryContainer = Champagne,
    onPrimaryContainer = Color(0xFF302300),
    inversePrimary = Gold,
    secondary = Color(0xFF68522E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDDDB7),
    onSecondaryContainer = Color(0xFF30230B),
    tertiary = Color(0xFF6D503B),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF3DEC5),
    onTertiaryContainer = Color(0xFF301D0C),
    background = Ivory,
    onBackground = Color(0xFF191711),
    surface = Ivory,
    onSurface = Color(0xFF191711),
    surfaceVariant = Color(0xFFE8E1D4),
    onSurfaceVariant = Color(0xFF5D574D),
    surfaceTint = AntiqueGold,
    inverseSurface = Charcoal,
    inverseOnSurface = Ivory,
    error = Color(0xFFA52A20),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD4),
    onErrorContainer = Color(0xFF520E0A),
    outline = Color(0xFF776E60),
    outlineVariant = Color(0xFF81735F),
    scrim = Color.Black,
    surfaceBright = Color.White,
    surfaceDim = Color(0xFFE4DDCF),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF6F0E6),
    surfaceContainer = Color(0xFFF1EBE0),
    surfaceContainerHigh = Color(0xFFEEE7DA),
    surfaceContainerHighest = Color(0xFFE8E1D4),
    primaryFixed = Champagne,
    primaryFixedDim = Gold,
    onPrimaryFixed = Color(0xFF211900),
    onPrimaryFixedVariant = Color(0xFF453506),
    secondaryFixed = Color(0xFFF4DEB1),
    secondaryFixedDim = Color(0xFFD7BF93),
    onSecondaryFixed = Color(0xFF281D0B),
    onSecondaryFixedVariant = Color(0xFF463719),
    tertiaryFixed = Color(0xFFF3DEC5),
    tertiaryFixedDim = Color(0xFFDABFA7),
    onTertiaryFixed = Color(0xFF291B11),
    onTertiaryFixedVariant = Color(0xFF4A3729),
)

internal val DarkColors = darkColorScheme(
    primary = Gold,
    onPrimary = Obsidian,
    primaryContainer = Color(0xFF493914),
    onPrimaryContainer = Champagne,
    inversePrimary = AntiqueGold,
    secondary = Color(0xFFE4C88B),
    onSecondary = Color(0xFF261C09),
    secondaryContainer = Color(0xFF4B3E25),
    onSecondaryContainer = Color(0xFFF9E7BD),
    tertiary = Color(0xFFE1C9AC),
    onTertiary = Color(0xFF291D12),
    tertiaryContainer = Color(0xFF473425),
    onTertiaryContainer = Color(0xFFFFE8D3),
    background = Obsidian,
    onBackground = Color.White,
    surface = Obsidian,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF353431),
    onSurfaceVariant = Color(0xFFC9C4B9),
    surfaceTint = Gold,
    inverseSurface = Color(0xFFF6F0E6),
    inverseOnSurface = Color(0xFF201D17),
    error = Color(0xFFFFB4A9),
    onError = Color(0xFF490907),
    errorContainer = Color(0xFF601F1A),
    onErrorContainer = Color(0xFFFFE4DF),
    outline = Color(0xFF9D9380),
    outlineVariant = Color(0xFF94876B),
    scrim = Color.Black,
    surfaceBright = Color(0xFF393834),
    surfaceDim = Obsidian,
    surfaceContainerLowest = Color(0xFF090909),
    surfaceContainerLow = Color(0xFF191919),
    surfaceContainer = Color(0xFF1F1E1C),
    surfaceContainerHigh = Charcoal,
    surfaceContainerHighest = Color(0xFF302F2C),
    primaryFixed = Champagne,
    primaryFixedDim = Gold,
    onPrimaryFixed = Color(0xFF211900),
    onPrimaryFixedVariant = Color(0xFF453506),
    secondaryFixed = Color(0xFFF4DEB1),
    secondaryFixedDim = Color(0xFFD7BF93),
    onSecondaryFixed = Color(0xFF281D0B),
    onSecondaryFixedVariant = Color(0xFF463719),
    tertiaryFixed = Color(0xFFF3DEC5),
    tertiaryFixedDim = Color(0xFFDABFA7),
    onTertiaryFixed = Color(0xFF291B11),
    onTertiaryFixedVariant = Color(0xFF4A3729),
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
fun ParlanceTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = ParlanceTypography,
        content = content,
    )
}
