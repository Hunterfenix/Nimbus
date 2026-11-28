package io.github.hunterfenix.nimbus.core.domain.forecast

import io.github.hunterfenix.nimbus.core.model.DailyPoint
import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.HourlyPoint
import io.github.hunterfenix.nimbus.core.model.NowcastStep
import java.time.Duration
import java.time.Instant

/**
 * Viste derivate dalla previsione, calcolate rispetto ad "adesso". Stanno nel dominio (non
 * nella UI) perché sono regole meteo, testabili, e le riuseranno widget e notifiche.
 */
object ForecastSelectors {

    /**
     * Ore da mostrare a partire da quella in corso. In Open-Meteo il valore orario delle
     * variabili istantanee (temperatura) vale all'ora indicata: l'ora in corso è quella con
     * time ≤ now < time+1h.
     */
    fun upcomingHours(forecast: Forecast, now: Instant, count: Int = 48): List<HourlyPoint> {
        val start = forecast.hourly.indexOfLast { it.time <= now }.coerceAtLeast(0)
        return forecast.hourly.drop(start).take(count)
    }

    fun currentHour(forecast: Forecast, now: Instant): HourlyPoint? =
        forecast.hourly.lastOrNull { it.time <= now } ?: forecast.hourly.firstOrNull()

    /** Giorno locale (nel fuso della località) in cui cade "adesso". */
    fun today(forecast: Forecast, now: Instant): DailyPoint? {
        val date = now.atZone(forecast.zone).toLocalDate()
        return forecast.daily.firstOrNull { it.date == date } ?: forecast.daily.firstOrNull()
    }

    fun upcomingDays(forecast: Forecast, now: Instant): List<DailyPoint> {
        val date = now.atZone(forecast.zone).toLocalDate()
        return forecast.daily.filter { it.date >= date }
    }

    /** Sintesi delle prossime ore a 15 minuti. */
    sealed interface NowcastSummary {
        data object Dry : NowcastSummary
        /** Piove adesso (passo corrente bagnato); [stopsAt] = primo passo asciutto, se c'è. */
        data class RainingNow(val stopsAt: Instant?) : NowcastSummary
        data class RainStarts(val at: Instant) : NowcastSummary
    }

    /** Soglia sotto cui 15' di "pioggia" sono rumore del modello: 0.1 mm/15' ≈ 0.4 mm/h. */
    const val WET_THRESHOLD_MM = 0.1

    /**
     * Ogni passo riporta la pioggia dei 15' PRECEDENTI. Il passo che descrive il quarto
     * d'ora in corso è quindi il primo con time > now.
     */
    fun nowcastSteps(forecast: Forecast, now: Instant): List<NowcastStep> =
        forecast.nowcast.filter { it.time > now }

    fun summarizeNowcast(steps: List<NowcastStep>): NowcastSummary? {
        if (steps.isEmpty() || steps.all { it.precipitation == null }) return null
        fun wet(s: NowcastStep) = (s.precipitation ?: 0.0) >= WET_THRESHOLD_MM
        return if (wet(steps.first())) {
            // La pioggia smette all'INIZIO del primo intervallo asciutto: time − 15'.
            NowcastSummary.RainingNow(steps.firstOrNull { !wet(it) }?.time?.minus(Duration.ofMinutes(15)))
        } else {
            val first = steps.firstOrNull { wet(it) } ?: return NowcastSummary.Dry
            NowcastSummary.RainStarts(first.time.minus(Duration.ofMinutes(15)))
        }
    }

    enum class PressureTrend { Rising, Falling, Steady }

    /**
     * Tendenza barometrica: differenza tra la pressione dell'ora corrente e di 3 ore prima,
     * come la "tendenza a 3 ore" dei bollettini sinottici. |Δ| < 1 hPa → stabile.
     * Un calo deciso (≥ 3 hPa/3h) segnala spesso un peggioramento in arrivo.
     */
    data class PressureTendency(val trend: PressureTrend, val deltaHPa: Double)

    fun pressureTendency(forecast: Forecast, now: Instant): PressureTendency? {
        val i = forecast.hourly.indexOfLast { it.time <= now }
        if (i < 3) return null
        val nowP = forecast.hourly[i].pressureMsl ?: return null
        val before = forecast.hourly[i - 3].pressureMsl ?: return null
        val delta = nowP - before
        val trend = when {
            delta >= 1.0 -> PressureTrend.Rising
            delta <= -1.0 -> PressureTrend.Falling
            else -> PressureTrend.Steady
        }
        return PressureTendency(trend, delta)
    }
}
