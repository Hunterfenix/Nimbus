package io.github.hunterfenix.nimbus.core.source.openmeteo

import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import io.github.hunterfenix.nimbus.core.source.http.getTextOrThrow
import io.ktor.client.HttpClient
import io.ktor.http.URLBuilder
import io.ktor.http.appendPathSegments
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Open-Meteo Elevation API (DEM Copernicus a 90 m, https://open-meteo.com/en/docs/elevation-api):
 * la quota di un punto scritto come coordinate, da mostrare prima di salvarlo. È lo stesso DEM
 * che il server usa per correggere la temperatura con la quota, quindi i numeri tornano.
 */
class OpenMeteoElevationSource(
    private val client: HttpClient,
    private val config: OpenMeteoConfig,
) {
    /** null se il servizio non risponde: la quota è un'informazione in più, non blocca nulla. */
    suspend fun elevation(p: GeoPoint): Double? = try {
        val url = URLBuilder(config.forecastBaseUrl()).apply {
            appendPathSegments("v1", "elevation")
            parameters.append("latitude", String.format(Locale.ROOT, "%.4f", p.latitude))
            parameters.append("longitude", String.format(Locale.ROOT, "%.4f", p.longitude))
        }.build()
        parse(client.getTextOrThrow(url))
    } catch (_: WeatherSourceException) {
        null
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(raw: String): Double? = try {
            json.decodeFromString<Response>(raw).elevation.firstOrNull()?.takeIf { !it.isNaN() }
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    @Serializable
    private class Response(val elevation: List<Double> = emptyList())
}
