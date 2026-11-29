package io.github.hunterfenix.nimbus.core.source.openmeteo

import io.github.hunterfenix.nimbus.core.model.AirQualityForecast
import io.github.hunterfenix.nimbus.core.model.AirQualityPoint
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.Pollen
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
 * Open-Meteo Air Quality API (https://open-meteo.com/en/docs/air-quality-api), basata su
 * CAMS (Copernicus Atmosphere Monitoring Service): Europa a ~11 km, 4 giorni. Formato
 * verificato sulla risposta reale: colonne orarie come il forecast; i pollini sono null fuori
 * stagione/oltre il loro orizzonte.
 */
class OpenMeteoAirQualitySource(
    private val client: HttpClient,
    private val baseUrl: () -> String = { DEFAULT_BASE_URL },
) {
    suspend fun fetchRaw(point: GeoPoint): String {
        val url = URLBuilder(baseUrl()).apply {
            appendPathSegments("v1", "air-quality")
            parameters.append("latitude", String.format(Locale.ROOT, "%.4f", point.latitude))
            parameters.append("longitude", String.format(Locale.ROOT, "%.4f", point.longitude))
            parameters.append("current", CURRENT.joinToString(","))
            parameters.append("hourly", (CURRENT + Pollen.entries.map { it.apiName }).joinToString(","))
            parameters.append("timezone", "auto")
            parameters.append("timeformat", "unixtime")
            parameters.append("forecast_days", "4")
        }.build()
        return client.getTextOrThrow(url)
    }

    fun parse(raw: String): AirQualityForecast = try {
        val root = Json.parseToJsonElement(raw).jsonObject
        val zone = runCatching { ZoneId.of(root["timezone"]!!.jsonPrimitive.contentOrNull) }.getOrNull()
            ?: ZoneOffset.ofTotalSeconds(root["utc_offset_seconds"]?.jsonPrimitive?.intOrNull ?: 0)
        val current = (root["current"] as? JsonObject)?.let { c ->
            fun d(k: String) = c[k]?.jsonPrimitive?.doubleOrNull
            AirQualityPoint(
                Instant.ofEpochSecond(c["time"]!!.jsonPrimitive.longOrNull!!),
                d("european_aqi"), d("pm2_5"), d("pm10"), d("nitrogen_dioxide"), d("ozone"),
                d("sulphur_dioxide"), d("carbon_monoxide"), emptyMap(), d("uv_index"),
            )
        }
        val h = root["hourly"]?.jsonObject ?: error("missing hourly")
        val times = (h["time"] as JsonArray).map { it.jsonPrimitive.longOrNull!! }
        fun col(k: String): List<Double?> = (h[k] as? JsonArray)
            ?.map { if (it is JsonNull) null else it.jsonPrimitive.doubleOrNull }
            ?.also { require(it.size == times.size) { "column $k length" } }
            ?: List(times.size) { null }
        val aqi = col("european_aqi"); val pm25 = col("pm2_5"); val pm10 = col("pm10")
        val no2 = col("nitrogen_dioxide"); val o3 = col("ozone"); val so2 = col("sulphur_dioxide")
        val co = col("carbon_monoxide")
        val uv = col("uv_index")
        val pollen = Pollen.entries.associateWith { col(it.apiName) }
        AirQualityForecast(
            zone = zone,
            current = current,
            hourly = times.indices.map { i ->
                AirQualityPoint(
                    Instant.ofEpochSecond(times[i]), aqi[i], pm25[i], pm10[i], no2[i], o3[i], so2[i], co[i],
                    pollen.mapValues { it.value[i] }, uv[i],
                )
            },
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw WeatherSourceException(SourceError.Parse(e.message), e)
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://air-quality-api.open-meteo.com"
        val CURRENT = listOf(
            "european_aqi", "pm2_5", "pm10", "nitrogen_dioxide", "ozone", "sulphur_dioxide", "carbon_monoxide",
            // UV di CAMS (verificato: presente su 4 giorni): rimpiazza l'UV mancante di ICON-2I/ECMWF IFS.
            "uv_index",
        )
    }
}
