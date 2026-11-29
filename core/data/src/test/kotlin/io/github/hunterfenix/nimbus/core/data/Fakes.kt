package io.github.hunterfenix.nimbus.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import io.github.hunterfenix.nimbus.core.data.db.CacheMeta
import io.github.hunterfenix.nimbus.core.data.db.ForecastCacheDao
import io.github.hunterfenix.nimbus.core.data.db.ForecastCacheEntity
import io.github.hunterfenix.nimbus.core.data.db.LocationDao
import io.github.hunterfenix.nimbus.core.data.db.LocationEntity
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** DAO in memoria: stesso contratto delle interfacce Room, nessun SQLite. */
class FakeLocationDao : LocationDao {
    val rows = MutableStateFlow<List<LocationEntity>>(emptyList())
    private var nextId = 1L

    private fun sorted() = rows.value.sortedWith(compareBy({ it.sortOrder }, { it.id }))
    override fun observeAll(): Flow<List<LocationEntity>> = rows.map { sorted() }
    override suspend fun getAll() = sorted()
    override fun observe(id: Long): Flow<LocationEntity?> = rows.map { l -> l.find { it.id == id } }
    override suspend fun get(id: Long) = rows.value.find { it.id == id }
    override suspend fun findByGeonameId(geonameId: Long) = rows.value.find { it.geonameId == geonameId }
    override suspend fun getDevice() = rows.value.find { it.isDevice }
    override suspend fun updatePoint(id: Long, lat: Double, lon: Double) {
        rows.value = rows.value.map { if (it.id == id) it.copy(latitude = lat, longitude = lon) else it }
    }
    override suspend fun updateModel(id: Long, modelId: String) {
        rows.value = rows.value.map { if (it.id == id) it.copy(modelId = modelId) else it }
    }
    override suspend fun deleteDevice() { rows.value = rows.value.filterNot { it.isDevice } }
    override suspend fun maxSortOrder() = rows.value.maxOfOrNull { it.sortOrder } ?: -1
    override suspend fun insert(entity: LocationEntity): Long {
        val id = nextId++
        rows.value = rows.value + entity.copy(id = id)
        return id
    }
    override suspend fun delete(id: Long) { rows.value = rows.value.filterNot { it.id == id } }
    override suspend fun updateSortOrder(id: Long, sortOrder: Int) {
        rows.value = rows.value.map { if (it.id == id) it.copy(sortOrder = sortOrder) else it }
    }
}

class FakeForecastCacheDao : ForecastCacheDao {
    val rows = MutableStateFlow<Map<Pair<Long, String>, ForecastCacheEntity>>(emptyMap())
    override fun observe(locationId: Long, dataset: String) = rows.map { it[locationId to dataset] }
    override suspend fun meta(locationId: Long, dataset: String) =
        rows.value[locationId to dataset]?.let { CacheMeta(it.fetchedAt, it.latitude, it.longitude) }
    override suspend fun upsert(entity: ForecastCacheEntity) {
        rows.value = rows.value + ((entity.locationId to entity.dataset) to entity)
    }
    override suspend fun deleteFor(locationId: Long) { rows.value = rows.value.filterKeys { it.first != locationId } }
}

/** Orologio che avanza solo quando lo dice il test. */
class MutableClock(var now: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?): Clock = this
    override fun instant(): Instant = now
    fun advance(d: Duration) { now += d }
}

/**
 * DataStore in memoria: stesso contratto (aggiornamenti serializzati, Flow dei valori), nessun file.
 * Il DataStore su file salva rinominando un file temporaneo sopra quello esistente, e sulla JVM
 * di Windows `File.renameTo` non sovrascrive: dal secondo salvataggio in poi i test fallirebbero.
 */
class InMemoryPreferencesDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    private val mutex = Mutex()
    override val data: Flow<Preferences> = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        mutex.withLock { transform(state.value).toPreferences().also { state.value = it } }
}
