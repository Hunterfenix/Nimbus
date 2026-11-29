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
    viewModel: LocationsViewModel = koinViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val saved by viewModel.saved.collectAsStateWithLifecycle()
    val mode by viewModel.locationMode.collectAsStateWithLifecycle()
    val status by viewModel.locationStatus.collectAsStateWithLifecycle()
    val denied by viewModel.permissionDenied.collectAsStateWithLifecycle()
    val requestMode = rememberLocationModeRequest(viewModel::onLocationModeChosen)
    var pendingDelete by remember { mutableStateOf<SavedLocation?>(null) }
    val gadgetbridge by viewModel.gadgetbridge.collectAsStateWithLifecycle()
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        viewModel.checkGadgetbridge()
        onPauseOrDispose { }
    }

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
                DeviceLocationCard(
                    mode = mode,
                    status = status,
                    denied = denied,
                    device = device,
                    onSelect = requestMode,
                    onOpen = { device?.let { onLocationSelected(it.id) } },
                )
                // Solo se Gadgetbridge è installato (o l'invio era già attivo): niente rumore per gli altri.
                if (gadgetbridge.available || gadgetbridge.enabled) {
                    GadgetbridgeCard(gadgetbridge, viewModel::setGadgetbridge, viewModel::sendGadgetbridgeNow)
                }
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
                            Text(place.subtitle + elevation)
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

@Composable
private fun DeviceLocationCard(
    mode: LocationMode,
    status: DeviceLocationStatus,
    denied: Boolean,
    device: SavedLocation?,
    onSelect: (LocationMode) -> Unit,
    onOpen: () -> Unit,
) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.LocationOn, contentDescription = null)
                Text(
                    stringResource(UiR.string.location_mode_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 8.dp).weight(1f),
                )
                if (device != null) TextButton(onClick = onOpen) { Text(device.displaySubtitle(mode)) }
            }
            LocationModeSelector(mode, onSelect)
            val statusRes = when {
                denied -> UiR.string.location_status_no_permission
                mode == LocationMode.Off -> null
                status == DeviceLocationStatus.Locating -> UiR.string.location_status_locating
                status == DeviceLocationStatus.NoPermission -> UiR.string.location_status_no_permission
                status == DeviceLocationStatus.LocationDisabled -> UiR.string.location_status_disabled
                status == DeviceLocationStatus.NotFound -> UiR.string.location_status_not_found
                else -> null
            }
            if (statusRes != null) {
                Text(stringResource(statusRes), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            if (denied || (mode != LocationMode.Off && status == DeviceLocationStatus.NoPermission)) OpenAppSettingsButton()
            if (mode != LocationMode.Off) {
                Text(
                    stringResource(UiR.string.location_background_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun GadgetbridgeCard(ui: LocationsViewModel.GadgetbridgeUi, onToggle: (Boolean) -> Unit, onSend: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.gadgetbridge_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(
                            when {
                                !ui.available -> R.string.gadgetbridge_missing
                                ui.enabled -> R.string.gadgetbridge_on
                                else -> R.string.gadgetbridge_off
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                androidx.compose.material3.Switch(checked = ui.enabled, onCheckedChange = onToggle, enabled = ui.available || ui.enabled)
            }
            if (ui.enabled && ui.available) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ui.lastSent?.let {
                        Text(
                            if (it > 0) pluralStringResource(R.plurals.gadgetbridge_sent, it, it) else stringResource(R.string.gadgetbridge_nothing),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                    } ?: Box(Modifier.weight(1f))
                    TextButton(onClick = onSend) { Text(stringResource(R.string.gadgetbridge_send_now)) }
                }
            }
        }
    }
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
