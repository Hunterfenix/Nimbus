package io.github.hunterfenix.nimbus.core.source.openmeteo

import io.github.hunterfenix.nimbus.core.model.WeatherCode
import io.github.hunterfenix.nimbus.core.model.WeatherModels
import io.github.hunterfenix.nimbus.core.source.http.HttpClientFactory
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Risposte REALI di Open-Meteo (2026-11-29): verificano il formato multi-modello sui dati veri. */
class RealForecastResponsesTest {
    private fun text(n: String) = javaClass.getResource("/$n")!!.readText()
    private val source = OpenMeteoForecastSource(HttpClientFactory.create("t"), OpenMeteoConfig())

    @Test fun `auto italia keeps the real current conditions (unsuffixed current block)`() {
        val f = source.parse(text("forecast_auto_italia_real.json"), WeatherModels.AUTO_ITALIA)
        val c = assertNotNull(f.current)
        assertEquals(7.1, c.temperature) // prima della correzione era null
        assertEquals(WeatherCode.ClearSky, c.weatherCode)
        assertNotNull(c.windSpeed)
    }

    @Test fun `auto italia uses icon-2i for 62 hours then ecmwf`() {
        val f = source.parse(text("forecast_auto_italia_real.json"), WeatherModels.AUTO_ITALIA)
        assertEquals(384, f.hourly.size)
        assertTrue(f.hourly.count { it.temperature != null } > 340)
        assertEquals(Instant.parse("2026-12-01T12:00:00Z"), AutoItaliaHorizon.lastIconHour(text("forecast_auto_italia_real.json")))
        assertTrue(f.daily.size >= 14)
        assertTrue(f.daily.all { it.sunrise != null })
        assertNotEquals(WeatherCode.Unknown, f.hourly.first { it.temperature != null }.weatherCode)
    }

    @Test fun `single model has plain columns`() {
        val f = source.parse(text("forecast_icon_eu_real.json"), "dwd_icon_eu")
        assertEquals(116, f.hourly.count { it.temperature != null }) // ICON-EU: ~5 giorni
        assertNotNull(f.current?.temperature)
    }

    @Test fun `all six comparison models answer at Guidonia`() {
        val ids = listOf("meteofrance_arome_france_hd", "italia_meteo_arpae_icon_2i", "dwd_icon_eu", "ecmwf_ifs", "meteofrance_arpege_europe", "ncep_gfs_seamless")
        val byModel = OpenMeteoComparisonSource(HttpClientFactory.create("t"), OpenMeteoConfig()).parse(text("compare_real.json"), ids)
        assertEquals(ids.toSet(), byModel.keys)
    }
}

/** Utility di test: ultima ora con temperatura di ICON-2I nella risposta grezza. */
private object AutoItaliaHorizon {
    fun lastIconHour(raw: String): Instant? =
        OpenMeteoForecastParser.parse(raw, "_italia_meteo_arpae_icon_2i").hourly.lastOrNull { it.temperature != null }?.time
}

class RealActivityResponseTest {
    @Test fun `activity response merges icon-2i and ecmwf per column`() {
        val raw = javaClass.getResource("/activity_auto_italia_real.json")!!.readText()
        val d = OpenMeteoActivitySource(HttpClientFactory.create("t"), OpenMeteoConfig()).parse(raw, WeatherModels.AUTO_ITALIA)
        assertEquals(336, d.hours.size) // 7 giorni passati + 7 futuri
        assertEquals(14, d.days.size)
        assertTrue(d.hours.count { it.gti != null } > 330)
        assertTrue(d.hours.count { it.temperature != null } > 330)
        assertTrue(d.days.all { it.et0 != null && it.sunrise != null })
    }
}
