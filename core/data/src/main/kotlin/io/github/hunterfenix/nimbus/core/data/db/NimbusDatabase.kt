package io.github.hunterfenix.nimbus.core.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [LocationEntity::class, ForecastCacheEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class NimbusDatabase : RoomDatabase() {
    abstract fun locationDao(): LocationDao
    abstract fun forecastCacheDao(): ForecastCacheDao

    companion object {
        fun create(context: Context): NimbusDatabase =
            Room.databaseBuilder(context, NimbusDatabase::class.java, "nimbus.db")
                // Nessuna fallbackToDestructiveMigration: le località dell'utente non si
                // cancellano mai in silenzio. Ogni cambio di schema avrà la sua migrazione.
                .build()
    }
}
