package io.github.hunterfenix.nimbus.core.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.hunterfenix.nimbus.core.model.Appearance
import io.github.hunterfenix.nimbus.core.model.PvSystem
import io.github.hunterfenix.nimbus.core.model.ThemeMode
import io.github.hunterfenix.nimbus.core.model.RadarProvider
import io.github.hunterfenix.nimbus.core.source.radar.RainViewerApiSource
import androidx.datastore.preferences.preferencesDataStore
import io.github.hunterfenix.nimbus.core.model.LocationMode
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import androidx.datastore.preferences.core.MutablePreferences
import io.github.hunterfenix.nimbus.core.model.PrecipitationUnit
import io.github.hunterfenix.nimbus.core.model.PressureUnit
import io.github.hunterfenix.nimbus.core.model.TemperatureUnit
import io.github.hunterfenix.nimbus.core.model.UnitSettings
import io.github.hunterfenix.nimbus.core.model.WindSpeedUnit

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * Impostazioni su DataStore (file protobuf in /data/data/…/files/datastore/settings.preferences_pb).
 * Rispetto a SharedPreferences: API asincrona a Flow, nessuna lettura sul main thread,
 * scritture atomiche.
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

    /** Tema e colori dinamici. */
    val appearance: Flow<Appearance> = store.data.map { prefs ->
        Appearance(
            theme = prefs[THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.System,
            dynamicColor = prefs[DYNAMIC_COLOR] ?: true,
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        store.edit { it[THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        store.edit { it[DYNAMIC_COLOR] = enabled }
    }

    /** Giorni mostrati nella previsione giornaliera (si scaricano comunque tutti: servono anche altrove). */
    val forecastDays: Flow<Int> = store.data.map { prefs ->
        prefs[FORECAST_DAYS]?.takeIf { it in FORECAST_DAY_OPTIONS } ?: DEFAULT_FORECAST_DAYS
    }

    suspend fun setForecastDays(days: Int) {
        require(days in FORECAST_DAY_OPTIONS) { "unsupported forecast length: $days" }
        store.edit { it[FORECAST_DAYS] = days }
    }

    /** Unità scelte dall'utente; null = automatica (convenzione della regione del telefono). */
    val unitSettings: Flow<UnitSettings> = store.data.map { prefs ->
        UnitSettings(
            temperature = prefs[UNIT_TEMPERATURE].toEnum<TemperatureUnit>(),
            windSpeed = prefs[UNIT_WIND].toEnum<WindSpeedUnit>(),
            pressure = prefs[UNIT_PRESSURE].toEnum<PressureUnit>(),
            precipitation = prefs[UNIT_PRECIPITATION].toEnum<PrecipitationUnit>(),
        )
    }

    suspend fun setUnitSettings(units: UnitSettings) {
        store.edit {
            it.putOrRemove(UNIT_TEMPERATURE, units.temperature?.name)
            it.putOrRemove(UNIT_WIND, units.windSpeed?.name)
            it.putOrRemove(UNIT_PRESSURE, units.pressure?.name)
            it.putOrRemove(UNIT_PRECIPITATION, units.precipitation?.name)
        }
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

    /** Notifiche delle allerte MeteoAlarm: opt-in (serve il permesso POST_NOTIFICATIONS). */
    val alertNotifications: Flow<Boolean> = store.data.map { it[ALERT_NOTIFICATIONS] ?: false }

    suspend fun setAlertNotifications(enabled: Boolean) {
        store.edit { it[ALERT_NOTIFICATIONS] = enabled }
    }

    /** Identificatori CAP già notificati: persistenti, così un riavvio non ripete le notifiche. */
    val notifiedAlerts: Flow<Set<String>> = store.data.map { it[NOTIFIED_ALERTS].orEmpty() }

    suspend fun markNotified(ids: Set<String>, keep: Set<String>) {
        // Si tengono solo gli id ancora presenti nel feed: l'insieme non cresce all'infinito.
        store.edit { it[NOTIFIED_ALERTS] = (it[NOTIFIED_ALERTS].orEmpty() intersect keep) + ids }
    }

    /**
     * Snow tracker: notifica quando nevica davvero in una località salvata. Opt-in, perché
     * scarica il radar in background (solo quando la previsione in cache rende la neve possibile).
     */
    val snowTracker: Flow<Boolean> = store.data.map { it[SNOW_TRACKER] ?: false }

    suspend fun setSnowTracker(enabled: Boolean) {
        store.edit {
            it[SNOW_TRACKER] = enabled
            if (!enabled) it.remove(SNOW_STATE)
        }
    }

    /**
     * Neve al suolo: satellite NASA (GIBS) e nevicate recenti nella pagina della località.
     * Opt-in perché aggiunge un server (gibs.earthdata.nasa.gov) alle fonti contattate.
     */
    val snowCover: Flow<Boolean> = store.data.map { it[SNOW_COVER] ?: false }

    suspend fun setSnowCover(enabled: Boolean) {
        store.edit { it[SNOW_COVER] = enabled }
    }

    /** Località dove la neve è confermata → ultimo istante della conferma (isteresi delle notifiche). */
    val snowState: Flow<Map<Long, Instant>> = store.data.map { prefs ->
        prefs[SNOW_STATE].orEmpty().mapNotNull { entry ->
            val (id, epoch) = entry.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
            val l = id.toLongOrNull() ?: return@mapNotNull null
            val e = epoch.toLongOrNull() ?: return@mapNotNull null
            l to Instant.ofEpochSecond(e)
        }.toMap()
    }

    suspend fun setSnowState(state: Map<Long, Instant>) {
        store.edit { it[SNOW_STATE] = state.map { (id, t) -> "$id:${t.epochSecond}" }.toSet() }
    }

    /**
     * Invio del meteo a Gadgetbridge (broadcast locale, nessun server): opt-in, perché passa
     * coordinate e previsioni a un'altra app.
     */
    val gadgetbridge: Flow<Boolean> = store.data.map { it[GADGETBRIDGE] ?: false }

    suspend fun setGadgetbridge(enabled: Boolean) {
        store.edit { it[GADGETBRIDGE] = enabled }
    }

    /** Impianto fotovoltaico per la stima di produzione (profilo "Fotovoltaico"). */
    val pvSystem: Flow<PvSystem> = store.data.map { prefs ->
        val d = PvSystem()
        PvSystem(
            peakKw = prefs[PV_KWP]?.toDouble() ?: d.peakKw,
            tiltDeg = prefs[PV_TILT]?.toDouble() ?: d.tiltDeg,
            azimuthDeg = prefs[PV_AZIMUTH]?.toDouble() ?: d.azimuthDeg,
            systemLoss = prefs[PV_LOSS]?.toDouble() ?: d.systemLoss,
        )
    }

    suspend fun setPvSystem(pv: PvSystem) {
        store.edit {
            it[PV_KWP] = pv.peakKw.coerceIn(0.1, 100.0).toFloat()
            it[PV_TILT] = pv.tiltDeg.coerceIn(0.0, 90.0).toFloat()
            it[PV_AZIMUTH] = pv.azimuthDeg.coerceIn(-180.0, 180.0).toFloat()
            it[PV_LOSS] = pv.systemLoss.coerceIn(0.0, 0.5).toFloat()
        }
    }

    companion object {
        /**
         * 7 giorni: la convenzione più diffusa nelle app meteo e, più o meno, il limite oltre
         * il quale la dispersione dell'ensemble diventa ampia. Fino a 16 (il massimo di Open-Meteo).
         */
        const val DEFAULT_FORECAST_DAYS = 7
        val FORECAST_DAY_OPTIONS = listOf(3, 5, 7, 10, 14, 16)

        private val FORECAST_DAYS = intPreferencesKey("forecast_days")
        private val UNIT_TEMPERATURE = stringPreferencesKey("unit_temperature")
        private val UNIT_WIND = stringPreferencesKey("unit_wind")
        private val UNIT_PRESSURE = stringPreferencesKey("unit_pressure")
        private val UNIT_PRECIPITATION = stringPreferencesKey("unit_precipitation")
        private val THEME_MODE = stringPreferencesKey("theme_mode")
        private val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        private val GADGETBRIDGE = booleanPreferencesKey("gadgetbridge")
        private val PV_KWP = floatPreferencesKey("pv_kwp")
        private val PV_TILT = floatPreferencesKey("pv_tilt")
        private val PV_AZIMUTH = floatPreferencesKey("pv_azimuth")
        private val PV_LOSS = floatPreferencesKey("pv_loss")
        private val ALERT_NOTIFICATIONS = booleanPreferencesKey("alert_notifications")
        private val NOTIFIED_ALERTS = stringSetPreferencesKey("notified_alerts")
        private val SNOW_TRACKER = booleanPreferencesKey("snow_tracker")
        private val SNOW_STATE = stringSetPreferencesKey("snow_state")
        private val SNOW_COVER = booleanPreferencesKey("snow_cover")
        private val LOCATION_MODE = stringPreferencesKey("location_mode")
        private val RADAR_PROVIDER = stringPreferencesKey("radar_provider")
        private val RADAR_OPACITY = floatPreferencesKey("radar_opacity")
        private val LIBREWXR_URL = stringPreferencesKey("librewxr_url")
    }
}

/** Valore salvato → enum; un nome sconosciuto (versione futura o vecchia) vale "automatico". */
private inline fun <reified E : Enum<E>> String?.toEnum(): E? = this?.let { name -> enumValues<E>().firstOrNull { it.name == name } }

private fun MutablePreferences.putOrRemove(key: Preferences.Key<String>, value: String?) {
    if (value == null) remove(key) else this[key] = value
}
