package io.github.hunterfenix.nimbus.feature.activities

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hunterfenix.nimbus.core.domain.activities.AstroProfile
import io.github.hunterfenix.nimbus.core.domain.activities.GardenProfile
import io.github.hunterfenix.nimbus.core.domain.activities.OutdoorProfile
import io.github.hunterfenix.nimbus.core.domain.activities.SolarProfile
import io.github.hunterfenix.nimbus.core.model.PvSystem
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.ui.chart.Axis
import io.github.hunterfenix.nimbus.core.ui.chart.AxisSpec
import io.github.hunterfenix.nimbus.core.ui.chart.ChartLayer
import io.github.hunterfenix.nimbus.core.ui.chart.ChartLegend
import io.github.hunterfenix.nimbus.core.ui.chart.LegendItem
import io.github.hunterfenix.nimbus.core.ui.chart.LegendMark
import io.github.hunterfenix.nimbus.core.ui.chart.chartPalette
import io.github.hunterfenix.nimbus.core.ui.chart.TimeSeriesChart
import io.github.hunterfenix.nimbus.core.ui.format.WeatherFormatter
import io.github.hunterfenix.nimbus.core.ui.location.displayName
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import io.github.hunterfenix.nimbus.core.ui.units.rememberWeatherFormatter
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.hunterfenix.nimbus.core.ui.icons.InfoIcons
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivitiesScreen(locationId: Long, initialTab: Int, onBack: () -> Unit) {
    val vm: ActivitiesViewModel = koinViewModel(key = "activities-$locationId") { parametersOf(locationId) }
    val ui by vm.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(Unit) {
        vm.refresh()
        onStopOrDispose { }
    }
    var tab by rememberSaveable { mutableIntStateOf(initialTab.coerceIn(0, ActivityTab.entries.size - 1)) }
    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(stringResource(R.string.activities_title))
                            ui.repo?.location?.let {
                                Text(it.displayName(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.activities_back)) }
                    },
                )
                PrimaryTabRow(selectedTabIndex = tab) {
                    ActivityTab.entries.forEachIndexed { i, t ->
                        Tab(selected = tab == i, onClick = { tab = i }, text = { Text(stringResource(tabLabel(t)), maxLines = 1) })
                    }
                }
            }
        },
    ) { padding ->
        ActivitiesContent(ui, ActivityTab.entries[tab], onRefresh = { vm.refresh(force = true) }, onPv = vm::setPv, modifier = Modifier.padding(padding))
    }
}

internal fun tabLabel(t: ActivityTab) = when (t) {
    ActivityTab.Astro -> R.string.tab_astro
    ActivityTab.Outdoor -> R.string.tab_outdoor
    ActivityTab.Garden -> R.string.tab_garden
    ActivityTab.Solar -> R.string.tab_solar
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActivitiesContent(ui: ActivitiesUiState, tab: ActivityTab, onRefresh: () -> Unit, onPv: (PvSystem) -> Unit, modifier: Modifier = Modifier) {
    val fmt = rememberWeatherFormatter()
    val repo = ui.repo
    val data = repo?.data
    val reports = ui.reports
    PullToRefreshBox(repo?.refreshing == true, onRefresh, modifier.fillMaxSize()) {
        if (data == null || reports == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val err = repo?.error
                if (err == null || repo.refreshing) CircularProgressIndicator()
                else Text(errorText(err), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(32.dp))
            }
            return@PullToRefreshBox
        }
        val zone = data.zone
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
            repo.fetchedAt?.let { at ->
                item {
                    Text(
                        stringResource(R.string.updated_at, fmt.dayTime(at, zone)) + (repo.error?.let { " · " + errorText(it) } ?: ""),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (repo.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            when (tab) {
                ActivityTab.Astro -> astroItems(reports.nights, zone, fmt)
                ActivityTab.Outdoor -> outdoorItems(reports.outdoor, zone, ui.now, fmt)
                ActivityTab.Garden -> gardenItems(reports.garden, data, ui.now, fmt)
                ActivityTab.Solar -> solarItems(reports.solar, data.hours, ui.pv, zone, ui.now, fmt, onPv)
            }
            item {
                Text(
                    stringResource(R.string.activities_footer),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun errorText(e: SourceError) = when (e) {
    SourceError.Network -> stringResource(R.string.error_network)
    is SourceError.RateLimited -> stringResource(R.string.error_rate)
    else -> stringResource(R.string.error_generic)
}

@Composable
internal fun Section(title: String, icon: ImageVector? = null, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics(mergeDescendants = true) { heading() }) {
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}

@Composable
private fun KeyValue(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = valueColor)
    }
}

private fun signed(v: Double?, unit: String) = v?.let { String.format(Locale.ROOT, "%+.1f %s", it, unit) } ?: "–"

private fun hm(minutes: Long) = "%d h %02d min".format(minutes / 60, minutes % 60)

// =======================================================================================
// Astro
// =======================================================================================

private val GOOD = Color(0xFF2E9E5B)
private val WARN = Color(0xFFE69F00)
private val BAD = Color(0xFFD55E00)

private fun LazyListScope.astroItems(nights: List<AstroProfile.Night>, zone: ZoneId, fmt: WeatherFormatter) {
    if (nights.isEmpty()) {
        item { Text(stringResource(R.string.astro_no_data)) }
        return
    }
    nights.forEachIndexed { i, n -> item(key = "night-${n.astro.nightOf}") { NightCard(n, i == 0, zone, fmt) } }
    item {
        Section(stringResource(R.string.astro_howto_title)) {
            Text(stringResource(R.string.astro_howto), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun NightCard(n: AstroProfile.Night, first: Boolean, zone: ZoneId, fmt: WeatherFormatter) {
    var expanded by rememberSaveable(n.astro.nightOf.toString()) { mutableStateOf(first) }
    val a = n.astro
    val title = if (first) stringResource(R.string.astro_tonight) else "${fmt.weekdayShort(a.nightOf)} ${fmt.dayMonth(a.nightOf)}"
    Section(title) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val score = n.score
            val (label, color) = when {
                score == null -> stringResource(R.string.astro_unknown) to MaterialTheme.colorScheme.onSurfaceVariant
                n.good -> stringResource(R.string.astro_good) to GOOD
                score >= 40 -> stringResource(R.string.astro_meh) to WARN
                else -> stringResource(R.string.astro_bad) to BAD
            }
            Text(label, style = MaterialTheme.typography.headlineSmall, color = color, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            n.score?.let { Text("$it/100", style = MaterialTheme.typography.titleLarge, color = color) }
        }
        if (n.issues.isNotEmpty()) {
            Text(n.issues.map { stringResource(issueLabel(it)) }.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary)
        }
        KeyValue(stringResource(R.string.astro_dark), "${fmt.time(a.dark.start, zone)}–${fmt.time(a.dark.end, zone)} (${hm(a.darkMinutes)})")
        KeyValue(stringResource(R.string.astro_sun), "↓ ${fmt.time(a.sunset, zone)}  ↑ ${fmt.time(a.sunrise, zone)}")
        val phase = stringResource(if (a.moonWaxing) R.string.moon_waxing else R.string.moon_waning)
        KeyValue(stringResource(R.string.astro_moon), "${(a.moonIllumination * 100).roundToInt()}% $phase · ↑ ${fmt.time(a.moonrise, zone)} ↓ ${fmt.time(a.moonset, zone)}")
        a.bestMoonFree?.let {
            KeyValue(stringResource(R.string.astro_moon_free), "${fmt.time(it.start, zone)}–${fmt.time(it.end, zone)} (${hm(it.minutes)})")
        }
        KeyValue(stringResource(R.string.astro_clouds_mean), n.meanEffectiveCloud?.let { "${(it * 100).roundToInt()}%" } ?: "–")
        TextButton(onClick = { expanded = !expanded }) {
            Text(stringResource(if (expanded) R.string.astro_hide_hours else R.string.astro_show_hours))
        }
        if (expanded) NightTable(n.hours, zone, fmt)
    }
}

@Composable
private fun NightTable(hours: List<AstroProfile.Hour>, zone: ZoneId, fmt: WeatherFormatter) {
    val style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    val head = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    @Composable
    fun RowScopeCells(cells: List<Pair<String, Color?>>, s: androidx.compose.ui.text.TextStyle) {
        Row(Modifier.fillMaxWidth()) {
            cells.forEachIndexed { i, (text, color) ->
                Text(text, style = s, color = color ?: s.color, modifier = Modifier.weight(if (i == 0) 1.2f else 1f), maxLines = 1)
            }
        }
    }
    RowScopeCells(
        listOf(
            stringResource(R.string.col_hour), stringResource(R.string.col_low), stringResource(R.string.col_mid),
            stringResource(R.string.col_high), stringResource(R.string.col_rh), stringResource(R.string.col_dew),
            stringResource(R.string.col_wind), stringResource(R.string.col_moon),
        ).map { it to null },
        head,
    )
    HorizontalDivider()
    fun cloudColor(v: Double?) = when {
        v == null -> null
        v >= 60 -> BAD
        v >= 25 -> WARN
        else -> null
    }
    hours.forEach { h ->
        RowScopeCells(
            listOf(
                fmt.hourShort(h.time, zone) to null,
                pct(h.cloudLow) to cloudColor(h.cloudLow),
                pct(h.cloudMid) to cloudColor(h.cloudMid),
                pct(h.cloudHigh) to cloudColor(h.cloudHigh),
                pct(h.humidity) to (if ((h.humidity ?: 0.0) >= 92) WARN else null),
                (h.dewSpread?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "–") to (if (h.condensation) WARN else null),
                (h.wind?.roundToInt()?.toString() ?: "–") to (if ((h.wind ?: 0.0) > 15) WARN else null),
                "${h.moonAltitude.roundToInt()}°" to (if (h.moonAltitude > 0) WARN else null),
            ),
            style,
        )
    }
    Text(stringResource(R.string.astro_table_legend), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun pct(v: Double?) = v?.roundToInt()?.toString() ?: "–"

private fun issueLabel(i: AstroProfile.Issue) = when (i) {
    AstroProfile.Issue.Clouds -> R.string.issue_clouds
    AstroProfile.Issue.Rain -> R.string.issue_rain
    AstroProfile.Issue.Moon -> R.string.issue_moon
    AstroProfile.Issue.Wind -> R.string.issue_wind
    AstroProfile.Issue.Condensation -> R.string.issue_condensation
    AstroProfile.Issue.ShortNight -> R.string.issue_short
    AstroProfile.Issue.NoData -> R.string.issue_nodata
}

// =======================================================================================
// Pesca e caccia
// =======================================================================================

internal fun tendencyLabel(t: OutdoorProfile.Tendency?) = when (t) {
    OutdoorProfile.Tendency.RisingFast -> R.string.tend_rising_fast
    OutdoorProfile.Tendency.Rising -> R.string.tend_rising
    OutdoorProfile.Tendency.Steady -> R.string.tend_steady
    OutdoorProfile.Tendency.Falling -> R.string.tend_falling
    OutdoorProfile.Tendency.FallingFast -> R.string.tend_falling_fast
    null -> R.string.tend_unknown
}

private fun LazyListScope.outdoorItems(r: OutdoorProfile.Report, zone: ZoneId, now: Instant, fmt: WeatherFormatter) {
    item {
        Section(stringResource(R.string.outdoor_pressure)) {
            Text(fmt.pressure(r.pressureNow), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(tendencyLabel(r.tendencyPast)), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            KeyValue(stringResource(R.string.outdoor_past3), fmt.pressureChange(r.change3hPast))
            KeyValue(stringResource(R.string.outdoor_past6), fmt.pressureChange(r.change6hPast))
            KeyValue(stringResource(R.string.outdoor_next6), fmt.pressureChange(r.change6hNext) + " · " + stringResource(tendencyLabel(r.tendencyNext)))
            val w = r.window
            if (w.size > 2) {
                TimeSeriesChart(
                    w.map { it.time }, zone,
                    listOf(
                        ChartLayer.Line(
                            w.map { fmt.toPressure(it.pressureMsl) }, chartPalette().series1,
                            name = stringResource(R.string.chart_value_pressure), format = fmt::pressureShown,
                        ),
                    ),
                    tooltipTime = { fmt.dayTime(it, zone) },
                    left = AxisSpec(minSpan = fmt.toPressure(8.0)!!, format = fmt::pressureAxis),
                    now = now, height = 150.dp,
                    hourLabel = { fmt.hourShort(it, zone) }, dayLabel = { fmt.weekdayShort(it.atZone(zone).toLocalDate()) },
                    contentDescription = stringResource(R.string.outdoor_pressure_chart),
                )
            }
            Text(stringResource(R.string.outdoor_pressure_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    item {
        Section(stringResource(R.string.outdoor_wind)) {
            KeyValue(stringResource(R.string.outdoor_wind_now), "${fmt.windSpeed(r.windNow)} · ${stringResource(R.string.outdoor_gusts)} ${fmt.windSpeed(r.gustNow)}")
            KeyValue(stringResource(R.string.outdoor_gust_max12), fmt.windSpeed(r.maxGustNext12h), if ((r.maxGustNext12h ?: 0.0) >= 50) BAD else MaterialTheme.colorScheme.onSurface)
            val next = r.window.filter { it.time >= now }.take(24)
            if (next.size > 2) {
                val palette = chartPalette()
                TimeSeriesChart(
                    next.map { it.time }, zone,
                    listOf(
                        ChartLayer.Line(
                            next.map { fmt.toWindSpeed(it.windSpeed) }, palette.series1,
                            name = stringResource(R.string.outdoor_legend_wind), format = fmt::windSpeedShown,
                        ),
                        ChartLayer.Line(
                            next.map { fmt.toWindSpeed(it.windGusts) }, palette.series2, dashed = true,
                            name = stringResource(R.string.outdoor_gusts), format = fmt::windSpeedShown,
                        ),
                        ChartLayer.Arrows(next.map { it.windDirection }, MaterialTheme.colorScheme.onSurfaceVariant),
                    ),
                    left = AxisSpec(min = 0.0, minSpan = fmt.toWindSpeed(20.0)!!, format = { it.roundToInt().toString() }),
                    height = 150.dp,
                    hourLabel = { fmt.hourShort(it, zone) }, dayLabel = { fmt.weekdayShort(it.atZone(zone).toLocalDate()) },
                    tooltipTime = { fmt.dayTime(it, zone) },
                    contentDescription = stringResource(R.string.outdoor_wind_chart),
                )
                ChartLegend(
                    LegendItem(palette.series1, stringResource(R.string.outdoor_legend_wind)),
                    LegendItem(palette.series2, stringResource(R.string.outdoor_gusts), LegendMark.Dashed),
                )
            }
        }
    }
    item {
        Section(stringResource(R.string.outdoor_sun_rain)) {
            KeyValue(stringResource(R.string.outdoor_sunrise), fmt.time(r.sunrise, zone))
            KeyValue(stringResource(R.string.outdoor_sunset), fmt.time(r.sunset, zone))
            r.goldenMorning?.let { KeyValue(stringResource(R.string.outdoor_active_morning), "${fmt.time(it.first, zone)}–${fmt.time(it.second, zone)}") }
            r.goldenEvening?.let { KeyValue(stringResource(R.string.outdoor_active_evening), "${fmt.time(it.first, zone)}–${fmt.time(it.second, zone)}") }
            KeyValue(stringResource(R.string.outdoor_rain12), fmt.precipitation(r.rainNext12h))
        }
    }
}

// =======================================================================================
// Orto
// =======================================================================================

private fun LazyListScope.gardenItems(r: GardenProfile.Report, data: io.github.hunterfenix.nimbus.core.model.ActivityData, now: Instant, fmt: WeatherFormatter) {
    item {
        Section(stringResource(R.string.garden_frost)) {
            val risky = r.nights.filter { it.risk != GardenProfile.FrostRisk.None }
            if (risky.isEmpty()) Text(stringResource(R.string.garden_no_frost), color = GOOD)
            r.nights.forEach { n ->
                val (label, color) = when (n.risk) {
                    GardenProfile.FrostRisk.Frost -> stringResource(R.string.frost_yes) to BAD
                    GardenProfile.FrostRisk.Possible -> stringResource(R.string.frost_possible) to WARN
                    GardenProfile.FrostRisk.None -> "" to MaterialTheme.colorScheme.onSurface
                }
                KeyValue("${fmt.weekdayShort(n.date)} ${fmt.dayMonth(n.date)}", "${fmt.temperature(n.minTemperature)}  $label".trimEnd(), color)
            }
            Text(stringResource(R.string.garden_frost_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    item {
        Section(stringResource(R.string.garden_water)) {
            KeyValue(stringResource(R.string.garden_rain_past), fmt.precipitation(r.rainPast7))
            KeyValue(stringResource(R.string.garden_et0_past), fmt.precipitation(r.et0Past7))
            KeyValue(stringResource(R.string.garden_rain_next), fmt.precipitation(r.rainNext7))
            KeyValue(stringResource(R.string.garden_et0_next), fmt.precipitation(r.et0Next7))
            val b = r.balanceNext7
            KeyValue(stringResource(R.string.garden_balance), signed(b, "mm"), if ((b ?: 0.0) < -5) WARN else MaterialTheme.colorScheme.onSurface)
            val advice = when {
                b == null -> null
                b < -10 -> R.string.garden_advice_water
                b < -3 -> R.string.garden_advice_maybe
                else -> R.string.garden_advice_ok
            }
            advice?.let { Text(stringResource(it), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
            Text(stringResource(R.string.garden_et0_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    item {
        Section(stringResource(R.string.garden_days)) {
            val today = now.atZone(data.zone).toLocalDate()
            val style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            Row(Modifier.fillMaxWidth()) {
                listOf(R.string.col_day, R.string.col_min, R.string.col_rain, R.string.col_et0).forEachIndexed { i, s ->
                    Text(stringResource(s), style = style, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(if (i == 0) 2f else 1f))
                }
            }
            HorizontalDivider()
            data.days.forEach { d ->
                val past = d.date < today
                val c = if (past) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                Row(Modifier.fillMaxWidth()) {
                    Text("${fmt.weekdayShort(d.date)} ${fmt.dayMonth(d.date)}", style = style, color = c, modifier = Modifier.weight(2f), fontWeight = if (d.date == today) FontWeight.Bold else null)
                    Text(fmt.temperature(d.temperatureMin), style = style, color = c, modifier = Modifier.weight(1f))
                    Text(d.precipitationSum?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "–", style = style, color = c, modifier = Modifier.weight(1f))
                    Text(d.et0?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "–", style = style, color = c, modifier = Modifier.weight(1f))
                }
            }
            Text(stringResource(R.string.garden_past_note), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// =======================================================================================
// Fotovoltaico
// =======================================================================================

private fun LazyListScope.solarItems(
    r: SolarProfile.Report,
    hours: List<io.github.hunterfenix.nimbus.core.model.ActivityHour>,
    pv: PvSystem,
    zone: ZoneId,
    now: Instant,
    fmt: WeatherFormatter,
    onPv: (PvSystem) -> Unit,
) {
    val today = now.atZone(zone).toLocalDate()
    item {
        Section(stringResource(R.string.solar_production)) {
            val todayDay = r.days.firstOrNull { it.date == today }
            val tomorrow = r.days.firstOrNull { it.date == today.plusDays(1) }
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Column {
                    Text(stringResource(R.string.solar_today), style = MaterialTheme.typography.labelMedium)
                    Text(kwh(todayDay?.kWh), style = MaterialTheme.typography.headlineMedium)
                }
                Column {
                    Text(stringResource(R.string.solar_tomorrow), style = MaterialTheme.typography.labelMedium)
                    Text(kwh(tomorrow?.kWh), style = MaterialTheme.typography.headlineMedium)
                }
            }
            val todayHours = hours.filter { it.time.minusSeconds(1).atZone(zone).toLocalDate() == today }
            if (todayHours.size > 2) {
                val palette = chartPalette()
                TimeSeriesChart(
                    todayHours.map { it.time }, zone,
                    listOf(
                        ChartLayer.Bars(
                            todayHours.map { h -> h.gti?.let { SolarProfile.power(it, h.temperature, pv) } }, palette.series1.copy(alpha = 0.75f),
                            name = stringResource(R.string.chart_value_power), format = { String.format(Locale.ROOT, "%.2f kW", it) },
                        ),
                        ChartLayer.Line(
                            todayHours.map { it.ghi }, palette.series2, dashed = true, axis = Axis.Right,
                            name = "GHI", format = { it.roundToInt().toString() + " W/m²" },
                        ),
                        ChartLayer.Line(
                            todayHours.map { it.dni }, palette.series3, axis = Axis.Right,
                            name = "DNI", format = { it.roundToInt().toString() + " W/m²" },
                        ),
                    ),
                    left = AxisSpec(min = 0.0, minSpan = pv.peakKw / 2, format = { String.format(Locale.ROOT, "%.1f", it) }),
                    right = AxisSpec(min = 0.0, minSpan = 400.0, format = { it.roundToInt().toString() }),
                    now = now, height = 170.dp,
                    hourLabel = { fmt.hourShort(it, zone) }, dayLabel = { "" }, tooltipTime = { fmt.hour(it, zone) },
                    contentDescription = stringResource(R.string.solar_chart),
                )
                ChartLegend(
                    LegendItem(palette.series1, stringResource(R.string.solar_legend_power), LegendMark.Block),
                    LegendItem(palette.series2, stringResource(R.string.solar_legend_ghi), LegendMark.Dashed),
                    LegendItem(palette.series3, stringResource(R.string.solar_legend_dni)),
                )
            }
        }
    }
    item {
        Section(stringResource(R.string.solar_days)) {
            val max = r.days.maxOfOrNull { it.kWh }?.takeIf { it > 0 } ?: 1.0
            r.days.forEach { d ->
                val c = if (d.past) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "${fmt.weekdayShort(d.date)} ${fmt.dayMonth(d.date)}", style = MaterialTheme.typography.bodySmall, color = c,
                        fontWeight = if (d.date == today) FontWeight.Bold else null, modifier = Modifier.width(84.dp),
                    )
                    LinearProgressIndicator(
                        progress = { (d.kWh / max).toFloat() },
                        color = if (d.past) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f).height(8.dp),
                        gapSize = 0.dp, drawStopIndicator = {},
                    )
                    Text(kwh(d.kWh), style = MaterialTheme.typography.bodySmall, color = c, modifier = Modifier.width(72.dp).padding(start = 8.dp))
                }
            }
            Text(stringResource(R.string.solar_past_note), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    item { PvSettingsCard(pv, onPv) }
}

private fun kwh(v: Double?) = v?.let { String.format(Locale.ROOT, "%.1f kWh", it) } ?: "–"

@Composable
private fun PvSettingsCard(pv: PvSystem, onPv: (PvSystem) -> Unit) {
    // Valori locali mentre si trascina; il ViewModel salva (e riscarica, se cambia il piano) 0,7 s dopo l'ultimo movimento.
    var kw by remember(pv.peakKw) { mutableFloatStateOf(pv.peakKw.toFloat()) }
    var tilt by remember(pv.tiltDeg) { mutableFloatStateOf(pv.tiltDeg.toFloat()) }
    var az by remember(pv.azimuthDeg) { mutableFloatStateOf(pv.azimuthDeg.toFloat()) }
    var loss by remember(pv.systemLoss) { mutableFloatStateOf(pv.systemLoss.toFloat()) }
    fun commit() = onPv(PvSystem(kw.toDouble(), tilt.toDouble(), az.toDouble(), loss.toDouble()))
    Section(stringResource(R.string.solar_settings)) {
        Text(String.format(Locale.ROOT, "%s: %.1f kWp", stringResource(R.string.solar_kwp), kw), style = MaterialTheme.typography.bodyMedium)
        PvSlider(kw, { kw = (it * 2).roundToInt() / 2f }, 0.5f..20f, steps = 38, onDone = ::commit)
        Text("${stringResource(R.string.solar_tilt)}: ${tilt.roundToInt()}°", style = MaterialTheme.typography.bodyMedium)
        PvSlider(tilt, { tilt = (it / 5).roundToInt() * 5f }, 0f..90f, steps = 17, onDone = ::commit)
        Text("${stringResource(R.string.solar_azimuth)}: ${az.roundToInt()}° (${stringResource(azimuthLabel(az))})", style = MaterialTheme.typography.bodyMedium)
        PvSlider(az, { az = (it / 5).roundToInt() * 5f }, -180f..180f, steps = 71, onDone = ::commit)
        Text("${stringResource(R.string.solar_loss)}: ${(loss * 100).roundToInt()}%", style = MaterialTheme.typography.bodyMedium)
        PvSlider(loss, { loss = (it * 100).roundToInt() / 100f }, 0f..0.4f, steps = 39, onDone = ::commit)
        Text(stringResource(R.string.solar_model_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun azimuthLabel(az: Float) = when {
    abs(az) <= 22.5f -> R.string.dir_s
    az in 22.5f..67.5f -> R.string.dir_sw
    az in 67.5f..112.5f -> R.string.dir_w
    az in 112.5f..157.5f -> R.string.dir_nw
    az in -67.5f..-22.5f -> R.string.dir_se
    az in -112.5f..-67.5f -> R.string.dir_e
    az in -157.5f..-112.5f -> R.string.dir_ne
    else -> R.string.dir_n
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PvSlider(value: Float, onValueChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float>, steps: Int, onDone: () -> Unit) {
    val state = remember(range, steps) { androidx.compose.material3.SliderState(value, steps, range) }
    androidx.compose.runtime.SideEffect { if (state.value != value) state.value = value }
    androidx.compose.material3.Slider(
        state = state,
        onValueChange = { v -> state.value = v; onValueChange(v); onDone() }, // salvataggio con debounce nel ViewModel
    )
}
