package io.github.hunterfenix.nimbus.core.domain.models

import io.github.hunterfenix.nimbus.core.model.Forecast
import java.time.LocalDate
import java.time.ZoneId

/**
 * Riassunto del confronto tra modelli deterministici, giorno per giorno.
 * È un ensemble "dei poveri": pochi modelli diversi invece di tanti membri dello stesso,
 * ma cattura bene le differenze di fisica e risoluzione (ICON-2I vs GFS sono mondi diversi).
 */
object ModelAgreement {

    enum class Rain { AllDry, AllWet, Diverge }

    data class Day(
        val date: LocalDate,
        val models: Int,
        val rain: Rain,
        val rainMin: Double,
        val rainMax: Double,
        /** Modelli che danno ≥ [WET_MM]. */
        val wetModels: List<String>,
        val maxTempMin: Double?,
        val maxTempMax: Double?,
    ) {
        val maxTempSpread: Double? get() = if (maxTempMin != null && maxTempMax != null) maxTempMax - maxTempMin else null
        val temperatureDiverges: Boolean get() = (maxTempSpread ?: 0.0) >= TEMP_SPREAD_C
    }

    /** Pioggia "che conta" in un giorno (sotto è il classico 0.2 mm di rumore). */
    const val WET_MM = 1.0

    /** Differenza tra le massime oltre cui diciamo che i modelli divergono. */
    const val TEMP_SPREAD_C = 4.0

    /**
     * Totali giornalieri calcolati dall'orario (giorni locali di [zone]) e solo per i giorni
     * in cui il modello copre tutte le 24 ore: AROME a 48 h non "vota" sul terzo giorno.
     */
    fun summarize(byModel: Map<String, Forecast>, zone: ZoneId, labels: (String) -> String): List<Day> {
        data class Daily(val rain: Double, val tMax: Double?)

        val perModel: Map<String, Map<LocalDate, Daily>> = byModel.mapValues { (_, f) ->
            val acc = f.hourly.groupBy { it.time.minusSeconds(1).atZone(zone).toLocalDate() }
            val inst = f.hourly.groupBy { it.time.atZone(zone).toLocalDate() }
            acc.mapNotNull { (date, hours) ->
                val rain = hours.mapNotNull { it.precipitation }
                val temps = inst[date].orEmpty().mapNotNull { it.temperature }
                if (rain.size < 24) null else date to Daily(rain.sum(), temps.takeIf { it.size >= 20 }?.max())
            }.toMap()
        }
        val dates = perModel.values.flatMap { it.keys }.toSortedSet()
        return dates.mapNotNull { date ->
            val entries = perModel.mapNotNull { (id, days) -> days[date]?.let { id to it } }
            if (entries.size < 2) return@mapNotNull null
            val rains = entries.map { it.second.rain }
            val wet = entries.filter { it.second.rain >= WET_MM }.map { labels(it.first) }
            val tMax = entries.mapNotNull { it.second.tMax }
            Day(
                date = date,
                models = entries.size,
                rain = when (wet.size) {
                    0 -> Rain.AllDry
                    entries.size -> Rain.AllWet
                    else -> Rain.Diverge
                },
                rainMin = rains.min(),
                rainMax = rains.max(),
                wetModels = wet,
                maxTempMin = tMax.minOrNull(),
                maxTempMax = tMax.maxOrNull(),
            )
        }
    }
}
