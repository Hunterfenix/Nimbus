package io.github.hunterfenix.nimbus.core.data.repository

import io.github.hunterfenix.nimbus.core.data.db.LocationDao
import io.github.hunterfenix.nimbus.core.domain.refresh.RefreshPolicy
import io.github.hunterfenix.nimbus.core.model.ActivityData
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.PvSystem
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import io.github.hunterfenix.nimbus.core.model.WeatherModels
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoActivitySource
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Dati dei profili attività (7 giorni passati + 7 futuri, radiazione sul piano dei pannelli).
 *
 * La chiave del dataset contiene modello, inclinazione e azimut: cambiando l'orientamento
 * dei pannelli serve una nuova richiesta (GTI dipende dal piano), mentre kWp e perdite sono
 * solo fattori moltiplicativi e si applicano a valle senza riscaricare nulla.
 */
class ActivityRepository(
    private val locationDao: LocationDao,
    private val cache: DatasetCache,
    private val source: OpenMeteoActivitySource,
    private val policy: RefreshPolicy = RefreshPolicy(ttl = Duration.ofHours(1)),
) {
    data class State(
        val data: ActivityData?,
        val fetchedAt: Instant?,
        val refreshing: Boolean,
        val error: SourceError?,
        val location: SavedLocation?,
    ) {
        val point: GeoPoint? get() = location?.point
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(locationId: Long, pv: Flow<PvSystem>): Flow<State> {
        val location = locationDao.observe(locationId)
        // Si riapre l'osservazione della cache solo se cambia la chiave (modello o piano dei pannelli).
        val keys = combine(location.map { it?.modelId }, pv) { m, p -> m?.let { it to datasetKey(it, p) } }.distinctUntilChanged()
        val data = keys.flatMapLatest { k ->
            if (k == null) flowOf(null to null)
            else cache.observe(locationId, k.second) { source.parse(it, k.first) }
        }
        return combine(location, data, cache.status(locationId, GROUP)) { loc, (d, at), s ->
            State(d, at, s.refreshing, s.lastError, loc?.toDomain())
        }
    }

    suspend fun refresh(locationId: Long, pv: PvSystem, force: Boolean = false): RefreshOutcome = cache.refresh(
        locationId, GROUP, policy, force,
        dataset = { datasetKey(it.modelId, pv) },
        fetch = { source.fetchRaw(GeoPoint(it.latitude, it.longitude), it.modelId, pv) },
        validate = { source.parse(it, WeatherModels.BEST_MATCH) }, // basta che sia JSON di Open-Meteo ben formato
    )

    companion object {
        const val GROUP = "activity"

        fun datasetKey(modelId: String, pv: PvSystem) =
            String.format(Locale.ROOT, "activity:%s:%.0f:%.0f", modelId, pv.tiltDeg, pv.azimuthDeg)
    }
}
