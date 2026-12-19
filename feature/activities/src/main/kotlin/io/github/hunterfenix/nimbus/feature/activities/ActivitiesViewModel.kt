package io.github.hunterfenix.nimbus.feature.activities

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hunterfenix.nimbus.core.data.repository.ActivityRepository
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import io.github.hunterfenix.nimbus.core.domain.activities.AstroProfile
import io.github.hunterfenix.nimbus.core.domain.activities.GardenProfile
import io.github.hunterfenix.nimbus.core.domain.activities.OutdoorProfile
import io.github.hunterfenix.nimbus.core.domain.activities.SolarProfile
import io.github.hunterfenix.nimbus.core.model.ActivityData
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.PvSystem
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val activitiesFeatureModule = module {
    viewModelOf(::ActivitiesViewModel)
    viewModelOf(::SnowCoverViewModel)
}

enum class ActivityTab { Astro, Outdoor, Garden, Solar }

/** I quattro profili calcolati sugli stessi dati. */
data class ActivityReports(
    val nights: List<AstroProfile.Night>,
    val outdoor: OutdoorProfile.Report,
    val garden: GardenProfile.Report,
    val solar: SolarProfile.Report,
) {
    companion object {
        fun of(data: ActivityData, point: GeoPoint, pv: PvSystem, now: Instant) = ActivityReports(
            nights = AstroProfile.nights(data, point, now),
            outdoor = OutdoorProfile.report(data, now),
            garden = GardenProfile.report(data, now),
            solar = SolarProfile.report(data, pv, now),
        )
    }
}

data class ActivitiesUiState(
    val repo: ActivityRepository.State? = null,
    val pv: PvSystem = PvSystem(),
    val reports: ActivityReports? = null,
    val now: Instant = Instant.EPOCH,
)

class ActivitiesViewModel(
    private val locationId: Long,
    private val repository: ActivityRepository,
    private val settings: SettingsRepository,
    private val clock: Clock,
) : ViewModel() {

    val state: StateFlow<ActivitiesUiState> = combine(repository.observe(locationId, settings.pvSystem), settings.pvSystem) { s, pv ->
        val now = clock.instant()
        val point = s.point
        // Effemeridi a passi di 5 minuti per 3 notti: qualche ms, ma fuori dal main thread.
        val reports = if (s.data != null && point != null) ActivityReports.of(s.data!!, point, pv, now) else null
        ActivitiesUiState(s, pv, reports, now)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ActivitiesUiState())

    fun refresh(force: Boolean = false) {
        viewModelScope.launch { repository.refresh(locationId, settings.pvSystem.first(), force) }
    }

    private var pvJob: Job? = null

    /** Debounce: mentre l'utente trascina uno slider arrivano decine di valori, si salva l'ultimo. */
    fun setPv(pv: PvSystem) {
        pvJob?.cancel()
        pvJob = viewModelScope.launch {
            delay(700)
            settings.setPvSystem(pv)
            // kWp e perdite si ricalcolano e basta; un nuovo piano (tilt/azimut) è un nuovo dataset.
            repository.refresh(locationId, settings.pvSystem.first())
        }
    }
}
