package io.github.hunterfenix.nimbus.feature.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.hunterfenix.nimbus.core.model.Appearance
import io.github.hunterfenix.nimbus.core.model.LocationMode
import io.github.hunterfenix.nimbus.core.model.PrecipitationUnit
import io.github.hunterfenix.nimbus.core.model.PressureUnit
import io.github.hunterfenix.nimbus.core.model.TemperatureUnit
import io.github.hunterfenix.nimbus.core.model.ThemeMode
import io.github.hunterfenix.nimbus.core.model.UnitPreferences
import io.github.hunterfenix.nimbus.core.model.UnitSettings
import io.github.hunterfenix.nimbus.core.model.WindSpeedUnit
import io.github.hunterfenix.nimbus.core.ui.locale.AppLanguage
import io.github.hunterfenix.nimbus.core.ui.theme.NimbusTheme
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "en-rUS-w412dp-h1800dp-xxhdpi")
class SettingsScreenTest {
    @get:Rule val compose = createComposeRule()

    private val state = SettingsUiState(
        appVersion = "0.7.1",
        language = AppLanguage.System,
        appearance = Appearance(ThemeMode.System, dynamicColor = true),
        locationMode = LocationMode.Approximate,
        alertsOn = true,
        gadgetbridge = SettingsViewModel.GadgetbridgeUi(available = false),
    )

    private fun render(state: SettingsUiState, actions: SettingsActions = SettingsActions(), theme: ThemeMode = ThemeMode.Light) {
        compose.setContent {
            NimbusTheme(themeMode = theme, dynamicColor = false) {
                Surface(color = MaterialTheme.colorScheme.surface) { SettingsContent(state, actions) }
            }
        }
    }

    @Test fun `all sections are shown`() {
        render(state)
        for (text in listOf("Language", "Theme", "My location", "Weather alerts", "Gadgetbridge", "Version", "Source code")) {
            compose.onNodeWithText(text).performScrollTo().assertExists()
        }
        compose.onRoot().captureRoboImage("src/test/screenshots/settings_en_light.png")
    }

    @Test
    @Config(sdk = [36], qualifiers = "it-rIT-w412dp-h1800dp-xxhdpi")
    fun `italian and dark`() {
        render(state, theme = ThemeMode.Dark)
        compose.onNodeWithText("Impostazioni").assertExists()
        compose.onNodeWithText("Lingua del telefono").assertExists()
        compose.onRoot().captureRoboImage("src/test/screenshots/settings_it_dark.png")
    }

    @Test fun `choosing a theme reports it`() {
        var chosen: ThemeMode? = null
        render(state, SettingsActions(onTheme = { chosen = it }))
        compose.onNodeWithText("Theme").performClick()
        compose.onNodeWithText("Dark").performClick()
        assertEquals(ThemeMode.Dark, chosen)
    }

    @Test fun `choosing a language reports it, with the language names in their own language`() {
        var chosen: AppLanguage? = null
        render(state, SettingsActions(onLanguage = { chosen = it }))
        compose.onNodeWithText("Language").performClick()
        compose.onNodeWithText("English").assertExists()
        compose.onNodeWithText("Italiano").performClick()
        assertEquals(AppLanguage.Italian, chosen)
    }

    @Test fun `forecast length defaults to 7 days and can be changed`() {
        var days: Int? = null
        render(state, SettingsActions(onForecastDays = { days = it }))
        compose.onNodeWithText("7 days").assertExists()
        compose.onNodeWithText("Forecast length").performClick()
        compose.onNodeWithText("10 days").performClick()
        assertEquals(10, days)
    }

    @Test fun `units default to the region and can be fixed one by one`() {
        var units: UnitSettings? = null
        val us = UnitPreferences(TemperatureUnit.Fahrenheit, WindSpeedUnit.MilesPerHour, PressureUnit.InchesOfMercury, PrecipitationUnit.Inches)
        render(state.copy(unitDefaults = us), SettingsActions(onUnits = { units = it }))
        compose.onNodeWithText("Automatic: Fahrenheit (°F)").performScrollTo().assertExists()
        compose.onNodeWithText("Automatic: Miles per hour (mph)").performScrollTo().assertExists()
        compose.onNodeWithText("Temperature").performScrollTo().performClick()
        compose.onNodeWithText("Celsius (°C)").performClick()
        assertEquals(UnitSettings(temperature = TemperatureUnit.Celsius), units)
    }

    @Test fun `alerts switch toggles from the whole row`() {
        var alerts: Boolean? = null
        render(state.copy(alertsOn = false), SettingsActions(onAlerts = { alerts = it }))
        compose.onNodeWithText("Weather alerts").performScrollTo().performClick()
        assertEquals(true, alerts)
    }

    @Test fun `snow tracker has its own switch`() {
        var snow: Boolean? = null
        var alerts: Boolean? = null
        render(state.copy(snowTrackerOn = true), SettingsActions(onSnowTracker = { snow = it }, onAlerts = { alerts = it }))
        compose.onNodeWithText("Snow tracker").performScrollTo().performClick()
        assertEquals(false, snow)
        assertEquals(null, alerts)
    }
}
