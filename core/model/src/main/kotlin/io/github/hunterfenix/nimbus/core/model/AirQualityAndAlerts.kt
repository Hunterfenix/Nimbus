package io.github.hunterfenix.nimbus.core.model

import java.time.Instant
import java.time.ZoneId

// ---------------------------------------------------------------------------------------
// Qualità dell'aria (Open-Meteo Air Quality API, modello CAMS Europa ~11 km)
// ---------------------------------------------------------------------------------------

enum class Pollen(val apiName: String) {
    Alder("alder_pollen"), Birch("birch_pollen"), Grass("grass_pollen"),
    Mugwort("mugwort_pollen"), Olive("olive_pollen"), Ragweed("ragweed_pollen"),
}

/** Valori in µg/m³ (gas e particolato), grani/m³ (pollini), indice europeo adimensionale. */
data class AirQualityPoint(
    val time: Instant,
    val europeanAqi: Double?,
    val pm25: Double?,
    val pm10: Double?,
    val nitrogenDioxide: Double?,
    val ozone: Double?,
    val sulphurDioxide: Double?,
    val carbonMonoxide: Double?,
    val pollen: Map<Pollen, Double?>,
    /** Indice UV di CAMS: usato quando il modello meteo scelto non lo fornisce (ICON-2I, ECMWF IFS). */
    val uvIndex: Double? = null,
)

data class AirQualityForecast(val zone: ZoneId, val current: AirQualityPoint?, val hourly: List<AirQualityPoint>)

/** Classi dell'European Air Quality Index (EEA), nell'ordine. */
enum class AqiLevel { Good, Fair, Moderate, Poor, VeryPoor, ExtremelyPoor }

// ---------------------------------------------------------------------------------------
// Allerte (MeteoAlarm, formato CAP 1.2)
// ---------------------------------------------------------------------------------------

/** Livello "awareness" di MeteoAlarm: 1 verde … 4 rosso. */
enum class AlertLevel(val code: Int) {
    Green(1), Yellow(2), Orange(3), Red(4);

    companion object {
        fun fromCode(code: Int?) = entries.firstOrNull { it.code == code }
    }
}

/** Tipo di fenomeno ("awareness_type" di MeteoAlarm). */
enum class AlertType(val code: Int) {
    Wind(1), SnowIce(2), Thunderstorm(3), Fog(4), HighTemperature(5), LowTemperature(6),
    CoastalEvent(7), ForestFire(8), Avalanche(9), Rain(10), Flooding(12), RainFlood(13), Unknown(-1);

    companion object {
        fun fromCode(code: Int?) = entries.firstOrNull { it.code == code } ?: Unknown
    }
}

/** Una regione (zona MeteoAlarm) con il suo codice EMMA_ID, es. Lazio = IT012. */
data class AlertRegion(val name: String, val emmaId: String)

data class WeatherAlert(
    /** Identificatore CAP: cambia a ogni aggiornamento dell'allerta. */
    val id: String,
    val region: AlertRegion,
    val level: AlertLevel,
    val type: AlertType,
    /** Evento nella lingua scelta, es. "Allerta Vento Giallo per l'Italia - Lazio". */
    val headline: String,
    val description: String?,
    val instruction: String?,
    val onset: Instant?,
    val expires: Instant,
    val sender: String?,
    val web: String?,
) {
    fun isActiveOrUpcoming(now: Instant) = expires > now
    fun isActive(now: Instant) = expires > now && (onset == null || onset <= now)
}
