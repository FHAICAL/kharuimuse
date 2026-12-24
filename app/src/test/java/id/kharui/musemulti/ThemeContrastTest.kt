package id.kharui.musemulti

import androidx.compose.ui.graphics.Color
import id.kharui.musemulti.presentation.theme.KharuiLightColorScheme
import id.kharui.musemulti.presentation.theme.OnSuccess
import id.kharui.musemulti.presentation.theme.OnSuccessContainer
import id.kharui.musemulti.presentation.theme.OnWarning
import id.kharui.musemulti.presentation.theme.OnWarningContainer
import id.kharui.musemulti.presentation.theme.Success
import id.kharui.musemulti.presentation.theme.SuccessContainer
import id.kharui.musemulti.presentation.theme.Warning
import id.kharui.musemulti.presentation.theme.WarningContainer
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class ThemeContrastTest {
    @Test
    fun `permukaan utama benar-benar terang dan primary biru`() {
        val scheme = KharuiLightColorScheme
        assertTrue(luminance(scheme.background) > 0.85)
        assertTrue(luminance(scheme.surface) > 0.95)
        assertTrue(luminance(scheme.surfaceVariant) > 0.75)
        assertTrue(scheme.primary.blue > scheme.primary.red)
        assertTrue(scheme.primary.blue > scheme.primary.green)
    }

    @Test
    fun `pasangan teks utama memenuhi kontras WCAG AA`() {
        val scheme = KharuiLightColorScheme
        val pairs = listOf(
            scheme.onPrimary to scheme.primary,
            scheme.onPrimaryContainer to scheme.primaryContainer,
            scheme.onSecondary to scheme.secondary,
            scheme.onSecondaryContainer to scheme.secondaryContainer,
            scheme.onTertiary to scheme.tertiary,
            scheme.onTertiaryContainer to scheme.tertiaryContainer,
            scheme.onBackground to scheme.background,
            scheme.onSurface to scheme.surface,
            scheme.onSurfaceVariant to scheme.surfaceVariant,
            scheme.onSurfaceVariant to scheme.surface,
            scheme.onSurfaceVariant to scheme.background,
            scheme.onError to scheme.error,
            scheme.onErrorContainer to scheme.errorContainer,
            scheme.inverseOnSurface to scheme.inverseSurface,
            OnSuccess to Success,
            OnSuccessContainer to SuccessContainer,
            OnWarning to Warning,
            OnWarningContainer to WarningContainer,
            Success to scheme.surface,
            Warning to scheme.surface,
            scheme.error to scheme.surface,
            scheme.primary to scheme.surface,
        )
        pairs.forEach { (foreground, background) ->
            assertTrue(
                "Kontras $foreground di atas $background hanya ${contrast(foreground, background)}",
                contrast(foreground, background) >= 4.5,
            )
        }
    }

    @Test
    fun `outline cukup terlihat di permukaan terang`() {
        val scheme = KharuiLightColorScheme
        assertTrue(contrast(scheme.outline, scheme.surface) >= 3.0)
        assertTrue(contrast(scheme.outline, scheme.background) >= 3.0)
    }

    private fun contrast(foreground: Color, background: Color): Double {
        val first = luminance(foreground)
        val second = luminance(background)
        return (max(first, second) + 0.05) / (min(first, second) + 0.05)
    }

    private fun luminance(color: Color): Double {
        fun channel(value: Float): Double {
            val channel = value.toDouble()
            return if (channel <= 0.04045) {
                channel / 12.92
            } else {
                ((channel + 0.055) / 1.055).pow(2.4)
            }
        }
        return 0.2126 * channel(color.red) +
            0.7152 * channel(color.green) +
            0.0722 * channel(color.blue)
    }
}
