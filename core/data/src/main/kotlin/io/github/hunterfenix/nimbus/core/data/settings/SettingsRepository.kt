package io.github.hunterfenix.nimbus.core.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.hunterfenix.nimbus.core.model.LocationMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * Impostazioni su DataStore (file protobuf in /data/data/…/files/datastore/settings.preferences_pb).
 * Rispetto a SharedPreferences: API asincrona a Flow, nessuna lettura sul main thread,
 * scritture atomiche. La schermata impostazioni completa arriverà più avanti.
 */
class SettingsRepository(private val store: DataStore<Preferences>) {

    constructor(context: Context) : this(context.applicationContext.settingsStore)

    /** Default [LocationMode.Off]: la posizione si usa solo se l'utente la attiva. */
    val locationMode: Flow<LocationMode> = store.data.map { prefs ->
        prefs[LOCATION_MODE]?.let { runCatching { LocationMode.valueOf(it) }.getOrNull() } ?: LocationMode.Off
    }

    suspend fun setLocationMode(mode: LocationMode) {
        store.edit { it[LOCATION_MODE] = mode.name }
    }

    private companion object {
        val LOCATION_MODE = stringPreferencesKey("location_mode")
    }
}
