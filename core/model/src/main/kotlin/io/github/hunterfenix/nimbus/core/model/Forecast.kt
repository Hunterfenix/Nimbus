package io.github.hunterfenix.nimbus.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Previsione completa per un punto, in unità SI "di lavoro":
 * °C, km/h, mm, hPa, %, m, gradi (direzione da cui soffia il vento), secondi.
 * La conversione nelle unità scelte dall'utente avviene solo in UI.
 *
 * Quasi tutti i valori sono nullable: un modello può non fornire una variabile, o
 * fornirla solo fino al proprio orizzonte (ICON-2I: 72 h). Meglio un buco esplicito
 * nel grafico che uno zero inventato.
 */
data class Forecast(
    /** Centro della cella di griglia usata dal modello (può distare qualche km dal punto chiesto). */
    val gridPoint: GeoPoint,
    /** Quota usata per il downscaling statistico (DEM a 90 m di Open-Meteo). */
    val elevation: Double?,
    val zone: ZoneId,
    val current: CurrentConditions?,
    val nowcast: List<NowcastStep>,
    val hourly: List<HourlyPoint>,
    val daily: List<DailyPoint>,
)

data class CurrentConditions(
    val time: Instant,
    val temperature: Double?,
    val apparentTemperature: Double?,
    val relativeHumidity: Double?,
    val isDay: Boolean,
    val precipitation: Double?,
    val weatherCode: WeatherCode,
    val cloudCover: Double?,
    val pressureMsl: Double?,
    val windSpeed: Double?,
    val windDirection: Double?,
    val windGusts: Double?,
)

/** Passo a 15 minuti; la precipitazione è il totale dei 15 minuti PRECEDENTI a [time]. */
data class NowcastStep(
    val time: Instant,
    val precipitation: Double?,
    val weatherCode: WeatherCode,
)

data class HourlyPoint(
    val time: Instant,
    val temperature: Double?,
    val relativeHumidity: Double?,
    val dewPoint: Double?,
    val apparentTemperature: Double?,
    val precipitationProbability: Double?,
    /** Totale dell'ora precedente a [time]. */
    val precipitation: Double?,
    /** cm di neve fresca nell'ora precedente. */
    val snowfall: Double?,
    val weatherCode: WeatherCode,
    val pressureMsl: Double?,
    val cloudCover: Double?,
    val cloudCoverLow: Double?,
    val cloudCoverMid: Double?,
    val cloudCoverHigh: Double?,
    val visibility: Double?,
    val windSpeed: Double?,
    val windDirection: Double?,
    val windGusts: Double?,
    val uvIndex: Double?,
    val isDay: Boolean,
)

data class DailyPoint(
    val date: LocalDate,
    val weatherCode: WeatherCode,
    val temperatureMax: Double?,
    val temperatureMin: Double?,
    val apparentTemperatureMax: Double?,
    val apparentTemperatureMin: Double?,
    val sunrise: Instant?,
    val sunset: Instant?,
    val daylightDurationSeconds: Double?,
    val uvIndexMax: Double?,
    val precipitationSum: Double?,
    val precipitationHours: Double?,
    val precipitationProbabilityMax: Double?,
    val windSpeedMax: Double?,
    val windGustsMax: Double?,
    val windDirectionDominant: Double?,
)
