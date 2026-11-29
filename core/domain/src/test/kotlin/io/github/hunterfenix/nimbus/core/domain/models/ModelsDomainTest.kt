package io.github.hunterfenix.nimbus.core.domain.models

import io.github.hunterfenix.nimbus.core.model.DailyPoint
import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.HourlyPoint
import io.github.hunterfenix.nimbus.core.model.WeatherCode
import io.github.hunterfenix.nimbus.core.model.WeatherModels
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelsDomainTest {
    private val zone = ZoneId.of("Europe/Rome")
    private val t0 = Instant.parse("2026-11-28T23:00:00Z") // mezzanotte locale del 29

    private fun hour(i: Int, temp: Double?, rain: Double? = 0.0, uv: Double? = null, code: WeatherCode = WeatherCode.ClearSky, dir: Double? = null, wind: Double? = null) =
        HourlyPoint(
            t0.plusSeconds(3600L * i), temp, null, null, null, null, rain, null, code,
            null, null, null, null, null, null, wind, dir, null, uv, true,
        )

    private fun forecast(hours: List<HourlyPoint>, daily: List<DailyPoint> = emptyList()) =
        Forecast(GeoPoint(42.0, 12.7), 90.0, zone, null, emptyList(), hours, daily)

    @Test fun `auto italia uses icon-2i inside its horizon and ecmwf after`() {
        // ICON-2I: 72 ore valide, poi null. ECMWF: 96 ore. ICON-2I non ha l'UV.
        val icon = forecast((0 until 96).map { hour(it, if (it < 72) 10.0 else null, uv = null, code = WeatherCode.Fog) })
        val ecmwf = forecast((0 until 96).map { hour(it, 20.0, uv = 3.0, code = WeatherCode.RainSlight) })
        val merged = AutoItaliaMerger.merge(icon, ecmwf)

        assertEquals(10.0, merged.hourly[71].temperature)
        assertEquals(20.0, merged.hourly[72].temperature)
        assertEquals(3.0, merged.hourly[10].uvIndex) // variabile mancante → ripiego per variabile
        assertEquals(WeatherCode.Fog, merged.hourly[10].weatherCode)
        assertEquals(WeatherCode.RainSlight, merged.hourly[80].weatherCode)
        assertEquals(t0.plusSeconds(3600L * 71), AutoItaliaMerger.primaryHorizon(icon))
    }

    @Test fun `current conditions are merged field by field`() {
        val t = Instant.parse("2026-11-29T22:15:00Z")
        fun cur(temp: Double?, code: WeatherCode, gusts: Double?) =
            io.github.hunterfenix.nimbus.core.model.CurrentConditions(t, temp, null, null, false, null, code, null, null, null, null, gusts)
        // Come ICON-2I sul telefono: temperatura sì, weather_code no.
        val icon = forecast(listOf(hour(0, 7.0))).copy(current = cur(7.0, WeatherCode.Unknown, null))
        val ecmwf = forecast(listOf(hour(0, 8.0))).copy(current = cur(8.0, WeatherCode.Overcast, 30.0))
        val c = AutoItaliaMerger.merge(icon, ecmwf).current!!
        assertEquals(7.0, c.temperature)
        assertEquals(WeatherCode.Overcast, c.weatherCode)
        assertEquals(30.0, c.windGusts)
    }

    @Test fun `merged daily is recomputed so the boundary day mixes models honestly`() {
        val icon = forecast((0 until 96).map { hour(it, if (it < 60) 10.0 else null) })
        val ecmwf = forecast(
            (0 until 96).map { hour(it, 20.0) },
            daily = listOf(DailyPoint(LocalDate.of(2026, 11, 29), WeatherCode.ClearSky, 99.0, -99.0, null, null,
                Instant.parse("2026-11-29T06:05:00Z"), null, 3.0e4, null, null, null, null, null, null, null)),
        )
        val d = AutoItaliaMerger.merge(icon, ecmwf).daily
        assertEquals(4, d.size)
        assertEquals(10.0, d[0].temperatureMax) // giorno 1: tutto ICON-2I, NON il 99 del giornaliero ECMWF
        assertEquals(20.0, d[2].temperatureMax) // giorno 3: 12 h ICON (10°) + 12 h ECMWF (20°)
        assertEquals(10.0, d[2].temperatureMin)
        assertEquals(Instant.parse("2026-11-29T06:05:00Z"), d[0].sunrise) // astronomia da ECMWF
    }

    @Test fun `a day with only a few valid hours is dropped`() {
        // 2 giorni di ore, ma il secondo ha la temperatura solo nelle prime 3 ore (fine orizzonte).
        val hours = (0 until 48).map { hour(it, if (it < 27) 5.0 + it else null) }
        val d = DailyAggregator.fromHourly(hours, zone)
        assertEquals(1, d.size)
    }

    @Test fun `daily precipitation belongs to the hour before the timestamp`() {
        // 1 mm nell'ora che termina a mezzanotte (timestamp 00:00 del giorno dopo) → giorno precedente.
        val hours = (0 until 48).map { hour(it, 5.0, rain = if (it == 24) 1.0 else 0.0) }
        val d = DailyAggregator.fromHourly(hours, zone)
        assertEquals(1.0, d[0].precipitationSum)
        assertEquals(1.0, d[0].precipitationHours)
    }

    @Test fun `dominant wind direction is a vector mean`() {
        val hours = listOf(hour(0, 1.0, dir = 350.0, wind = 10.0), hour(1, 1.0, dir = 10.0, wind = 10.0))
        val d = DailyAggregator.dominantDirection(hours)!!
        assertTrue(d < 0.001 || d > 359.999, "expected north, got $d") // la media aritmetica darebbe 180°
        assertNull(DailyAggregator.dominantDirection(listOf(hour(0, 1.0))))
    }

    @Test fun `catalog and defaults`() {
        val guidonia = GeoPoint(41.99, 12.72)
        assertEquals(WeatherModels.AUTO_ITALIA, WeatherModels.defaultFor(guidonia))
        assertEquals(WeatherModels.BEST_MATCH, WeatherModels.defaultFor(GeoPoint(52.52, 13.40))) // Berlino
        assertTrue(WeatherModels.AROME_HD.covers(guidonia)) // AROME HD arriva a 16° E
        assertTrue(!WeatherModels.ICON_D2.covers(guidonia)) // ICON-D2 si ferma a 43.18° N
        assertEquals(listOf("italia_meteo_arpae_icon_2i", "ecmwf_ifs"), WeatherModels.apiModels(WeatherModels.AUTO_ITALIA))
        assertEquals(emptyList(), WeatherModels.apiModels(WeatherModels.BEST_MATCH))
    }

    @Test fun `model agreement summary`() {
        fun f(rainDay2: Double, tmax: Double) = forecast(
            (0 until 72).map { i -> hour(i, if (i % 24 == 14) tmax else 5.0, rain = if (i in 30..33) rainDay2 / 4 else 0.0) },
        )
        val byModel = mapOf("a" to f(0.0, 12.0), "b" to f(8.0, 13.0), "c" to f(0.2, 18.0))
        val days = ModelAgreement.summarize(byModel, zone) { it.uppercase() }
        assertEquals(ModelAgreement.Rain.AllDry, days[0].rain)
        val day2 = days[1]
        assertEquals(ModelAgreement.Rain.Diverge, day2.rain)
        assertEquals(listOf("B"), day2.wetModels)
        assertEquals(8.0, day2.rainMax, 1e-9)
        assertTrue(day2.temperatureDiverges) // 12 vs 18 °C
        assertEquals(2, days.size) // al terzo giorno manca l'ultima ora di pioggia: non "vota"
    }
}
