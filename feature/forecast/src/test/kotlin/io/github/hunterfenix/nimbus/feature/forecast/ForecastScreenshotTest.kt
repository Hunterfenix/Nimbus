package io.github.hunterfenix.nimbus.feature.forecast

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.hunterfenix.nimbus.core.data.repository.ForecastState
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoForecastParser
import io.github.hunterfenix.nimbus.core.ui.theme.NimbusTheme
import io.github.hunterfenix.nimbus.core.ui.theme.ThemeMode
import java.time.Instant
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renderizza la schermata sulla JVM (Robolectric + grafica nativa) e la salva in PNG
 * (Roborazzi). Due usi:
 *  - vedere la UI senza telefono né emulatore (src/test/screenshots/);
 *  - `./gradlew verifyRoborazziDebug` confronta con le immagini salvate e fallisce se la
 *    UI cambia senza volerlo.
 * Finestra alta 2400dp per catturare tutta la pagina in un'immagine.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "it-rIT-w412dp-h2400dp-xxhdpi")
class ForecastScreenshotTest {

    @get:Rule val compose = createComposeRule()

    private val now = Instant.parse("2026-11-29T09:20:00Z") // 10:20 a Roma
    private val forecast = OpenMeteoForecastParser.parse(javaClass.getResource("/forecast.json")!!.readText())
    private val location = SavedLocation(
        1, "Guidonia Montecelio", "Provincia di Roma, Lazio, Italia", "IT",
        GeoPoint(41.9936, 12.7224), 92.0, "Europe/Rome", "best_match", 0,
    )

    private fun render(state: ForecastState, mode: ThemeMode) {
        compose.setContent {
            NimbusTheme(themeMode = mode, dynamicColor = false) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    ForecastContent(ForecastUiState(state, now), onRefresh = {})
                }
            }
        }
    }

    private val loaded = ForecastState(
        location = location, forecast = forecast, fetchedAt = now.minusSeconds(300), isLoading = false,
    )

    @Test fun forecastLight() {
        render(loaded, ThemeMode.Light)
        compose.onNodeWithText("Prossime 48 ore").assertExists()
        compose.onNodeWithText("Aggiornato 5 min fa").assertExists()
        compose.onNodeWithText("Previsione a 3 giorni").assertExists() // la fixture ha 3 giorni
        compose.onNodeWithText("Precipitazioni dalle 11:00").assertExists() // primo 15' bagnato: 11:00–11:15
        compose.onRoot().captureRoboImage("src/test/screenshots/forecast_it_light.png")
    }

    @Test fun forecastDark() {
        render(loaded, ThemeMode.Dark)
        compose.onRoot().captureRoboImage("src/test/screenshots/forecast_it_dark.png")
    }

    @Test fun offlineWithStaleCache() {
        render(loaded.copy(fetchedAt = now.minusSeconds(5 * 3600), error = SourceError.Network), ThemeMode.Light)
        compose.onNodeWithText("Offline: mostro l’ultima previsione scaricata").assertExists()
        compose.onNodeWithText("Dati vecchi di 5 h").assertExists()
    }

    @Test fun rateLimitedWithoutCache() {
        render(ForecastState(location = location, error = SourceError.RateLimited("limit"), isLoading = false), ThemeMode.Light)
        compose.onNodeWithText("Limite di richieste Open-Meteo raggiunto: riprovo più tardi").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/forecast_it_rate_limited.png")
    }
}
