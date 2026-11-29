package io.github.hunterfenix.nimbus.core.source.openmeteo

import io.github.hunterfenix.nimbus.core.model.ActivityData
import io.github.hunterfenix.nimbus.core.model.ActivityDay
import io.github.hunterfenix.nimbus.core.model.ActivityHour
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.PvSystem
import io.github.hunterfenix.nimbus.core.model.WeatherModels
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import io.github.hunterfenix.nimbus.core.source.http.getTextOrThrow
import io.ktor.client.HttpClient
import io.ktor.http.URLBuilder
import io.ktor.http.appendPathSegments
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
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
 * Richiesta unica per i profili attività: `past_days=7`, `forecast_days=7`, radiazione anche
 * sul piano inclinato (`tilt`, `azimuth`). Variabili verificate sull'API reale (2026-11-29).
 *
 * Con più modelli (Auto Italia) ogni variabile, ora per ora, si prende dal primo modello che
 * ha il dato (ICON-2I, poi ECMWF): niente modello di dominio intermedio, bastano le colonne.
 */
class OpenMeteoActivitySource(
    private val client: HttpClient,
    private val config: OpenMeteoConfig,
) {
    suspend fun fetchRaw(point: GeoPoint, modelId: String, pv: PvSystem): String {
        val url = URLBuilder(config.forecastBaseUrl()).apply {
            appendPathSegments("v1", "forecast")
            parameters.append("latitude", String.format(Locale.ROOT, "%.4f", point.latitude))
            parameters.append("longitude", String.format(Locale.ROOT, "%.4f", point.longitude))
            parameters.append("hourly", HOURLY.joinToString(","))
            parameters.append("daily", DAILY.joinToString(","))
            parameters.append("past_days", "7")
            parameters.append("forecast_days", "7")
            parameters.append("tilt", String.format(Locale.ROOT, "%.0f", pv.tiltDeg))
            parameters.append("azimuth", String.format(Locale.ROOT, "%.0f", pv.azimuthDeg))
            parameters.append("timezone", "auto")
            parameters.append("timeformat", "unixtime")
            WeatherModels.apiModels(modelId).takeIf { it.isNotEmpty() }?.let { parameters.append("models", it.joinToString(",")) }
        }.build()
        return client.getTextOrThrow(url)
    }

    fun parse(raw: String, modelId: String): ActivityData = try {
        val root = Json.parseToJsonElement(raw).jsonObject
        val offset = root["utc_offset_seconds"]?.jsonPrimitive?.intOrNull ?: 0
        val zone = runCatching { ZoneId.of(root["timezone"]!!.jsonPrimitive.contentOrNull) }.getOrNull() ?: ZoneOffset.ofTotalSeconds(offset)
        // Ordine di priorità dei suffissi: con Auto Italia prima ICON-2I, poi ECMWF; con un
        // modello solo le colonne non hanno suffisso (verificato), ma proviamo anche quello.
        val suffixes = WeatherModels.apiModels(modelId).map { "_$it" } + ""
        val h = root["hourly"]!!.jsonObject
        val hc = MergedColumns(h, suffixes)
        val hours = hc.times.indices.map { i ->
            ActivityHour(
                time = Instant.ofEpochSecond(hc.times[i]),
                temperature = hc["temperature_2m", i], relativeHumidity = hc["relative_humidity_2m", i],
                dewPoint = hc["dew_point_2m", i], cloudCover = hc["cloud_cover", i],
                cloudLow = hc["cloud_cover_low", i], cloudMid = hc["cloud_cover_mid", i], cloudHigh = hc["cloud_cover_high", i],
                precipitation = hc["precipitation", i], precipitationProbability = hc["precipitation_probability", i],
                windSpeed = hc["wind_speed_10m", i], windGusts = hc["wind_gusts_10m", i], windDirection = hc["wind_direction_10m", i],
                pressureMsl = hc["pressure_msl", i], visibility = hc["visibility", i],
                ghi = hc["shortwave_radiation", i], dni = hc["direct_normal_irradiance", i],
                diffuse = hc["diffuse_radiation", i], gti = hc["global_tilted_irradiance", i],
                isDay = hc["is_day", i] == 1.0,
            )
        }
        val dc = MergedColumns(root["daily"]!!.jsonObject, suffixes)
        val days = dc.times.indices.map { i ->
            ActivityDay(
                date = Instant.ofEpochSecond(dc.times[i] + offset).atOffset(ZoneOffset.UTC).toLocalDate(),
                temperatureMin = dc["temperature_2m_min", i], temperatureMax = dc["temperature_2m_max", i],
                precipitationSum = dc["precipitation_sum", i], et0 = dc["et0_fao_evapotranspiration", i],
                sunrise = dc["sunrise", i]?.toLong()?.takeIf { it > 0 }?.let(Instant::ofEpochSecond),
                sunset = dc["sunset", i]?.toLong()?.takeIf { it > 0 }?.let(Instant::ofEpochSecond),
            )
        }
        ActivityData(zone, hours, days)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw WeatherSourceException(SourceError.Parse(e.message), e)
    }

    /** Colonne di più modelli: per ogni variabile e ora, il primo valore non nullo nell'ordine dei suffissi. */
    private class MergedColumns(obj: JsonObject, private val suffixes: List<String>) {
        val times: LongArray = (obj["time"] as JsonArray).map { it.jsonPrimitive.longOrNull!! }.toLongArray()
        private val cols: Map<String, List<Double?>> = obj.filterKeys { it != "time" }.mapValues { (_, v) ->
            (v as JsonArray).map { if (it is JsonNull) null else it.jsonPrimitive.doubleOrNull }
        }

        operator fun get(name: String, i: Int): Double? = suffixes.firstNotNullOfOrNull { cols[name + it]?.getOrNull(i) }
    }

    companion object {
        val HOURLY = listOf(
            "temperature_2m", "relative_humidity_2m", "dew_point_2m", "cloud_cover", "cloud_cover_low",
            "cloud_cover_mid", "cloud_cover_high", "precipitation", "precipitation_probability",
            "wind_speed_10m", "wind_gusts_10m", "wind_direction_10m", "pressure_msl", "visibility",
            "shortwave_radiation", "direct_normal_irradiance", "diffuse_radiation", "global_tilted_irradiance", "is_day",
        )
        val DAILY = listOf("temperature_2m_min", "temperature_2m_max", "precipitation_sum", "et0_fao_evapotranspiration", "sunrise", "sunset")
    }
}
