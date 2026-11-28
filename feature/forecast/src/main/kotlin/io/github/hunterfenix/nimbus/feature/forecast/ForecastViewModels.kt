package io.github.hunterfenix.nimbus.feature.forecast

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hunterfenix.nimbus.core.data.location.DeviceLocationController
import io.github.hunterfenix.nimbus.core.data.location.DeviceLocationStatus
import io.github.hunterfenix.nimbus.core.data.repository.ForecastRepository
import io.github.hunterfenix.nimbus.core.data.repository.ForecastState
import io.github.hunterfenix.nimbus.core.data.repository.LocationRepository
import io.github.hunterfenix.nimbus.core.data.alerts.AlertRepository
import io.github.hunterfenix.nimbus.core.data.alerts.AlertsResult
import io.github.hunterfenix.nimbus.core.data.alerts.BackgroundScheduler
import io.github.hunterfenix.nimbus.core.data.repository.AirQualityRepository
import io.github.hunterfenix.nimbus.core.data.repository.ModelRunRepository
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import io.github.hunterfenix.nimbus.core.model.AirQualityForecast
import kotlinx.coroutines.flow.first
import io.github.hunterfenix.nimbus.core.model.ModelRun
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
        deviceLocation.requestUpdate()
    }

    /** [mode] null = l'utente ha negato il permesso nel dialogo di sistema. */
    fun onLocationModeChosen(mode: LocationMode?) {
        _permissionDenied.value = mode == null
        if (mode != null) deviceLocation.requestMode(mode)
    }
}

data class ForecastUiState(
    val data: ForecastState = ForecastState(),
    val now: Instant,
    /** Ora delle ultime corse dei modelli usati (badge). */
    val runs: List<ModelRun> = emptyList(),
    val air: AirQualityForecast? = null,
    val alerts: AlertsResult? = null,
    val alertNotifications: Boolean = false,
)

/** Una istanza per pagina (località) del pager. */
class ForecastViewModel(
    private val locationId: Long,
    private val repository: ForecastRepository,
    private val clock: Clock,
    private val locations: LocationRepository,
    private val modelRuns: ModelRunRepository,
    private val air: AirQualityRepository,
    private val alertRepository: AlertRepository,
    private val settings: SettingsRepository,
    private val scheduler: BackgroundScheduler,
) : ViewModel() {

    private val runs = MutableStateFlow<List<ModelRun>>(emptyList())
    private val alerts = MutableStateFlow<AlertsResult?>(null)

    /** Allerte del punto della località (la regione si ricava offline dai confini ISTAT). */
    private fun loadAlerts(force: Boolean = false) {
        viewModelScope.launch {
            val p = locations.observeLocation(locationId).first()?.point ?: return@launch
            alerts.value = alertRepository.alertsFor(p, force)
        }
    }

    /** Notifiche allerte: la UI ha già ottenuto il permesso (Android 13+) prima di chiamare. */
    fun setAlertNotifications(enabled: Boolean) {
        viewModelScope.launch {
            settings.setAlertNotifications(enabled)
            scheduler.setAlertChecks(enabled)
        }
    }

    init {
        // Ora della corsa: ricaricata quando cambia il modello della località.
        viewModelScope.launch {
            locations.observeLocation(locationId).map { it?.modelId }.distinctUntilChanged().collect { modelId ->
                runs.value = if (modelId == null) emptyList() else modelRuns.runsFor(modelId)
            }
        }
    }

    /** Cambio modello: la cache del nuovo modello è un dataset a parte, quindi si scarica subito. */
    fun setModel(modelId: String) {
        viewModelScope.launch {
            locations.setModel(locationId, modelId)
            repository.refresh(locationId)
        }
    }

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

    val state: StateFlow<ForecastUiState> = combine(
        repository.observe(locationId), ticker, runs, air.observe(locationId),
        combine(alerts, settings.alertNotifications) { a, n -> a to n },
    ) { data, now, r, aq, (al, notify) ->
        ForecastUiState(data, now, r, aq, al, notify)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ForecastUiState(now = clock.instant()))

    /** Chiamato quando la pagina diventa visibile (non forzato: decide la RefreshPolicy). */
    fun refresh(force: Boolean = false) {
        viewModelScope.launch { repository.refresh(locationId, force) }
        viewModelScope.launch { air.refresh(locationId, force) }
        loadAlerts(force)
    }
}

val forecastFeatureModule = module {
    viewModel { HomeViewModel(get(), get()) }
    viewModel { params -> ForecastViewModel(params.get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { params -> io.github.hunterfenix.nimbus.feature.forecast.compare.CompareViewModel(params.get(), get(), get()) }
}
