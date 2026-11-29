package io.github.hunterfenix.nimbus.feature.locations

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hunterfenix.nimbus.core.data.location.DeviceLocationController
import io.github.hunterfenix.nimbus.core.data.location.DeviceLocationStatus
import io.github.hunterfenix.nimbus.core.data.repository.LocationRepository
import io.github.hunterfenix.nimbus.core.model.LocationMode
import io.github.hunterfenix.nimbus.core.model.PlaceSearchResult
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import io.github.hunterfenix.nimbus.core.data.export.WeatherExporter
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface SearchState {
    data object Idle : SearchState
    data object Loading : SearchState
    data class Results(val places: List<PlaceSearchResult>) : SearchState
    data class Failed(val error: SourceError) : SearchState
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class LocationsViewModel(
    private val repository: LocationRepository,
    private val deviceLocation: DeviceLocationController,
    private val language: () -> String = { Locale.getDefault().language },
    private val settings: SettingsRepository? = null,
    private val exporter: WeatherExporter = WeatherExporter.None,
) : ViewModel() {

    // --- Gadgetbridge
    data class GadgetbridgeUi(val available: Boolean = false, val enabled: Boolean = false, val lastSent: Int? = null)

    private val gbAvailable = MutableStateFlow(false)
    private val gbLastSent = MutableStateFlow<Int?>(null)
    val gadgetbridge: StateFlow<GadgetbridgeUi> = combine(gbAvailable, settings?.gadgetbridge ?: flowOf(false), gbLastSent) { a, e, l ->
        GadgetbridgeUi(a, e, l)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GadgetbridgeUi())

    /** Da richiamare a ogni ritorno sulla schermata: Gadgetbridge può essere stato installato nel frattempo. */
    fun checkGadgetbridge() {
        gbAvailable.value = exporter.isAvailable()
    }

    fun setGadgetbridge(enabled: Boolean) {
        viewModelScope.launch {
            settings?.setGadgetbridge(enabled)
            if (enabled) gbLastSent.value = exporter.sendNow()
        }
    }

    fun sendGadgetbridgeNow() {
        viewModelScope.launch { gbLastSent.value = exporter.sendNow() }
    }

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

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    val saved: StateFlow<List<SavedLocation>?> = repository.observeLocations()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Ricerca "mentre scrivi" senza martellare l'API:
     *  - debounce 350 ms: si cerca solo quando l'utente smette di digitare;
     *  - distinctUntilChanged: "Roma" → "Rom" → "Roma" non rifà la stessa richiesta;
     *  - flatMapLatest: se arriva una nuova query, la richiesta precedente viene cancellata.
     */
    val search: StateFlow<SearchState> = _query
        .map { it.trim() }
        .debounce(350)
        .distinctUntilChanged()
        .flatMapLatest { q ->
            if (q.length < 2) {
                flowOf<SearchState>(SearchState.Idle)
            } else {
                flow<SearchState> {
                    emit(SearchState.Loading)
                    emit(
                        try {
                            SearchState.Results(repository.search(q, language()))
                        } catch (e: WeatherSourceException) {
                            SearchState.Failed(e.error)
                        },
                    )
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchState.Idle)

    fun onQueryChange(value: String) {
        _query.value = value
    }

    fun add(place: PlaceSearchResult, onAdded: (Long) -> Unit) {
        viewModelScope.launch {
            val id = repository.add(place)
            _query.value = ""
            onAdded(id)
        }
    }

    fun remove(id: Long) {
        viewModelScope.launch { repository.remove(id) }
    }

    fun move(id: Long, delta: Int) {
        viewModelScope.launch { repository.move(id, delta) }
    }
}
