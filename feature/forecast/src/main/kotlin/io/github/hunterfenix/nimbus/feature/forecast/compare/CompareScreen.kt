package io.github.hunterfenix.nimbus.feature.forecast.compare

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.hunterfenix.nimbus.core.data.repository.CompareRepository
import io.github.hunterfenix.nimbus.core.data.repository.CompareState
import io.github.hunterfenix.nimbus.core.domain.models.ModelAgreement
import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.HourlyPoint
import io.github.hunterfenix.nimbus.core.model.WeatherModel
import io.github.hunterfenix.nimbus.core.ui.chart.AxisSpec
import io.github.hunterfenix.nimbus.core.ui.chart.ChartLayer
import io.github.hunterfenix.nimbus.core.ui.chart.TimeSeriesChart
import io.github.hunterfenix.nimbus.core.ui.format.WeatherFormatter
import io.github.hunterfenix.nimbus.core.ui.location.displayName
import io.github.hunterfenix.nimbus.feature.forecast.R
import io.github.hunterfenix.nimbus.feature.forecast.SectionCard
import io.github.hunterfenix.nimbus.feature.forecast.StatusLine
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import io.github.hunterfenix.nimbus.core.ui.units.rememberWeatherFormatter

class CompareViewModel(
    private val locationId: Long,
    private val repository: CompareRepository,
    private val clock: Clock,
) : ViewModel() {
    val state: StateFlow<CompareState> = repository.observe(locationId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CompareState())

    fun now(): Instant = clock.instant()

    fun refresh(force: Boolean = false) {
        viewModelScope.launch { repository.refresh(locationId, force) }
    }
}

/**
 * Colore fisso per modello (palette Okabe-Ito, pensata per essere distinguibile anche con le
 * forme più comuni di daltonismo). Fisso = lo stesso modello ha sempre lo stesso colore.
 */
internal fun modelColor(id: String): Color = when (id) {
    "meteofrance_arome_france_hd" -> Color(0xFFE69F00)
    "italia_meteo_arpae_icon_2i" -> Color(0xFF009E73)
    "dwd_icon_d2" -> Color(0xFF56B4E9)
    "dwd_icon_eu" -> Color(0xFF0072B2)
    "ecmwf_ifs" -> Color(0xFFD55E00)
    "meteofrance_arpege_europe" -> Color(0xFFCC79A7)
    else -> Color(0xFF8C8C8C)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompareScreen(locationId: Long, onBack: () -> Unit) {
    val vm: CompareViewModel = koinViewModel(key = "compare-$locationId") { parametersOf(locationId) }
    val state by vm.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(Unit) {
        vm.refresh()
        onStopOrDispose { }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.compare_title))
                        state.location?.let {
                            Text(it.displayName(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.compare_back))
                    }
                },
            )
        },
    ) { padding ->
        CompareContent(state, vm.now(), onRefresh = { vm.refresh(force = true) }, modifier = Modifier.padding(padding))
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CompareContent(state: CompareState, now: Instant, onRefresh: () -> Unit, modifier: Modifier = Modifier) {
    val fmt = rememberWeatherFormatter()
    val zone = state.zone

    PullToRefreshBox(state.isRefreshing, onRefresh, modifier.fillMaxSize()) {
        if (state.byModel.isEmpty() || zone == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (state.error == null || state.isRefreshing) CircularProgressIndicator()
                else StatusLine(null, now, state.error, ZoneId.systemDefault(), fmt)
            }
            return@PullToRefreshBox
        }
        val series = remember(state.byModel, now) { Series.of(state.models, state.byModel, now) }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { StatusLine(state.fetchedAt, now, state.error, zone, fmt) }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    state.models.forEach { m ->
                        Row {
                            Text("━ ", color = modelColor(m.id), fontWeight = FontWeight.Bold)
                            Text(m.label, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            item { AgreementCard(state.agreement, fmt) }
            item {
                CompareChart(stringResource(R.string.chart_temperature), series, zone, now, fmt, AxisSpec(minSpan = fmt.toTemperatureDelta(4.0), format = { "${it.roundToInt()}°" }), fmt::temperatureShown) { fmt.toTemperature(it.temperature) }
            }
            item {
                CompareChart(stringResource(R.string.compare_rain_cumulative), series, zone, now, fmt, AxisSpec(min = 0.0, minSpan = fmt.toPrecipitation(2.0)!!, format = fmt::axisNumber), fmt::precipitationShown, cumulative = true) { fmt.toPrecipitation(it.precipitation) }
            }
            item {
                CompareChart(stringResource(R.string.chart_wind), series, zone, now, fmt, AxisSpec(min = 0.0, minSpan = fmt.toWindSpeed(20.0)!!, format = { it.roundToInt().toString() }), fmt::windSpeedShown) { fmt.toWindSpeed(it.windSpeed) }
            }
            item {
                CompareChart(stringResource(R.string.chart_clouds), series, zone, now, fmt, AxisSpec(min = 0.0, max = 100.0, format = { "${it.roundToInt()}%" }), { fmt.percent(it) }) { it.cloudCover }
            }
            item {
                CompareChart(stringResource(R.string.chart_pressure), series, zone, now, fmt, AxisSpec(minSpan = fmt.toPressure(10.0)!!, format = fmt::pressureAxis), fmt::pressureShown) { fmt.toPressure(it.pressureMsl) }
            }
            item {
                Text(
                    stringResource(R.string.footer_attribution),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Serie allineate su un asse orario comune, da "adesso" a +5 giorni. */
private class Series(val times: List<Instant>, val models: List<WeatherModel>, val byTime: Map<String, Map<Instant, HourlyPoint>>) {
    companion object {
        fun of(models: List<WeatherModel>, byModel: Map<String, Forecast>, now: Instant): Series {
            val start = now.truncatedTo(ChronoUnit.HOURS)
            val end = start + Duration.ofHours(120)
            val times = byModel.values.flatMap { f -> f.hourly.map { it.time } }.filter { it >= start && it <= end }.distinct().sorted()
            return Series(times, models, byModel.mapValues { (_, f) -> f.hourly.associateBy { it.time } })
        }
    }
}

@Composable
private fun CompareChart(
    title: String,
    series: Series,
    zone: ZoneId,
    now: Instant,
    fmt: WeatherFormatter,
    axis: AxisSpec,
    valueFormat: (Double) -> String,
    cumulative: Boolean = false,
    /** Valore già nell'unità scelta. */
    value: (HourlyPoint) -> Double?,
) {
    val layers = series.models.map { m ->
        val raw = series.times.map { t -> series.byTime[m.id]?.get(t)?.let(value) }
        val values = if (!cumulative) raw else {
            // Pioggia cumulata da adesso: si ferma dove finisce l'orizzonte del modello.
            var sum = 0.0
            raw.map { v -> v?.let { sum += it; sum } }
        }
        ChartLayer.Line(
            values, modelColor(m.id), width = if (m.resolutionKm != null && m.resolutionKm!! <= 2.5) 2.5.dp else 1.8.dp,
            name = m.label, format = valueFormat,
        )
    }
    SectionCard(title) {
        TimeSeriesChart(
            series.times, zone, layers, left = axis, now = now, height = 180.dp,
            hourLabel = { fmt.hourShort(it, zone) },
            dayLabel = { fmt.weekdayShort(it.atZone(zone).toLocalDate()) },
            tooltipTime = { fmt.dayTime(it, zone) },
            contentDescription = stringResource(R.string.compare_chart_desc, title, series.models.size),
        )
    }
}

@Composable
private fun AgreementCard(days: List<ModelAgreement.Day>, fmt: WeatherFormatter) {
    if (days.isEmpty()) return
    SectionCard(stringResource(R.string.compare_summary)) {
        days.forEach { d ->
            val day = "${fmt.weekdayShort(d.date)} ${fmt.dayMonth(d.date)}"
            val rain = when (d.rain) {
                ModelAgreement.Rain.AllDry -> stringResource(R.string.agree_dry, d.models)
                ModelAgreement.Rain.AllWet -> stringResource(R.string.agree_wet, d.models, fmt.precipitation(d.rainMin), fmt.precipitation(d.rainMax))
                ModelAgreement.Rain.Diverge -> stringResource(R.string.diverge_rain, d.wetModels.joinToString(", "), fmt.precipitation(d.rainMax))
            }
            val temp = if (d.temperatureDiverges) {
                " " + stringResource(R.string.diverge_temp, fmt.temperature(d.maxTempMin), fmt.temperature(d.maxTempMax))
            } else {
                ""
            }
            Text(
                "$day — $rain$temp",
                style = MaterialTheme.typography.bodyMedium,
                color = if (d.rain == ModelAgreement.Rain.Diverge || d.temperatureDiverges) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
