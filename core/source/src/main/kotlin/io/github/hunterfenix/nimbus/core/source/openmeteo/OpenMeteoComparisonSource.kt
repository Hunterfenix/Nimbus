package io.github.hunterfenix.nimbus.core.source.openmeteo

import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.ModelRun
import io.github.hunterfenix.nimbus.core.model.WeatherModel
import io.github.hunterfenix.nimbus.core.source.Capability
import io.github.hunterfenix.nimbus.core.source.ComparisonSource
import io.github.hunterfenix.nimbus.core.source.ModelRunSource
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import io.github.hunterfenix.nimbus.core.source.http.getTextOrThrow
import io.ktor.client.HttpClient
import io.ktor.http.URLBuilder
import io.ktor.http.appendPathSegments
import java.time.Instant
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Confronto: N modelli in UNA richiesta (`models=a,b,c`), colonne con suffisso per modello.
 * Variabili ridotte a quelle che si confrontano davvero: chiederle tutte moltiplicherebbe
 * il peso della richiesta sul limite d'uso per il numero di modelli.
 */
class OpenMeteoComparisonSource(
    private val client: HttpClient,
    private val config: OpenMeteoConfig,
) : ComparisonSource {
    override val id = "open-meteo-compare"
    override val displayName = "Open-Meteo"
    override val capabilities = setOf(Capability.Forecast)

    override suspend fun fetchRaw(point: GeoPoint, modelIds: List<String>): String {
        val url = URLBuilder(config.forecastBaseUrl()).apply {
            appendPathSegments("v1", "forecast")
            parameters.append("latitude", String.format(Locale.ROOT, "%.4f", point.latitude))
            parameters.append("longitude", String.format(Locale.ROOT, "%.4f", point.longitude))
            parameters.append("hourly", HOURLY.joinToString(","))
            parameters.append("models", modelIds.joinToString(","))
            parameters.append("forecast_days", FORECAST_DAYS.toString())
            parameters.append("timezone", "auto")
            parameters.append("timeformat", "unixtime")
        }.build()
        return client.getTextOrThrow(url)
    }

    override fun parse(raw: String, modelIds: List<String>): Map<String, Forecast> =
        modelIds.associateWith { OpenMeteoForecastParser.parse(raw, "_$it") }
            // Un modello che non copre il punto torna tutto null: lo togliamo dal confronto.
            .filterValues { f -> f.hourly.any { it.temperature != null } }

    companion object {
        val HOURLY = listOf(
            "temperature_2m", "precipitation", "weather_code", "cloud_cover",
            "wind_speed_10m", "wind_gusts_10m", "pressure_msl",
        )
        const val FORECAST_DAYS = 5
    }
}

/**
 * Ora della corsa: `GET {base}/data/{metaName}/static/meta.json` (file statico, verificato:
 * campi `last_run_initialisation_time`, `last_run_availability_time` in secondi Unix).
 * Funziona anche su un'istanza self-hosted, che serve gli stessi metadati.
 */
class OpenMeteoModelRunSource(
    private val client: HttpClient,
    private val config: OpenMeteoConfig,
) : ModelRunSource {
    override suspend fun latestRun(model: WeatherModel): ModelRun? {
        val name = model.metaName ?: return null
        val url = URLBuilder(config.forecastBaseUrl()).apply {
            appendPathSegments("data", name, "static", "meta.json")
        }.build()
        return try {
            parse(client.getTextOrThrow(url), model)
        } catch (e: CancellationException) {
            throw e
        } catch (_: WeatherSourceException) {
            null // informazione accessoria: se manca, il badge mostra solo il nome del modello
        }
    }

    companion object {
        fun parse(raw: String, model: WeatherModel): ModelRun? = runCatching {
            val o = Json.parseToJsonElement(raw).jsonObject
            val init = o["last_run_initialisation_time"]!!.jsonPrimitive.longOrNull!!
            val available = o["last_run_availability_time"]?.jsonPrimitive?.longOrNull
            ModelRun(model, Instant.ofEpochSecond(init), available?.let(Instant::ofEpochSecond))
        }.getOrNull()
    }
}
