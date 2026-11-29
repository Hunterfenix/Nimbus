package io.github.hunterfenix.nimbus.feature.forecast

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import io.github.hunterfenix.nimbus.core.domain.units.UnitConverter
import io.github.hunterfenix.nimbus.core.model.EnsembleSummary
import io.github.hunterfenix.nimbus.core.model.HourlyPoint
import io.github.hunterfenix.nimbus.core.ui.chart.Axis
import io.github.hunterfenix.nimbus.core.ui.chart.AxisSpec
import io.github.hunterfenix.nimbus.core.ui.chart.ChartLayer
import io.github.hunterfenix.nimbus.core.ui.chart.ChartLegend
import io.github.hunterfenix.nimbus.core.ui.chart.LegendItem
import io.github.hunterfenix.nimbus.core.ui.chart.LegendMark
import io.github.hunterfenix.nimbus.core.ui.chart.chartPalette
import io.github.hunterfenix.nimbus.core.ui.chart.TimeSeriesChart
import io.github.hunterfenix.nimbus.core.ui.format.WeatherFormatter
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt
import io.github.hunterfenix.nimbus.core.ui.R as UiR
import io.github.hunterfenix.nimbus.core.ui.icons.InfoIcons

private enum class ChartTab(val label: Int) {
    Temperature(R.string.chart_temperature),
    Precipitation(R.string.chart_precipitation),
    Wind(R.string.chart_wind),
    Clouds(R.string.chart_clouds),
    Pressure(R.string.chart_pressure),
    Humidity(R.string.chart_humidity),
}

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
    // Colori fissi, non quelli del tema dinamico: vedi ChartPalette.
    val palette = chartPalette()

    SectionCard(stringResource(R.string.section_charts), InfoIcons.Charts) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChartTab.entries.forEach { t ->
                FilterChip(selected = tab == t, onClick = { tab = t }, label = { Text(stringResource(t.label)) })
            }
        }
        val hourLabel = { t: Instant -> fmt.hourShort(t, zone) }
        val dayLabel = { t: Instant -> fmt.weekdayShort(t.atZone(zone).toLocalDate()) }
        val tooltipTime = { t: Instant -> fmt.dayTime(t, zone) }
        val compass = stringArrayResource(UiR.array.compass_16)

        when (tab) {
            ChartTab.Temperature -> {
                val temps = hours.map { fmt.toTemperature(it.temperature) }
                val low = times.map { fmt.toTemperature(ens?.get(it)?.temperatureP10) }
                val high = times.map { fmt.toTemperature(ens?.get(it)?.temperatureP90) }
                TimeSeriesChart(
                    times, zone,
                    layers = listOf(
                        ChartLayer.Band(
                            low, high, palette.series1.copy(alpha = 0.22f),
                            name = stringResource(R.string.tooltip_range), format = fmt::temperatureShown,
                        ),
                        ChartLayer.Line(
                            temps, palette.series1,
                            name = stringResource(R.string.legend_temperature), format = fmt::temperatureShown,
                        ),
                    ),
                    left = AxisSpec(minSpan = fmt.toTemperatureDelta(4.0), format = { "${fmt.axisNumber(it)}°" }),
                    isNight = night, now = now, hourLabel = hourLabel, dayLabel = dayLabel, tooltipTime = tooltipTime,
                    contentDescription = stringResource(
                        R.string.chart_temperature_desc,
                        temps.filterNotNull().minOrNull()?.let(fmt::temperatureShown).orEmpty(),
                        temps.filterNotNull().maxOrNull()?.let(fmt::temperatureShown).orEmpty(),
                    ),
                )
            }
            ChartTab.Precipitation -> {
                val mm = hours.map { fmt.toPrecipitation(it.precipitation) }
                // Probabilità dai membri dell'ensemble; se manca, quella fornita dal modello.
                val prob = hours.map { h -> ens?.get(h.time)?.precipitationProbability ?: h.precipitationProbability }
                TimeSeriesChart(
                    times, zone,
                    layers = listOf(
                        ChartLayer.Bars(
                            mm, palette.series1,
                            name = stringResource(R.string.tooltip_precipitation), format = fmt::precipitationShown,
                        ),
                        ChartLayer.Line(
                            prob, palette.series2, dashed = true, axis = Axis.Right,
                            name = stringResource(R.string.legend_probability), format = { fmt.percent(it) },
                        ),
                    ),
                    left = AxisSpec(min = 0.0, minSpan = fmt.toPrecipitation(2.0)!!, format = { fmt.axisNumber(it) }),
                    right = AxisSpec(min = 0.0, max = 100.0, format = { "${it.roundToInt()}%" }),
                    isNight = night, now = now, hourLabel = hourLabel, dayLabel = dayLabel, tooltipTime = tooltipTime,
                    contentDescription = stringResource(R.string.chart_precip_desc, fmt.precipitationShown(mm.filterNotNull().sum())),
                )
            }
            ChartTab.Wind -> {
                val speed = hours.map { fmt.toWindSpeed(it.windSpeed) }
                val gusts = hours.map { fmt.toWindSpeed(it.windGusts) }
                TimeSeriesChart(
                    times, zone,
                    layers = listOf(
                        ChartLayer.Line(
                            speed, palette.series1,
                            name = stringResource(R.string.legend_wind), format = fmt::windSpeedShown,
                        ),
                        ChartLayer.Line(
                            gusts, palette.series2, dashed = true,
                            name = stringResource(R.string.legend_gusts), format = fmt::windSpeedShown,
                        ),
                        ChartLayer.Arrows(
                            hours.map { it.windDirection }, MaterialTheme.colorScheme.onSurfaceVariant,
                            name = stringResource(R.string.tooltip_direction),
                            format = { compass[UnitConverter.compassSector(it)] },
                        ),
                    ),
                    left = AxisSpec(min = 0.0, minSpan = fmt.toWindSpeed(20.0)!!, format = { fmt.axisNumber(it) }),
                    isNight = night, now = now, hourLabel = hourLabel, dayLabel = dayLabel, tooltipTime = tooltipTime,
                    contentDescription = stringResource(R.string.chart_wind_desc, gusts.filterNotNull().maxOrNull()?.let(fmt::windSpeedShown).orEmpty()),
                )
            }
            ChartTab.Clouds -> {
                TimeSeriesChart(
                    times, zone,
                    layers = listOf(
                        ChartLayer.Line(
                            hours.map { it.cloudCoverLow }, palette.series1, width = 2.5.dp,
                            name = stringResource(R.string.legend_low), format = { fmt.percent(it) },
                        ),
                        ChartLayer.Line(
                            hours.map { it.cloudCoverMid }, palette.series2, dashed = true,
                            name = stringResource(R.string.legend_mid), format = { fmt.percent(it) },
                        ),
                        ChartLayer.Line(
                            hours.map { it.cloudCoverHigh }, palette.series3, dotted = true,
                            name = stringResource(R.string.legend_high), format = { fmt.percent(it) },
                        ),
                    ),
                    left = AxisSpec(min = 0.0, max = 100.0, format = { "${it.roundToInt()}%" }),
                    isNight = night, now = now, hourLabel = hourLabel, dayLabel = dayLabel, tooltipTime = tooltipTime,
                    contentDescription = stringResource(R.string.chart_clouds_desc),
                )
            }
            ChartTab.Pressure -> {
                val p = hours.map { fmt.toPressure(it.pressureMsl) }
                TimeSeriesChart(
                    times, zone,
                    layers = listOf(
                        ChartLayer.Line(p, palette.series1, name = stringResource(R.string.tooltip_pressure), format = fmt::pressureShown),
                    ),
                    left = AxisSpec(minSpan = fmt.toPressure(10.0)!!, format = fmt::pressureAxis),
                    isNight = night, now = now, hourLabel = hourLabel, dayLabel = dayLabel, tooltipTime = tooltipTime,
                    contentDescription = stringResource(R.string.chart_pressure_desc, p.firstOrNull()?.let(fmt::pressureShown).orEmpty(), p.lastOrNull()?.let(fmt::pressureShown).orEmpty()),
                )
            }
            ChartTab.Humidity -> {
                TimeSeriesChart(
                    times, zone,
                    layers = listOf(
                        ChartLayer.Line(
                            hours.map { fmt.toTemperature(it.temperature) }, palette.series1,
                            name = stringResource(R.string.legend_temperature), format = fmt::temperatureShown,
                        ),
                        ChartLayer.Line(
                            hours.map { fmt.toTemperature(it.dewPoint) }, palette.series2, dotted = true,
                            name = stringResource(R.string.legend_dew_point), format = fmt::temperatureShown,
                        ),
                        ChartLayer.Line(
                            hours.map { it.relativeHumidity }, palette.series3, dashed = true, axis = Axis.Right,
                            name = stringResource(R.string.legend_humidity), format = { fmt.percent(it) },
                        ),
                    ),
                    left = AxisSpec(minSpan = fmt.toTemperatureDelta(4.0), format = { "${fmt.axisNumber(it)}°" }),
                    right = AxisSpec(min = 0.0, max = 100.0, format = { "${it.roundToInt()}%" }),
                    isNight = night, now = now, hourLabel = hourLabel, dayLabel = dayLabel, tooltipTime = tooltipTime,
                    contentDescription = stringResource(R.string.chart_humidity_desc),
                )
            }
        }

        // Le legende di TUTTE le schede, sovrapposte; si vede solo quella attiva. Così l'area
        // della legenda è sempre alta quanto la più alta e cambiando grafico la scheda non
        // cambia altezza: il resto della pagina non si sposta.
        val legends = mapOf(
            ChartTab.Temperature to listOf(
                LegendItem(palette.series1, stringResource(R.string.legend_model)),
                LegendItem(
                    palette.series1.copy(alpha = 0.35f),
                    if (ensemble != null) stringResource(R.string.legend_band) else stringResource(R.string.ensemble_pending),
                    LegendMark.Block,
                ),
            ),
            ChartTab.Precipitation to listOf(
                LegendItem(palette.series1, fmt.precipitationUnit + "/h", LegendMark.Block),
                LegendItem(palette.series2, stringResource(R.string.legend_probability), LegendMark.Dashed),
            ),
            ChartTab.Wind to listOf(
                LegendItem(palette.series1, stringResource(R.string.legend_wind)),
                LegendItem(palette.series2, stringResource(R.string.legend_gusts), LegendMark.Dashed),
            ),
            ChartTab.Clouds to listOf(
                LegendItem(palette.series1, stringResource(R.string.legend_low)),
                LegendItem(palette.series2, stringResource(R.string.legend_mid), LegendMark.Dashed),
                LegendItem(palette.series3, stringResource(R.string.legend_high), LegendMark.Dotted),
            ),
            ChartTab.Pressure to emptyList(),
            ChartTab.Humidity to listOf(
                LegendItem(palette.series1, stringResource(R.string.legend_temperature)),
                LegendItem(palette.series2, stringResource(R.string.legend_dew_point), LegendMark.Dotted),
                LegendItem(palette.series3, stringResource(R.string.legend_humidity), LegendMark.Dashed),
            ),
        )
        Box(Modifier.fillMaxWidth()) {
            ChartTab.entries.forEach { t ->
                val visible = t == tab
                ChartLegend(
                    *legends.getValue(t).toTypedArray(),
                    modifier = if (visible) Modifier else Modifier.alpha(0f).clearAndSetSemantics { },
                )
            }
        }
    }
}
