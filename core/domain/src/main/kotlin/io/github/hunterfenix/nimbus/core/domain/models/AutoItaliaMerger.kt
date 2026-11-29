package io.github.hunterfenix.nimbus.core.domain.models

import io.github.hunterfenix.nimbus.core.model.CurrentConditions
import io.github.hunterfenix.nimbus.core.model.DailyPoint
import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.HourlyPoint
import io.github.hunterfenix.nimbus.core.model.NowcastStep
import io.github.hunterfenix.nimbus.core.model.WeatherCode
import java.time.Instant
import java.time.LocalDate
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * "Auto Italia": ICON-2I (2.2 km, ≈72 h) dove disponibile, ECMWF IFS (9 km, 15 giorni) dopo.
 *
 * Regola: per ogni ORA e per ogni VARIABILE si prende ICON-2I se il valore c'è, altrimenti
 * ECMWF. Così il passaggio avviene esattamente dove finisce l'orizzonte di ICON-2I, e una
 * variabile che ICON-2I non fornisce (es. UV) arriva comunque da ECMWF.
 *
 * Il giornaliero NON si prende dall'API: il giorno a cavallo delle 72 h avrebbe un massimo
 * calcolato su metà ore di un modello e metà dell'altro, ma attribuito a uno solo. Lo
 * ricalcoliamo dall'orario fuso con [DailyAggregator]; alba/tramonto (astronomici, uguali
 * per tutti i modelli) vengono da ECMWF.
 */
object AutoItaliaMerger {

    fun merge(primary: Forecast, fallback: Forecast): Forecast {
        val primaryByTime = primary.hourly.associateBy { it.time }
        val hourly = fallback.hourly.map { f -> primaryByTime[f.time]?.let { p -> mergeHour(p, f) } ?: f }
            .let { merged ->
                // Ore presenti solo nel primario (in pratica mai): le teniamo, in ordine.
                val extra = primary.hourly.filter { p -> fallback.hourly.none { it.time == p.time } }
                (merged + extra).sortedBy { it.time }
            }
        val daily = DailyAggregator.fromHourly(hourly, primary.zone, astronomy = fallback.daily.associateBy { it.date })
        return Forecast(
            gridPoint = primary.gridPoint,
            elevation = primary.elevation,
            zone = primary.zone,
            current = mergeCurrent(primary.current, fallback.current),
            nowcast = mergeNowcast(primary.nowcast, fallback.nowcast),
            hourly = hourly,
            daily = daily,
        )
    }

    /** Ultima ora in cui ICON-2I ha la temperatura: dove finisce il suo orizzonte. */
    fun primaryHorizon(primary: Forecast): Instant? = primary.hourly.lastOrNull { it.temperature != null }?.time

    private fun mergeHour(p: HourlyPoint, f: HourlyPoint) = HourlyPoint(
        time = p.time,
        temperature = p.temperature ?: f.temperature,
        relativeHumidity = p.relativeHumidity ?: f.relativeHumidity,
        dewPoint = p.dewPoint ?: f.dewPoint,
        apparentTemperature = p.apparentTemperature ?: f.apparentTemperature,
        precipitationProbability = p.precipitationProbability ?: f.precipitationProbability,
        precipitation = p.precipitation ?: f.precipitation,
        snowfall = p.snowfall ?: f.snowfall,
        // Il codice segue la temperatura: se ICON-2I ha l'ora, è il suo "tempo".
        weatherCode = if (p.temperature != null && p.weatherCode != WeatherCode.Unknown) p.weatherCode else f.weatherCode,
        pressureMsl = p.pressureMsl ?: f.pressureMsl,
        cloudCover = p.cloudCover ?: f.cloudCover,
        cloudCoverLow = p.cloudCoverLow ?: f.cloudCoverLow,
        cloudCoverMid = p.cloudCoverMid ?: f.cloudCoverMid,
        cloudCoverHigh = p.cloudCoverHigh ?: f.cloudCoverHigh,
        visibility = p.visibility ?: f.visibility,
        windSpeed = p.windSpeed ?: f.windSpeed,
        windDirection = p.windDirection ?: f.windDirection,
        windGusts = p.windGusts ?: f.windGusts,
        uvIndex = p.uvIndex ?: f.uvIndex,
        isDay = f.isDay,
    )

    /**
     * Anche le condizioni attuali vanno unite campo per campo: ICON-2I può non fornire alcune
     * variabili (es. weather_code) e prenderne il blocco intero darebbe "condizione sconosciuta".
     */
    private fun mergeCurrent(p: CurrentConditions?, f: CurrentConditions?): CurrentConditions? {
        if (p == null || f == null) return p ?: f
        return CurrentConditions(
            time = p.time,
            temperature = p.temperature ?: f.temperature,
            apparentTemperature = p.apparentTemperature ?: f.apparentTemperature,
            relativeHumidity = p.relativeHumidity ?: f.relativeHumidity,
            isDay = p.isDay,
            precipitation = p.precipitation ?: f.precipitation,
            weatherCode = if (p.weatherCode != WeatherCode.Unknown) p.weatherCode else f.weatherCode,
            cloudCover = p.cloudCover ?: f.cloudCover,
            pressureMsl = p.pressureMsl ?: f.pressureMsl,
            windSpeed = p.windSpeed ?: f.windSpeed,
            windDirection = p.windDirection ?: f.windDirection,
            windGusts = p.windGusts ?: f.windGusts,
        )
    }

    private fun mergeNowcast(p: List<NowcastStep>, f: List<NowcastStep>): List<NowcastStep> {
        val byTime = p.associateBy { it.time }
        return f.map { step ->
            val p = byTime[step.time]?.takeIf { it.precipitation != null } ?: return@map step
            if (p.weatherCode == WeatherCode.Unknown) p.copy(weatherCode = step.weatherCode) else p
        }
    }
}

/** Ricava il giornaliero (giorni locali del fuso [zone]) da una serie oraria. */
object DailyAggregator {

    fun fromHourly(
        hourly: List<HourlyPoint>,
        zone: java.time.ZoneId,
        astronomy: Map<LocalDate, DailyPoint> = emptyMap(),
    ): List<DailyPoint> {
        // Le precipitazioni orarie si riferiscono all'ora PRECEDENTE: il valore delle 00:00
        // appartiene al giorno prima. Per temperatura & co. (istantanee) vale l'ora indicata.
        val instantByDay = hourly.groupBy { it.time.atZone(zone).toLocalDate() }
        val accumByDay = hourly.groupBy { it.time.minusSeconds(1).atZone(zone).toLocalDate() }

        return instantByDay.keys.sorted().mapNotNull { date ->
            val hours = instantByDay.getValue(date)
            // Giorno incompleto (inizio/fine serie, oltre l'orizzonte dei modelli): si contano i
            // VALORI presenti, non le ore. Con poche ore valide massima e minima non avrebbero senso.
            if (hours.count { it.temperature != null } < 20) return@mapNotNull null
            val accum = accumByDay[date].orEmpty()
            val astro = astronomy[date]
            DailyPoint(
                date = date,
                // "Il più severo" come fa Open-Meteo: per i codici WMO più alto ≈ più severo.
                weatherCode = hours.map { it.weatherCode }.filter { it != WeatherCode.Unknown }.maxByOrNull { it.wmo }
                    ?: WeatherCode.Unknown,
                temperatureMax = hours.mapNotNull { it.temperature }.maxOrNull(),
                temperatureMin = hours.mapNotNull { it.temperature }.minOrNull(),
                apparentTemperatureMax = hours.mapNotNull { it.apparentTemperature }.maxOrNull(),
                apparentTemperatureMin = hours.mapNotNull { it.apparentTemperature }.minOrNull(),
                sunrise = astro?.sunrise,
                sunset = astro?.sunset,
                daylightDurationSeconds = astro?.daylightDurationSeconds,
                uvIndexMax = hours.mapNotNull { it.uvIndex }.maxOrNull(),
                precipitationSum = accum.mapNotNull { it.precipitation }.takeIf { it.isNotEmpty() }?.sum(),
                precipitationHours = accum.count { (it.precipitation ?: 0.0) >= 0.1 }.toDouble(),
                precipitationProbabilityMax = hours.mapNotNull { it.precipitationProbability }.maxOrNull(),
                windSpeedMax = hours.mapNotNull { it.windSpeed }.maxOrNull(),
                windGustsMax = hours.mapNotNull { it.windGusts }.maxOrNull(),
                windDirectionDominant = dominantDirection(hours),
            )
        }
    }

    /**
     * Direzione dominante: media VETTORIALE pesata per la velocità. La media aritmetica dei
     * gradi sbaglia attorno a Nord: (350° + 10°) / 2 = 180° (Sud!) invece di 0°.
     */
    fun dominantDirection(hours: List<HourlyPoint>): Double? {
        var u = 0.0
        var v = 0.0
        var n = 0
        for (h in hours) {
            val dir = h.windDirection ?: continue
            val speed = h.windSpeed ?: 1.0
            val rad = Math.toRadians(dir)
            u += speed * sin(rad)
            v += speed * cos(rad)
            n++
        }
        if (n == 0 || sqrt(u * u + v * v) < 1e-9) return null
        return (Math.toDegrees(atan2(u, v)) + 360) % 360
    }
}
