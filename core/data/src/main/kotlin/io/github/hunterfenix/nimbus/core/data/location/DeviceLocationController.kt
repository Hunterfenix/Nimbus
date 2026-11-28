package io.github.hunterfenix.nimbus.core.data.location

import io.github.hunterfenix.nimbus.core.data.repository.ForecastRepository
import io.github.hunterfenix.nimbus.core.data.repository.LocationRepository
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import io.github.hunterfenix.nimbus.core.domain.location.CoordinateObfuscator
import io.github.hunterfenix.nimbus.core.model.LocationMode
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Stato della ricerca della posizione, per la UI. */
sealed interface DeviceLocationStatus {
    data object Idle : DeviceLocationStatus
    data object Locating : DeviceLocationStatus
    data object NoPermission : DeviceLocationStatus
    data object LocationDisabled : DeviceLocationStatus
    data object NotFound : DeviceLocationStatus
}

/**
 * Coordina impostazione, permesso, provider e repository per "La mia posizione".
 *
 * La PRIVACY si applica qui, una volta sola, prima che le coordinate tocchino il database:
 * in modalità approssimata nel DB (e quindi in ogni richiesta, widget compresi) finisce solo
 * il centro della cella di ~2 km. La posizione vera resta in memoria per pochi istanti.
 */
class DeviceLocationController(
    private val settings: SettingsRepository,
    private val provider: DeviceLocationProvider,
    private val locations: LocationRepository,
    private val forecasts: ForecastRepository,
    private val clock: Clock,
    /**
     * Scope dell'APPLICAZIONE, non di una schermata: la ricerca della posizione (fino a ~1 min
     * col GPS) non deve morire se l'utente torna indietro mentre è in corso.
     */
    private val appScope: CoroutineScope,
) {
    private val _status = MutableStateFlow<DeviceLocationStatus>(DeviceLocationStatus.Idle)
    val status: StateFlow<DeviceLocationStatus> = _status.asStateFlow()
    val mode: Flow<LocationMode> = settings.locationMode

    private val lock = Mutex()
    private var lastAttempt: Instant? = null

    /** Versioni "fire and forget" per la UI: girano nello scope dell'app. */
    fun requestMode(mode: LocationMode) {
        appScope.launch { setMode(mode) }
    }

    fun requestUpdate(force: Boolean = false) {
        appScope.launch { update(force) }
    }

    /** Chiamato dopo che l'utente ha scelto (e la UI ha ottenuto il permesso, se serve). */
    suspend fun setMode(mode: LocationMode) {
        settings.setLocationMode(mode)
        if (mode == LocationMode.Off) {
            locations.removeDeviceLocation()
            _status.value = DeviceLocationStatus.Idle
        } else {
            update(force = true)
        }
    }

    /**
     * Aggiorna la posizione (al massimo una volta ogni [MIN_INTERVAL] se non forzato) e poi
     * la previsione di quel punto. Chiamato all'apertura dell'app.
     */
    suspend fun update(force: Boolean = false) = lock.withLock {
        val mode = settings.locationMode.first()
        if (mode == LocationMode.Off) return@withLock
        val now = clock.instant()
        if (!force && lastAttempt?.let { Duration.between(it, now) < MIN_INTERVAL } == true) return@withLock

        when {
            !provider.hasPermission() -> { _status.value = DeviceLocationStatus.NoPermission; return@withLock }
            !provider.isLocationEnabled() -> { _status.value = DeviceLocationStatus.LocationDisabled; return@withLock }
        }
        lastAttempt = now
        _status.value = DeviceLocationStatus.Locating
        val raw = try {
            provider.currentLocation()
        } finally {
            // Se la ricerca è stata interrotta (cancellazione) non restiamo "in ricerca" per
            // sempre, e il prossimo tentativo non deve aspettare i 10 minuti.
            if (_status.value == DeviceLocationStatus.Locating && !currentCoroutineContext().isActive) {
                _status.value = DeviceLocationStatus.Idle
                lastAttempt = null
            }
        }
        if (raw == null) {
            _status.value = DeviceLocationStatus.NotFound
            return@withLock
        }
        // "Esatta" solo se l'utente l'ha scelta E Android ha concesso FINE (nel dialogo di
        // sistema si può sempre ripiegare su "approssimativa").
        val precise = mode == LocationMode.Precise && provider.hasPrecisePermission()
        val point = if (precise) CoordinateObfuscator.precise(raw) else CoordinateObfuscator.approximate(raw)
        val (id, _) = locations.upsertDeviceLocation(point)
        _status.value = DeviceLocationStatus.Idle
        // Nessun "force": se il punto è cambiato ForecastRepository vede che la cache è per
        // altre coordinate e la considera assente; se è lo stesso punto vale il normale TTL.
        forecasts.refresh(id)
    }

    private companion object {
        val MIN_INTERVAL: Duration = Duration.ofMinutes(10)
    }
}
