package io.github.hunterfenix.nimbus.widget.gadgetbridge

import io.github.hunterfenix.nimbus.core.domain.astro.Ephemeris
import io.github.hunterfenix.nimbus.core.domain.forecast.ForecastSelectors
import io.github.hunterfenix.nimbus.core.model.AirQualityForecast
import io.github.hunterfenix.nimbus.core.model.AirQualityPoint
import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import io.github.hunterfenix.nimbus.core.model.WeatherCode
import java.time.Instant
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Conversione di una previsione Nimbus nel formato `WeatherSpec` di Gadgetbridge.
 *
 * Scritto da zero sul sorgente di Gadgetbridge (codeberg.org/Freeyourgadget/Gadgetbridge,
 * master del 2026-11-29: `model/WeatherSpec.kt` e `externalevents/GenericWeatherReceiver.java`).
 * Nessun codice di Gadgetbridge (AGPL-3.0) o di Breezy Weather è copiato: si usa solo il
 * formato dei dati, cioè i nomi delle chiavi JSON e le unità.
 *
 * Unità richieste da Gadgetbridge: temperature in **kelvin interi**, vento in km/h, pressione
 * in mbar (= hPa), visibilità in m, orari in secondi Unix, fase lunare in gradi [0, 360),
 * condizioni come codici OpenWeatherMap. Il ricevitore legge `timestamp`, `sunRise` e
 * `conditionCode` solo se sono Integer JSON: per questo si scrivono sempre come Int.
 */
object GadgetbridgeWeather {

    /** Ore e giorni inviati: gli orologi ne mostrano meno, ma è il ricevitore a scegliere. */
    const val HOURS = 48
    const val DAYS = 10

    fun kelvin(celsius: Double?): Int? = celsius?.let { (it + 273.15).roundToInt() }

    /**
     * WMO 4677 → OpenWeatherMap. Le corrispondenze non sono 1:1 (OWM distingue intensità che
     * WMO non ha e viceversa); si sceglie il codice OWM con lo stesso significato visivo.
     */
    fun owmCode(code: WeatherCode): Int = when (code) {
        WeatherCode.ClearSky -> 800
        WeatherCode.MainlyClear -> 801
        WeatherCode.PartlyCloudy -> 802
        WeatherCode.Overcast -> 804
        WeatherCode.Fog, WeatherCode.DepositingRimeFog -> 741
        WeatherCode.DrizzleLight, WeatherCode.FreezingDrizzleLight -> 300
        WeatherCode.DrizzleModerate -> 301
        WeatherCode.DrizzleDense, WeatherCode.FreezingDrizzleDense -> 302
        WeatherCode.RainSlight -> 500
        WeatherCode.RainModerate -> 501
        WeatherCode.RainHeavy -> 502
        WeatherCode.FreezingRainLight, WeatherCode.FreezingRainHeavy -> 511
        WeatherCode.SnowSlight, WeatherCode.SnowGrains -> 600
        WeatherCode.SnowModerate -> 601
        WeatherCode.SnowHeavy -> 602
        WeatherCode.RainShowersSlight -> 520
        WeatherCode.RainShowersModerate -> 521
        WeatherCode.RainShowersViolent -> 522
        WeatherCode.SnowShowersSlight -> 620
        WeatherCode.SnowShowersHeavy -> 622
        WeatherCode.Thunderstorm -> 211
        WeatherCode.ThunderstormHailSlight, WeatherCode.ThunderstormHailHeavy -> 202
        // 3200 è il default di WeatherSpec ("non disponibile").
        WeatherCode.Unknown -> 3200
    }

    /** Fase lunare come angolo Luna−Sole in longitudine eclittica: 0 = nuova, 180 = piena. */
    fun moonPhaseDeg(t: Instant): Int {
        val d = Ephemeris.moon(t).eclipticLonDeg - Ephemeris.sun(t).apparentLonDeg
        return (((d % 360) + 360) % 360).toInt() % 360
    }

    fun toWeatherSpec(
        location: SavedLocation,
        locationName: String,
        forecast: Forecast,
        air: AirQualityForecast?,
        now: Instant,
        conditionText: (WeatherCode) -> String,
    ): JsonObject = buildJsonObject {
        val current = forecast.current
        val hour = ForecastSelectors.currentHour(forecast, now)
        val today = ForecastSelectors.today(forecast, now)
        val airNow = air?.hourly?.lastOrNull { it.time <= now } ?: air?.current
        val code = current?.weatherCode ?: hour?.weatherCode ?: WeatherCode.Unknown

        put("timestamp", (current?.time ?: now).epochSecond.toInt())
        put("location", locationName)
        putInt("currentTemp", kelvin(current?.temperature ?: hour?.temperature))
        put("currentConditionCode", owmCode(code))
        put("currentCondition", conditionText(code))
        putInt("currentHumidity", (current?.relativeHumidity ?: hour?.relativeHumidity)?.roundToInt())
        putInt("todayMaxTemp", kelvin(today?.temperatureMax))
        putInt("todayMinTemp", kelvin(today?.temperatureMin))
        putFloat("windSpeed", current?.windSpeed ?: hour?.windSpeed)
        putInt("windDirection", (current?.windDirection ?: hour?.windDirection)?.roundToInt()?.mod(360))
        putFloat("uvIndex", hour?.uvIndex ?: airNow?.uvIndex)
        putInt("precipProbability", hour?.precipitationProbability?.roundToInt())
        putInt("dewPoint", kelvin(hour?.dewPoint))
        putFloat("pressure", current?.pressureMsl ?: hour?.pressureMsl)
        putInt("cloudCover", (current?.cloudCover ?: hour?.cloudCover)?.roundToInt())
        putFloat("visibility", hour?.visibility)
        putEpoch("sunRise", today?.sunrise)
        putEpoch("sunSet", today?.sunset)
        put("moonPhase", moonPhaseDeg(now))
        put("latitude", location.point.latitude.toFloat())
        put("longitude", location.point.longitude.toFloat())
        putInt("feelsLikeTemp", kelvin(current?.apparentTemperature ?: hour?.apparentTemperature))
        put("isCurrentLocation", if (location.isDeviceLocation) 1 else 0)
        airNow?.let { put("airQuality", airQuality(it, it.europeanAqi)) }

        // Da domani in poi: il giorno corrente sta già nei campi "today*" (vedi WeatherSpec.forecasts).
        val todayDate = now.atZone(forecast.zone).toLocalDate()
        val hoursByDate = forecast.hourly.groupBy { it.time.minusSeconds(1).atZone(forecast.zone).toLocalDate() }
        val airByDate = air?.hourly?.groupBy { it.time.atZone(forecast.zone).toLocalDate() }.orEmpty()
        put("forecasts", buildJsonArray {
            forecast.daily.filter { it.date > todayDate }.take(DAYS).forEach { d ->
                val min = kelvin(d.temperatureMin) ?: return@forEach
                val max = kelvin(d.temperatureMax) ?: return@forEach
                val hours = hoursByDate[d.date].orEmpty()
                add(buildJsonObject {
                    put("minTemp", min)
                    put("maxTemp", max)
                    put("conditionCode", owmCode(d.weatherCode))
                    putInt("humidity", hours.mapNotNull { it.relativeHumidity }.averageOrNull()?.roundToInt())
                    putFloat("windSpeed", d.windSpeedMax)
                    putInt("windDirection", d.windDirectionDominant?.roundToInt()?.mod(360))
                    putFloat("uvIndex", d.uvIndexMax ?: airByDate[d.date]?.mapNotNull { it.uvIndex }?.maxOrNull())
                    putInt("precipProbability", d.precipitationProbabilityMax?.roundToInt())
                    putEpoch("sunRise", d.sunrise)
                    putEpoch("sunSet", d.sunset)
                    put("moonPhase", moonPhaseDeg(d.date.atTime(12, 0).atZone(forecast.zone).toInstant()))
                    putFloat("pressure", hours.mapNotNull { it.pressureMsl }.averageOrNull())
                    putInt("cloudCover", hours.mapNotNull { it.cloudCover }.averageOrNull()?.roundToInt())
                    airByDate[d.date]?.let { points ->
                        // Peggior valore della giornata, come fanno i bollettini.
                        points.maxByOrNull { it.europeanAqi ?: -1.0 }?.let { put("airQuality", airQuality(it, it.europeanAqi)) }
                    }
                })
            }
        })

        put("hourly", buildJsonArray {
            ForecastSelectors.upcomingHours(forecast, now, HOURS + 1).filter { it.time > now }.take(HOURS).forEach { h ->
                val temp = kelvin(h.temperature) ?: return@forEach
                add(buildJsonObject {
                    put("timestamp", h.time.epochSecond.toInt())
                    put("temp", temp)
                    put("conditionCode", owmCode(h.weatherCode))
                    putInt("humidity", h.relativeHumidity?.roundToInt())
                    putFloat("windSpeed", h.windSpeed)
                    putInt("windDirection", h.windDirection?.roundToInt()?.mod(360))
                    putFloat("uvIndex", h.uvIndex)
                    putInt("precipProbability", h.precipitationProbability?.roundToInt())
                    putInt("dewPoint", kelvin(h.dewPoint))
                    putFloat("pressure", h.pressureMsl)
                    putInt("cloudCover", h.cloudCover?.roundToInt())
                })
            }
        })
    }

    /**
     * Inquinanti in µg/m³ tranne il CO, che Gadgetbridge vuole in mg/m³ (CAMS lo dà in µg/m³).
     * `aqi` è l'indice europeo EEA (0–100+): Gadgetbridge non fissa una scala.
     */
    private fun airQuality(p: AirQualityPoint, aqi: Double?): JsonObject = buildJsonObject {
        putInt("aqi", aqi?.roundToInt())
        putFloat("co", p.carbonMonoxide?.div(1000))
        putFloat("no2", p.nitrogenDioxide)
        putFloat("o3", p.ozone)
        putFloat("pm10", p.pm10)
        putFloat("pm25", p.pm25)
        putFloat("so2", p.sulphurDioxide)
    }

    /** I campi assenti si omettono: il ricevitore usa il suo default invece di uno zero inventato. */
    private fun JsonObjectBuilder.putInt(key: String, v: Int?) {
        if (v != null) put(key, v)
    }

    private fun JsonObjectBuilder.putFloat(key: String, v: Double?) {
        if (v != null && v.isFinite()) put(key, (v * 10).roundToInt() / 10.0)
    }

    private fun JsonObjectBuilder.putEpoch(key: String, t: Instant?) {
        if (t != null) put(key, t.epochSecond.toInt())
    }

    private fun List<Double>.averageOrNull() = if (isEmpty()) null else average()
}
