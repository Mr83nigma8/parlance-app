package app.parlance.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Placeholder palette until the brand is cleared and designed.
private val Ink = Color(0xFF1B1F3B)
private val Coral = Color(0xFFE5604D)
private val CoralLight = Color(0xFFFFB4A6)
private val Mist = Color(0xFFF6F4F1)
private val Night = Color(0xFF121420)

private val LightColors = lightColorScheme(
    primary = Coral,
    onPrimary = Color.White,
    secondary = Ink,
    onSecondary = Color.White,
    background = Mist,
    onBackground = Ink,
    surface = Mist,
    onSurface = Ink,
)

private val DarkColors = darkColorScheme(
    primary = CoralLight,
    onPrimary = Night,
    secondary = Mist,
    onSecondary = Night,
    background = Night,
    onBackground = Mist,
    surface = Night,
    onSurface = Mist,
)

@Composable
fun ParlanceTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
