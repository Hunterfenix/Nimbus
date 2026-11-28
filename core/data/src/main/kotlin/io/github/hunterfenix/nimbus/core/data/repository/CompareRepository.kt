package io.github.hunterfenix.nimbus.core.data.repository

import io.github.hunterfenix.nimbus.core.data.db.LocationDao
import io.github.hunterfenix.nimbus.core.domain.models.ModelAgreement
import io.github.hunterfenix.nimbus.core.domain.refresh.RefreshPolicy
import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.ModelRun
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import io.github.hunterfenix.nimbus.core.model.WeatherModel
import io.github.hunterfenix.nimbus.core.model.WeatherModels
import io.github.hunterfenix.nimbus.core.source.ComparisonSource
import io.github.hunterfenix.nimbus.core.source.ModelRunSource
import io.github.hunterfenix.nimbus.core.source.SourceError
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged

data class CompareState(
    val location: SavedLocation? = null,
    val models: List<WeatherModel> = emptyList(),
    val byModel: Map<String, Forecast> = emptyMap(),
    val zone: ZoneId? = null,
    val agreement: List<ModelAgreement.Day> = emptyList(),
    val fetchedAt: Instant? = null,
    val isRefreshing: Boolean = false,
    val error: SourceError? = null,
    val isLoading: Boolean = true,
)

/** Confronto tra modelli: scaricato solo quando si apre la schermata (TTL 1 h). */
class CompareRepository(
    private val locationDao: LocationDao,
    private val cache: DatasetCache,
    private val source: ComparisonSource,
    private val policy: RefreshPolicy = RefreshPolicy(ttl = Duration.ofHours(1)),
) {
    /** I modelli che coprono il punto, dal più fine al più grossolano (max 6, per leggibilità). */
    fun modelsFor(p: GeoPoint): List<WeatherModel> = WeatherModels.comparable.filter { it.covers(p) }.take(6)

    private fun dataset(models: List<WeatherModel>) = "compare:" + models.joinToString(",") { it.id }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(locationId: Long): Flow<CompareState> {
        val location = locationDao.observe(locationId)
        val data = location
            .map { it?.let { e -> modelsFor(GeoPoint(e.latitude, e.longitude)) } }
            .distinctUntilChanged()
            .flatMapLatest { models ->
                if (models == null) {
                    flowOf(Triple(emptyList(), null, null))
                } else {
                    val ids = models.map { it.id }
                    cache.observe(locationId, dataset(models)) { raw -> source.parse(raw, ids) }
                        .map { (byModel, at) -> Triple(models, byModel, at) }
                }
            }
        return combine(location, data, cache.status(locationId, GROUP)) { loc, (models, byModel, at), s ->
            val zone = byModel?.values?.firstOrNull()?.zone
            val labels = models.associate { it.id to it.label }
            CompareState(
                location = loc?.toDomain(),
                models = models.filter { byModel == null || it.id in byModel },
                byModel = byModel.orEmpty(),
                zone = zone,
                agreement = if (byModel != null && zone != null) {
                    ModelAgreement.summarize(byModel, zone) { labels[it] ?: it }
                } else {
                    emptyList()
                },
                fetchedAt = at,
                isRefreshing = s.refreshing,
                error = s.lastError,
                isLoading = false,
            )
        }
    }

    suspend fun refresh(locationId: Long, force: Boolean = false): RefreshOutcome {
        var models: List<WeatherModel> = emptyList()
        return cache.refresh(
            locationId, GROUP, policy, force,
            dataset = { e -> modelsFor(GeoPoint(e.latitude, e.longitude)).also { models = it }.let(::dataset) },
            fetch = { e -> source.fetchRaw(GeoPoint(e.latitude, e.longitude), models.map { it.id }) },
            validate = { raw -> source.parse(raw, models.map { it.id }) },
        )
    }

    private companion object {
        const val GROUP = "compare"
    }
}

/**
 * Ora dell'ultima corsa dei modelli. In memoria (è un'informazione "di contorno") con TTL:
 * i meta.json sono file statici e leggeri, condivisi tra tutte le località.
 */
class ModelRunRepository(private val source: ModelRunSource, private val clock: Clock) {
    private val cache = ConcurrentHashMap<String, Pair<ModelRun, Instant>>()

    suspend fun runsFor(modelId: String): List<ModelRun> = WeatherModels.runInfoModels(modelId).mapNotNull { model ->
        val name = model.metaName ?: return@mapNotNull null
        val cached = cache[name]
        if (cached != null && Duration.between(cached.second, clock.instant()) < TTL) {
            cached.first
        } else {
            source.latestRun(model)?.also { cache[name] = it to clock.instant() } ?: cached?.first
        }
    }

    private companion object {
        val TTL: Duration = Duration.ofMinutes(20)
    }
}
