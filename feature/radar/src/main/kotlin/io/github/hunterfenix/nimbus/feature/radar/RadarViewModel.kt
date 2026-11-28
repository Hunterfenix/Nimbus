package io.github.hunterfenix.nimbus.feature.radar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hunterfenix.nimbus.core.data.repository.LocationRepository
import io.github.hunterfenix.nimbus.core.data.repository.RadarRepository
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import io.github.hunterfenix.nimbus.core.model.RadarProvider
import io.github.hunterfenix.nimbus.core.model.RadarTimeline
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.WeatherSourceException
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RadarUiState(
    val provider: RadarProvider = RadarProvider.LibreWxr,
    val opacity: Float = 0.75f,
    val timeline: RadarTimeline? = null,
    val frameIndex: Int = 0,
    val playing: Boolean = false,
    val loading: Boolean = true,
    val error: SourceError? = null,
    val now: Instant = Instant.EPOCH,
)

class RadarViewModel(
    private val settings: SettingsRepository,
    private val radar: RadarRepository,
    locations: LocationRepository,
    private val clock: Clock,
) : ViewModel() {

    private val _state = MutableStateFlow(RadarUiState(now = clock.instant()))
    val state: StateFlow<RadarUiState> = _state.asStateFlow()

    val locations: StateFlow<List<SavedLocation>> = locations.observeLocations()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var playJob: Job? = null

    init {
        viewModelScope.launch {
            settings.radar.map { it.provider }.distinctUntilChanged().collect { load(it) }
        }
        viewModelScope.launch {
            settings.radar.collect { s -> _state.update { it.copy(opacity = s.opacity) } }
        }
    }

    private suspend fun load(provider: RadarProvider, force: Boolean = false) {
        stop()
        _state.update { it.copy(provider = provider, loading = true, error = null) }
        try {
            val t = radar.timeline(provider, force)
            _state.update {
                it.copy(
                    timeline = t,
                    // Si parte dall'ultimo frame OSSERVATO (non dal nowcast, che è una previsione).
                    frameIndex = t.frames.indexOfLast { f -> !f.nowcast }.coerceAtLeast(0),
                    loading = false,
                    now = clock.instant(),
                )
            }
        } catch (e: WeatherSourceException) {
            _state.update { it.copy(loading = false, error = e.error, timeline = null) }
        }
    }

    fun refresh() = viewModelScope.launch { load(_state.value.provider, force = true) }

    fun setProvider(p: RadarProvider) = viewModelScope.launch { settings.setRadarProvider(p) }

    fun setOpacity(v: Float) {
        _state.update { it.copy(opacity = v) } // subito sullo schermo; salvato senza fretta
        viewModelScope.launch { settings.setRadarOpacity(v) }
    }

    fun selectFrame(index: Int) {
        stop()
        _state.update { it.copy(frameIndex = index) }
    }

    fun togglePlay() = if (playJob?.isActive == true) stop() else play()

    /**
     * Animazione: ~0.5 s per frame, pausa più lunga sull'ultimo prima di ricominciare.
     * Tutti i frame sono già strati della mappa (opacità 0): cambiare frame = cambiare opacità,
     * nessun ricaricamento.
     */
    private fun play() {
        val frames = _state.value.timeline?.frames ?: return
        if (frames.size < 2) return
        playJob = viewModelScope.launch {
            _state.update { it.copy(playing = true) }
            while (true) {
                val next = (_state.value.frameIndex + 1) % frames.size
                _state.update { it.copy(frameIndex = next) }
                delay(if (next == frames.lastIndex) 1_500 else 500)
            }
        }
    }

    private fun stop() {
        playJob?.cancel()
        playJob = null
        _state.update { it.copy(playing = false) }
    }
}
