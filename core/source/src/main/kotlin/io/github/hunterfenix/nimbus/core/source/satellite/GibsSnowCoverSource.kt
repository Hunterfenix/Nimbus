package io.github.hunterfenix.nimbus.core.source.satellite

import io.github.hunterfenix.nimbus.core.model.SnowSatellite
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import java.io.IOException
import java.time.LocalDate
import kotlin.coroutines.cancellation.CancellationException

/**
 * Tile della copertura nevosa giornaliera da NASA GIBS (Global Imagery Browse Services):
 * WMTS pubblico, senza chiave né account, dati NASA di pubblico dominio.
 * https://nasa-gibs.github.io/gibs-api-docs/
 *
 * Al server arrivano solo coordinate di tile (a z8 un tile copre ~150 km): nessuna posizione
 * precisa lascia il telefono.
 */
class GibsSnowCoverSource(
    private val client: HttpClient,
    private val baseUrl: String = BASE_URL,
) {
    /** PNG del tile, o null se per quel giorno non c'è (giorno non ancora elaborato). */
    suspend fun tile(satellite: SnowSatellite, date: LocalDate, z: Int, x: Int, y: Int): ByteArray? {
        val url = "$baseUrl/wmts/epsg3857/best/${satellite.layer}/default/$date/GoogleMapsCompatible_Level$MAX_ZOOM/$z/$y/$x.png"
        return try {
            val r = client.get(url)
            if (r.status.isSuccess()) r.readRawBytes() else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            throw WeatherSourceException(SourceError.Network, e)
        }
    }

    companion object {
        const val BASE_URL = "https://gibs.earthdata.nasa.gov"

        /** Livello massimo del prodotto (≈ 600 m/pixel all'equatore, ~450 m in Italia). */
        const val MAX_ZOOM = 8
    }
}
