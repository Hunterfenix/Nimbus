package io.github.hunterfenix.nimbus.core.source.openmeteo

import io.github.hunterfenix.nimbus.core.model.CurrentConditions
import io.github.hunterfenix.nimbus.core.model.DailyPoint
import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.HourlyPoint
import io.github.hunterfenix.nimbus.core.model.NowcastStep
import io.github.hunterfenix.nimbus.core.model.WeatherCode
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import java.time.DateTimeException
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Trasforma la risposta di Open-Meteo (con `timeformat=unixtime`) nel modello di dominio.
 *
 * Il formato è "a colonne": `"hourly": {"time": [...], "temperature_2m": [...], ...}`.
 * Lo leggiamo come mappa nome → array invece che con una classe con un campo per variabile:
 *  - una variabile assente diventa una colonna di null (il modello non la fornisce);
 *  - con più modelli in una richiesta Open-Meteo aggiunge un suffisso al nome della colonna
 *    (es. `temperature_2m_ecmwf_ifs025`): basta passare [suffix].
 */
object OpenMeteoForecastParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(raw: String, suffix: String = ""): Forecast = try {
        parseOrThrow(raw, suffix)
    } catch (e: CancellationException) {
        throw e
    } catch (e: WeatherSourceException) {
        throw e
    } catch (e: Exception) { // IllegalArgument, Serialization, DateTime, IndexOutOfBounds…
        throw WeatherSourceException(SourceError.Parse(e.message), e)
    }

    private fun parseOrThrow(raw: String, suffix: String): Forecast {
        val root = json.parseToJsonElement(raw).jsonObject
        val zone = zoneOf(root)
        val offset = root["utc_offset_seconds"]?.jsonPrimitive?.intOrNull ?: 0

        return Forecast(
            gridPoint = GeoPoint(root.double("latitude")!!, root.double("longitude")!!),
            elevation = root.double("elevation"),
            zone = zone,
            current = (root["current"] as? JsonObject)?.let { parseCurrent(it, suffix) },
            nowcast = (root["minutely_15"] as? JsonObject)?.let { parseNowcast(Columns(it, suffix)) }.orEmpty(),
            hourly = (root["hourly"] as? JsonObject)?.let { parseHourly(Columns(it, suffix)) }.orEmpty(),
            daily = (root["daily"] as? JsonObject)?.let { parseDaily(Columns(it, suffix), offset) }.orEmpty(),
        )
    }

    private fun zoneOf(root: JsonObject): ZoneId {
        val id = root["timezone"]?.jsonPrimitive?.contentOrNull
        val offset = root["utc_offset_seconds"]?.jsonPrimitive?.intOrNull ?: 0
        return try {
            if (id != null) ZoneId.of(id) else ZoneOffset.ofTotalSeconds(offset)
        } catch (_: DateTimeException) {
            ZoneOffset.ofTotalSeconds(offset)
        }
    }

    private fun parseCurrent(obj: JsonObject, suffix: String): CurrentConditions {
        // Verificato sull'API reale (2026-11-29): con più modelli `hourly`, `daily` e
        // `minutely_15` hanno il suffisso del modello, ma `current` NO. Si prova prima il
        // nome con suffisso e poi quello semplice.
        fun d(name: String) = obj.double(name + suffix) ?: obj.double(name)
        return CurrentConditions(
            time = Instant.ofEpochSecond(obj["time"]!!.jsonPrimitive.longOrNull!!),
            temperature = d("temperature_2m"),
            apparentTemperature = d("apparent_temperature"),
            relativeHumidity = d("relative_humidity_2m"),
            isDay = d("is_day") == 1.0,
            precipitation = d("precipitation"),
            weatherCode = WeatherCode.fromWmo(d("weather_code")?.toInt()),
            cloudCover = d("cloud_cover"),
            pressureMsl = d("pressure_msl"),
            windSpeed = d("wind_speed_10m"),
            windDirection = d("wind_direction_10m"),
            windGusts = d("wind_gusts_10m"),
        )
    }

    private fun parseNowcast(c: Columns): List<NowcastStep> {
        val precipitation = c.doubles("precipitation")
        val code = c.doubles("weather_code")
        return c.times.mapIndexed { i, t ->
            NowcastStep(Instant.ofEpochSecond(t), precipitation[i], WeatherCode.fromWmo(code[i]?.toInt()))
        }
    }

    private fun parseHourly(c: Columns): List<HourlyPoint> {
        val temp = c.doubles("temperature_2m")
        val rh = c.doubles("relative_humidity_2m")
        val dew = c.doubles("dew_point_2m")
        val app = c.doubles("apparent_temperature")
        val pop = c.doubles("precipitation_probability")
        val prec = c.doubles("precipitation")
        val snow = c.doubles("snowfall")
        val code = c.doubles("weather_code")
        val press = c.doubles("pressure_msl")
        val cc = c.doubles("cloud_cover")
        val ccl = c.doubles("cloud_cover_low")
        val ccm = c.doubles("cloud_cover_mid")
        val cch = c.doubles("cloud_cover_high")
        val vis = c.doubles("visibility")
        val ws = c.doubles("wind_speed_10m")
        val wd = c.doubles("wind_direction_10m")
        val wg = c.doubles("wind_gusts_10m")
        val uv = c.doubles("uv_index")
        val day = c.doubles("is_day")
        return c.times.mapIndexed { i, t ->
            HourlyPoint(
                time = Instant.ofEpochSecond(t),
                temperature = temp[i], relativeHumidity = rh[i], dewPoint = dew[i],
                apparentTemperature = app[i], precipitationProbability = pop[i],
                precipitation = prec[i], snowfall = snow[i],
                weatherCode = WeatherCode.fromWmo(code[i]?.toInt()),
                pressureMsl = press[i], cloudCover = cc[i], cloudCoverLow = ccl[i],
                cloudCoverMid = ccm[i], cloudCoverHigh = cch[i], visibility = vis[i],
                windSpeed = ws[i], windDirection = wd[i], windGusts = wg[i],
                uvIndex = uv[i], isDay = day[i] != 0.0,
            )
        }
    }

    /**
     * Nel giornaliero, con `timeformat=unixtime` il "time" è la mezzanotte LOCALE espressa
     * in secondi Unix. Per ricavare la data giusta si somma l'offset e si legge in UTC.
     */
    private fun parseDaily(c: Columns, utcOffsetSeconds: Int): List<DailyPoint> {
        val code = c.doubles("weather_code")
        val tMax = c.doubles("temperature_2m_max")
        val tMin = c.doubles("temperature_2m_min")
        val aMax = c.doubles("apparent_temperature_max")
        val aMin = c.doubles("apparent_temperature_min")
        val sunrise = c.longs("sunrise")
        val sunset = c.longs("sunset")
        val daylight = c.doubles("daylight_duration")
        val uv = c.doubles("uv_index_max")
        val pSum = c.doubles("precipitation_sum")
        val pHours = c.doubles("precipitation_hours")
        val pProb = c.doubles("precipitation_probability_max")
        val wMax = c.doubles("wind_speed_10m_max")
        val gMax = c.doubles("wind_gusts_10m_max")
        val wDir = c.doubles("wind_direction_10m_dominant")
        return c.times.mapIndexed { i, t ->
            DailyPoint(
                date = Instant.ofEpochSecond(t + utcOffsetSeconds).atOffset(ZoneOffset.UTC).toLocalDate(),
                weatherCode = WeatherCode.fromWmo(code[i]?.toInt()),
                temperatureMax = tMax[i], temperatureMin = tMin[i],
                apparentTemperatureMax = aMax[i], apparentTemperatureMin = aMin[i],
                // 0 o assente = il Sole non sorge/tramonta quel giorno (latitudini polari).
                sunrise = sunrise[i]?.takeIf { it > 0 }?.let(Instant::ofEpochSecond),
                sunset = sunset[i]?.takeIf { it > 0 }?.let(Instant::ofEpochSecond),
                daylightDurationSeconds = daylight[i], uvIndexMax = uv[i],
                precipitationSum = pSum[i], precipitationHours = pHours[i],
                precipitationProbabilityMax = pProb[i], windSpeedMax = wMax[i],
                windGustsMax = gMax[i], windDirectionDominant = wDir[i],
            )
        }
    }

    /** Vista a colonne di un blocco `hourly`/`daily`/`minutely_15`. */
    private class Columns(private val obj: JsonObject, private val suffix: String) {
        val times: LongArray = (obj["time"] as? JsonArray)
            ?.map { it.jsonPrimitive.longOrNull ?: error("time is not unixtime") }
            ?.toLongArray()
            ?: LongArray(0)

        fun doubles(name: String): List<Double?> {
            val arr = obj[name + suffix] as? JsonArray ?: return List(times.size) { null }
            require(arr.size == times.size) { "column $name has ${arr.size} values, expected ${times.size}" }
            return arr.map { if (it is JsonNull) null else it.jsonPrimitive.doubleOrNull }
        }

        fun longs(name: String): List<Long?> {
            val arr = obj[name + suffix] as? JsonArray ?: return List(times.size) { null }
            require(arr.size == times.size) { "column $name has ${arr.size} values, expected ${times.size}" }
            return arr.map { if (it is JsonNull) null else it.jsonPrimitive.longOrNull }
        }
    }

    private fun JsonObject.double(key: String): Double? =
        (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.doubleOrNull
}
