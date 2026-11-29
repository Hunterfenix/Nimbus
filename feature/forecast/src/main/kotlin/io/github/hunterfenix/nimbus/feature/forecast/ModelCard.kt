package io.github.hunterfenix.nimbus.feature.forecast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.hunterfenix.nimbus.core.model.EnsembleSummary
import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.ModelRun
import io.github.hunterfenix.nimbus.core.model.WeatherModels
import io.github.hunterfenix.nimbus.core.ui.format.WeatherFormatter
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import io.github.hunterfenix.nimbus.core.ui.icons.InfoIcons

/** Nome leggibile di un id di modello "logico". */
@Composable
internal fun modelLabel(modelId: String): String = when (modelId) {
    WeatherModels.AUTO_ITALIA -> stringResource(R.string.model_auto_italia)
    WeatherModels.BEST_MATCH -> stringResource(R.string.model_best_match)
    else -> WeatherModels.byId(modelId)?.label ?: modelId
}

/**
 * Badge del modello: quale modello, di quale corsa, e (Auto Italia) fino a quando vale ICON-2I.
 * Più l'informazione sull'ensemble usato per l'incertezza.
 */
@Composable
internal fun ModelCard(
    modelId: String,
    forecast: Forecast,
    runs: List<ModelRun>,
    ensemble: EnsembleSummary?,
    fmt: WeatherFormatter,
    onChangeModel: () -> Unit,
    onCompare: () -> Unit,
) {
    SectionCard(stringResource(R.string.model_card_title, modelLabel(modelId)), InfoIcons.Model) {
        if (modelId == WeatherModels.AUTO_ITALIA) {
            // Fin dove vale ICON-2I: inizio dell'ultima corsa (meta.json) + il suo orizzonte di 72 h.
            val run = runs.firstOrNull { it.model == WeatherModels.ICON_2I }
            val until = run?.initialisedAt?.plusSeconds(WeatherModels.ICON_2I.horizonHours!! * 3600L)
            Text(
                if (until != null) stringResource(R.string.model_auto_italia_until, fmt.dayTime(until, forecast.zone))
                else stringResource(R.string.model_auto_italia_desc),
                style = MaterialTheme.typography.bodyMedium,
            )
        } else if (modelId == WeatherModels.BEST_MATCH) {
            Text(stringResource(R.string.model_best_match_desc), style = MaterialTheme.typography.bodyMedium)
        }
        if (runs.isNotEmpty()) {
            Text(
                runs.joinToString(" · ") { "${it.model.label} ${runLabel(it)}" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            if (ensemble != null) {
                val parts = ensemble.membersPerModel.entries.joinToString(" + ") { (k, v) -> "${ensembleLabel(k)} $v" }
                stringResource(R.string.ensemble_info, ensemble.membersPerModel.values.sum(), parts)
            } else {
                stringResource(R.string.ensemble_pending)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onChangeModel) { Text(stringResource(R.string.change_model)) }
            OutlinedButton(onClick = onCompare) { Text(stringResource(R.string.compare_models)) }
        }
    }
}

private fun ensembleLabel(id: String) = when (id) {
    "ecmwf_ifs025_ensemble" -> "ECMWF"
    "dwd_icon_seamless_eps" -> "ICON"
    else -> id
}

/** "12 UTC 28/11": le corse si indicano sempre in UTC (è così che le chiamano i meteorologi). */
private fun runLabel(run: ModelRun): String =
    DateTimeFormatter.ofPattern("HH 'UTC' dd/MM", Locale.ROOT).format(run.initialisedAt.atOffset(ZoneOffset.UTC))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelPickerSheet(current: String, point: GeoPoint, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val options = buildList {
        if (WeatherModels.ICON_2I.covers(point)) add(WeatherModels.AUTO_ITALIA)
        add(WeatherModels.BEST_MATCH)
        WeatherModels.selectable.filter { it.covers(point) }.forEach { add(it.id) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text(
            stringResource(R.string.choose_model),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        LazyColumn {
            items(options) { id ->
                val model = WeatherModels.byId(id)
                ListItem(
                    supportingContent = {
                        Text(
                            when (id) {
                                WeatherModels.AUTO_ITALIA -> stringResource(R.string.model_auto_italia_desc)
                                WeatherModels.BEST_MATCH -> stringResource(R.string.model_best_match_desc)
                                else -> listOfNotNull(
                                    model?.provider,
                                    model?.resolutionKm?.let { "%.1f km".format(it) },
                                    model?.horizonHours?.let { stringResource(R.string.model_horizon, it / 24, it % 24) },
                                ).joinToString(" · ")
                            },
                        )
                    },
                    leadingContent = { RadioButton(selected = id == current, onClick = null) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = id == current, role = Role.RadioButton) { onPick(id) },
                ) { Text(modelLabel(id)) }
            }
        }
    }
}
