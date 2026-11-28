package io.github.hunterfenix.nimbus.core.source.openmeteo

import io.github.hunterfenix.nimbus.core.model.WeatherCode
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OpenMeteoForecastParserTest {

    private fun fixture(name: String) = javaClass.getResource("/$name")!!.readText()

    private val forecast by lazy { OpenMeteoForecastParser.parse(fixture("forecast_guidonia_synthetic.json")) }

    @Test fun `header fields`() {
        assertEquals(41.98, forecast.gridPoint.latitude)
        assertEquals(94.0, forecast.elevation)
        assertEquals(ZoneId.of("Europe/Rome"), forecast.zone)
    }

    @Test fun `current conditions`() {
        val c = forecast.current!!
        assertEquals(Instant.parse("2026-11-29T09:15:00Z"), c.time)
        assertEquals(11.8, c.temperature)
        assertEquals(WeatherCode.PartlyCloudy, c.weatherCode)
        assertTrue(c.isDay)
        assertEquals(225.0, c.windDirection)
    }

    @Test fun `hourly series keeps nulls instead of inventing zeros`() {
        assertEquals(48, forecast.hourly.size)
        assertEquals(Instant.parse("2026-11-28T23:00:00Z"), forecast.hourly.first().time)
        assertEquals(0.0, forecast.hourly[39].uvIndex)
        assertNull(forecast.hourly[40].uvIndex) // oltre l'orizzonte del modello
        assertEquals(WeatherCode.RainModerate, forecast.hourly[31].weatherCode)
        assertEquals(80.0, forecast.hourly[31].precipitationProbability)
    }

    @Test fun `daily dates are local dates of the location`() {
        // time[0] = 2026-11-28T23:00Z = mezzanotte del 29 a Roma (UTC+1): deve dare il 29, non il 28.
        assertEquals(LocalDate.of(2026, 11, 29), forecast.daily[0].date)
        assertEquals(LocalDate.of(2026, 12, 1), forecast.daily[2].date)
        assertEquals(Instant.parse("2026-11-29T06:05:00Z"), forecast.daily[0].sunrise)
    }

    @Test fun `unknown codes, zero sunrise and missing values are tolerated`() {
        val d = forecast.daily[2]
        assertEquals(WeatherCode.Unknown, d.weatherCode)
        assertNull(d.sunrise)
        assertNull(d.temperatureMin)
    }

    @Test fun `nowcast has 15 minute steps`() {
        assertEquals(8, forecast.nowcast.size)
        assertEquals(900, forecast.nowcast[1].time.epochSecond - forecast.nowcast[0].time.epochSecond)
        assertEquals(0.6, forecast.nowcast[5].precipitation)
    }

    @Test fun `missing column becomes nulls, mismatched column is a parse error`() {
        val noSnow = fixture("forecast_guidonia_synthetic.json").replace("\"snowfall\":", "\"snowfall_x\":")
        assertTrue(OpenMeteoForecastParser.parse(noSnow).hourly.all { it.snowfall == null })

        val broken = """{"latitude":1,"longitude":2,"hourly":{"time":[1,2,3],"temperature_2m":[1.0]}}"""
        val e = assertFailsWith<WeatherSourceException> { OpenMeteoForecastParser.parse(broken) }
        assertIs<SourceError.Parse>(e.error)
    }

    @Test fun `garbage is a parse error, not a crash`() {
        val e = assertFailsWith<WeatherSourceException> { OpenMeteoForecastParser.parse("<html>502</html>") }
        assertIs<SourceError.Parse>(e.error)
    }

    @Test fun `model suffix selects the right columns`() {
        val multi = """{"latitude":42,"longitude":12.7,"timezone":"Europe/Rome","utc_offset_seconds":3600,
            "hourly":{"time":[1795906800],"temperature_2m_ecmwf_ifs025":[7.5],"temperature_2m_icon_eu":[8.5]}}"""
        assertEquals(7.5, OpenMeteoForecastParser.parse(multi, "_ecmwf_ifs025").hourly[0].temperature)
        assertEquals(8.5, OpenMeteoForecastParser.parse(multi, "_icon_eu").hourly[0].temperature)
    }
}
