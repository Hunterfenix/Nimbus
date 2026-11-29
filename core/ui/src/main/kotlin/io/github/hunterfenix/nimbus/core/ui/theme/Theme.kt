package io.github.hunterfenix.nimbus.core.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** Preferenza tema dell'utente (definita in core:model perché la salvano le impostazioni). */
typealias ThemeMode = io.github.hunterfenix.nimbus.core.model.ThemeMode

// Palette di fallback per Android < 12 o con i colori dinamici disattivati:
// blu "cielo" come primario, toni scelti dal Material Theme Builder per contrasto AA.
private val LightColors = lightColorScheme(
    primary = Color(0xFF2B6487),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC9E6FF),
    onPrimaryContainer = Color(0xFF001E2F),
    secondary = Color(0xFF50606F),
    tertiary = Color(0xFF66587B),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF98CDF5),
    onPrimary = Color(0xFF00344E),
    primaryContainer = Color(0xFF064C6E),
    onPrimaryContainer = Color(0xFFC9E6FF),
    secondary = Color(0xFFB7C9DA),
    tertiary = Color(0xFFD1BFE7),
)

/**
 * Tema dell'app. Su Android 12+ i colori "dinamici" vengono estratti dallo sfondo del
 * sistema: è una API di AOSP (Monet), non dipende dai Google Play Services, quindi funziona
 * su qualunque telefono. Il risultato però varia con lo sfondo e con il produttore, per cui
 * i dati dei grafici NON usano questi colori ma la palette fissa ChartPalette.
 */
@Composable
fun NimbusTheme(
    themeMode: ThemeMode = ThemeMode.System,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        dark -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = colors, content = content)
}
