package io.github.hunterfenix.nimbus.core.data.alerts

import android.content.Context
import io.github.hunterfenix.nimbus.core.domain.alerts.RegionLocator
import io.github.hunterfenix.nimbus.core.model.AlertRegion
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.WeatherAlert
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import io.github.hunterfenix.nimbus.core.source.alerts.AlertSummary
import io.github.hunterfenix.nimbus.core.source.alerts.MeteoAlarmSource
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.double

/** Confini regionali dall'asset generato da tools/build_regions.py. */
object RegionData {
    fun parse(json: String): RegionLocator {
        val root = Json.parseToJsonElement(json).jsonObject
        val regions = root["regions"]!!.jsonArray.map { r ->
            val o = r.jsonObject
            RegionLocator.Region(
                AlertRegion(o["name"]!!.jsonPrimitive.content, o["emma"]!!.jsonPrimitive.content),
                o["rings"]!!.jsonArray.map { ring -> ring.jsonArray.map { it.jsonPrimitive.double }.toDoubleArray() },
            )
        }
        return RegionLocator(regions)
    }

    fun load(context: Context): RegionLocator =
        parse(context.assets.open("regions_it.json").bufferedReader().use { it.readText() })
}

data class AlertsResult(val region: AlertRegion?, val alerts: List<WeatherAlert>, val error: SourceError? = null)

/**
 * Allerte MeteoAlarm per un punto. Il feed è nazionale: lo scarichiamo al massimo ogni
 * [ttl] e lo condividono schermate, widget e worker delle notifiche. I dettagli (testo,
 * istruzioni, livello) si scaricano solo per le allerte della regione che serve, una volta.
 */
class AlertRepository(
    private val source: MeteoAlarmSource,
    /** Fornitore dei confini: chiamato una sola volta, al primo uso (~130 KB da leggere). */
    regionLoader: () -> RegionLocator,
    private val clock: Clock,
    private val language: () -> String = { Locale.getDefault().language },
    private val ttl: Duration = Duration.ofMinutes(30),
) {
    private val regions by lazy(regionLoader)
    private val lock = Mutex()
    private var summaries: Pair<List<AlertSummary>, Instant>? = null
    /** Dettagli per (lingua, id): cambiando lingua dell'app le allerte si riscaricano nella nuova. */
    private val details = ConcurrentHashMap<Pair<String, String>, WeatherAlert>()

    fun regionOf(p: GeoPoint): AlertRegion? = regions.locate(p)

    suspend fun alertsFor(p: GeoPoint, force: Boolean = false): AlertsResult {
        val region = regionOf(p) ?: return AlertsResult(null, emptyList()) // fuori Italia: niente MeteoAlarm IT
        val now = clock.instant()
        val lang = language()
        val list = try {
            summaries(force)
        } catch (e: WeatherSourceException) {
            val cached = details.filterKeys { it.first == lang }.values
            return AlertsResult(region, cached.filter { it.region == region && it.isActiveOrUpcoming(now) }, e.error)
        }
        val mine = list.filter { it.region.emmaId == region.emmaId && it.expires > now }
        val alerts = mine.mapNotNull { s ->
            details[lang to s.id] ?: try {
                source.fetchDetail(s, lang).also { details[lang to s.id] = it }
            } catch (e: CancellationException) {
                throw e
            } catch (_: WeatherSourceException) {
                null // dettaglio non disponibile: riproveremo al prossimo giro
            }
        }
        return AlertsResult(region, alerts.sortedWith(compareByDescending<WeatherAlert> { it.level }.thenBy { it.onset }))
    }

    private suspend fun summaries(force: Boolean): List<AlertSummary> = lock.withLock {
        val cached = summaries
        if (!force && cached != null && Duration.between(cached.second, clock.instant()) < ttl) return cached.first
        try {
            source.fetchSummaries().also { summaries = it to clock.instant() }
        } catch (e: WeatherSourceException) {
            cached?.first ?: throw e
        }
    }
}
