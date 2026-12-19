package io.github.hunterfenix.nimbus.core.data.repository

import io.github.hunterfenix.nimbus.core.data.db.LocationDao
import io.github.hunterfenix.nimbus.core.data.db.LocationEntity
import io.github.hunterfenix.nimbus.core.domain.location.CoordinateObfuscator
import io.github.hunterfenix.nimbus.core.domain.location.CoordinateParser
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.PlaceSearchResult
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import io.github.hunterfenix.nimbus.core.source.GeocodingSource
import io.github.hunterfenix.nimbus.core.model.WeatherModels
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.roundToLong
import kotlin.math.roundToInt

class LocationRepository(
    private val dao: LocationDao,
    private val geocoding: GeocodingSource,
    /** Quota di un punto (Open-Meteo Elevation); null nei test o se non disponibile. */
    private val elevation: (suspend (GeoPoint) -> Double?)? = null,
) {
    /** Serializza le scritture che leggono-poi-scrivono (sort_order), evitando corse. */
    private val writeLock = Mutex()

    fun observeLocations(): Flow<List<SavedLocation>> = dao.observeAll().map { list -> list.map { it.toDomain() } }

    fun observeLocation(id: Long): Flow<SavedLocation?> = dao.observe(id).map { it?.toDomain() }

    /**
     * Se il testo è una coordinata ("42.4425, 13.5586", gradi-minuti-secondi, link geo:) il
     * risultato è quel punto esatto, senza passare dal geocoding: il testo non lascia il telefono,
     * va a Open-Meteo solo il punto per la quota (lo stesso server che poi farà le previsioni).
     */
    suspend fun search(query: String, language: String): List<PlaceSearchResult> {
        CoordinateParser.parse(query)?.let { p -> return listOf(coordinateResult(CoordinateObfuscator.precise(p))) }
        return geocoding.search(query, language)
    }

    private suspend fun coordinateResult(p: GeoPoint): PlaceSearchResult {
        val meters = elevation?.invoke(p)
        return PlaceSearchResult(
            geonameId = coordinateId(p),
            name = CoordinateParser.format(p),
            admin1 = meters?.let { "${it.roundToInt()} m" },
            admin2 = null, country = null, countryCode = null,
            point = p, elevation = meters,
            timezone = null, // Open-Meteo lo ricava dal punto (timezone=auto), come per la posizione del telefono
            population = null,
        )
    }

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
                // Dentro il dominio di ICON-2I si parte da "Auto Italia", altrove da best_match.
                modelId = WeatherModels.defaultFor(p),
                sortOrder = dao.maxSortOrder() + 1,
            ),
        )
    }

    suspend fun remove(id: Long) = writeLock.withLock { dao.delete(id) }

    /** Cambia il modello della località: la cache del nuovo modello è un dataset a parte. */
    suspend fun setModel(id: Long, modelId: String) = dao.updateModel(id, modelId)

    /**
     * Crea o aggiorna la riga "La mia posizione". [point] arriva GIÀ ridotto di precisione
     * (griglia ~2 km in modalità approssimata). Restituisce l'id e se le coordinate sono cambiate.
     */
    suspend fun upsertDeviceLocation(point: GeoPoint): Pair<Long, Boolean> = writeLock.withLock {
        val existing = dao.getDevice()
        if (existing == null) {
            val id = dao.insert(
                LocationEntity(
                    geonameId = null, name = "", subtitle = "", countryCode = null,
                    latitude = point.latitude, longitude = point.longitude, elevation = null, timezone = null,
                    modelId = WeatherModels.defaultFor(point),
                    sortOrder = -1, // sempre prima delle località salvate (che partono da 0)
                    isDevice = true,
                ),
            )
            id to true
        } else {
            val changed = existing.latitude != point.latitude || existing.longitude != point.longitude
            if (changed) dao.updatePoint(existing.id, point.latitude, point.longitude)
            existing.id to changed
        }
    }

    /** Spegnendo la posizione si cancellano coordinate e previsione (cascade): nessuna traccia. */
    suspend fun removeDeviceLocation() = writeLock.withLock { dao.deleteDevice() }

    /** Località "principale" per widget e notifiche: la posizione del telefono se attiva, altrimenti la prima. */
    suspend fun primary(): SavedLocation? = dao.getAll().firstOrNull()?.toDomain()

    /** Sposta di [delta] posizioni (−1 su, +1 giù) e rinumera tutto: ordine sempre compatto. */
    suspend fun move(id: Long, delta: Int) = writeLock.withLock {
        // La posizione del telefono resta fissa in cima: si riordinano solo le località salvate.
        val list = dao.getAll().filterNot { it.isDevice }.toMutableList()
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
    modelId = modelId, sortOrder = sortOrder, isDeviceLocation = isDevice,
)

/**
 * Id negativo e deterministico per un punto scritto come coordinate (gli id GeoNames sono
 * positivi): salvare due volte lo stesso punto a 4 decimali non crea un doppione.
 */
internal fun coordinateId(p: GeoPoint): Long {
    val lat = (p.latitude * 10_000).roundToLong() + 900_000
    val lon = (p.longitude * 10_000).roundToLong() + 1_800_000
    return -(lat * 3_600_001 + lon + 1)
}
