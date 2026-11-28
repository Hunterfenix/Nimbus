package io.github.hunterfenix.nimbus.core.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.hunterfenix.nimbus.core.model.RadarProvider
import io.github.hunterfenix.nimbus.core.source.radar.RainViewerApiSource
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

    /** Impostazioni del radar. */
    data class RadarSettings(
        val provider: RadarProvider = RadarProvider.LibreWxr,
        /** 0..1: trasparenza dello strato radar sulla mappa. */
        val opacity: Float = 0.75f,
        /** Metadati LibreWXR: pubblico di default, oppure la tua istanza self-hosted. */
        val libreWxrUrl: String = RainViewerApiSource.LIBREWXR_PUBLIC,
    )

    val radar: Flow<RadarSettings> = store.data.map { prefs ->
        RadarSettings(
            provider = RadarProvider.fromId(prefs[RADAR_PROVIDER]),
            opacity = prefs[RADAR_OPACITY] ?: 0.75f,
            libreWxrUrl = prefs[LIBREWXR_URL] ?: RainViewerApiSource.LIBREWXR_PUBLIC,
        )
    }

    suspend fun setRadarProvider(p: RadarProvider) {
        store.edit { it[RADAR_PROVIDER] = p.id }
    }

    suspend fun setRadarOpacity(v: Float) {
        store.edit { it[RADAR_OPACITY] = v.coerceIn(0.1f, 1f) }
    }

    private companion object {
        val LOCATION_MODE = stringPreferencesKey("location_mode")
        val RADAR_PROVIDER = stringPreferencesKey("radar_provider")
        val RADAR_OPACITY = floatPreferencesKey("radar_opacity")
        val LIBREWXR_URL = stringPreferencesKey("librewxr_url")
    }
}
