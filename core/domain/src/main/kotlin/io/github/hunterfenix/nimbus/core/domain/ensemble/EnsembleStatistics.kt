package io.github.hunterfenix.nimbus.core.domain.ensemble

import io.github.hunterfenix.nimbus.core.model.EnsembleDay
import io.github.hunterfenix.nimbus.core.model.EnsembleForecast
import io.github.hunterfenix.nimbus.core.model.EnsembleHour
import io.github.hunterfenix.nimbus.core.model.EnsembleSummary
import io.github.hunterfenix.nimbus.core.model.EnsembleThresholds
import io.github.hunterfenix.nimbus.core.model.Reliability
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Statistiche dell'ensemble.
 *
 * Un ensemble è la stessa previsione rifatta N volte con condizioni iniziali (e fisica)
 * leggermente perturbate. Se i membri restano vicini l'atmosfera è "prevedibile", se si
 * allargano no. Non si usa la media: si guardano i percentili.
 *  - P10–P90 = l'80 % dei membri sta dentro la banda;
 *  - probabilità di pioggia = frazione di membri che piove, NON "piove l'X % del tempo".
 */
object EnsembleStatistics {

    /** Sotto questo numero di membri le statistiche non sono significative. */
    const val MIN_MEMBERS = 10

    fun summarize(e: EnsembleForecast): EnsembleSummary {
        val hours = e.times.indices.map { i ->
            val t = valid(e.temperature[i])
            val p = valid(e.precipitation[i])
            EnsembleHour(
                time = e.times[i],
                members = t.size,
                temperatureP10 = percentileOrNull(t, 10.0),
                temperatureP50 = percentileOrNull(t, 50.0),
                temperatureP90 = percentileOrNull(t, 90.0),
                precipitationP50 = percentileOrNull(p, 50.0),
                precipitationP90 = percentileOrNull(p, 90.0),
                precipitationProbability = if (p.size >= MIN_MEMBERS) {
                    100.0 * p.count { it >= EnsembleThresholds.WET_HOUR_MM } / p.size
                } else {
                    null
                },
            )
        }
        return EnsembleSummary(hours, days(e), e.membersPerModel)
    }

    private fun days(e: EnsembleForecast): List<EnsembleDay> {
        val memberCount = e.temperature.firstOrNull()?.size ?: return emptyList()
        // Massima del giorno e pioggia del giorno calcolate MEMBRO PER MEMBRO: ogni membro è
        // uno "scenario" coerente; mescolare ore di membri diversi non avrebbe senso fisico.
        val tByDay = e.times.indices.groupBy { e.times[it].atZone(e.zone).toLocalDate() }
        val pByDay = e.times.indices.groupBy { e.times[it].minusSeconds(1).atZone(e.zone).toLocalDate() }
        return tByDay.keys.sorted().mapNotNull { date ->
            val tIdx = tByDay.getValue(date)
            if (tIdx.size < 20) return@mapNotNull null
            val pIdx = pByDay[date].orEmpty()
            val maxima = DoubleArray(memberCount) { m ->
                val values = tIdx.map { e.temperature[it][m] }.filterNot { it.isNaN() }
                if (values.size >= tIdx.size * 3 / 4) values.max() else Double.NaN
            }.let(::valid)
            val sums = DoubleArray(memberCount) { m ->
                val values = pIdx.map { e.precipitation[it][m] }.filterNot { it.isNaN() }
                if (pIdx.isNotEmpty() && values.size >= pIdx.size * 3 / 4) values.sum() else Double.NaN
            }.let(::valid)
            val spread = if (maxima.size >= MIN_MEMBERS) percentile(maxima, 90.0) - percentile(maxima, 10.0) else null
            val rainProb = if (sums.size >= MIN_MEMBERS) {
                100.0 * sums.count { it >= EnsembleThresholds.RAIN_DAY_MM } / sums.size
            } else {
                null
            }
            EnsembleDay(
                date = date,
                members = maxima.size,
                maxTemperatureSpread = spread,
                rainDayProbability = rainProb,
                precipitationSumP10 = percentileOrNull(sums, 10.0),
                precipitationSumP90 = percentileOrNull(sums, 90.0),
                reliability = reliability(spread, rainProb),
            )
        }
    }

    /**
     * Affidabilità del giorno, da due "sintomi" di incertezza:
     *  - temperatura: P90−P10 della massima. < 3 °C buona, > 6 °C scarsa;
     *  - pioggia: quanto la probabilità è lontana da 0 % o 100 %. Al 50 % i membri si
     *    dividono a metà (massima incertezza); a 5 % o 95 % sono quasi tutti d'accordo.
     *    Indice u = 1 − |2p − 1| (0 = tutti d'accordo, 1 = metà e metà).
     * Vince il sintomo peggiore. Soglie scelte a mano, da tarare con l'uso.
     */
    fun reliability(maxTempSpread: Double?, rainProbability: Double?): Reliability? {
        if (maxTempSpread == null && rainProbability == null) return null
        val tLevel = when {
            maxTempSpread == null -> Reliability.High
            maxTempSpread < 3.0 -> Reliability.High
            maxTempSpread <= 6.0 -> Reliability.Medium
            else -> Reliability.Low
        }
        val pLevel = when {
            rainProbability == null -> Reliability.High
            else -> {
                val u = 1.0 - abs(2.0 * rainProbability / 100.0 - 1.0)
                when {
                    u < 0.4 -> Reliability.High   // p < 20 % o > 80 %
                    u <= 0.8 -> Reliability.Medium // p 20–40 % o 60–80 %
                    else -> Reliability.Low        // p 40–60 %
                }
            }
        }
        return maxOf(tLevel, pLevel) // l'enum è ordinato High < Medium < Low
    }

    private fun valid(a: DoubleArray): DoubleArray = a.filterNot { it.isNaN() }.toDoubleArray()

    private fun percentileOrNull(values: DoubleArray, p: Double) =
        if (values.size >= MIN_MEMBERS) percentile(values, p) else null

    /** Percentile con interpolazione lineare tra ranghi (metodo "R-7", quello di Excel/NumPy). */
    fun percentile(values: DoubleArray, p: Double): Double {
        require(values.isNotEmpty())
        val sorted = values.sortedArray()
        val rank = p / 100.0 * (sorted.size - 1)
        val lo = floor(rank).toInt()
        val hi = ceil(rank).toInt()
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (rank - lo)
    }
}
