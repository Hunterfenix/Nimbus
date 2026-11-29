package io.github.hunterfenix.nimbus.feature.forecast

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import io.github.hunterfenix.nimbus.core.data.alerts.AlertsResult
import io.github.hunterfenix.nimbus.core.domain.air.AirQualityScale
import io.github.hunterfenix.nimbus.core.domain.air.AirQualityScale.Pollutant
import io.github.hunterfenix.nimbus.core.model.AirQualityForecast
import io.github.hunterfenix.nimbus.core.model.AlertLevel
import io.github.hunterfenix.nimbus.core.model.AqiLevel
import io.github.hunterfenix.nimbus.core.model.Pollen
import io.github.hunterfenix.nimbus.core.model.WeatherAlert
import io.github.hunterfenix.nimbus.core.ui.chart.AxisSpec
import io.github.hunterfenix.nimbus.core.ui.chart.ChartLayer
import io.github.hunterfenix.nimbus.core.ui.chart.chartPalette
import io.github.hunterfenix.nimbus.core.ui.chart.TimeSeriesChart
import io.github.hunterfenix.nimbus.core.ui.format.WeatherFormatter
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------------------
// Allerte MeteoAlarm
// ---------------------------------------------------------------------------------------

private fun alertColor(level: AlertLevel) = when (level) {
    AlertLevel.Green -> Color(0xFF2E9E5B)
    AlertLevel.Yellow -> Color(0xFFF2C200)
    AlertLevel.Orange -> Color(0xFFF2852B)
    AlertLevel.Red -> Color(0xFFD7263D)
}

/**
 * Allerte della regione + interruttore delle notifiche. Il permesso POST_NOTIFICATIONS
 * (Android 13+) si chiede solo quando l'utente accende l'interruttore.
 */
@Composable
internal fun AlertsCard(
    result: AlertsResult?,
    notificationsOn: Boolean,
    now: Instant,
    zone: ZoneId,
    fmt: WeatherFormatter,
    onNotifications: (Boolean) -> Unit,
) {
    val region = result?.region ?: return // fuori Italia: MeteoAlarm IT non si applica
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onNotifications(true)
    }
    val active = result.alerts.filter { it.isActiveOrUpcoming(now) }

    SectionCard(stringResource(R.string.alerts_title, region.name)) {
        if (active.isEmpty()) {
            Text(stringResource(R.string.alerts_none), style = MaterialTheme.typography.bodyMedium)
        } else {
            active.forEach { AlertRow(it, now, zone, fmt) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.alerts_notify), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(
                checked = notificationsOn,
                onCheckedChange = { on ->
                    val needsPermission = on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    if (needsPermission) launcher.launch(Manifest.permission.POST_NOTIFICATIONS) else onNotifications(on)
                },
            )
        }
        Text(
            stringResource(R.string.alerts_disclaimer),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AlertRow(alert: WeatherAlert, now: Instant, zone: ZoneId, fmt: WeatherFormatter) {
    val context = LocalContext.current
    val levelText = stringResource(
        when (alert.level) {
            AlertLevel.Green -> R.string.alert_level_green
            AlertLevel.Yellow -> R.string.alert_level_yellow
            AlertLevel.Orange -> R.string.alert_level_orange
            AlertLevel.Red -> R.string.alert_level_red
        },
    )
    // Striscia colorata a sinistra + livello scritto: il colore da solo non basta (daltonismo, TalkBack).
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).semantics { stateDescription = levelText }) {
        Box(Modifier.width(6.dp).fillMaxHeight().background(alertColor(alert.level), RoundedCornerShape(3.dp)))
        Column(Modifier.padding(start = 10.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(alert.headline, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                if (alert.isActive(now)) {
                    stringResource(R.string.alert_until, fmt.dayTime(alert.expires, zone))
                } else {
                    stringResource(R.string.alert_from_to, fmt.dayTime(alert.onset ?: now, zone), fmt.dayTime(alert.expires, zone))
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            alert.instruction?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            alert.web?.let { url ->
                TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }) {
                    Text(stringResource(R.string.alert_details))
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------
// Qualità dell'aria
// ---------------------------------------------------------------------------------------

/** Colori ufficiali dell'European Air Quality Index (Agenzia Europea dell'Ambiente). */
internal fun aqiColor(level: AqiLevel) = when (level) {
    AqiLevel.Good -> Color(0xFF50F0E6)
    AqiLevel.Fair -> Color(0xFF50CCAA)
    AqiLevel.Moderate -> Color(0xFFF0E641)
    AqiLevel.Poor -> Color(0xFFFF5050)
    AqiLevel.VeryPoor -> Color(0xFF960032)
    AqiLevel.ExtremelyPoor -> Color(0xFF7D2181)
}

@Composable
private fun aqiLabel(level: AqiLevel) = stringResource(
    when (level) {
        AqiLevel.Good -> R.string.aqi_good
        AqiLevel.Fair -> R.string.aqi_fair
        AqiLevel.Moderate -> R.string.aqi_moderate
        AqiLevel.Poor -> R.string.aqi_poor
        AqiLevel.VeryPoor -> R.string.aqi_very_poor
        AqiLevel.ExtremelyPoor -> R.string.aqi_extremely_poor
    },
)

@Composable
internal fun AirQualityCard(air: AirQualityForecast, now: Instant, fmt: WeatherFormatter) {
    val hourly = air.hourly
    val start = hourly.indexOfLast { it.time <= now }.coerceAtLeast(0)
    val current = air.current ?: hourly.getOrNull(start) ?: return
    val aqi = current.europeanAqi
    val level = AirQualityScale.level(aqi, Pollutant.Aqi)

    SectionCard(stringResource(R.string.air_title)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(aqi?.roundToInt()?.toString() ?: WeatherFormatter.DASH, style = MaterialTheme.typography.displaySmall)
            if (level != null) {
                Box(Modifier.padding(horizontal = 10.dp).size(14.dp).background(aqiColor(level), CircleShape))
                Text(aqiLabel(level), style = MaterialTheme.typography.titleMedium)
            }
        }
        Text(stringResource(R.string.air_index_name), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        listOf(
            Triple("PM2.5", current.pm25, Pollutant.Pm25),
            Triple("PM10", current.pm10, Pollutant.Pm10),
            Triple("NO₂", current.nitrogenDioxide, Pollutant.NitrogenDioxide),
            Triple("O₃", current.ozone, Pollutant.Ozone),
            Triple("SO₂", current.sulphurDioxide, Pollutant.SulphurDioxide),
        ).forEach { (name, value, pollutant) ->
            val l = AirQualityScale.level(value, pollutant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.width(56.dp), style = MaterialTheme.typography.bodyMedium)
                Text(value?.let { "${it.roundToInt()} µg/m³" } ?: WeatherFormatter.DASH, Modifier.width(96.dp), style = MaterialTheme.typography.bodyMedium)
                if (l != null) {
                    Box(Modifier.size(10.dp).background(aqiColor(l), CircleShape))
                    Text(aqiLabel(l), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // Pollini: massimo delle prossime 24 h per specie; fuori stagione sono 0 o assenti.
        val next24 = hourly.drop(start).take(24)
        val pollen = Pollen.entries.mapNotNull { p ->
            next24.mapNotNull { it.pollen[p] }.maxOrNull()?.takeIf { it >= 1.0 }?.let { p to it }
        }
        if (pollen.isEmpty()) {
            Text(stringResource(R.string.pollen_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text(stringResource(R.string.pollen_title), style = MaterialTheme.typography.labelLarge)
            pollen.forEach { (p, v) ->
                Text(
                    "${stringResource(pollenName(p))}: ${v.roundToInt()} " + stringResource(R.string.pollen_unit) +
                        " · " + stringResource(pollenLevelLabel(AirQualityScale.pollenLevel(v, p)!!)),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        val chartHours = hourly.drop(start).take(48)
        if (chartHours.size > 2) {
            // Nel riquadro del tocco: "AQI: 38 (discreta)".
            val levelLabels = AqiLevel.entries.associateWith { aqiLabel(it) }
            TimeSeriesChart(
                chartHours.map { it.time }, air.zone,
                layers = listOf(
                    ChartLayer.Line(
                        chartHours.map { it.europeanAqi }, chartPalette().series1,
                        name = stringResource(R.string.tooltip_aqi),
                        format = { v ->
                            val level = AirQualityScale.level(v, Pollutant.Aqi)
                            v.roundToInt().toString() + (level?.let { " (" + levelLabels.getValue(it) + ")" } ?: "")
                        },
                    ),
                ),
                tooltipTime = { fmt.dayTime(it, air.zone) },
                left = AxisSpec(min = 0.0, minSpan = 40.0, format = { it.roundToInt().toString() }),
                now = now, height = 120.dp,
                hourLabel = { fmt.hourShort(it, air.zone) },
                dayLabel = { fmt.weekdayShort(it.atZone(air.zone).toLocalDate()) },
                contentDescription = stringResource(R.string.air_chart_desc),
            )
        }
        Text(stringResource(R.string.air_attribution), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun pollenName(p: Pollen) = when (p) {
    Pollen.Alder -> R.string.pollen_alder
    Pollen.Birch -> R.string.pollen_birch
    Pollen.Grass -> R.string.pollen_grass
    Pollen.Mugwort -> R.string.pollen_mugwort
    Pollen.Olive -> R.string.pollen_olive
    Pollen.Ragweed -> R.string.pollen_ragweed
}

private fun pollenLevelLabel(l: AirQualityScale.PollenLevel) = when (l) {
    AirQualityScale.PollenLevel.None -> R.string.pollen_level_none
    AirQualityScale.PollenLevel.Low -> R.string.pollen_level_low
    AirQualityScale.PollenLevel.Moderate -> R.string.pollen_level_moderate
    AirQualityScale.PollenLevel.High -> R.string.pollen_level_high
    AirQualityScale.PollenLevel.VeryHigh -> R.string.pollen_level_very_high
}
