package app.parlance.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {
    @Test fun theSchemeHasReadableContrast() = checkScheme(ObsidianAndGold)

    /** A dark, warm fill is what looked brown. Dark surfaces are neutral, and only the error one has a color. */
    @Test fun noDarkSurfaceIsBrown() = with(ObsidianAndGold) {
        for (fill in listOf(
            background, surface, surfaceVariant, surfaceDim, surfaceBright, surfaceContainerLowest, surfaceContainerLow,
            surfaceContainer, surfaceContainerHigh, surfaceContainerHighest, secondaryContainer, tertiaryContainer,
        )) {
            assertTrue("$fill isn't neutral", fill.red == fill.green && fill.green == fill.blue)
        }
    }

    private fun checkScheme(colors: ColorScheme) = with(colors) {
        checkPair(onPrimary, primary)
        checkPair(onPrimaryContainer, primaryContainer)
        checkPair(onSecondary, secondary)
        checkPair(onSecondaryContainer, secondaryContainer)
        checkPair(onTertiary, tertiary)
        checkPair(onTertiaryContainer, tertiaryContainer)
        checkPair(onError, error)
        checkPair(onErrorContainer, errorContainer)
        checkPair(onBackground, background)
        checkPair(inverseOnSurface, inverseSurface)
        checkPair(inversePrimary, inverseSurface)
        checkFixed(primaryFixed, primaryFixedDim, onPrimaryFixed, onPrimaryFixedVariant)
        checkFixed(secondaryFixed, secondaryFixedDim, onSecondaryFixed, onSecondaryFixedVariant)
        checkFixed(tertiaryFixed, tertiaryFixedDim, onTertiaryFixed, onTertiaryFixedVariant)

        for (base in listOf(
            surface, surfaceVariant, surfaceDim, surfaceBright, surfaceContainerLowest,
            surfaceContainerLow, surfaceContainer, surfaceContainerHigh, surfaceContainerHighest,
        )) {
            for (text in listOf(onSurface, onSurfaceVariant, primary, secondary, tertiary, error)) {
                checkPair(text, base)
            }
            checkPair(outline, base, 3f)
            checkPair(outlineVariant, base, 3f)
        }
    }

    private fun checkFixed(fixed: Color, dim: Color, text: Color, variant: Color) {
        for (base in listOf(fixed, dim)) {
            checkPair(text, base)
            checkPair(variant, base)
        }
    }

    private fun checkPair(ink: Color, base: Color, minimum: Float = 4.5f) {
        val a = ink.luminance()
        val b = base.luminance()
        val ratio = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
        assertTrue("$ink on $base gives $ratio, expected at least $minimum",
            ink.alpha == 1f && base.alpha == 1f && ratio >= minimum)
    }
}
