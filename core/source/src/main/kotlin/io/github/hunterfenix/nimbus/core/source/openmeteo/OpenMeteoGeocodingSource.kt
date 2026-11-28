package io.github.hunterfenix.nimbus.core.source.openmeteo

import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.PlaceSearchResult
import io.github.hunterfenix.nimbus.core.source.Capability
import io.github.hunterfenix.nimbus.core.source.GeocodingSource
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import io.github.hunterfenix.nimbus.core.source.http.getTextOrThrow
import io.ktor.client.HttpClient
import io.ktor.http.URLBuilder
import io.ktor.http.appendPathSegments
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Open-Meteo Geocoding API (https://open-meteo.com/en/docs/geocoding-api), basata su GeoNames.
 * Al server arriva solo il testo digitato, mai la posizione del telefono.
 */
class OpenMeteoGeocodingSource(
    private val client: HttpClient,
    private val config: OpenMeteoConfig,
) : GeocodingSource {
    override val id = "open-meteo-geocoding"
    override val displayName = "Open-Meteo Geocoding (GeoNames)"
    override val capabilities = setOf(Capability.Geocoding)

    override suspend fun search(query: String, language: String, count: Int): List<PlaceSearchResult> {
        val trimmed = query.trim()
        if (trimmed.length < 2) return emptyList() // l'API richiede almeno 2 caratteri
        val url = URLBuilder(config.geocodingBaseUrl()).apply {
            appendPathSegments("v1", "search")
            parameters.append("name", trimmed)
            parameters.append("count", count.coerceIn(1, 100).toString())
            parameters.append("language", language)
            parameters.append("format", "json")
        }.build()
        return parse(client.getTextOrThrow(url))
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(raw: String): List<PlaceSearchResult> = try {
            // Nessun risultato → la chiave "results" manca del tutto (verificato sull'API reale).
            json.decodeFromString<SearchResponse>(raw).results.orEmpty().mapNotNull { it.toDomain() }
        } catch (e: SerializationException) {
            throw WeatherSourceException(SourceError.Parse(e.message), e)
        } catch (e: IllegalArgumentException) {
            throw WeatherSourceException(SourceError.Parse(e.message), e)
        }
    }

    @Serializable
    private class SearchResponse(val results: List<PlaceDto>? = null)

    @Serializable
    private class PlaceDto(
        val id: Long,
        val name: String,
        val latitude: Double,
        val longitude: Double,
        val elevation: Double? = null,
        val timezone: String? = null,
        val country: String? = null,
        @SerialName("country_code") val countryCode: String? = null,
        val admin1: String? = null,
        val admin2: String? = null,
        val population: Long? = null,
    ) {
        fun toDomain(): PlaceSearchResult? {
            if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
            return PlaceSearchResult(
                geonameId = id, name = name, admin1 = admin1, admin2 = admin2,
                country = country, countryCode = countryCode,
                point = GeoPoint(latitude, longitude), elevation = elevation,
                timezone = timezone, population = population,
            )
        }
    }
}
