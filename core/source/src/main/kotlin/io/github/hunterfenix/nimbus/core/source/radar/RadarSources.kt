package io.github.hunterfenix.nimbus.core.source.radar

import io.github.hunterfenix.nimbus.core.model.BoundingBox
import io.github.hunterfenix.nimbus.core.model.RadarFrame
import io.github.hunterfenix.nimbus.core.model.RadarProvider
import io.github.hunterfenix.nimbus.core.model.RadarTimeline
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import io.github.hunterfenix.nimbus.core.source.http.getTextOrThrow
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.Url
import io.ktor.http.isSuccess
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

interface RadarSource {
    val provider: RadarProvider

    /** @throws WeatherSourceException */
    suspend fun timeline(): RadarTimeline
}

/**
 * Client per l'API "weather maps" di RainViewer v2, usata IDENTICA da RainViewer e da LibreWXR
 * (che nasce proprio come sostituto compatibile). Formato verificato sulle risposte reali:
 *
 *     { "version": "2.0", "generated": 1795906562, "host": "https://api.librewxr.net",
 *       "radar": { "past": [{"time": …, "path": "/v2/radar/1795906200"}], "nowcast": [...] },
 *       "satellite": { "infrared": [...] } }
 *
 * Tile: `{host}{path}/{size}/{z}/{x}/{y}/{color}/{smooth}_{snow}.png`.
 * Con [metadataUrl] configurabile si punta anche a un'istanza LibreWXR self-hosted.
 */
class RainViewerApiSource(
    private val client: HttpClient,
    override val provider: RadarProvider,
    private val metadataUrl: suspend () -> String,
    private val maxZoom: Int,
    private val attribution: String,
    private val colorScheme: Int = UNIVERSAL_BLUE,
) : RadarSource {

    override suspend fun timeline(): RadarTimeline = parse(client.getTextOrThrow(Url(metadataUrl())))

    fun parse(raw: String): RadarTimeline {
        val maps = try {
            json.decodeFromString<WeatherMaps>(raw)
        } catch (e: SerializationException) {
            throw WeatherSourceException(SourceError.Parse(e.message), e)
        } catch (e: IllegalArgumentException) {
            throw WeatherSourceException(SourceError.Parse(e.message), e)
        }
        val host = maps.host.trimEnd('/')
        // smooth=1 (contorni ammorbiditi), snow=1 (neve con colori propri).
        fun frame(f: Frame, nowcast: Boolean) =
            RadarFrame(Instant.ofEpochSecond(f.time), nowcast, "$host${f.path}/256/{z}/{x}/{y}/$colorScheme/1_1.png")
        val frames = maps.radar.past.map { frame(it, false) } + maps.radar.nowcast.map { frame(it, true) }
        return RadarTimeline(provider, frames.sortedBy { it.time }, maxZoom, attribution)
    }

    @Serializable private class WeatherMaps(val host: String, val radar: Radar)
    @Serializable private class Radar(val past: List<Frame> = emptyList(), val nowcast: List<Frame> = emptyList())
    @Serializable private class Frame(val time: Long, val path: String)

    companion object {
        /** L'unico schema servito gratis da RainViewer; presente anche in LibreWXR (id 2). */
        const val UNIVERSAL_BLUE = 2
        private val json = Json { ignoreUnknownKeys = true }

        const val LIBREWXR_PUBLIC = "https://api.librewxr.net/public/weather-maps.json"
        const val RAINVIEWER_PUBLIC = "https://api.rainviewer.com/public/weather-maps.json"
    }
}

/**
 * Radar della Protezione Civile via WMS (GeoWebCache), documentato su dpc-radar.readthedocs.io.
 * Verificato dal vivo (2026-11-28):
 *  - GetMap accetta `srs=EPSG:3857` e `time=yyyy-MM-ddTHH:mm:00.000Z` su griglia di 5 minuti;
 *  - i dati arrivano con ~15 minuti di ritardo; per un istante non ancora disponibile il
 *    server risponde 200 con un'immagine "vuota" sempre identica (stessi byte per ogni
 *    layer e orario). La REST API (findLastProductByType) rifiuta le richieste da datacenter
 *    e vuole header da browser, quindi l'ultimo frame lo troviamo così: confrontiamo il tile
 *    dell'orario candidato con quello di un orario sicuramente futuro; se coincidono il
 *    frame non c'è ancora e si torna indietro di 5 minuti.
 *
 * Licenza dati: CC BY-SA, citando "Radar-DPC".
 */
class DpcRadarSource(
    private val client: HttpClient,
    private val clock: Clock,
    private val layer: String = "radar:sri",
    private val frameCount: Int = 12,
    private val step: Duration = Duration.ofMinutes(10),
) : RadarSource {
    override val provider = RadarProvider.Dpc

    override suspend fun timeline(): RadarTimeline {
        val latest = latestAvailable() ?: throw WeatherSourceException(SourceError.Parse("no DPC frame found"))
        val frames = (frameCount - 1 downTo 0).map { k ->
            val t = latest.minus(step.multipliedBy(k.toLong()))
            RadarFrame(t, nowcast = false, tileUrl = tileTemplate(t))
        }
        return RadarTimeline(provider, frames, maxZoom = 12, attribution = "Radar-DPC (CC BY-SA)", coverage = ITALY)
    }

    private suspend fun latestAvailable(): Instant? {
        val now = clock.instant()
        val grid = now.truncatedTo(ChronoUnit.MINUTES).let { it.minusSeconds((it.atZone(ZoneOffset.UTC).minute % 5) * 60L) }
        val missing = probe(grid.plus(Duration.ofHours(3))) ?: return null
        // Partiamo da 10 minuti fa e risaliamo fino a 40 minuti: la latenza osservata è ~15'.
        for (back in 10L..40L step 5L) {
            val candidate = grid.minus(Duration.ofMinutes(back))
            val bytes = probe(candidate) ?: return null
            if (!bytes.contentEquals(missing)) return candidate
        }
        return grid.minus(Duration.ofMinutes(20)) // non riconosciuto: stima prudente
    }

    /** Un tile a zoom 6 sopra l'Italia centrale, usato solo per capire se il frame esiste. */
    private suspend fun probe(time: Instant): ByteArray? = try {
        val url = tileTemplate(time).replace("{bbox-epsg-3857}", PROBE_BBOX)
        val response = client.get(Url(url))
        if (response.status.isSuccess()) response.readRawBytes() else null
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        throw WeatherSourceException(SourceError.Network, e)
    }

    fun tileTemplate(time: Instant): String =
        "$WMS?service=WMS&request=GetMap&layers=$layer&styles=&format=image/png&transparent=true" +
            "&version=1.1.1&tiled=true&width=256&height=256&srs=EPSG:3857&bbox={bbox-epsg-3857}" +
            "&time=${ISO.format(time)}"

    companion object {
        const val WMS = "https://radar-geowebcache.protezionecivile.it/service/wms"
        const val VIEWER_URL = "https://radar.protezionecivile.it/"
        private val ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:00.000'Z'").withZone(ZoneOffset.UTC)

        /** Estensione del layer dichiarata nei capabilities (lat 35.1–47.9, lon 4.5–20.4). */
        val ITALY = BoundingBox(35.08, 4.54, 47.86, 20.44)

        /** Tile z6 x=34 y=23 in EPSG:3857: lat 41.0–45.1, lon 11.25–16.9: centro Italia, Lazio incluso. */
        const val PROBE_BBOX = "1252344.2714,5009377.0857,1878516.4071,5635549.2214"
    }
}
