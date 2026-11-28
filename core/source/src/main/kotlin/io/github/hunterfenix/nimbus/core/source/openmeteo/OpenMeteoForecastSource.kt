package io.github.hunterfenix.nimbus.core.source.openmeteo

import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.domain.models.AutoItaliaMerger
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.WeatherModels
import io.github.hunterfenix.nimbus.core.source.Capability
import io.github.hunterfenix.nimbus.core.source.ForecastSource
import io.github.hunterfenix.nimbus.core.source.http.getTextOrThrow
import io.ktor.client.HttpClient
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.appendPathSegments
import java.util.Locale

/**
 * Open-Meteo Forecast API (https://open-meteo.com/en/docs).
 *
 * UNA sola richiesta per località con tutte le variabili (current + 15 min + orarie +
 * giornaliere): un solo round-trip, una sola voce nel conteggio del rate limit, e un'unica
 * risposta coerente da salvare in cache (tutti i dati vengono dalla stessa corsa del modello).
 */
class OpenMeteoForecastSource(
    private val client: HttpClient,
    private val config: OpenMeteoConfig,
) : ForecastSource {
    override val id = "open-meteo"
    override val displayName = "Open-Meteo"
    override val capabilities = setOf(Capability.Forecast)

    override suspend fun fetchRaw(point: GeoPoint, modelId: String): String =
        client.getTextOrThrow(buildUrl(config.forecastBaseUrl(), point, modelId))

    override fun parse(raw: String, modelId: String): Forecast {
        val api = WeatherModels.apiModels(modelId)
        return when {
            // Auto Italia: due modelli nella stessa risposta, colonne con suffisso "_<modello>".
            modelId == WeatherModels.AUTO_ITALIA -> AutoItaliaMerger.merge(
                primary = OpenMeteoForecastParser.parse(raw, "_${api[0]}"),
                fallback = OpenMeteoForecastParser.parse(raw, "_${api[1]}"),
            )
            // Modello singolo: di norma colonne senza suffisso; se arrivassero con il suffisso
            // (comportamento da verificare sull'API) le leggiamo comunque.
            api.size == 1 -> OpenMeteoForecastParser.parse(raw).takeIf { f -> f.hourly.any { it.temperature != null } }
                ?: OpenMeteoForecastParser.parse(raw, "_${api[0]}")
            else -> OpenMeteoForecastParser.parse(raw)
        }
    }

    companion object {
        /** `current`: ogni variabile oraria è ammessa, ma chiediamo solo quelle mostrate "adesso". */
        val CURRENT = listOf(
            "temperature_2m", "relative_humidity_2m", "apparent_temperature", "is_day",
            "precipitation", "weather_code", "cloud_cover", "pressure_msl",
            "wind_speed_10m", "wind_direction_10m", "wind_gusts_10m",
        )

        /** 15 minuti: nativi solo con ICON-D2/AROME/RRFS, altrove interpolati dall'orario. */
        val MINUTELY_15 = listOf("precipitation", "weather_code")

        val HOURLY = listOf(
            "temperature_2m", "relative_humidity_2m", "dew_point_2m", "apparent_temperature",
            "precipitation_probability", "precipitation", "snowfall", "weather_code",
            "pressure_msl", "cloud_cover", "cloud_cover_low", "cloud_cover_mid", "cloud_cover_high",
            "visibility", "wind_speed_10m", "wind_direction_10m", "wind_gusts_10m", "uv_index", "is_day",
        )

        val DAILY = listOf(
            "weather_code", "temperature_2m_max", "temperature_2m_min",
            "apparent_temperature_max", "apparent_temperature_min", "sunrise", "sunset",
            "daylight_duration", "uv_index_max", "precipitation_sum", "precipitation_hours",
            "precipitation_probability_max", "wind_speed_10m_max", "wind_gusts_10m_max",
            "wind_direction_10m_dominant",
        )

        const val BEST_MATCH = WeatherModels.BEST_MATCH
        const val FORECAST_DAYS = 16
        const val NOWCAST_STEPS = 8 // 2 ore a passi di 15 minuti

        fun buildUrl(baseUrl: String, point: GeoPoint, modelId: String): Url =
            URLBuilder(baseUrl).apply {
                appendPathSegments("v1", "forecast")
                parameters.apply {
                    // Locale.ROOT: in italiano "%.4f" darebbe "41,9960" e l'API rifiuterebbe.
                    append("latitude", String.format(Locale.ROOT, "%.4f", point.latitude))
                    append("longitude", String.format(Locale.ROOT, "%.4f", point.longitude))
                    append("current", CURRENT.joinToString(","))
                    append("minutely_15", MINUTELY_15.joinToString(","))
                    append("hourly", HOURLY.joinToString(","))
                    append("daily", DAILY.joinToString(","))
                    // Fuso ricavato dalle coordinate: i "giorni" del giornaliero sono quelli
                    // locali della località, non quelli del telefono o di UTC.
                    append("timezone", "auto")
                    // Secondi Unix: niente parsing di date ISO, e gestione DST corretta lato app.
                    append("timeformat", "unixtime")
                    append("forecast_days", FORECAST_DAYS.toString())
                    append("forecast_minutely_15", NOWCAST_STEPS.toString())
                    WeatherModels.apiModels(modelId).takeIf { it.isNotEmpty() }?.let { append("models", it.joinToString(",")) }
                }
            }.build()
    }
}
