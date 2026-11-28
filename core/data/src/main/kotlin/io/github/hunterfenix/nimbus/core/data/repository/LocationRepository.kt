package io.github.hunterfenix.nimbus.core.data.repository

import io.github.hunterfenix.nimbus.core.data.db.LocationDao
import io.github.hunterfenix.nimbus.core.data.db.LocationEntity
import io.github.hunterfenix.nimbus.core.domain.location.CoordinateObfuscator
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.PlaceSearchResult
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import io.github.hunterfenix.nimbus.core.source.GeocodingSource
import io.github.hunterfenix.nimbus.core.source.openmeteo.OpenMeteoForecastSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class LocationRepository(
    private val dao: LocationDao,
    private val geocoding: GeocodingSource,
) {
    /** Serializza le scritture che leggono-poi-scrivono (sort_order), evitando corse. */
    private val writeLock = Mutex()

    fun observeLocations(): Flow<List<SavedLocation>> = dao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeLocation(id: Long): Flow<SavedLocation?> = dao.observe(id).map { it?.toDomain() }

    suspend fun search(query: String, language: String): List<PlaceSearchResult> = geocoding.search(query, language)

    /** Aggiunge in fondo alla lista; se la località c'è già restituisce l'id esistente. */
    suspend fun add(place: PlaceSearchResult): Long = writeLock.withLock {
        dao.findByGeonameId(place.geonameId)?.let { return it.id }
        // Le coordinate del geocoding sono quelle pubbliche del centro abitato: nessun problema
        // di privacy, ma le normalizziamo a 4 decimali (~11 m) per una cache stabile.
        val p = CoordinateObfuscator.precise(place.point)
        dao.insert(
            LocationEntity(
                geonameId = place.geonameId, name = place.name, subtitle = place.subtitle,
                countryCode = place.countryCode, latitude = p.latitude, longitude = p.longitude,
                elevation = place.elevation, timezone = place.timezone,
                modelId = OpenMeteoForecastSource.BEST_MATCH,
                sortOrder = dao.maxSortOrder() + 1,
            ),
        )
    }

    suspend fun remove(id: Long) = writeLock.withLock { dao.delete(id) }

    /** Sposta di [delta] posizioni (−1 su, +1 giù) e rinumera tutto: ordine sempre compatto. */
    suspend fun move(id: Long, delta: Int) = writeLock.withLock {
        val list = dao.getAll().toMutableList()
        val from = list.indexOfFirst { it.id == id }
        if (from < 0) return@withLock
        val to = (from + delta).coerceIn(0, list.lastIndex)
        if (to == from) return@withLock
        list.add(to, list.removeAt(from))
        list.forEachIndexed { index, e -> if (e.sortOrder != index) dao.updateSortOrder(e.id, index) }
    }
}

internal fun LocationEntity.toDomain() = SavedLocation(
    id = id, name = name, subtitle = subtitle, countryCode = countryCode,
    point = GeoPoint(latitude, longitude), elevation = elevation, timezone = timezone,
    modelId = modelId, sortOrder = sortOrder,
)
