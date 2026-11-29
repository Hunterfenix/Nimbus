package io.github.hunterfenix.nimbus.core.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "locations",
    // Unico su geoname_id: la stessa località non si salva due volte.
    // In SQLite più righe con NULL non violano l'unicità (località a coordinate libere o "La mia posizione").
    indices = [Index(value = ["geoname_id"], unique = true)],
)
data class LocationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "geoname_id") val geonameId: Long?,
    val name: String,
    val subtitle: String,
    @ColumnInfo(name = "country_code") val countryCode: String?,
    val latitude: Double,
    val longitude: Double,
    val elevation: Double?,
    val timezone: String?,
    @ColumnInfo(name = "model_id", defaultValue = "best_match") val modelId: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    /** Riga speciale "La mia posizione" (al massimo una). Aggiunta nello schema v2. */
    @ColumnInfo(name = "is_device", defaultValue = "0") val isDevice: Boolean = false,
)

/**
 * Risposta grezza di una fonte, compressa con gzip. Chiave = (località, dataset): il dataset
 * è es. "forecast:best_match", così più modelli, ensemble e dataset accessori convivono
 * per la stessa località senza cambiare lo schema.
 */
@Entity(
    tableName = "forecast_cache",
    primaryKeys = ["location_id", "dataset"],
    foreignKeys = [
        ForeignKey(
            entity = LocationEntity::class,
            parentColumns = ["id"],
            childColumns = ["location_id"],
            onDelete = ForeignKey.CASCADE, // cancellata la località, sparisce la sua cache
        ),
    ],
)
class ForecastCacheEntity(
    @ColumnInfo(name = "location_id") val locationId: Long,
    val dataset: String,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val payload: ByteArray,
    /** Epoch millis del download riuscito: è l'"aggiornato alle" mostrato in UI. */
    @ColumnInfo(name = "fetched_at") val fetchedAt: Long,
    /** Coordinate effettivamente inviate: se la località cambia punto, la cache non vale più. */
    val latitude: Double,
    val longitude: Double,
)
