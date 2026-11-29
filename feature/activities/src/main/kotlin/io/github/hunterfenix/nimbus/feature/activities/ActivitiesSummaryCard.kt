package io.github.hunterfenix.nimbus.feature.activities

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hunterfenix.nimbus.core.domain.activities.GardenProfile
import java.util.Locale
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import io.github.hunterfenix.nimbus.core.ui.locale.rememberAppLocale
import io.github.hunterfenix.nimbus.core.ui.units.rememberWeatherFormatter
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.hunterfenix.nimbus.core.ui.icons.InfoIcons
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer

/**
 * Riassunto dei profili sulla pagina previsioni: una riga per attività, tocco = scheda.
 * Vive in questo modulo (non in :feature:forecast) e la pagina lo riceve come slot,
 * così i due moduli feature restano indipendenti.
 */
@Composable
fun ActivitiesSummaryCard(locationId: Long, isActive: Boolean, onOpen: (tab: Int) -> Unit) {
    val vm: ActivitiesViewModel = koinViewModel(key = "activities-$locationId") { parametersOf(locationId) }
    val ui by vm.state.collectAsStateWithLifecycle()
    LifecycleStartEffect(isActive) {
        if (isActive) vm.refresh()
        onStopOrDispose { }
    }
    val r = ui.reports ?: return
    val zone = ui.repo?.data?.zone ?: return
    val today = ui.now.atZone(zone).toLocalDate()
    val locale = rememberAppLocale()
    val fmt = rememberWeatherFormatter()

    val astro = r.nights.firstOrNull()?.let { n ->
        val verdict = stringResource(if (n.good) R.string.astro_good else if ((n.score ?: 0) >= 40) R.string.astro_meh else R.string.astro_bad)
        val better = r.nights.drop(1).firstOrNull { it.good }?.let { stringResource(R.string.summary_astro_next_good, weekday(it.astro.nightOf, locale)) }
        "${stringResource(R.string.astro_tonight)}: $verdict (${n.score ?: "–"})" + (if (!n.good && better != null) " · $better" else "")
    } ?: "–"
    val o = r.outdoor
    val outdoor = o.pressureNow?.let { fmt.pressure(it) + ", " + stringResource(tendencyLabel(o.tendencyPast)).lowercase() } ?: "–"
    val frost = r.garden.nights.firstOrNull { it.risk != GardenProfile.FrostRisk.None }
    val garden = if (frost == null) stringResource(R.string.garden_no_frost)
    else stringResource(
        if (frost.risk == GardenProfile.FrostRisk.Frost) R.string.summary_frost else R.string.summary_frost_possible,
        weekday(frost.date, locale),
    )
    val pvToday = r.solar.days.firstOrNull { it.date == today }?.kWh
    val pvTomorrow = r.solar.days.firstOrNull { it.date == today.plusDays(1) }?.kWh
    val solar = stringResource(R.string.summary_solar, pvToday ?: 0.0, pvTomorrow ?: 0.0)

    Section(stringResource(R.string.activities_title), InfoIcons.Activities) {
        Column {
            SummaryRow(InfoIcons.Astro, stringResource(R.string.tab_astro), astro) { onOpen(ActivityTab.Astro.ordinal) }
            SummaryRow(InfoIcons.Outdoor, stringResource(R.string.tab_outdoor), outdoor) { onOpen(ActivityTab.Outdoor.ordinal) }
            SummaryRow(InfoIcons.Garden, stringResource(R.string.tab_garden), garden) { onOpen(ActivityTab.Garden.ordinal) }
            SummaryRow(InfoIcons.Solar, stringResource(R.string.tab_solar), solar) { onOpen(ActivityTab.Solar.ordinal) }
        }
    }
}

private fun weekday(d: java.time.LocalDate, locale: Locale) =
    d.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, locale)

@Composable
private fun SummaryRow(icon: ImageVector, label: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.width(102.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}
