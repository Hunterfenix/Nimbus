package io.github.hunterfenix.nimbus.core.domain.activities

import io.github.hunterfenix.nimbus.core.domain.astro.AstroNight
import io.github.hunterfenix.nimbus.core.domain.astro.AstroNightCalculator
import io.github.hunterfenix.nimbus.core.domain.astro.Ephemeris
import io.github.hunterfenix.nimbus.core.model.ActivityData
import io.github.hunterfenix.nimbus.core.model.ActivityHour
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.PvSystem
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

// =======================================================================================
// Astrofotografia
// =======================================================================================

object AstroProfile {

    enum class Issue { Clouds, Rain, Moon, Wind, Condensation, ShortNight, NoData }

    data class Hour(
        val time: Instant,
        val cloudLow: Double?, val cloudMid: Double?, val cloudHigh: Double?,
        /** Nuvolosità "efficace" 0..1 (vedi [effectiveCloud]). */
        val effectiveCloud: Double?,
        val humidity: Double?,
        /** Temperatura − punto di rugiada (°C): sotto 2 °C le lenti si appannano. */
        val dewSpread: Double?,
        val wind: Double?,
        val moonAltitude: Double,
        val condensation: Boolean,
    )

    data class Night(
        val astro: AstroNight,
        val hours: List<Hour>,
        val meanEffectiveCloud: Double?,
        val rain: Boolean,
        val condensationHours: Int,
        val meanWind: Double?,
        val score: Int?,
        val good: Boolean,
        val issues: List<Issue>,
    )

    /**
     * Frazione di cielo "persa" combinando gli strati come probabilità indipendenti:
     * le nubi basse chiudono tutto, le medie quasi (0.85), i cirri alti velano a metà (0.5).
     */
    fun effectiveCloud(low: Double?, mid: Double?, high: Double?): Double? {
        if (low == null && mid == null && high == null) return null
        val l = (low ?: 0.0) / 100
        val m = (mid ?: 0.0) / 100
        val h = (high ?: 0.0) / 100
        return 1 - (1 - l) * (1 - 0.85 * m) * (1 - 0.5 * h)
    }

    fun dewSpread(h: ActivityHour): Double? {
        val t = h.temperature ?: return null
        val d = h.dewPoint ?: return null
        return t - d
    }

    fun isCondensation(h: ActivityHour): Boolean {
        val spread = dewSpread(h)
        return (spread != null && spread < 2.0) || (h.relativeHumidity ?: 0.0) >= 92.0
    }

    /** Le prossime [count] notti a partire da quella in corso (o la prossima). */
    fun nights(data: ActivityData, p: GeoPoint, now: Instant, count: Int = 3): List<Night> {
        val calc = AstroNightCalculator(zone = data.zone)
        val first = calc.nextNight(p.latitude, p.longitude, now.atZone(data.zone))
        val lastData = data.hours.lastOrNull { it.cloudLow != null || it.cloudCover != null }?.time ?: return emptyList()
        return (0 until count).map { k -> if (k == 0) first else calc.nightOf(p.latitude, p.longitude, first.nightOf.plusDays(k.toLong())) }
            .filter { it.dark.start < lastData }
            .map { evaluate(it, data, p) }
    }

    fun evaluate(night: AstroNight, data: ActivityData, p: GeoPoint): Night {
        val inDark = data.hours.filter { it.time >= night.dark.start.minusSeconds(1800) && it.time <= night.dark.end.plusSeconds(1800) }
        val hours = inDark.map { h ->
            Hour(
                time = h.time, cloudLow = h.cloudLow, cloudMid = h.cloudMid, cloudHigh = h.cloudHigh,
                effectiveCloud = effectiveCloud(h.cloudLow, h.cloudMid, h.cloudHigh),
                humidity = h.relativeHumidity,
                dewSpread = dewSpread(h),
                wind = h.windSpeed,
                moonAltitude = Ephemeris.moonAltitude(h.time, p.latitude, p.longitude),
                condensation = isCondensation(h),
            )
        }
        val clouds = hours.mapNotNull { it.effectiveCloud }
        val meanCloud = clouds.takeIf { it.isNotEmpty() }?.average()
        val rain = inDark.any { (it.precipitation ?: 0.0) >= 0.2 }
        val meanWind = hours.mapNotNull { it.wind }.takeIf { it.isNotEmpty() }?.average()
        val condensation = hours.count { it.condensation }

        // Luna: 0 = nuova o sotto l'orizzonte per tutto il buio; 1 = piena e sempre alta.
        val moonPenalty = night.moonIllumination * (1 - night.moonFreeFraction)
        val moonFactor = 1 - 0.7 * moonPenalty
        val windFactor = when {
            meanWind == null -> 1.0
            meanWind > 25 -> 0.6   // il treppiede vibra, seeing pessimo
            meanWind > 15 -> 0.85
            else -> 1.0
        }
        val condFactor = if (hours.isNotEmpty() && condensation * 2 > hours.size) 0.9 else 1.0
        val score = meanCloud?.let {
            var s = 100 * (1 - it) * moonFactor * windFactor * condFactor
            if (rain) s *= 0.3
            s.roundToInt().coerceIn(0, 100)
        }
        val issues = buildList {
            if (meanCloud == null) add(Issue.NoData)
            if ((meanCloud ?: 0.0) >= 0.3) add(Issue.Clouds)
            if (rain) add(Issue.Rain)
            if (moonPenalty >= 0.4) add(Issue.Moon)
            if ((meanWind ?: 0.0) > 15) add(Issue.Wind)
            if (condensation > 0) add(Issue.Condensation)
            if (night.darkMinutes < 120) add(Issue.ShortNight)
        }
        val good = meanCloud != null && meanCloud < 0.3 && score != null && score >= 60 && !rain && night.darkMinutes >= 120
        return Night(night, hours, meanCloud, rain, condensation, meanWind, score, good, issues)
    }
}

// =======================================================================================
// Pesca e caccia
// =======================================================================================

object OutdoorProfile {

    /** Tendenza barometrica in 3 h, classi sul modello dei bollettini sinottici (WMO). */
    enum class Tendency { RisingFast, Rising, Steady, Falling, FallingFast }

    data class Report(
        val pressureNow: Double?,
        val change3hPast: Double?,
        val change6hPast: Double?,
        val change6hNext: Double?,
        val tendencyPast: Tendency?,
        val tendencyNext: Tendency?,
        val windNow: Double?,
        val gustNow: Double?,
        val maxGustNext12h: Double?,
        val rainNext12h: Double?,
        val sunrise: Instant?,
        val sunset: Instant?,
        /** Le ore attorno ad alba e tramonto, le più "attive" per fauna e pesci. */
        val goldenMorning: Pair<Instant, Instant>?,
        val goldenEvening: Pair<Instant, Instant>?,
        /** 24 h prima e dopo adesso, per il grafico della pressione. */
        val window: List<ActivityHour>,
    )

    fun tendency(delta3h: Double?): Tendency? = when {
        delta3h == null -> null
        delta3h >= 3.0 -> Tendency.RisingFast
        delta3h >= 1.0 -> Tendency.Rising
        delta3h > -1.0 -> Tendency.Steady
        delta3h > -3.0 -> Tendency.Falling
        else -> Tendency.FallingFast
    }

    fun report(data: ActivityData, now: Instant): Report {
        val hours = data.hours
        val i = hours.indexOfLast { it.time <= now }
        fun p(k: Int) = hours.getOrNull(i + k)?.pressureMsl
        val pNow = p(0)
        fun delta(k: Int) = if (pNow != null && p(k) != null) if (k < 0) pNow - p(k)!! else p(k)!! - pNow else null
        val next12 = hours.drop(i + 1).take(12)
        val today = now.atZone(data.zone).toLocalDate()
        val day = data.days.firstOrNull { it.date == today }
        val hour = Duration.ofHours(1)
        return Report(
            pressureNow = pNow,
            change3hPast = delta(-3),
            change6hPast = delta(-6),
            change6hNext = delta(6),
            tendencyPast = tendency(delta(-3)),
            tendencyNext = tendency(delta(3)),
            windNow = hours.getOrNull(i)?.windSpeed,
            gustNow = hours.getOrNull(i)?.windGusts,
            maxGustNext12h = next12.mapNotNull { it.windGusts }.maxOrNull(),
            rainNext12h = next12.mapNotNull { it.precipitation }.takeIf { it.isNotEmpty() }?.sum(),
            sunrise = day?.sunrise,
            sunset = day?.sunset,
            goldenMorning = day?.sunrise?.let { it.minus(hour) to it.plus(hour) },
            goldenEvening = day?.sunset?.let { it.minus(hour) to it.plus(hour) },
            window = hours.filter { abs(Duration.between(now, it.time).toHours()) <= 24 },
        )
    }
}

// =======================================================================================
// Orto
// =======================================================================================

object GardenProfile {

    enum class FrostRisk { None, Possible, Frost }

    data class FrostNight(val date: LocalDate, val minTemperature: Double?, val risk: FrostRisk)

    data class Report(
        val nights: List<FrostNight>,
        val rainPast7: Double?,
        val rainNext7: Double?,
        val et0Past7: Double?,
        val et0Next7: Double?,
    ) {
        /** Bilancio idrico dei prossimi 7 giorni: pioggia − ET₀ (negativo = il terreno si asciuga). */
        val balanceNext7: Double? get() = if (rainNext7 != null && et0Next7 != null) rainNext7 - et0Next7 else null
    }

    /**
     * Minima a 2 m < 2 °C → gelata possibile; < 0 °C → gelata. Nelle notti serene e calme il
     * suolo e le foglie irradiano calore verso il cielo e scendono 2-3 °C sotto l'aria misurata
     * a 2 m: per questo a +2 °C si può già avere brina sulle piante basse.
     */
    fun frostRisk(min: Double?): FrostRisk = when {
        min == null -> FrostRisk.None
        min < 0.0 -> FrostRisk.Frost
        min < 2.0 -> FrostRisk.Possible
        else -> FrostRisk.None
    }

    fun report(data: ActivityData, now: Instant): Report {
        val today = now.atZone(data.zone).toLocalDate()
        val past = data.days.filter { it.date < today }.takeLast(7)
        val next = data.days.filter { it.date >= today }.take(7)
        fun sum(list: List<Double?>) = list.filterNotNull().takeIf { it.isNotEmpty() }?.sum()
        return Report(
            nights = next.map { FrostNight(it.date, it.temperatureMin, frostRisk(it.temperatureMin)) },
            rainPast7 = sum(past.map { it.precipitationSum }),
            rainNext7 = sum(next.map { it.precipitationSum }),
            et0Past7 = sum(past.map { it.et0 }),
            et0Next7 = sum(next.map { it.et0 }),
        )
    }
}

// =======================================================================================
// Fotovoltaico
// =======================================================================================

object SolarProfile {

    /** Coefficiente di temperatura tipico del silicio cristallino: −0.4 % per °C sopra 25 °C. */
    const val TEMP_COEFF = -0.004

    /** Temperatura nominale di funzionamento della cella (NOCT), °C. */
    const val NOCT = 45.0

    data class Day(val date: LocalDate, val kWh: Double, val peakSunHours: Double, val past: Boolean)
    data class Report(val days: List<Day>, val todayHourly: List<Pair<Instant, Double>>)

    /**
     * Potenza (kW) con irraggiamento sul piano [gti] (W/m²) e aria a [airTemp] (°C):
     * la cella si scalda sopra l'aria di GTI·(NOCT−20)/800 °C, e ogni grado oltre 25 °C
     * costa lo 0.4 %. 1000 W/m² con cella a 25 °C = potenza nominale (condizioni STC).
     */
    fun power(gti: Double, airTemp: Double?, pv: PvSystem): Double {
        if (gti <= 0) return 0.0
        val cell = (airTemp ?: 25.0) + gti * (NOCT - 20) / 800
        val tempFactor = 1 + TEMP_COEFF * (cell - 25)
        return pv.peakKw * gti / 1000 * tempFactor * (1 - pv.systemLoss)
    }

    /**
     * Energia giornaliera: GTI è la media dell'ora PRECEDENTE, quindi kW × 1 h = kWh di
     * quell'ora, attribuita al giorno dell'ora precedente (come la pioggia).
     */
    fun report(data: ActivityData, pv: PvSystem, now: Instant): Report {
        val today = now.atZone(data.zone).toLocalDate()
        val byDay = data.hours.filter { it.gti != null }.groupBy { it.time.minusSeconds(1).atZone(data.zone).toLocalDate() }
        val days = byDay.toSortedMap().map { (date, hours) ->
            Day(
                date = date,
                kWh = hours.sumOf { power(it.gti!!, it.temperature, pv) },
                peakSunHours = hours.sumOf { it.gti!! } / 1000,
                past = date < today,
            )
        }.filter { d -> byDay.getValue(d.date).size >= 20 } // giorni completi
        val todayHourly = (byDay[today] ?: emptyList()).map { it.time to power(it.gti!!, it.temperature, pv) }
        return Report(days, todayHourly)
    }
}
