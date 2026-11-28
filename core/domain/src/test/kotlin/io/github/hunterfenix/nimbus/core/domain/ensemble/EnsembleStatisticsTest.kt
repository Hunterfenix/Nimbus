package io.github.hunterfenix.nimbus.core.domain.ensemble

import io.github.hunterfenix.nimbus.core.model.EnsembleForecast
import io.github.hunterfenix.nimbus.core.model.Reliability
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EnsembleStatisticsTest {
    private val zone = ZoneId.of("Europe/Rome")
    private val t0 = Instant.parse("2026-11-28T23:00:00Z")

    @Test fun `percentile uses linear interpolation`() {
        val v = doubleArrayOf(1.0, 2.0, 3.0, 4.0, 5.0)
        assertEquals(3.0, EnsembleStatistics.percentile(v, 50.0))
        assertEquals(1.4, EnsembleStatistics.percentile(v, 10.0), 1e-9)
        assertEquals(5.0, EnsembleStatistics.percentile(v, 100.0))
    }

    /** 20 membri: temperatura = 10 + m·spreadStep; i primi [wet] membri piovono 0.5 mm/h. */
    private fun ensemble(hours: Int, spreadStep: Double, wet: Int): EnsembleForecast {
        val members = 20
        val times = (0 until hours).map { t0.plusSeconds(3600L * it) }
        val temp = times.map { DoubleArray(members) { m -> 10.0 + m * spreadStep } }
        val rain = times.map { DoubleArray(members) { m -> if (m < wet) 0.5 else 0.0 } }
        return EnsembleForecast(zone, times, temp, rain, mapOf("x" to members))
    }

    @Test fun `hourly percentiles and probability`() {
        val s = EnsembleStatistics.summarize(ensemble(24, 0.1, wet = 5))
        val h = s.hours.first()
        assertEquals(20, h.members)
        assertEquals(25.0, h.precipitationProbability)
        assertEquals(10.0 + 0.1 * 1.9, h.temperatureP10!!, 1e-9)
        assertEquals(10.0 + 0.1 * 17.1, h.temperatureP90!!, 1e-9)
    }

    @Test fun `daily reliability`() {
        val calm = EnsembleStatistics.summarize(ensemble(48, 0.1, wet = 0)).days
        assertEquals(LocalDate.of(2026, 11, 29), calm[0].date)
        assertEquals(Reliability.High, calm[0].reliability)
        assertEquals(0.0, calm[0].rainDayProbability)

        // Membri divisi a metà sulla pioggia (10 su 20 con 12 mm/giorno): massima incertezza.
        assertEquals(Reliability.Low, EnsembleStatistics.summarize(ensemble(48, 0.1, wet = 10)).days[0].reliability)
        // Massime sparpagliate di 0.5 °C a membro: P90−P10 ≈ 7.6 °C.
        assertEquals(Reliability.Low, EnsembleStatistics.summarize(ensemble(48, 0.5, wet = 0)).days[0].reliability)
        // Via di mezzo: 0.25 °C → ≈ 3.8 °C.
        assertEquals(Reliability.Medium, EnsembleStatistics.summarize(ensemble(48, 0.25, wet = 0)).days[0].reliability)
    }

    @Test fun `reliability rules`() {
        assertNull(EnsembleStatistics.reliability(null, null))
        assertEquals(Reliability.High, EnsembleStatistics.reliability(2.0, 95.0)) // quasi tutti d'accordo: pioverà
        assertEquals(Reliability.Medium, EnsembleStatistics.reliability(2.0, 70.0))
        assertEquals(Reliability.Low, EnsembleStatistics.reliability(2.0, 50.0))
        assertEquals(Reliability.Low, EnsembleStatistics.reliability(7.0, 0.0))
    }

    @Test fun `too few members gives no statistics`() {
        val few = EnsembleForecast(zone, listOf(t0), listOf(DoubleArray(5) { 1.0 }), listOf(DoubleArray(5) { 0.0 }), emptyMap())
        val h = EnsembleStatistics.summarize(few).hours.single()
        assertNull(h.temperatureP50)
        assertNull(h.precipitationProbability)
    }

    @Test fun `missing members beyond a model horizon are ignored`() {
        val times = listOf(t0)
        val temp = listOf(DoubleArray(30) { if (it < 20) 10.0 else Double.NaN })
        val e = EnsembleForecast(zone, times, temp, listOf(DoubleArray(30) { 0.0 }), emptyMap())
        assertEquals(20, EnsembleStatistics.summarize(e).hours.single().members)
    }
}
