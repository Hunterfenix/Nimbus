package io.github.hunterfenix.nimbus.feature.forecast

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hunterfenix.nimbus.core.model.EnsembleSummary
import io.github.hunterfenix.nimbus.core.model.HourlyPoint
import io.github.hunterfenix.nimbus.core.ui.chart.Axis
import io.github.hunterfenix.nimbus.core.ui.chart.AxisSpec
import io.github.hunterfenix.nimbus.core.ui.chart.ChartLayer
import io.github.hunterfenix.nimbus.core.ui.chart.TimeSeriesChart
import io.github.hunterfenix.nimbus.core.ui.format.WeatherFormatter
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

internal val ChartRain = Color(0xFF3D8BE0)
private val CloudLow = Color(0xFF5F6B76)
private val CloudMid = Color(0xFF8E9BA6)
private val CloudHigh = Color(0xFFC3CDD5)

private enum class ChartTab(val label: Int) {
    Temperature(R.string.chart_temperature),
    Precipitation(R.string.chart_precipitation),
    Wind(R.string.chart_wind),
    Clouds(R.string.chart_clouds),
    Pressure(R.string.chart_pressure),
    Humidity(R.string.chart_humidity),
}

private fun axisNumber(v: Double): String =
    if (v % 1.0 == 0.0) v.roundToInt().toString() else String.format(Locale.getDefault(), "%.1f", v)

/**
 * Grafici delle prossime 48 h, uno alla volta (schede): un solo Canvas attivo invece di sei,
 * e una pagina più corta da scorrere.
 */
@Composable
internal fun ChartsCard(hours: List<HourlyPoint>, ensemble: EnsembleSummary?, zone: ZoneId, now: Instant, fmt: WeatherFormatter) {
    if (hours.size < 2) return
    var tab by rememberSaveable { mutableStateOf(ChartTab.Temperature) }
    val times = hours.map { it.time }
    val night = hours.map { !it.isDay }
    val ens = ensemble?.hours?.associateBy { it.time }
    val colors = MaterialTheme.colorScheme

    SectionCard(stringResource(R.string.section_charts)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChartTab.entries.forEach { t ->
                FilterChip(selected = tab == t, onClick = { tab = t }, label = { Text(stringResource(t.label)) })
            }
        }
        val hourLabel = { t: Instant -> fmt.hourShort(t, zone) }
        val dayLabel = { t: Instant -> fmt.weekdayShort(t.atZone(zone).toLocalDate()) }

        when (tab) {
            ChartTab.Temperature -> {
                val temps = hours.map { it.temperature }
                val low = times.map { ens?.get(it)?.temperatureP10 }
                val high = times.map { ens?.get(it)?.temperatureP90 }
                TimeSeriesChart(
                    times, zone,
                    layers = listOf(
                        ChartLayer.Band(low, high, colors.primary.copy(alpha = 0.18f)),
                        ChartLayer.Line(temps, colors.primary),
                    ),
                    left = AxisSpec(minSpan = 4.0, format = { "${axisNumber(it)}°" }),
                    isNight = night, now = now, hourLabel = hourLabel, dayLabel = dayLabel,
                    contentDescription = stringResource(
                        R.string.chart_temperature_desc,
                        fmt.temperature(temps.filterNotNull().minOrNull()), fmt.temperature(temps.filterNotNull().maxOrNull()),
                    ),
                )
                Legend(
                    colors.primary to stringResource(R.string.legend_model),
                    colors.primary.copy(alpha = 0.35f) to if (ensemble != null) stringResource(R.string.legend_band) else stringResource(R.string.ensemble_pending),
                )
            }
            ChartTab.Precipitation -> {
                val mm = hours.map { it.precipitation }
                // Probabilità dai membri dell'ensemble; se manca, quella fornita dal modello.
                val prob = hours.map { h -> ens?.get(h.time)?.precipitationProbability ?: h.precipitationProbability }
                TimeSeriesChart(
                    times, zone,
                    layers = listOf(
                        ChartLayer.Bars(mm, ChartRain),
                        ChartLayer.Line(prob, colors.tertiary, width = 1.5.dp, dashed = true, axis = Axis.Right),
                    ),
                    left = AxisSpec(min = 0.0, minSpan = 2.0, format = { axisNumber(it) }),
                    right = AxisSpec(min = 0.0, max = 100.0, format = { "${it.roundToInt()}%" }),
                    isNight = night, now = now, hourLabel = hourLabel, dayLabel = dayLabel,
                    contentDescription = stringResource(R.string.chart_precip_desc, fmt.precipitation(mm.filterNotNull().sum())),
                )
                Legend(ChartRain to stringResource(R.string.legend_mm), colors.tertiary to stringResource(R.string.legend_probability))
            }
            ChartTab.Wind -> {
                val speed = hours.map { it.windSpeed }
                val gusts = hours.map { it.windGusts }
                TimeSeriesChart(
                    times, zone,
                    layers = listOf(
                        ChartLayer.Line(gusts, colors.tertiary, width = 1.5.dp, dashed = true),
                        ChartLayer.Line(speed, colors.primary),
                        ChartLayer.Arrows(hours.map { it.windDirection }, colors.onSurfaceVariant),
                    ),
                    left = AxisSpec(min = 0.0, minSpan = 20.0, format = { axisNumber(it) }),
                    isNight = night, now = now, hourLabel = hourLabel, dayLabel = dayLabel,
                    contentDescription = stringResource(R.string.chart_wind_desc, fmt.windSpeed(gusts.filterNotNull().maxOrNull())),
                )
                Legend(colors.primary to stringResource(R.string.legend_wind), colors.tertiary to stringResource(R.string.legend_gusts))
            }
            ChartTab.Clouds -> {
                TimeSeriesChart(
                    times, zone,
                    layers = listOf(
                        ChartLayer.Line(hours.map { it.cloudCoverHigh }, CloudHigh),
                        ChartLayer.Line(hours.map { it.cloudCoverMid }, CloudMid),
                        ChartLayer.Line(hours.map { it.cloudCoverLow }, CloudLow, width = 2.5.dp),
                    ),
                    left = AxisSpec(min = 0.0, max = 100.0, format = { "${it.roundToInt()}%" }),
                    isNight = night, now = now, hourLabel = hourLabel, dayLabel = dayLabel,
                    contentDescription = stringResource(R.string.chart_clouds_desc),
                )
                Legend(
                    CloudLow to stringResource(R.string.legend_low),
                    CloudMid to stringResource(R.string.legend_mid),
                    CloudHigh to stringResource(R.string.legend_high),
                )
            }
            ChartTab.Pressure -> {
                val p = hours.map { it.pressureMsl }
                TimeSeriesChart(
                    times, zone,
                    layers = listOf(ChartLayer.Line(p, colors.primary)),
                    left = AxisSpec(minSpan = 10.0, format = { axisNumber(it) }),
                    isNight = night, now = now, hourLabel = hourLabel, dayLabel = dayLabel,
                    contentDescription = stringResource(R.string.chart_pressure_desc, fmt.pressure(p.firstOrNull()), fmt.pressure(p.lastOrNull())),
                )
            }
            ChartTab.Humidity -> {
                TimeSeriesChart(
                    times, zone,
                    layers = listOf(
                        ChartLayer.Line(hours.map { it.temperature }, colors.primary, width = 1.5.dp),
                        ChartLayer.Line(hours.map { it.dewPoint }, colors.tertiary),
                        ChartLayer.Line(hours.map { it.relativeHumidity }, ChartRain, width = 1.5.dp, dashed = true, axis = Axis.Right),
                    ),
                    left = AxisSpec(minSpan = 4.0, format = { "${axisNumber(it)}°" }),
                    right = AxisSpec(min = 0.0, max = 100.0, format = { "${it.roundToInt()}%" }),
                    isNight = night, now = now, hourLabel = hourLabel, dayLabel = dayLabel,
                    contentDescription = stringResource(R.string.chart_humidity_desc),
                )
                Legend(
                    colors.primary to stringResource(R.string.legend_temperature),
                    colors.tertiary to stringResource(R.string.legend_dew_point),
                    ChartRain to stringResource(R.string.legend_humidity),
                )
            }
        }
    }
}

@Composable
internal fun Legend(vararg items: Pair<Color, String>) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items.forEach { (c, label) ->
            Row {
                Text("■ ", color = c, style = MaterialTheme.typography.labelSmall)
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
