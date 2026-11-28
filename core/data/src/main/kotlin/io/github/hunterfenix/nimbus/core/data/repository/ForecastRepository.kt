package io.github.hunterfenix.nimbus.core.data.repository

import io.github.hunterfenix.nimbus.core.data.db.ForecastCacheDao
import io.github.hunterfenix.nimbus.core.data.db.ForecastCacheEntity
import io.github.hunterfenix.nimbus.core.data.db.LocationDao
import io.github.hunterfenix.nimbus.core.domain.refresh.RefreshPolicy
import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import io.github.hunterfenix.nimbus.core.source.ForecastSource
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import java.time.Clock
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Avvisato dopo ogni download riuscito. L'app lo usa per ridisegnare i widget: il modulo
 * dati non conosce i widget, riceve solo "qualcuno" da avvisare (inversione delle dipendenze).
 */
fun interface ForecastUpdateListener {
    suspend fun onForecastUpdated(locationId: Long)

    companion object {
        val None = ForecastUpdateListener { }
    }
}

/** Tutto ciò che la schermata di una località deve sapere. */
data class ForecastState(
    val location: SavedLocation? = null,
    val forecast: Forecast? = null,
    /** Quando è stato scaricato il dato mostrato (null = mai). */
    val fetchedAt: Instant? = null,
    val isRefreshing: Boolean = false,
    /** Ultimo errore dell'aggiornamento; il dato in cache resta comunque visibile. */
    val error: SourceError? = null,
    /** true finché non si è letto almeno una volta il database (per non mostrare "vuoto" all'avvio). */
    val isLoading: Boolean = true,
)

enum class RefreshOutcome { Updated, Skipped, Failed }

/**
 * "Stale-while-revalidate":
 *  1. la UI osserva SOLO il database → all'avvio vede subito l'ultimo dato, anche offline;
 *  2. [refresh] scarica se [RefreshPolicy] lo consente e scrive nel database;
 *  3. Room riemette e la UI si aggiorna da sola.
 *
 * Nessuna chiamata duplicata: un [Mutex] per località fa sì che, se app e widget chiedono
 * insieme, il secondo aspetti il primo e poi trovi il dato fresco (la policy dice "Skip").
 */
class ForecastRepository(
    private val locationDao: LocationDao,
    private val cacheDao: ForecastCacheDao,
    private val source: ForecastSource,
    private val policy: RefreshPolicy,
    private val clock: Clock,
    private val parseDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val listener: ForecastUpdateListener = ForecastUpdateListener.None,
) {
    private data class Status(
        val refreshing: Boolean = false,
        val failure: RefreshPolicy.FailureState? = null,
        val lastError: SourceError? = null,
    )

    private val status = MutableStateFlow<Map<Long, Status>>(emptyMap())
    private val locks = ConcurrentHashMap<Long, Mutex>()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(locationId: Long): Flow<ForecastState> {
        val location = locationDao.observe(locationId)
        val cached: Flow<Pair<Forecast?, Instant?>> = location
            .map { it?.modelId }
            .distinctUntilChanged()
            .flatMapLatest { modelId ->
                if (modelId == null) flowOf(null to null)
                else cacheDao.observe(locationId, datasetKey(modelId))
                    // Room invalida per TABELLA: aggiornare un'altra località riemette anche qui.
                    // Senza questo filtro ogni pagina ri-decomprimeva e ri-interpretava ~150 KB
                    // di JSON a ogni refresh di qualunque località.
                    .distinctUntilChangedBy { it?.fetchedAt }
                    .map { entity -> decode(entity) }
            }
            .flowOn(parseDispatcher) // gunzip + parse di ~150 KB: mai sul main thread
        val st = status.map { it[locationId] ?: Status() }.distinctUntilChanged()

        return combine(location, cached, st) { loc, (forecast, fetchedAt), s ->
            ForecastState(
                location = loc?.toDomain(),
                forecast = forecast,
                fetchedAt = fetchedAt,
                isRefreshing = s.refreshing,
                error = s.lastError,
                isLoading = false,
            )
        }
    }

    suspend fun refresh(locationId: Long, force: Boolean = false): RefreshOutcome {
        val lock = locks.getOrPut(locationId) { Mutex() }
        return lock.withLock {
            val loc = locationDao.get(locationId) ?: return RefreshOutcome.Skipped
            val dataset = datasetKey(loc.modelId)
            val now = clock.instant()
            val meta = cacheDao.meta(locationId, dataset)
            // Cache valida solo per le stesse coordinate: se "La mia posizione" si è spostata,
            // il dato vecchio non è "fresco" anche se ha 5 minuti.
            val last = meta
                ?.takeIf { it.latitude == loc.latitude && it.longitude == loc.longitude }
                ?.fetchedAt?.let(Instant::ofEpochMilli)
            val current = status.value[locationId] ?: Status()

            if (policy.decide(now, last, current.failure, force) !is RefreshPolicy.Decision.Fetch) {
                return RefreshOutcome.Skipped
            }

            setStatus(locationId) { it.copy(refreshing = true) }
            try {
                val point = GeoPoint(loc.latitude, loc.longitude)
                val raw = source.fetchRaw(point, loc.modelId)
                // Validiamo PRIMA di salvare: una risposta rotta non deve sostituire una cache buona.
                withContext(parseDispatcher) { source.parse(raw) }
                val payload = withContext(parseDispatcher) { Gzip.compress(raw) }
                cacheDao.upsert(
                    ForecastCacheEntity(locationId, dataset, payload, clock.millis(), loc.latitude, loc.longitude),
                )
                setStatus(locationId) { Status() }
                listener.onForecastUpdated(locationId)
                RefreshOutcome.Updated
            } catch (e: CancellationException) {
                setStatus(locationId) { it.copy(refreshing = false) }
                throw e
            } catch (e: WeatherSourceException) {
                setStatus(locationId) {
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

    /** Aggiorna tutte le località (avvio app; dalla milestone 5 anche il worker periodico). */
    suspend fun refreshAll(force: Boolean = false) {
        for (loc in locationDao.getAll()) refresh(loc.id, force)
    }

    private fun setStatus(id: Long, f: (Status) -> Status) = status.update { it + (id to f(it[id] ?: Status())) }

    private fun decode(entity: ForecastCacheEntity?): Pair<Forecast?, Instant?> {
        if (entity == null) return null to null
        return try {
            source.parse(Gzip.decompress(entity.payload)) to Instant.ofEpochMilli(entity.fetchedAt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Cache illeggibile (es. formato cambiato): la ignoriamo, il prossimo refresh la rimpiazza.
            null to null
        }
    }

    companion object {
        fun datasetKey(modelId: String) = "forecast:$modelId"
    }
}
