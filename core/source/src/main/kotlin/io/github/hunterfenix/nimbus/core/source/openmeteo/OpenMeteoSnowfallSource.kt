package io.github.hunterfenix.nimbus.core.source.openmeteo

import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.SnowfallDay
import io.github.hunterfenix.nimbus.core.model.WeatherModels
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import io.github.hunterfenix.nimbus.core.source.http.getTextOrThrow
import io.ktor.client.HttpClient
import io.ktor.http.URLBuilder
import io.ktor.http.appendPathSegments
import java.time.LocalDate
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Neve fresca giornaliera delle ultime due settimane (`daily=snowfall_sum`, `past_days=14`):
 * "ultima nevicata il 12 dicembre, 4 cm". È il modello, non un'osservazione, ma dà il contesto
 * a ciò che vede il satellite.
 */
class OpenMeteoSnowfallSource(
    private val client: HttpClient,
    private val config: OpenMeteoConfig,
) {
    suspend fun fetch(point: GeoPoint, modelId: String): List<SnowfallDay> {
        val url = URLBuilder(config.forecastBaseUrl()).apply {
            appendPathSegments("v1", "forecast")
            parameters.append("latitude", String.format(Locale.ROOT, "%.4f", point.latitude))
            parameters.append("longitude", String.format(Locale.ROOT, "%.4f", point.longitude))
            parameters.append("daily", "snowfall_sum")
            parameters.append("past_days", PAST_DAYS.toString())
            parameters.append("forecast_days", "1")
            parameters.append("timezone", "auto")
            WeatherModels.apiModels(modelId).takeIf { it.isNotEmpty() }?.let { parameters.append("models", it.joinToString(",")) }
        }.build()
        return parse(client.getTextOrThrow(url), modelId)
    }

    companion object {
        const val PAST_DAYS = 14

        /** Con più modelli (Auto Italia) per ogni giorno vale il primo che ha il dato. */
        fun parse(raw: String, modelId: String): List<SnowfallDay> = try {
            val daily = Json.parseToJsonElement(raw).jsonObject["daily"]!!.jsonObject
            val days = (daily["time"] as JsonArray).map { LocalDate.parse(it.jsonPrimitive.contentOrNull) }
            val cols = (WeatherModels.apiModels(modelId).map { "snowfall_sum_$it" } + "snowfall_sum")
                .mapNotNull { daily[it] as? JsonArray }
            days.mapIndexedNotNull { i, d ->
                cols.firstNotNullOfOrNull { c -> c.getOrNull(i)?.takeIf { it !is JsonNull }?.jsonPrimitive?.doubleOrNull }
                    ?.let { SnowfallDay(d, it) }
            }
        } catch (e: RuntimeException) {
            throw WeatherSourceException(SourceError.Parse(e.message), e)
        }
    }
}
