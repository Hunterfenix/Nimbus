package io.github.hunterfenix.nimbus.feature.locations

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Card
import io.github.hunterfenix.nimbus.core.data.location.DeviceLocationStatus
import io.github.hunterfenix.nimbus.core.model.LocationMode
import io.github.hunterfenix.nimbus.core.ui.location.LocationModeSelector
import io.github.hunterfenix.nimbus.core.ui.location.OpenAppSettingsButton
import io.github.hunterfenix.nimbus.core.ui.location.displaySubtitle
import io.github.hunterfenix.nimbus.core.ui.location.rememberLocationModeRequest
import io.github.hunterfenix.nimbus.core.ui.R as UiR
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hunterfenix.nimbus.core.model.PlaceSearchResult
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import io.github.hunterfenix.nimbus.core.source.SourceError
import org.koin.androidx.compose.koinViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationsScreen(
    onBack: (() -> Unit)?,
    onLocationSelected: (Long) -> Unit,
    onOpenSettings: () -> Unit = {},
    viewModel: LocationsViewModel = koinViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val saved by viewModel.saved.collectAsStateWithLifecycle()
    val mode by viewModel.locationMode.collectAsStateWithLifecycle()
    val status by viewModel.locationStatus.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<SavedLocation?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.locations_title)) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = query,
                onValueChange = viewModel::onQueryChange,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text(stringResource(R.string.search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.onQueryChange("") }) {
                            Icon(Icons.Filled.Clear, stringResource(R.string.action_clear))
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
            if (search is SearchState.Loading) LinearProgressIndicator(Modifier.fillMaxWidth())

            if (query.trim().length >= 2) {
                SearchResults(search) { place -> viewModel.add(place, onLocationSelected) }
            } else {
                val device = saved?.firstOrNull { it.isDeviceLocation }
                DeviceLocationRow(
                    mode = mode,
                    status = status,
                    device = device,
                    onOpen = { device?.let { onLocationSelected(it.id) } ?: onOpenSettings() },
                    onOpenSettings = onOpenSettings,
                )
                HorizontalDivider()
                SavedList(
                    saved = saved?.filterNot { it.isDeviceLocation },
                    onOpen = onLocationSelected,
                    onMove = viewModel::move,
                    onDelete = { pendingDelete = it },
                )
            }
        }
    }

    pendingDelete?.let { loc ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.delete_title, loc.name)) },
            text = { Text(stringResource(R.string.delete_body)) },
            confirmButton = {
                TextButton(onClick = { viewModel.remove(loc.id); pendingDelete = null }) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun SearchResults(state: SearchState, onPick: (PlaceSearchResult) -> Unit) {
    when (state) {
        SearchState.Idle, SearchState.Loading -> Unit
        is SearchState.Failed -> Message(errorText(state.error))
        is SearchState.Results -> if (state.places.isEmpty()) {
            Message(stringResource(R.string.search_no_results))
        } else {
            LazyColumn {
                itemsIndexed(state.places, key = { _, p -> p.geonameId }) { _, place ->
                    ListItem(
                        supportingContent = {
                            val elevation = place.elevation?.let { " · ${it.roundToInt()} m" }.orEmpty()
                            if (place.isCoordinate) {
                                Text(stringResource(R.string.search_coordinates) + elevation)
                            } else {
                                Text(place.subtitle + elevation)
                            }
                        },
                        leadingContent = { Icon(Icons.Filled.Place, contentDescription = null) },
                        modifier = Modifier.clickable(onClickLabel = stringResource(R.string.action_add)) { onPick(place) },
                    ) { Text(place.name) }
                    HorizontalDivider()
                }
                item { Attribution() }
            }
        }
    }
}

@Composable
private fun SavedList(
    saved: List<SavedLocation>?,
    onOpen: (Long) -> Unit,
    onMove: (Long, Int) -> Unit,
    onDelete: (SavedLocation) -> Unit,
) {
    when {
        saved == null -> Unit
        saved.isEmpty() -> Message(stringResource(R.string.locations_empty))
        else -> LazyColumn {
            itemsIndexed(saved, key = { _, l -> l.id }) { index, loc ->
                ListItem(
                    supportingContent = { Text(loc.subtitle) },
                    trailingContent = {
                        // Pulsanti su/giù invece del solo drag & drop: funzionano anche con TalkBack.
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { onMove(loc.id, -1) }, enabled = index > 0) {
                                Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.action_move_up, loc.name))
                            }
                            IconButton(onClick = { onMove(loc.id, +1) }, enabled = index < saved.lastIndex) {
                                Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.action_move_down, loc.name))
                            }
                            IconButton(onClick = { onDelete(loc) }) {
                                Icon(Icons.Filled.Delete, stringResource(R.string.action_delete_named, loc.name))
                            }
                        }
                    },
                    modifier = Modifier.clickable { onOpen(loc.id) },
                ) { Text(loc.name) }
                HorizontalDivider()
            }
        }
    }
}

/**
 * "La mia posizione" in una riga: stato attuale e scorciatoia alle impostazioni, dove si
 * sceglie la modalità. Toccando la riga si apre la previsione della posizione, se attiva.
 */
@Composable
private fun DeviceLocationRow(
    mode: LocationMode,
    status: DeviceLocationStatus,
    device: SavedLocation?,
    onOpen: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val modeLabel = stringResource(
        when (mode) {
            LocationMode.Off -> UiR.string.location_mode_off
            LocationMode.Approximate -> UiR.string.location_mode_approximate
            LocationMode.Precise -> UiR.string.location_mode_precise
        },
    )
    val problem = when {
        mode == LocationMode.Off -> null
        status == DeviceLocationStatus.NoPermission -> UiR.string.location_status_no_permission
        status == DeviceLocationStatus.LocationDisabled -> UiR.string.location_status_disabled
        status == DeviceLocationStatus.NotFound -> UiR.string.location_status_not_found
        else -> null
    }
    ListItem(
        headlineContent = { Text(stringResource(UiR.string.location_mode_title)) },
        supportingContent = {
            Text(
                problem?.let { stringResource(it) } ?: listOfNotNull(modeLabel, device?.displaySubtitle(mode)).joinToString(" · "),
                color = if (problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        leadingContent = { Icon(Icons.Filled.LocationOn, contentDescription = null) },
        trailingContent = {
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Filled.Settings, stringResource(R.string.action_location_settings))
            }
        },
        modifier = Modifier.clickable(onClick = onOpen),
    )
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Attribution() {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.geocoding_attribution),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun errorText(error: SourceError): String = when (error) {
    SourceError.Network -> stringResource(R.string.search_error_network)
    is SourceError.RateLimited -> stringResource(R.string.search_error_rate_limited)
    else -> stringResource(R.string.search_error_generic)
}
