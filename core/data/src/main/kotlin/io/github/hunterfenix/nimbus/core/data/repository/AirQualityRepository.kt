package io.github.hunterfenix.nimbus.core.data.repository

import io.github.hunterfenix.nimbus.core.domain.refresh.RefreshPolicy
import io.github.hunterfenix.nimbus.core.model.AirQualityForecast
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoAirQualitySource
import java.time.Duration
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Qualità dell'aria per località, nella stessa cache (Room + gzip) delle previsioni.
 * TTL 1 h: CAMS Europa si aggiorna una volta al giorno, ma i valori sono orari e conviene
 * avere l'ora corrente giusta.
 */
class AirQualityRepository(
    private val cache: DatasetCache,
    private val source: OpenMeteoAirQualitySource,
    private val policy: RefreshPolicy = RefreshPolicy(ttl = Duration.ofHours(1)),
) {
    fun observe(locationId: Long): Flow<AirQualityForecast?> = cache.observe(locationId, DATASET) { source.parse(it) }.map { it.first }

    suspend fun refresh(locationId: Long, force: Boolean = false): RefreshOutcome = cache.refresh(
        locationId, DATASET, policy, force,
        dataset = { DATASET },
        fetch = { source.fetchRaw(GeoPoint(it.latitude, it.longitude)) },
        validate = { source.parse(it) },
    )

    private companion object {
        const val DATASET = "air"
    }
}
