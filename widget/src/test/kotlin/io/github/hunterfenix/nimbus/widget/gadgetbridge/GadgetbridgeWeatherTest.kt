package io.github.hunterfenix.nimbus.widget.gadgetbridge

import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import io.github.hunterfenix.nimbus.core.model.WeatherCode
import io.github.hunterfenix.nimbus.core.model.WeatherModels
import io.github.hunterfenix.nimbus.core.source.http.HttpClientFactory
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoConfig
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoForecastSource
import java.io.File
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Il JSON per Gadgetbridge, generato dalla risposta reale Auto Italia (Guidonia). */
class GadgetbridgeWeatherTest {
    private val forecast = OpenMeteoForecastSource(HttpClientFactory.create("t"), OpenMeteoConfig())
        .parse(File("../core/source/src/test/resources/forecast_auto_italia_real.json").readText(), WeatherModels.AUTO_ITALIA)
    private val now = forecast.current!!.time.plusSeconds(60)
    private val location = SavedLocation(
        id = 1, name = "Guidonia Montecelio", subtitle = "Lazio", countryCode = "IT", point = GeoPoint(41.9936, 12.7224),
        elevation = null, timezone = "Europe/Rome", modelId = WeatherModels.AUTO_ITALIA, sortOrder = 0,
    )
    private val spec = GadgetbridgeWeather.toWeatherSpec(location, location.name, forecast, null, now) { it.name }

    /** Il ricevitore di Gadgetbridge accetta timestamp/codici solo se sono interi JSON. */
    private fun JsonObject.isInt(key: String) = (this[key] as? JsonPrimitive)?.let { !it.isString && it.content.toIntOrNull() != null } == true

    @Test fun `current block uses kelvin and integer timestamps`() {
        assertTrue(spec.isInt("timestamp") && spec.isInt("currentTemp") && spec.isInt("currentConditionCode") && spec.isInt("sunRise"))
        val k = spec["currentTemp"]!!.jsonPrimitive.int
        assertTrue(k in 253..313, "currentTemp=$k K") // −20…+40 °C
        assertTrue(spec["todayMinTemp"]!!.jsonPrimitive.int <= spec["todayMaxTemp"]!!.jsonPrimitive.int)
        assertEquals("Guidonia Montecelio", spec["location"]!!.jsonPrimitive.content)
        assertEquals(0, spec["isCurrentLocation"]!!.jsonPrimitive.int)
        assertTrue(spec["moonPhase"]!!.jsonPrimitive.int in 0..359)
    }

    @Test fun `daily forecasts start tomorrow and hourly covers 48 h`() {
        val days = spec["forecasts"]!!.jsonArray
        val hours = spec["hourly"]!!.jsonArray
        assertTrue(days.size in 9..GadgetbridgeWeather.DAYS, "days=${days.size}")
        assertEquals(GadgetbridgeWeather.HOURS, hours.size)
        val first = hours.first().jsonObject["timestamp"]!!.jsonPrimitive.int
        assertTrue(first > now.epochSecond && first - now.epochSecond <= 3600)
        // Il primo giorno è domani: la sua alba è dopo la mezzanotte locale di domani.
        val tomorrow = LocalDate.ofInstant(now, forecast.zone).plusDays(1).atStartOfDay(forecast.zone).toEpochSecond()
        assertTrue(days.first().jsonObject["sunRise"]!!.jsonPrimitive.int > tomorrow)
        days.forEach { d -> assertTrue(d.jsonObject.isInt("minTemp") && d.jsonObject.isInt("conditionCode")) }
    }

    @Test fun `every wmo code maps to a known openweathermap code`() {
        val valid = (200..232) + (300..321) + (500..531) + (600..622) + (700..781) + (800..804) + 3200
        WeatherCode.entries.forEach { assertTrue(GadgetbridgeWeather.owmCode(it) in valid, it.name) }
        assertEquals(273, GadgetbridgeWeather.kelvin(0.0))
        assertEquals(256, GadgetbridgeWeather.kelvin(-17.4))
    }

    @Test fun `moon phase is near full on 2026-11-24`() {
        // Luna piena il 24 novembre 2026 (≈ 14:53 UTC).
        val deg = GadgetbridgeWeather.moonPhaseDeg(Instant.parse("2026-11-24T15:00:00Z"))
        assertTrue(deg in 170..190, "deg=$deg")
    }
}
