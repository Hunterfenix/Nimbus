package io.github.hunterfenix.nimbus.core.data.repository

import io.github.hunterfenix.nimbus.core.domain.snow.CoverObservation
import io.github.hunterfenix.nimbus.core.domain.snow.CoverSample
import io.github.hunterfenix.nimbus.core.domain.snow.PngDecoder
import io.github.hunterfenix.nimbus.core.domain.snow.RadarWindow
import io.github.hunterfenix.nimbus.core.domain.snow.RgbImage
import io.github.hunterfenix.nimbus.core.domain.snow.SnowCover
import io.github.hunterfenix.nimbus.core.domain.snow.SnowCoverResult
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import io.github.hunterfenix.nimbus.core.model.SnowSatellite
import io.github.hunterfenix.nimbus.core.model.SnowfallDay
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoSnowfallSource
import io.github.hunterfenix.nimbus.core.source.satellite.GibsSnowCoverSource
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Neve al suolo per una località: satellite (osservazione) + nevicate recenti (modello). */
data class SnowCoverState(
    /** null se il satellite non era raggiungibile. */
    val satellite: SnowCoverResult?,
    /** Ultimo giorno con almeno 0,5 cm di neve fresca, fino a oggi. */
    val lastSnowfall: SnowfallDay?,
    /** Neve fresca totale degli ultimi 14 giorni (cm). */
    val recentSnowfallCm: Double?,
    /** Neve prevista per oggi (cm), compresa quella già caduta. */
    val todaySnowfallCm: Double?,
    val fetchedAt: Instant,
)

/**
 * Cache in memoria di 3 ore: i satelliti passano una volta al giorno, non serve chiedere spesso.
 * Un Mutex per località evita richieste doppie se la pagina si ricompone.
 */
class SnowCoverRepository(
    private val gibs: GibsSnowCoverSource,
    private val snowfall: OpenMeteoSnowfallSource,
    private val clock: Clock,
    private val ttl: Duration = Duration.ofHours(3),
) {
    private val cache = ConcurrentHashMap<Long, SnowCoverState>()
    private val locks = ConcurrentHashMap<Long, Mutex>()

    fun cached(locationId: Long): SnowCoverState? = cache[locationId]

    suspend fun state(location: SavedLocation, force: Boolean = false): SnowCoverState =
        locks.getOrPut(location.id) { Mutex() }.withLock {
            val now = clock.instant()
            cache[location.id]?.takeIf { !force && Duration.between(it.fetchedAt, now) < ttl }?.let { return it }
            coroutineScope {
                val days = async {
                    try {
                        snowfall.fetch(location.point, location.modelId)
                    } catch (_: WeatherSourceException) {
                        null
                    }
                }
                val sat = async {
                    try {
                        satellite(location.point.latitude, location.point.longitude, now)
                    } catch (_: WeatherSourceException) {
                        null
                    }
                }
                val d = days.await()
                // "Oggi" nel fuso della località: Open-Meteo restituisce i giorni già in quel fuso,
                // l'ultimo della lista (forecast_days=1) è oggi.
                val today = d?.lastOrNull()?.date
                SnowCoverState(
                    satellite = sat.await(),
                    lastSnowfall = d?.filter { it.cm >= 0.5 && (today == null || it.date < today) }?.maxByOrNull { it.date },
                    recentSnowfallCm = d?.filter { today == null || it.date < today }?.sumOf { it.cm },
                    todaySnowfallCm = d?.lastOrNull()?.cm,
                    fetchedAt = now,
                ).also { cache[location.id] = it }
            }
        }

    /**
     * Dal giorno più recente all'indietro: per ogni giorno i tre satelliti in parallelo; ci si
     * ferma al primo giorno in cui almeno uno ha visto il terreno (di solito 1-3 giorni, cioè
     * 3-9 tile da pochi KB).
     */
    private suspend fun satellite(lat: Double, lon: Double, now: Instant): SnowCoverResult = coroutineScope {
        val z = GibsSnowCoverSource.MAX_ZOOM
        val size = 256 * 2.0.pow(z)
        val cx = (lon + 180) / 360 * size
        val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
        val cy = (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * size
        val radius = SnowCover.RADIUS_METERS / RadarWindow.metersPerPixel(lat, z)
        val world = 1 shl z
        val tiles = buildSet {
            for (dx in listOf(-radius, radius)) for (dy in listOf(-radius, radius)) {
                add(floor((cx + dx) / 256).toInt() to floor((cy + dy) / 256).toInt())
            }
        }.filter { (_, y) -> y in 0 until world }

        // I giorni GIBS sono giorni UTC; quello di oggi può essere ancora parziale.
        val today = now.atZone(ZoneOffset.UTC).toLocalDate() // LocalDate.ofInstant è solo API 34+
        val observations = mutableListOf<CoverObservation>()
        var searched = 0
        for (back in 0 until SnowCover.MAX_DAYS) {
            val day = today.minusDays(back.toLong())
            searched++
            val dayObs = SnowSatellite.entries.map { sat ->
                async {
                    val images: Map<Pair<Int, Int>, RgbImage?> = tiles.associateWith { (x, y) ->
                        gibs.tile(sat, day, z, Math.floorMod(x, world), y)?.let(PngDecoder::decode)
                    }
                    if (images.values.all { it == null }) return@async null
                    val sample = CoverSample.analyze(cx, cy, radius) { gx, gy ->
                        val tx = Math.floorDiv(gx, 256)
                        val ty = Math.floorDiv(gy, 256)
                        images[tx to ty]?.takeIf { it.width == 256 && it.height == 256 }?.rgbAt(gx - tx * 256, gy - ty * 256)
                    }
                    CoverObservation(day, sat.label, sample)
                }
            }.awaitAll().filterNotNull()
            observations += dayObs
            if (dayObs.any { it.sample.usable }) break
        }
        // Nessun tile per nessun giorno: servizio irraggiungibile, non "nuvoloso".
        if (observations.isEmpty()) throw WeatherSourceException(SourceError.Network)
        SnowCover.result(observations, searched)
    }
}
