package id.kharui.musemulti.presentation.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val DarkScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    tertiary = DarkTertiary,
    background = DarkBackground,
    surface = DarkSurface,
    surfaceVariant = DarkSurfaceVariant,
    onBackground = DarkOnBackground,
    onSurface = DarkOnSurface,
    onSurfaceVariant = DarkOnSurfaceVariant,
    error = DarkError,
)

private val LightScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    secondary = LightSecondary,
    tertiary = LightTertiary,
    background = LightBackground,
    surface = LightSurface,
    surfaceVariant = LightSurfaceVariant,
    onBackground = LightOnBackground,
    onSurface = LightOnSurface,
    onSurfaceVariant = LightOnSurfaceVariant,
    error = LightError,
)

/**
 * Tema Material 3 KharuiMuse.
 *
 * Aplikasi ini default-nya GELAP (identitas sejak versi Java); parameter
 * [darkTheme] sengaja default `true`, bukan mengikuti sistem, agar sesi
 * WebView dan layar manager konsisten. Skema terang tetap disediakan.
 */
@Composable
fun KharuiMuseTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkScheme else LightScheme,
        typography = KharuiTypography,
        content = content,
    )
}

/** Varian mengikuti sistem — disediakan bila suatu saat dibutuhkan. */
@Composable
fun KharuiMuseThemeSystem(
    content: @Composable () -> Unit,
) {
    KharuiMuseTheme(darkTheme = isSystemInDarkTheme(), content = content)
}
