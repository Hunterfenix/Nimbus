package io.github.hunterfenix.nimbus.core.data

import io.github.hunterfenix.nimbus.core.domain.activities.AstroProfile
import io.github.hunterfenix.nimbus.core.domain.activities.GardenProfile
import io.github.hunterfenix.nimbus.core.domain.activities.OutdoorProfile
import io.github.hunterfenix.nimbus.core.domain.activities.SolarProfile
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.PvSystem
import io.github.hunterfenix.nimbus.core.model.WeatherModels
import io.github.hunterfenix.nimbus.core.source.http.HttpClientFactory
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoActivitySource
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoConfig
import java.io.File
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** I quattro profili sulla risposta reale salvata il 2026-11-29 (Guidonia, Auto Italia). */
class ActivityProfilesRealDataTest {
    private val raw = File("../source/src/test/resources/activity_auto_italia_real.json").readText()
    private val data = OpenMeteoActivitySource(HttpClientFactory.create("t"), OpenMeteoConfig()).parse(raw, WeatherModels.AUTO_ITALIA)
    private val now = Instant.parse("2026-11-29T14:00:00Z")
    private val p = GeoPoint(41.9936, 12.7224)

    @Test fun `profiles produce plausible values on real data`() {
        val nights = AstroProfile.nights(data, p, now)
        assertEquals(3, nights.size)
        nights.forEach { n ->
            println("night ${n.astro.nightOf} score=${n.score} good=${n.good} cloud=${n.meanEffectiveCloud} moon=${n.astro.moonIllumination} issues=${n.issues} hours=${n.hours.size}")
            assertTrue(n.hours.size >= 10)
            assertNotNull(n.score)
        }
        val o = OutdoorProfile.report(data, now)
        println("pressure ${o.pressureNow} Δ3h=${o.change3hPast} next6=${o.change6hNext} ${o.tendencyPast} gust12=${o.maxGustNext12h} rain12=${o.rainNext12h}")
        assertTrue(o.pressureNow!! in 970.0..1050.0)
        assertTrue(o.window.size in 40..49)
        val g = GardenProfile.report(data, now)
        println("garden rainPast=${g.rainPast7} rainNext=${g.rainNext7} et0Next=${g.et0Next7} frost=${g.nights.map { it.risk }}")
        assertEquals(7, g.nights.size)
        assertTrue(g.et0Next7!! in 0.5..30.0) // a novembre ~0.5-1.5 mm/giorno
        val s = SolarProfile.report(data, PvSystem(), now)
        s.days.forEach { println("pv ${it.date} ${"%.1f".format(it.kWh)} kWh psh=${"%.1f".format(it.peakSunHours)}") }
        assertTrue(s.days.size >= 12)
        // 3 kWp a fine novembre a Roma: tra ~1 (coperto) e ~13 kWh (sereno) al giorno.
        assertTrue(s.days.all { it.kWh in 0.3..15.0 })
    }
}
