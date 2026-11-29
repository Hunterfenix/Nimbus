package io.github.hunterfenix.nimbus.feature.forecast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AssistChip
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import io.github.hunterfenix.nimbus.core.domain.forecast.ForecastSelectors
import io.github.hunterfenix.nimbus.core.model.UnitPreferences
import io.github.hunterfenix.nimbus.core.ui.format.WeatherFormatter
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import io.github.hunterfenix.nimbus.core.ui.locale.rememberAppLocale
import io.github.hunterfenix.nimbus.core.ui.units.LocalUnitPreferences

@Composable
fun ForecastPage(
    locationId: Long,
    isActive: Boolean,
    onCompare: (Long) -> Unit = {},
    extraCard: @Composable () -> Unit = {},
) {
    // Chiave per località: ogni pagina ha il suo ViewModel, che sopravvive alla rotazione.
    val viewModel: ForecastViewModel = koinViewModel(key = "forecast-$locationId") { parametersOf(locationId) }
    val state by viewModel.state.collectAsStateWithLifecycle()

    // Quando la pagina è visibile E l'app torna in primo piano → refresh "educato" (rispetta TTL).
    LifecycleStartEffect(isActive) {
        if (isActive) viewModel.refresh()
        onStopOrDispose { }
    }

    ForecastContent(
        state,
        onRefresh = { viewModel.refresh(force = true) },
        onChangeModel = viewModel::setModel,
        onCompare = { onCompare(locationId) },
        extraCard = extraCard,
    )
}

/** Contenuto senza stato: riceve tutto da [ui]. È ciò che renderizzano gli screenshot test. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForecastContent(
    ui: ForecastUiState,
    onRefresh: () -> Unit,
    units: UnitPreferences = LocalUnitPreferences.current,
    onChangeModel: (String) -> Unit = {},
    onCompare: () -> Unit = {},
    extraCard: @Composable () -> Unit = {},
) {
    val locale = rememberAppLocale()
    val fmt = remember(locale, units) { WeatherFormatter(units, locale) }
    val data = ui.data
    val forecast = data.forecast
    var showPicker by rememberSaveable { mutableStateOf(false) }
    val location = data.location
    if (showPicker && location != null) {
        ModelPickerSheet(
            current = location.modelId,
            point = location.point,
            onPick = { showPicker = false; onChangeModel(it) },
            onDismiss = { showPicker = false },
        )
    }

    PullToRefreshBox(isRefreshing = data.isRefreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        when {
            data.isLoading -> Unit
            forecast == null -> NoData(data.isRefreshing, data.error)
            else -> {
                // Ricalcolate solo quando cambiano i dati o il minuto, non a ogni frame
                // dell'animazione di pull-to-refresh.
                val sel = remember(forecast, ui.now, data.ensemble, ui.forecastDays) {
                    Selection.of(forecast, ui.now, data.ensemble, ui.forecastDays)
                }
                val hours = sel.hours
                val today = sel.today
                val currentHour = sel.currentHour
                val nowcast = sel.nowcast
                val days = sel.days
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { StatusLine(data.fetchedAt, ui.now, data.error, forecast.zone, fmt) }
                            if (location != null) {
                                AssistChip(onClick = { showPicker = true }, label = { Text(modelLabel(location.modelId)) })
                            }
                        }
                    }
                    // Allerte subito sotto l'intestazione: sono l'informazione più urgente.
                    ui.alerts?.takeIf { it.alerts.any { a -> a.isActiveOrUpcoming(ui.now) } }?.let { a ->
                        item { AlertsCard(a, ui.now, forecast.zone, fmt) }
                    }
                    item { CurrentHeader(forecast.current, currentHour, today, fmt) }
                    sel.nowcastSummary?.let { summary ->
                        item { NowcastCard(summary, nowcast, forecast.zone, fmt) }
                    }
                    // Ordine di lettura: prima ciò che si guarda di più (prossime ore, prossimi
                    // giorni), poi gli approfondimenti (grafici, dettagli, aria).
                    item { HourlyCard(hours, forecast.zone, fmt, sel.ensembleProbability, sel.ensembleTemperatureRange) }
                    item { DailyCard(days, ui.now, forecast.zone, fmt, sel.ensembleDays) }
                    item { ChartsCard(hours, data.ensemble, forecast.zone, ui.now, fmt) }
                    item { DetailsGrid(forecast, currentHour, today, ui.now, fmt, camsUv(ui.air, ui.now)) }
                    ui.air?.let { aq -> item { AirQualityCard(aq, ui.now, fmt) } }
                    item { extraCard() }
                    if (location != null) {
                        item {
                            ModelCard(
                                location.modelId, forecast, ui.runs, data.ensemble, fmt,
                                onChangeModel = { showPicker = true }, onCompare = onCompare,
                            )
                        }
                    }
                    item { Footer(forecast, location?.modelId?.let { modelLabel(it) }) }
                }
            }
        }
    }
}

@Composable
private fun NoData(refreshing: Boolean, error: io.github.hunterfenix.nimbus.core.source.SourceError?) {
    // verticalScroll: il pull-to-refresh intercetta lo scroll del figlio; senza, il gesto non parte.
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (refreshing || error == null) {
                CircularProgressIndicator()
                Text(stringResource(R.string.loading_first), style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(
                    errorMessage(error),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(stringResource(R.string.pull_to_retry), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private class Selection(
    val hours: List<io.github.hunterfenix.nimbus.core.model.HourlyPoint>,
    val today: io.github.hunterfenix.nimbus.core.model.DailyPoint?,
    val currentHour: io.github.hunterfenix.nimbus.core.model.HourlyPoint?,
    val nowcast: List<io.github.hunterfenix.nimbus.core.model.NowcastStep>,
    val nowcastSummary: ForecastSelectors.NowcastSummary?,
    val days: List<io.github.hunterfenix.nimbus.core.model.DailyPoint>,
    val ensembleProbability: Map<java.time.Instant, Double>,
    /** P10–P90 della temperatura per ora, dove l'ensemble c'è. */
    val ensembleTemperatureRange: Map<java.time.Instant, Pair<Double, Double>>,
    val ensembleDays: Map<java.time.LocalDate, io.github.hunterfenix.nimbus.core.model.EnsembleDay>,
) {
    companion object {
        fun of(
            f: io.github.hunterfenix.nimbus.core.model.Forecast,
            now: java.time.Instant,
            ens: io.github.hunterfenix.nimbus.core.model.EnsembleSummary?,
            forecastDays: Int = SettingsRepository.DEFAULT_FORECAST_DAYS,
        ): Selection {
            val nowcast = ForecastSelectors.nowcastSteps(f, now)
            return Selection(
                hours = ForecastSelectors.upcomingHours(f, now, 48),
                today = ForecastSelectors.today(f, now),
                currentHour = ForecastSelectors.currentHour(f, now),
                nowcast = nowcast,
                nowcastSummary = ForecastSelectors.summarizeNowcast(nowcast),
                days = ForecastSelectors.upcomingDays(f, now).take(forecastDays),
                ensembleProbability = ens?.hours?.mapNotNull { h -> h.precipitationProbability?.let { h.time to it } }?.toMap().orEmpty(),
                ensembleTemperatureRange = ens?.hours?.mapNotNull { h ->
                    val lo = h.temperatureP10
                    val hi = h.temperatureP90
                    if (lo != null && hi != null) h.time to (lo to hi) else null
                }?.toMap().orEmpty(),
                ensembleDays = ens?.days?.associateBy { it.date }.orEmpty(),
            )
        }
    }
}

/** UV di CAMS: (ora corrente, massimo di oggi nel fuso della località). */
private fun camsUv(air: io.github.hunterfenix.nimbus.core.model.AirQualityForecast?, now: java.time.Instant): Pair<Double?, Double?> {
    if (air == null) return null to null
    val current = air.hourly.lastOrNull { it.time <= now }?.uvIndex
    val today = now.atZone(air.zone).toLocalDate()
    val max = air.hourly.filter { it.time.atZone(air.zone).toLocalDate() == today }.mapNotNull { it.uvIndex }.maxOrNull()
    return current to max
}
