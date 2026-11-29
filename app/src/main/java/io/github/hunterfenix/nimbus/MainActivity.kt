package io.github.hunterfenix.nimbus

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import io.github.hunterfenix.nimbus.core.model.ThemeMode
import io.github.hunterfenix.nimbus.core.ui.locale.AppLocales
import io.github.hunterfenix.nimbus.core.ui.theme.NimbusTheme
import io.github.hunterfenix.nimbus.navigation.NimbusNavigation
import io.github.hunterfenix.nimbus.widget.radar.EXTRA_OPEN
import io.github.hunterfenix.nimbus.widget.radar.OPEN_RADAR
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.koin.android.ext.android.inject
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import io.github.hunterfenix.nimbus.core.ui.units.LocalUnitPreferences
import io.github.hunterfenix.nimbus.core.ui.units.RegionalUnits

/**
 * Unica Activity: tutta la navigazione è in Compose (Navigation 3).
 * ComponentActivity e non AppCompatActivity: con Compose AppCompat non serve e pesa.
 */
class MainActivity : ComponentActivity() {
    private val settings: SettingsRepository by inject()

    // Lingua scelta nell'app su Android < 13 (da Android 13 la applica il sistema).
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocales.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Edge-to-edge è obbligatorio da targetSdk 35: disegniamo sotto le barre di sistema
        // e gli inset li gestisce lo Scaffold.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Tap sul widget radar → si apre direttamente la mappa.
        val openRadar = intent?.getStringExtra(EXTRA_OPEN) == OPEN_RADAR
        // Tema letto prima del primo frame (DataStore risponde in pochi ms): niente lampo chiaro
        // → scuro all'avvio quando il tema scelto è diverso da quello del telefono.
        val initialAppearance = runBlocking { settings.appearance.first() }
        val initialUnits = runBlocking { settings.unitSettings.first() }
        setContent {
            val appearance by settings.appearance.collectAsStateWithLifecycle(initialAppearance)
            val unitSettings by settings.unitSettings.collectAsStateWithLifecycle(initialUnits)
            // Si ricalcola anche quando cambia la configurazione (es. regione del telefono).
            val units = remember(unitSettings, LocalConfiguration.current) { RegionalUnits.resolve(unitSettings) }
            val dark = when (appearance.theme) {
                ThemeMode.System -> isSystemInDarkTheme()
                ThemeMode.Light -> false
                ThemeMode.Dark -> true
            }
            // Icone delle barre di sistema chiare o scure secondo il tema dell'app, non del telefono.
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(LIGHT_NAV_SCRIM, DARK_NAV_SCRIM) { dark },
                )
                onDispose { }
            }
            NimbusTheme(themeMode = appearance.theme, dynamicColor = appearance.dynamicColor) {
                // Surface alla radice: fondo e colore del testo del tema per ogni schermata,
                // anche per quelle che non usano uno Scaffold.
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    CompositionLocalProvider(LocalUnitPreferences provides units) {
                        NimbusNavigation(openRadar = openRadar)
                    }
                }
            }
        }
    }

    private companion object {
        // Gli stessi veli semitrasparenti che androidx.activity usa di default per la barra a 3 tasti.
        val LIGHT_NAV_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
        val DARK_NAV_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }
}
