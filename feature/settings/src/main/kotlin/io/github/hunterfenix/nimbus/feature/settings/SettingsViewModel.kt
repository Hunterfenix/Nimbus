package io.github.hunterfenix.nimbus.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hunterfenix.nimbus.core.data.alerts.BackgroundScheduler
import io.github.hunterfenix.nimbus.core.data.export.WeatherExporter
import io.github.hunterfenix.nimbus.core.data.location.DeviceLocationController
import io.github.hunterfenix.nimbus.core.data.location.DeviceLocationStatus
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import io.github.hunterfenix.nimbus.core.model.Appearance
import io.github.hunterfenix.nimbus.core.model.LocationMode
import io.github.hunterfenix.nimbus.core.model.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import io.github.hunterfenix.nimbus.core.model.UnitSettings

/** Stato e azioni della schermata impostazioni. Ogni impostazione è salvata subito. */
class SettingsViewModel(
    private val settings: SettingsRepository,
    private val deviceLocation: DeviceLocationController,
    private val scheduler: BackgroundScheduler,
    private val exporter: WeatherExporter,
) : ViewModel() {

    // --- Aspetto
    val appearance: StateFlow<Appearance?> = settings.appearance
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settings.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settings.setDynamicColor(enabled) }
    }

    // --- Previsione
    val forecastDays: StateFlow<Int> = settings.forecastDays
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsRepository.DEFAULT_FORECAST_DAYS)

    fun setForecastDays(days: Int) {
        viewModelScope.launch { settings.setForecastDays(days) }
    }

    // --- Unità di misura (null = automatica)
    val unitSettings: StateFlow<UnitSettings> = settings.unitSettings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UnitSettings())

    fun setUnitSettings(units: UnitSettings) {
        viewModelScope.launch { settings.setUnitSettings(units) }
    }

    // --- Posizione del telefono
    val locationMode: StateFlow<LocationMode> = deviceLocation.mode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LocationMode.Off)
    val locationStatus: StateFlow<DeviceLocationStatus> = deviceLocation.status

    private val _permissionDenied = MutableStateFlow(false)
    val permissionDenied: StateFlow<Boolean> = _permissionDenied.asStateFlow()

    /** [mode] null = permesso negato nel dialogo di sistema. */
    fun onLocationModeChosen(mode: LocationMode?) {
        _permissionDenied.value = mode == null
        if (mode != null) deviceLocation.requestMode(mode)
    }

    // --- Notifiche delle allerte
    val alertNotifications: StateFlow<Boolean> = settings.alertNotifications
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** La UI ha già ottenuto il permesso POST_NOTIFICATIONS (Android 13+) prima di chiamare. */
    fun setAlertNotifications(enabled: Boolean) {
        viewModelScope.launch {
            settings.setAlertNotifications(enabled)
            scheduler.setAlertChecks(enabled)
        }
    }

    // --- Snow tracker
    val snowTracker: StateFlow<Boolean> = settings.snowTracker
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Come per le allerte: il permesso delle notifiche è già stato chiesto dalla UI. */
    fun setSnowTracker(enabled: Boolean) {
        viewModelScope.launch {
            settings.setSnowTracker(enabled)
            scheduler.setSnowChecks(enabled)
        }
    }

    // --- Neve al suolo (satellite)
    val snowCover: StateFlow<Boolean> = settings.snowCover
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setSnowCover(enabled: Boolean) {
        viewModelScope.launch { settings.setSnowCover(enabled) }
    }

    // --- Gadgetbridge
    data class GadgetbridgeUi(val available: Boolean = false, val enabled: Boolean = false, val lastSent: Int? = null)

    private val gbAvailable = MutableStateFlow(false)
    private val gbLastSent = MutableStateFlow<Int?>(null)
    val gadgetbridge: StateFlow<GadgetbridgeUi> = combine(gbAvailable, settings.gadgetbridge, gbLastSent) { a, e, l ->
        GadgetbridgeUi(a, e, l)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GadgetbridgeUi())

    /** Da richiamare a ogni ritorno sulla schermata: Gadgetbridge può essere stato installato nel frattempo. */
    fun checkGadgetbridge() {
        gbAvailable.value = exporter.isAvailable()
    }

    fun setGadgetbridge(enabled: Boolean) {
        viewModelScope.launch {
            settings.setGadgetbridge(enabled)
            if (enabled) gbLastSent.value = exporter.sendNow()
        }
    }

    fun sendGadgetbridgeNow() {
        viewModelScope.launch { gbLastSent.value = exporter.sendNow() }
    }
}

val settingsFeatureModule = module {
    viewModel { SettingsViewModel(get(), get(), get(), get()) }
}
