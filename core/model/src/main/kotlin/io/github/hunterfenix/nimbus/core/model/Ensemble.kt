package io.github.hunterfenix.nimbus.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Previsione d'insieme: per ogni ora, i valori di tutti i membri (NaN = membro senza dato,
 * es. oltre l'orizzonte di ICON-EPS). Più modelli vengono "fusi" in un'unica popolazione.
 */
class EnsembleForecast(
    val zone: ZoneId,
    val times: List<Instant>,
    /** [ora][membro] in °C */
    val temperature: List<DoubleArray>,
    /** [ora][membro] in mm nell'ora precedente */
    val precipitation: List<DoubleArray>,
    /** Quanti membri per modello, per mostrarlo in UI (es. ECMWF 51, ICON 40). */
    val membersPerModel: Map<String, Int>,
)

/** Statistiche orarie dell'ensemble. */
data class EnsembleHour(
    val time: Instant,
    val members: Int,
    val temperatureP10: Double?,
    val temperatureP50: Double?,
    val temperatureP90: Double?,
    val precipitationP50: Double?,
    val precipitationP90: Double?,
    /** Frazione (0-100 %) di membri con almeno [io.github.hunterfenix.nimbus.core.model.EnsembleThresholds.WET_HOUR_MM]. */
    val precipitationProbability: Double?,
)

enum class Reliability { High, Medium, Low }

data class EnsembleDay(
    val date: LocalDate,
    val members: Int,
    /** Dispersione (P90 − P10) della massima giornaliera tra i membri, °C. */
    val maxTemperatureSpread: Double?,
    /** Probabilità (0-100 %) di giornata piovosa (≥ 1 mm). */
    val rainDayProbability: Double?,
    val precipitationSumP10: Double?,
    val precipitationSumP90: Double?,
    val reliability: Reliability?,
)

data class EnsembleSummary(val hours: List<EnsembleHour>, val days: List<EnsembleDay>, val membersPerModel: Map<String, Int>)

object EnsembleThresholds {
    const val WET_HOUR_MM = 0.1
    const val RAIN_DAY_MM = 1.0
}

/** Ora di inizializzazione dell'ultima corsa disponibile di un modello (da meta.json). */
data class ModelRun(val model: WeatherModel, val initialisedAt: Instant, val availableAt: Instant?)
