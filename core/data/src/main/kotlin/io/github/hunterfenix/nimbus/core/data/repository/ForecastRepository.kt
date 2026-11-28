package io.github.hunterfenix.nimbus.core.data.repository

import io.github.hunterfenix.nimbus.core.data.db.ForecastCacheDao
import io.github.hunterfenix.nimbus.core.data.db.LocationDao
import io.github.hunterfenix.nimbus.core.domain.ensemble.EnsembleStatistics
import io.github.hunterfenix.nimbus.core.domain.refresh.RefreshPolicy
import io.github.hunterfenix.nimbus.core.model.EnsembleSummary
import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import io.github.hunterfenix.nimbus.core.source.EnsembleSource
import io.github.hunterfenix.nimbus.core.source.ForecastSource
import io.github.hunterfenix.nimbus.core.source.SourceError
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Avvisato dopo ogni download riuscito della previsione. L'app lo usa per ridisegnare i widget:
 * il modulo dati non conosce i widget, riceve solo "qualcuno" da avvisare (inversione delle dipendenze).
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
    /** Statistiche dell'ensemble (banda, probabilità, affidabilità); null se non ancora scaricato. */
    val ensemble: EnsembleSummary? = null,
)

enum class RefreshOutcome { Updated, Skipped, Failed }

/**
 * Previsione principale (modello scelto per la località) + ensemble, con cache condivisa.
 *
 * "Stale-while-revalidate": la UI osserva SOLO il database; [refresh] scarica se la
 * RefreshPolicy lo consente. Il lock per località (in [DatasetCache]) fa sì che app, widget
 * e worker che chiedono insieme producano un solo download.
 */
class ForecastRepository(
    private val locationDao: LocationDao,
    cacheDao: ForecastCacheDao,
    private val source: ForecastSource,
    private val policy: RefreshPolicy,
    clock: Clock,
    parseDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val listener: ForecastUpdateListener = ForecastUpdateListener.None,
    private val ensembleSource: EnsembleSource? = null,
    private val ensemblePolicy: RefreshPolicy = RefreshPolicy(ttl = Duration.ofHours(3)),
    private val cache: DatasetCache = DatasetCache(locationDao, cacheDao, clock, parseDispatcher),
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(locationId: Long): Flow<ForecastState> {
        val location = locationDao.observe(locationId)
        val forecast: Flow<Pair<Forecast?, Instant?>> = location
            .map { it?.modelId }
            .distinctUntilChanged()
            .flatMapLatest { modelId ->
                if (modelId == null) flowOf(null to null)
                else cache.observe(locationId, datasetKey(modelId)) { raw -> source.parse(raw, modelId) }
            }
        val ensemble: Flow<EnsembleSummary?> = if (ensembleSource == null) {
            flowOf(null)
        } else {
            cache.observe(locationId, ENSEMBLE) { raw -> EnsembleStatistics.summarize(ensembleSource.parse(raw)) }
                .map { it.first }
        }
        return combine(location, forecast, ensemble, cache.status(locationId, GROUP_FORECAST)) { loc, (f, fetchedAt), ens, s ->
            ForecastState(
                location = loc?.toDomain(),
                forecast = f,
                fetchedAt = fetchedAt,
                isRefreshing = s.refreshing,
                error = s.lastError,
                isLoading = false,
                ensemble = ens,
            )
        }
    }

    /** Previsione e poi ensemble; l'esito è quello della previsione (l'ensemble è un di più). */
    suspend fun refresh(locationId: Long, force: Boolean = false): RefreshOutcome {
        var modelId = ""
        val outcome = cache.refresh(
            locationId, GROUP_FORECAST, policy, force,
            dataset = { datasetKey(it.modelId) },
            fetch = {
                modelId = it.modelId
                source.fetchRaw(GeoPoint(it.latitude, it.longitude), it.modelId)
            },
            validate = { raw -> source.parse(raw, modelId) },
        )
        if (outcome == RefreshOutcome.Updated) listener.onForecastUpdated(locationId)
        ensembleSource?.let { ens ->
            cache.refresh(
                locationId, ENSEMBLE, ensemblePolicy, force,
                dataset = { ENSEMBLE },
                fetch = { ens.fetchRaw(GeoPoint(it.latitude, it.longitude)) },
                validate = { raw -> ens.parse(raw) },
            )
        }
        return outcome
    }

    /** Aggiorna tutte le località (avvio app e worker periodico). */
    suspend fun refreshAll(force: Boolean = false) {
        for (loc in locationDao.getAll()) refresh(loc.id, force)
    }

    companion object {
        const val GROUP_FORECAST = "forecast"
        const val ENSEMBLE = "ensemble"
        fun datasetKey(modelId: String) = "forecast:$modelId"
    }
}
