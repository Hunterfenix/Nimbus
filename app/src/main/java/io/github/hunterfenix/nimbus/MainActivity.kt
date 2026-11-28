package io.github.hunterfenix.nimbus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.hunterfenix.nimbus.core.ui.theme.NimbusTheme
import io.github.hunterfenix.nimbus.navigation.NimbusNavigation

/**
 * Unica Activity: tutta la navigazione è in Compose (Navigation 3).
 * ComponentActivity e non AppCompatActivity: con Compose AppCompat non serve e pesa.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Edge-to-edge è obbligatorio da targetSdk 35: disegniamo sotto le barre di sistema
        // e gli inset li gestisce lo Scaffold.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            NimbusTheme {
                NimbusNavigation()
            }
        }
    }
}
