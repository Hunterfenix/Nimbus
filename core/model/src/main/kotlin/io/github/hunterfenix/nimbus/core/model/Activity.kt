package io.github.hunterfenix.nimbus.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Dati per i profili attività: 7 giorni passati + 7 futuri, con le variabili che servono
 * ad astrofotografia, pesca/caccia, orto e fotovoltaico. I giorni passati sono l'analisi o
 * la previsione a breve del modello, NON misure: per quelle servirà una stazione.
 */
data class ActivityData(val zone: ZoneId, val hours: List<ActivityHour>, val days: List<ActivityDay>)

data class ActivityHour(
    val time: Instant,
    val temperature: Double?,
    val relativeHumidity: Double?,
    val dewPoint: Double?,
    val cloudCover: Double?,
    val cloudLow: Double?,
    val cloudMid: Double?,
    val cloudHigh: Double?,
    val precipitation: Double?,
    val precipitationProbability: Double?,
    val windSpeed: Double?,
    val windGusts: Double?,
    val windDirection: Double?,
    val pressureMsl: Double?,
    val visibility: Double?,
    /** Radiazione globale orizzontale (GHI), media dell'ora precedente, W/m². */
    val ghi: Double?,
    /** Radiazione diretta normale (DNI), W/m². */
    val dni: Double?,
    val diffuse: Double?,
    /** Irraggiamento sul piano dei pannelli (inclinazione e azimut dalle impostazioni), W/m². */
    val gti: Double?,
    val isDay: Boolean,
)

data class ActivityDay(
    val date: LocalDate,
    val temperatureMin: Double?,
    val temperatureMax: Double?,
    val precipitationSum: Double?,
    /** Evapotraspirazione di riferimento FAO-56 (prato ben irrigato), mm. */
    val et0: Double?,
    val sunrise: Instant?,
    val sunset: Instant?,
)

/**
 * Impianto fotovoltaico. Azimut nella convenzione di Open-Meteo (verificata):
 * 0° = Sud, −90° = Est, 90° = Ovest, ±180° = Nord.
 */
data class PvSystem(
    val peakKw: Double = 3.0,
    val tiltDeg: Double = 30.0,
    val azimuthDeg: Double = 0.0,
    /** Perdite di sistema (cavi, inverter, sporco, mismatch): 14 % come default di PVWatts (NREL). */
    val systemLoss: Double = 0.14,
)
