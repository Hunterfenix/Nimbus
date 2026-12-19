package io.github.hunterfenix.nimbus.feature.activities

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.hunterfenix.nimbus.core.data.repository.LocationRepository
import io.github.hunterfenix.nimbus.core.data.repository.SnowCoverRepository
import io.github.hunterfenix.nimbus.core.data.repository.SnowCoverState
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import io.github.hunterfenix.nimbus.core.domain.snow.GroundSnow
import io.github.hunterfenix.nimbus.core.ui.format.WeatherFormatter
import io.github.hunterfenix.nimbus.core.ui.icons.InfoIcons
import io.github.hunterfenix.nimbus.core.ui.units.rememberWeatherFormatter
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

class SnowCoverViewModel(
    private val locationId: Long,
    private val settings: SettingsRepository,
    private val locations: LocationRepository,
    private val repo: SnowCoverRepository,
) : ViewModel() {
    val enabled: StateFlow<Boolean> = settings.snowCover.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _state = MutableStateFlow(repo.cached(locationId))
    val state: StateFlow<SnowCoverState?> = _state.asStateFlow()

    /** Chiamato quando la pagina diventa visibile: la cache del repository evita richieste inutili. */
    fun refresh() {
        viewModelScope.launch {
            if (!settings.snowCover.first()) return@launch
            val loc = locations.observeLocation(locationId).first() ?: return@launch
            _state.value = repo.state(loc)
        }
    }
}

/**
 * Neve al suolo nella pagina della località. Compare solo se attiva nelle impostazioni e se c'è
 * qualcosa da dire: neve vista dal satellite o nevicate nelle ultime due settimane. In estate,
 * o a Guidonia, la scheda non occupa spazio.
 */
@Composable
fun SnowCoverCard(locationId: Long, isActive: Boolean) {
    val vm: SnowCoverViewModel = koinViewModel(key = "snowcover-$locationId") { parametersOf(locationId) }
    val enabled by vm.enabled.collectAsStateWithLifecycle()
    val s by vm.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(isActive, enabled) {
        if (isActive && enabled) vm.refresh()
        onStopOrDispose { }
    }
    val state = s ?: return
    if (!enabled) return
    val ground = state.satellite?.ground
    val relevant = ground == GroundSnow.Snow || ground == GroundSnow.Patchy ||
        state.lastSnowfall != null || (state.todaySnowfallCm ?: 0.0) >= 0.5
    if (!relevant) return
    val fmt = rememberWeatherFormatter()

    Section(stringResource(R.string.snow_cover_title), InfoIcons.Snow) {
        Column {
            SnowRow(InfoIcons.Satellite, stringResource(R.string.snow_cover_ground), groundText(state, fmt))
            val last = state.lastSnowfall
            val history = if (last == null) {
                stringResource(R.string.snow_cover_no_snowfall)
            } else {
                stringResource(R.string.snow_cover_last_snowfall, dayLabel(last.date, fmt), fmt.snow(last.cm), fmt.snow(state.recentSnowfallCm))
            }
            SnowRow(InfoIcons.Snow, stringResource(R.string.snow_cover_snowfall), history)
            state.todaySnowfallCm?.takeIf { it >= 0.5 }?.let {
                SnowRow(InfoIcons.Precipitation, stringResource(R.string.snow_cover_today), fmt.snow(it))
            }
            Text(
                stringResource(R.string.snow_cover_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun groundText(state: SnowCoverState, fmt: WeatherFormatter): String {
    val sat = state.satellite ?: return stringResource(R.string.snow_cover_unreachable)
    val obs = sat.observation ?: return stringResource(R.string.snow_cover_cloudy, sat.daysSearched)
    val what = stringResource(
        when (sat.ground) {
            GroundSnow.Snow -> R.string.snow_cover_snow
            GroundSnow.Patchy -> R.string.snow_cover_patchy
            else -> R.string.snow_cover_none
        },
    )
    return stringResource(R.string.snow_cover_seen, what, obs.sensor, dayLabel(obs.date, fmt))
}

/** "oggi", "ieri" o la data: i giorni del satellite sono giorni UTC, come la data di oggi qui. */
@Composable
private fun dayLabel(date: LocalDate, fmt: WeatherFormatter): String {
    val today = LocalDate.now(ZoneOffset.UTC)
    return when (date) {
        today -> stringResource(R.string.snow_cover_day_today)
        today.minusDays(1) -> stringResource(R.string.snow_cover_day_yesterday)
        else -> fmt.dayMonth(date)
    }
}

@Composable
private fun SnowRow(icon: ImageVector, label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.width(102.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}
