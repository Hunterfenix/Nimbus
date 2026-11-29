package io.github.hunterfenix.nimbus.core.domain.activities

import io.github.hunterfenix.nimbus.core.domain.activities.GardenProfile.FrostRisk
import io.github.hunterfenix.nimbus.core.domain.activities.OutdoorProfile.Tendency
import io.github.hunterfenix.nimbus.core.model.ActivityData
import io.github.hunterfenix.nimbus.core.model.ActivityDay
import io.github.hunterfenix.nimbus.core.model.ActivityHour
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.PvSystem
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ActivityProfilesTest {
    private val zone = ZoneId.of("Europe/Rome")
    private val t0 = Instant.parse("2026-11-28T23:00:00Z") // mezzanotte del 29 a Roma
    private val guidonia = GeoPoint(41.9936, 12.7224)

    private fun hour(i: Int, low: Double = 0.0, mid: Double = 0.0, high: Double = 0.0, rh: Double = 60.0, temp: Double = 8.0,
                     dew: Double = 0.0, wind: Double = 5.0, rain: Double = 0.0, p: Double = 1015.0, gti: Double = 0.0) =
        ActivityHour(t0.plusSeconds(3600L * i), temp, rh, dew, null, low, mid, high, rain, null, wind, wind * 2, 200.0, p, null,
            null, null, null, gti, false)

    private fun data(hours: List<ActivityHour>, days: List<ActivityDay> = emptyList()) = ActivityData(zone, hours, days)

    // ----- Astro

    @Test fun `effective cloud weights the layers`() {
        assertEquals(0.0, AstroProfile.effectiveCloud(0.0, 0.0, 0.0)!!, 1e-9)
        assertEquals(1.0, AstroProfile.effectiveCloud(100.0, 0.0, 0.0)!!, 1e-9)
        assertEquals(0.5, AstroProfile.effectiveCloud(0.0, 0.0, 100.0)!!, 1e-9) // cirri: velano a metà
        assertTrue(AstroProfile.effectiveCloud(0.0, 100.0, 0.0)!! > AstroProfile.effectiveCloud(0.0, 0.0, 100.0)!!)
    }

    @Test fun `clear calm night is good, cloudy or rainy is not`() {
        val now = Instant.parse("2026-11-29T15:00:00Z")
        val clear = AstroProfile.nights(data((0 until 96).map { hour(it) }), guidonia, now, count = 1).single()
        val cloudy = AstroProfile.nights(data((0 until 96).map { hour(it, low = 80.0) }), guidonia, now, count = 1).single()
        val rainy = AstroProfile.nights(data((0 until 96).map { hour(it, rain = 1.0) }), guidonia, now, count = 1).single()
        assertTrue(clear.good, "score ${clear.score} ${clear.issues}")
        assertFalse(cloudy.good)
        assertTrue(AstroProfile.Issue.Clouds in cloudy.issues)
        assertFalse(rainy.good)
        assertTrue(rainy.score!! < clear.score!!)
        assertTrue(clear.astro.darkMinutes > 10 * 60) // a fine novembre il buio astronomico dura > 10 h
    }

    @Test fun `condensation when dew point is close to temperature`() {
        assertTrue(AstroProfile.isCondensation(hour(0, temp = 5.0, dew = 4.0)))
        assertTrue(AstroProfile.isCondensation(hour(0, rh = 95.0)))
        assertFalse(AstroProfile.isCondensation(hour(0, temp = 8.0, dew = 0.0, rh = 60.0)))
    }

    // ----- Pesca/caccia

    @Test fun `pressure tendency classes`() {
        assertEquals(Tendency.Steady, OutdoorProfile.tendency(0.5))
        assertEquals(Tendency.Falling, OutdoorProfile.tendency(-1.5))
        assertEquals(Tendency.FallingFast, OutdoorProfile.tendency(-4.0))
        assertEquals(Tendency.RisingFast, OutdoorProfile.tendency(3.0))
    }

    @Test fun `outdoor report computes past and future changes`() {
        val hours = (0 until 48).map { hour(it, p = 1020.0 - 0.5 * it) } // −0.5 hPa/h
        val r = OutdoorProfile.report(data(hours), t0.plusSeconds(3600L * 20 + 60))
        assertEquals(1010.0, r.pressureNow)
        assertEquals(-1.5, r.change3hPast!!, 1e-9)
        assertEquals(-3.0, r.change6hNext!!, 1e-9)
        assertEquals(Tendency.Falling, r.tendencyPast)
    }

    // ----- Orto

    @Test fun `frost risk and water balance`() {
        assertEquals(FrostRisk.Frost, GardenProfile.frostRisk(-0.5))
        assertEquals(FrostRisk.Possible, GardenProfile.frostRisk(1.5))
        assertEquals(FrostRisk.None, GardenProfile.frostRisk(4.0))
        val days = (0 until 14).map { k ->
            ActivityDay(LocalDate.of(2026, 11, 22).plusDays(k.toLong()), 1.0 + k, 10.0, if (k < 7) 2.0 else 0.0, 1.0, null, null)
        }
        val r = GardenProfile.report(data(emptyList(), days), Instant.parse("2026-11-29T10:00:00Z"))
        assertEquals(14.0, r.rainPast7!!, 1e-9)
        assertEquals(0.0, r.rainNext7!!, 1e-9)
        assertEquals(-7.0, r.balanceNext7!!, 1e-9) // 0 mm di pioggia − 7 mm di ET₀
        assertEquals(7, r.nights.size)
        assertEquals(FrostRisk.None, r.nights.first().risk) // minima 8 °C il 29
    }

    // ----- Fotovoltaico

    @Test fun `pv power at standard conditions and with heat`() {
        val pv = PvSystem(peakKw = 3.0, systemLoss = 0.0)
        // STC: 1000 W/m² e cella a 25 °C. Con aria a −6.25 °C la cella sale esattamente a 25 °C.
        assertEquals(3.0, SolarProfile.power(1000.0, -6.25, pv), 1e-9)
        // D'estate (aria 35 °C → cella 66 °C) si perde il 16.4 %.
        assertEquals(3.0 * (1 - 0.004 * 41.25), SolarProfile.power(1000.0, 35.0, pv), 1e-9)
        assertEquals(0.0, SolarProfile.power(0.0, 10.0, pv))
    }

    @Test fun `daily energy sums the preceding-hour irradiance`() {
        // 24 h, 6 ore a 500 W/m² sul piano: 3 kWh/m² = 3 ore equivalenti di sole pieno.
        val hours = (1..24).map { hour(it, gti = if (it in 10..15) 500.0 else 0.0, temp = 10.0) }
        val r = SolarProfile.report(data(hours), PvSystem(peakKw = 3.0), Instant.parse("2026-11-29T12:00:00Z"))
        val d = r.days.single()
        assertEquals(LocalDate.of(2026, 11, 29), d.date)
        assertEquals(3.0, d.peakSunHours, 1e-9)
        assertTrue(d.kWh in 7.0..9.0, "kWh=${d.kWh}") // 3 kW × 3 h × (1−14 %) ≈ 7.7, cella fresca
    }
}
