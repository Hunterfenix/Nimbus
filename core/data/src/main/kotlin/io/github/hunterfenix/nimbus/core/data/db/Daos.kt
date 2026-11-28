package io.github.hunterfenix.nimbus.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LocationDao {
    /** Flow "vivo": Room lo riemette a ogni modifica della tabella. */
    @Query("SELECT * FROM locations ORDER BY sort_order, id")
    fun observeAll(): Flow<List<LocationEntity>>

    @Query("SELECT * FROM locations ORDER BY sort_order, id")
    suspend fun getAll(): List<LocationEntity>

    @Query("SELECT * FROM locations WHERE id = :id")
    fun observe(id: Long): Flow<LocationEntity?>

    @Query("SELECT * FROM locations WHERE id = :id")
    suspend fun get(id: Long): LocationEntity?

    @Query("SELECT * FROM locations WHERE geoname_id = :geonameId")
    suspend fun findByGeonameId(geonameId: Long): LocationEntity?

    @Query("SELECT COALESCE(MAX(sort_order), -1) FROM locations")
    suspend fun maxSortOrder(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: LocationEntity): Long

    @Query("DELETE FROM locations WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE locations SET sort_order = :sortOrder WHERE id = :id")
    suspend fun updateSortOrder(id: Long, sortOrder: Int)
}

@Dao
interface ForecastCacheDao {
    @Query("SELECT * FROM forecast_cache WHERE location_id = :locationId AND dataset = :dataset")
    fun observe(locationId: Long, dataset: String): Flow<ForecastCacheEntity?>

    /** Solo il timestamp: decidere se aggiornare non richiede di leggere il BLOB. */
    @Query("SELECT fetched_at FROM forecast_cache WHERE location_id = :locationId AND dataset = :dataset")
    suspend fun fetchedAt(locationId: Long, dataset: String): Long?

    @Upsert
    suspend fun upsert(entity: ForecastCacheEntity)

    @Query("DELETE FROM forecast_cache WHERE location_id = :locationId")
    suspend fun deleteFor(locationId: Long)
}
