package io.github.hunterfenix.nimbus.feature.forecast

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.hunterfenix.nimbus.core.data.repository.ForecastState
import io.github.hunterfenix.nimbus.core.model.EnsembleHour
import io.github.hunterfenix.nimbus.core.model.EnsembleSummary
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.PrecipitationUnit
import io.github.hunterfenix.nimbus.core.model.PressureUnit
import io.github.hunterfenix.nimbus.core.model.TemperatureUnit
import io.github.hunterfenix.nimbus.core.model.UnitPreferences
import io.github.hunterfenix.nimbus.core.model.WindSpeedUnit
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
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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
        // Primo intervallo con ≥ 0.1 mm (WET_THRESHOLD_MM): 10:45–11:00 ora di Roma.
        compose.onNodeWithText("Precipitazioni dalle 10:45").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/forecast_it_light.png")
    }

    @Test fun forecastDark() {
        render(loaded, ThemeMode.Dark)
        compose.onRoot().captureRoboImage("src/test/screenshots/forecast_it_dark.png")
    }

    /**
     * Telefono piccolo (320 dp) con caratteri grandi: è il caso in cui le schede dei dettagli
     * vanno a capo in modo diverso. Le schede di una stessa riga devono avere la stessa altezza.
     */
    @Test
    @Config(sdk = [36], qualifiers = "en-rUS-w320dp-h2400dp-xhdpi", fontScale = 1.3f)
    fun compactPhoneLargeFont() {
        render(loaded, ThemeMode.Light)
        val tiles = compose.onAllNodesWithTag(DETAIL_TILE_TAG).fetchSemanticsNodes()
        assertTrue(tiles.size >= 8, "expected all detail tiles, got ${tiles.size}")
        tiles.groupBy { it.boundsInRoot.top }.values.forEach { row ->
            assertEquals(2, row.size, "two tiles per row on a 320 dp phone")
            assertEquals(row[0].boundsInRoot.height, row[1].boundsInRoot.height, 0.5f, "tiles in a row must be equally tall")
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/forecast_en_compact_large_font.png")
    }

    /**
     * Grafici con tre serie (nubi, umidità) nei due temi: le linee devono restare distinguibili
     * per colore e tratto qualunque sia il tema, perché non usano i colori dinamici.
     */
    private fun captureMultiSeriesCharts(mode: ThemeMode) {
        render(loaded, mode)
        val name = mode.name.lowercase()
        compose.onNodeWithText("Clouds").performScrollTo().performClick()
        compose.onNodeWithText("high").assertExists() // voce della legenda
        compose.onRoot().captureRoboImage("src/test/screenshots/charts_en_clouds_$name.png")
        // "Humidity" è anche il titolo di una scheda dei dettagli: la scheda del grafico viene prima.
        compose.onAllNodesWithText("Humidity").onFirst().performScrollTo().performClick()
        compose.onNodeWithText("dew point").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/charts_en_humidity_$name.png")
        // Dito sul grafico: riquadro con ora e valori.
        compose.onNode(hasContentDescription("Temperature, dew point", substring = true)).performTouchInput { click(percentOffset(0.35f, 0.5f)) }
        compose.onRoot().captureRoboImage("src/test/screenshots/charts_en_humidity_touch_$name.png")
    }

    @Test
    @Config(sdk = [36], qualifiers = "en-rUS-w412dp-h2400dp-xxhdpi")
    fun multiSeriesChartsLight() = captureMultiSeriesCharts(ThemeMode.Light)

    @Test
    @Config(sdk = [36], qualifiers = "en-rUS-w412dp-h2400dp-xxhdpi")
    fun multiSeriesChartsDark() = captureMultiSeriesCharts(ThemeMode.Dark)

    /** Cambiare grafico non deve spostare il resto della pagina (la legenda ha altezza fissa). */
    @Test
    @Config(sdk = [36], qualifiers = "en-rUS-w320dp-h2400dp-xhdpi", fontScale = 1.3f)
    fun switchingChartTabsDoesNotShiftTheLayout() {
        render(loaded, ThemeMode.Light)
        fun tilesTop() = compose.onAllNodesWithTag(DETAIL_TILE_TAG).fetchSemanticsNodes().first().boundsInRoot.top
        val initial = tilesTop()
        for (tab in listOf("Precipitation", "Wind", "Clouds", "Pressure", "Humidity", "Temperature")) {
            compose.onAllNodesWithText(tab).onFirst().performScrollTo().performClick()
            assertEquals(initial, tilesTop(), 0.5f, "content below the chart moved after selecting $tab")
        }
    }

    /**
     * Telefono in una lingua non tradotta (francese): l'app è in inglese e anche date e numeri
     * seguono l'inglese, non il francese (niente "lun." accanto a testo inglese).
     */
    @Test
    @Config(sdk = [36], qualifiers = "fr-rFR-w412dp-h2400dp-xxhdpi")
    fun unsupportedPhoneLanguageFallsBackToEnglish() {
        render(loaded, ThemeMode.Light)
        compose.onNodeWithText("Updated 5 min ago").assertExists()
        compose.onAllNodesWithText("Mon", substring = true, useUnmergedTree = true).onFirst().assertExists() // giorno della settimana in inglese
        compose.onAllNodesWithText("lun.", substring = true, useUnmergedTree = true).assertCountEquals(0)
    }

    /** Primo avvio nel tema scuro: il testo deve essere chiaro, non nero sul fondo scuro. */
    @Test
    @Config(sdk = [36], qualifiers = "en-rUS-w412dp-h900dp-xxhdpi")
    fun firstLaunchDark() {
        compose.setContent {
            NimbusTheme(themeMode = ThemeMode.Dark, dynamicColor = false) {
                EmptyHome(locating = false, message = null, showSettings = false, onUseLocation = {}, onSearch = {})
            }
        }
        compose.onNodeWithText("No locations yet").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/first_launch_en_dark.png")
    }

    /** La previsione giornaliera mostra solo i giorni scelti nelle impostazioni. */
    @Test fun dailyForecastFollowsTheConfiguredLength() {
        compose.setContent {
            NimbusTheme(themeMode = ThemeMode.Light, dynamicColor = false) {
                ForecastContent(ForecastUiState(loaded, now, forecastDays = 2), onRefresh = {})
            }
        }
        compose.onNodeWithText("Previsione a 2 giorni").assertExists()
    }

    /** Con l'ensemble, sotto ogni ora c'è l'intervallo P10–P90 della temperatura. */
    @Test
    @Config(sdk = [36], qualifiers = "en-rUS-w412dp-h2400dp-xxhdpi")
    fun hourlyShowsEnsembleRange() {
        val ensemble = EnsembleSummary(
            hours = forecast.hourly.map { h ->
                val t = h.temperature ?: 10.0
                EnsembleHour(h.time, 91, t - 2, t, t + 2, null, null, null)
            },
            days = emptyList(),
            membersPerModel = mapOf("ecmwf" to 51, "icon" to 40),
        )
        render(loaded.copy(ensemble = ensemble), ThemeMode.Light)
        compose.onNodeWithText("Small numbers", substring = true).assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/hourly_range_en_light.png")
    }

    /** Unità statunitensi: valori convertiti ovunque, grafici compresi. */
    @Test
    @Config(sdk = [36], qualifiers = "en-rUS-w412dp-h2400dp-xxhdpi")
    fun usUnits() {
        val us = UnitPreferences(TemperatureUnit.Fahrenheit, WindSpeedUnit.MilesPerHour, PressureUnit.InchesOfMercury, PrecipitationUnit.Inches)
        compose.setContent {
            NimbusTheme(themeMode = ThemeMode.Light, dynamicColor = false) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    ForecastContent(ForecastUiState(loaded, now), onRefresh = {}, units = us)
                }
            }
        }
        for (unit in listOf(" mph", " inHg", " mi")) {
            assertTrue(
                compose.onAllNodesWithText(unit, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(),
                "no value shown in$unit",
            )
        }
        compose.onAllNodesWithText(" km/h", substring = true, useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithText("Pressure").onFirst().performScrollTo().performClick()
        compose.onRoot().captureRoboImage("src/test/screenshots/forecast_en_us_units.png")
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
