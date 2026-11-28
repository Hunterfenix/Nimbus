package io.github.hunterfenix.nimbus.core.data.repository

import io.github.hunterfenix.nimbus.core.data.db.ForecastCacheDao
import io.github.hunterfenix.nimbus.core.data.db.ForecastCacheEntity
import io.github.hunterfenix.nimbus.core.data.db.LocationDao
import io.github.hunterfenix.nimbus.core.data.db.LocationEntity
import io.github.hunterfenix.nimbus.core.domain.refresh.RefreshPolicy
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import java.time.Clock
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Meccanica comune a tutti i dati scaricati e messi in cache (previsione, ensemble, confronto):
 * stale-while-revalidate, un lock per (località, gruppo), RefreshPolicy, validazione PRIMA di
 * salvare, cache valida solo per le stesse coordinate, stato "in aggiornamento / errore".
 *
 * Un "gruppo" (es. "forecast") raccoglie dataset diversi della stessa natura (es.
 * "forecast:auto_italia" e "forecast:ecmwf_ifs"): stato e lock sono per gruppo, così cambiare
 * modello non lascia in giro un errore del modello precedente.
 */
class DatasetCache(
    private val locationDao: LocationDao,
    private val cacheDao: ForecastCacheDao,
    private val clock: Clock,
    val parseDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    data class Status(
        val refreshing: Boolean = false,
        val failure: RefreshPolicy.FailureState? = null,
        val lastError: SourceError? = null,
    )

    private val status = MutableStateFlow<Map<String, Status>>(emptyMap())
    private val locks = ConcurrentHashMap<String, Mutex>()

    private fun key(locationId: Long, group: String) = "$locationId/$group"

    fun status(locationId: Long, group: String): Flow<Status> =
        status.map { it[key(locationId, group)] ?: Status() }.distinctUntilChanged()

    /**
     * Osserva un dataset e lo decodifica fuori dal main thread. Ritorna (valore, scaricato alle).
     * Room invalida per TABELLA: il filtro su fetchedAt evita di ridecodificare quando cambia
     * un'altra riga.
     */
    fun <T> observe(locationId: Long, dataset: String, decode: (String) -> T): Flow<Pair<T?, Instant?>> =
        cacheDao.observe(locationId, dataset)
            .distinctUntilChangedBy { it?.fetchedAt }
            .map { entity -> decodeOrNull(entity, decode) }
            .flowOn(parseDispatcher)

    suspend fun refresh(
        locationId: Long,
        group: String,
        policy: RefreshPolicy,
        force: Boolean,
        dataset: (LocationEntity) -> String,
        fetch: suspend (LocationEntity) -> String,
        validate: (String) -> Unit,
    ): RefreshOutcome {
        val k = key(locationId, group)
        return locks.getOrPut(k) { Mutex() }.withLock {
            val loc = locationDao.get(locationId) ?: return RefreshOutcome.Skipped
            val ds = dataset(loc)
            val meta = cacheDao.meta(locationId, ds)
            // Cache valida solo per le stesse coordinate (la "mia posizione" può spostarsi).
            val last = meta
                ?.takeIf { it.latitude == loc.latitude && it.longitude == loc.longitude }
                ?.fetchedAt?.let(Instant::ofEpochMilli)
            val current = status.value[k] ?: Status()
            if (policy.decide(clock.instant(), last, current.failure, force) !is RefreshPolicy.Decision.Fetch) {
                return RefreshOutcome.Skipped
            }

            setStatus(k) { it.copy(refreshing = true) }
            try {
                val raw = fetch(loc)
                // Una risposta rotta non deve sostituire una cache buona.
                withContext(parseDispatcher) { validate(raw) }
                val payload = withContext(parseDispatcher) { Gzip.compress(raw) }
                cacheDao.upsert(ForecastCacheEntity(locationId, ds, payload, clock.millis(), loc.latitude, loc.longitude))
                setStatus(k) { Status() }
                RefreshOutcome.Updated
            } catch (e: CancellationException) {
                setStatus(k) { it.copy(refreshing = false) }
                throw e
            } catch (e: WeatherSourceException) {
                setStatus(k) {
                    val n = (it.failure?.consecutiveFailures ?: 0) + 1
                    Status(
                        refreshing = false,
                        failure = RefreshPolicy.FailureState(n, clock.instant(), e.error is SourceError.RateLimited),
                        lastError = e.error,
                    )
                }
                RefreshOutcome.Failed
            }
        }
    }

    private fun setStatus(k: String, f: (Status) -> Status) = status.update { it + (k to f(it[k] ?: Status())) }

    private fun <T> decodeOrNull(entity: ForecastCacheEntity?, decode: (String) -> T): Pair<T?, Instant?> {
        if (entity == null) return null to null
        return try {
            decode(Gzip.decompress(entity.payload)) to Instant.ofEpochMilli(entity.fetchedAt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null to null // cache illeggibile: la rimpiazzerà il prossimo refresh
        }
    }
}
