package io.github.hunterfenix.nimbus

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.hunterfenix.nimbus.core.ui.locale.AppLocales
import io.github.hunterfenix.nimbus.core.ui.theme.NimbusTheme
import io.github.hunterfenix.nimbus.navigation.NimbusNavigation
import io.github.hunterfenix.nimbus.widget.radar.EXTRA_OPEN
import io.github.hunterfenix.nimbus.widget.radar.OPEN_RADAR

/**
 * Unica Activity: tutta la navigazione è in Compose (Navigation 3).
 * ComponentActivity e non AppCompatActivity: con Compose AppCompat non serve e pesa.
 */
class MainActivity : ComponentActivity() {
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
        setContent {
            NimbusTheme {
                NimbusNavigation(openRadar = openRadar)
            }
        }
    }
}
