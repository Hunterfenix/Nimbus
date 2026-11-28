package io.github.hunterfenix.nimbus.core.domain.forecast

import io.github.hunterfenix.nimbus.core.domain.forecast.ForecastSelectors.NowcastSummary
import io.github.hunterfenix.nimbus.core.model.DailyPoint
import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.HourlyPoint
import io.github.hunterfenix.nimbus.core.model.NowcastStep
import io.github.hunterfenix.nimbus.core.model.WeatherCode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ForecastSelectorsTest {
    private val t0 = Instant.parse("2026-11-28T23:00:00Z") // mezzanotte del 29 a Roma

    private fun hour(i: Int) = HourlyPoint(
        t0.plusSeconds(3600L * i), 10.0 + i, null, null, null, null, null, null, WeatherCode.ClearSky,
        1020.0 - 0.6 * i, null, null, null, null, null, null, null, null, null, true,
    )
    private fun day(d: LocalDate) = DailyPoint(d, WeatherCode.ClearSky, 12.0, 3.0, null, null, null, null, null, null, null, null, null, null, null, null)
    private fun step(minutes: Long, mm: Double?) = NowcastStep(Instant.parse("2026-11-29T09:15:00Z").plusSeconds(60 * minutes), mm, WeatherCode.Overcast)

    private val forecast = Forecast(
        GeoPoint(42.0, 12.7), 90.0, ZoneId.of("Europe/Rome"), null, emptyList(),
        (0 until 72).map(::hour),
        listOf(day(LocalDate.of(2026, 11, 29)), day(LocalDate.of(2026, 11, 30)), day(LocalDate.of(2026, 12, 1))),
    )

    @Test fun `upcoming hours start from the current hour`() {
        val now = t0.plusSeconds(3600L * 10 + 1800) // 10:30 UTC dopo t0
        val hours = ForecastSelectors.upcomingHours(forecast, now, 48)
        assertEquals(t0.plusSeconds(3600L * 10), hours.first().time)
        assertEquals(48, hours.size)
    }

    @Test fun `today uses the location time zone`() {
        // 23:30 UTC del 29 = 00:30 del 30 a Roma
        val now = Instant.parse("2026-11-29T23:30:00Z")
        assertEquals(LocalDate.of(2026, 11, 30), ForecastSelectors.today(forecast, now)!!.date)
        assertEquals(2, ForecastSelectors.upcomingDays(forecast, now).size)
    }

    @Test fun `nowcast dry`() =
        assertEquals(NowcastSummary.Dry, ForecastSelectors.summarizeNowcast(listOf(step(0, 0.0), step(15, 0.05))))

    @Test fun `nowcast rain starts at the beginning of the first wet interval`() {
        val s = ForecastSelectors.summarizeNowcast(listOf(step(0, 0.0), step(15, 0.0), step(30, 0.4)))
        assertEquals(NowcastSummary.RainStarts(Instant.parse("2026-11-29T09:30:00Z")), s)
    }

    @Test fun `nowcast raining now and stopping`() {
        val s = ForecastSelectors.summarizeNowcast(listOf(step(0, 0.3), step(15, 0.2), step(30, 0.0)))
        assertEquals(NowcastSummary.RainingNow(Instant.parse("2026-11-29T09:30:00Z")), s)
        assertEquals(NowcastSummary.RainingNow(null), ForecastSelectors.summarizeNowcast(listOf(step(0, 1.0))))
    }

    @Test fun `nowcast without data is unknown, not dry`() {
        assertNull(ForecastSelectors.summarizeNowcast(emptyList()))
        assertNull(ForecastSelectors.summarizeNowcast(listOf(step(0, null))))
    }

    @Test fun `pressure tendency over three hours`() {
        val now = t0.plusSeconds(3600L * 10 + 60)
        val t = ForecastSelectors.pressureTendency(forecast, now)!!
        assertEquals(ForecastSelectors.PressureTrend.Falling, t.trend) // −0.6 hPa/h → −1.8 in 3 h
        assertEquals(-1.8, t.deltaHPa, 1e-9)
        assertNull(ForecastSelectors.pressureTendency(forecast, t0.plusSeconds(3600)))
    }
}
