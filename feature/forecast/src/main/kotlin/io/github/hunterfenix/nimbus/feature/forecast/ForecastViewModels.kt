package io.github.hunterfenix.nimbus.feature.forecast

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hunterfenix.nimbus.core.data.location.DeviceLocationController
import io.github.hunterfenix.nimbus.core.data.location.DeviceLocationStatus
import io.github.hunterfenix.nimbus.core.data.repository.ForecastRepository
import io.github.hunterfenix.nimbus.core.data.repository.ForecastState
import io.github.hunterfenix.nimbus.core.data.repository.LocationRepository
import io.github.hunterfenix.nimbus.core.model.LocationMode
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** Lista delle località per il pager (null = non ancora letta) e stato della posizione. */
class HomeViewModel(
    locations: LocationRepository,
    private val deviceLocation: DeviceLocationController,
) : ViewModel() {
    val locations: StateFlow<List<SavedLocation>?> = locations.observeLocations()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val locationMode: StateFlow<LocationMode?> = deviceLocation.mode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val locationStatus: StateFlow<DeviceLocationStatus> = deviceLocation.status

    private val _permissionDenied = MutableStateFlow(false)
    val permissionDenied: StateFlow<Boolean> = _permissionDenied.asStateFlow()

    /** All'apertura dell'app: aggiorna la posizione se attiva (al massimo ogni 10 min). */
    fun onAppStart() {
        viewModelScope.launch { deviceLocation.update() }
    }

    /** [mode] null = l'utente ha negato il permesso nel dialogo di sistema. */
    fun onLocationModeChosen(mode: LocationMode?) {
        _permissionDenied.value = mode == null
        if (mode != null) viewModelScope.launch { deviceLocation.setMode(mode) }
    }
}

data class ForecastUiState(val data: ForecastState = ForecastState(), val now: Instant)

/** Una istanza per pagina (località) del pager. */
class ForecastViewModel(
    private val locationId: Long,
    private val repository: ForecastRepository,
    private val clock: Clock,
) : ViewModel() {

    /**
     * "Adesso" che avanza ogni minuto: l'ora corrente, il nowcast e "aggiornato X min fa"
     * restano corretti anche lasciando l'app aperta, senza riscaricare nulla.
     */
    private val ticker = flow {
        while (true) {
            emit(clock.instant())
            delay(60_000)
        }
    }

    val state: StateFlow<ForecastUiState> = combine(repository.observe(locationId), ticker) { data, now ->
        ForecastUiState(data, now)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ForecastUiState(now = clock.instant()))

    /** Chiamato quando la pagina diventa visibile (non forzato: decide la RefreshPolicy). */
    fun refresh(force: Boolean = false) {
        viewModelScope.launch { repository.refresh(locationId, force) }
    }
}

val forecastFeatureModule = module {
    viewModel { HomeViewModel(get(), get()) }
    viewModel { params -> ForecastViewModel(params.get(), get(), get()) }
}
