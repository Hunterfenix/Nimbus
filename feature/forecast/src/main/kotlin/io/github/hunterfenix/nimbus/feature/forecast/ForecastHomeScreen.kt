package io.github.hunterfenix.nimbus.feature.forecast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.LifecycleStartEffect
import io.github.hunterfenix.nimbus.core.data.location.DeviceLocationStatus
import io.github.hunterfenix.nimbus.core.model.LocationMode
import io.github.hunterfenix.nimbus.core.ui.location.OpenAppSettingsButton
import io.github.hunterfenix.nimbus.core.ui.location.displayName
import io.github.hunterfenix.nimbus.core.ui.location.displaySubtitle
import io.github.hunterfenix.nimbus.core.ui.location.rememberLocationModeRequest
import io.github.hunterfenix.nimbus.core.ui.R as UiR
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import org.koin.androidx.compose.koinViewModel

/**
 * Schermata principale: una pagina per località, si scorre orizzontalmente come in Breezy.
 * [targetLocationId] = località da mostrare (es. appena aggiunta dalla ricerca).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForecastHomeScreen(
    targetLocationId: Long?,
    onOpenLocations: () -> Unit,
    onOpenCompare: (Long) -> Unit = {},
    onOpenRadar: (Long?) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    /** Scheda extra per pagina (i profili attività, da un altro modulo feature). */
    extraCard: @Composable (locationId: Long, isActive: Boolean) -> Unit = { _, _ -> },
    viewModel: HomeViewModel = koinViewModel(),
) {
    val locations by viewModel.locations.collectAsStateWithLifecycle()
    val mode by viewModel.locationMode.collectAsStateWithLifecycle()
    val status by viewModel.locationStatus.collectAsStateWithLifecycle()
    val denied by viewModel.permissionDenied.collectAsStateWithLifecycle()
    val requestMode = rememberLocationModeRequest(viewModel::onLocationModeChosen)
    val list = locations

    // A ogni ritorno in primo piano: posizione aggiornata se attiva (throttling nel controller).
    LifecycleStartEffect(Unit) {
        viewModel.onAppStart()
        onStopOrDispose { }
    }

    when {
        list == null || mode == null -> Box(Modifier.fillMaxSize()) // primo frame: DB e impostazioni rispondono in pochi ms
        list.isEmpty() -> EmptyHome(
            locating = status == DeviceLocationStatus.Locating,
            message = when {
                denied -> stringResource(UiR.string.location_status_no_permission)
                mode != LocationMode.Off -> statusText(status)
                else -> null
            },
            showSettings = denied || (mode != LocationMode.Off && status == DeviceLocationStatus.NoPermission),
            onUseLocation = { requestMode(LocationMode.Approximate) },
            onSearch = onOpenLocations,
        )
        else -> LocationsPager(list, targetLocationId, status, mode ?: LocationMode.Off, onOpenLocations, onOpenCompare, onOpenRadar, onOpenSettings, extraCard)
    }
}

@Composable
internal fun statusText(status: DeviceLocationStatus): String? = when (status) {
    DeviceLocationStatus.Idle -> null
    DeviceLocationStatus.Locating -> stringResource(UiR.string.location_status_locating)
    DeviceLocationStatus.NoPermission -> stringResource(UiR.string.location_status_no_permission)
    DeviceLocationStatus.LocationDisabled -> stringResource(UiR.string.location_status_disabled)
    DeviceLocationStatus.NotFound -> stringResource(UiR.string.location_status_not_found)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocationsPager(
    list: List<SavedLocation>,
    targetLocationId: Long?,
    status: DeviceLocationStatus,
    mode: LocationMode,
    onOpenLocations: () -> Unit,
    onOpenCompare: (Long) -> Unit,
    onOpenRadar: (Long?) -> Unit,
    onOpenSettings: () -> Unit,
    extraCard: @Composable (Long, Boolean) -> Unit,
) {
    val pager = rememberPagerState { list.size }
    // Porta il pager sulla località richiesta una sola volta (non a ogni ricomposizione).
    var consumedTarget by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(targetLocationId, list) {
        if (targetLocationId != null && targetLocationId != consumedTarget) {
            val index = list.indexOfFirst { it.id == targetLocationId }
            if (index >= 0) {
                pager.scrollToPage(index)
                consumedTarget = targetLocationId
            }
        }
    }
    val current = list.getOrNull(pager.currentPage) ?: list.first()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(current.displayName(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            (if (current.isDeviceLocation) statusText(status) else null) ?: current.displaySubtitle(mode),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { onOpenRadar(current.id) }) {
                        Icon(painterResource(UiR.drawable.ic_radar), stringResource(R.string.action_radar))
                    }
                    IconButton(onClick = onOpenLocations) {
                        Icon(Icons.AutoMirrored.Filled.List, stringResource(R.string.action_locations))
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, stringResource(R.string.action_settings))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (list.size > 1) PageDots(list.size, pager.currentPage)
            HorizontalPager(
                state = pager,
                key = { list[it].id },
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val active = pager.settledPage == page
                ForecastPage(
                    locationId = list[page].id,
                    // Solo la pagina "ferma" sullo schermo aggiorna: scorrere non scarica nulla.
                    isActive = active,
                    onCompare = onOpenCompare,
                    extraCard = { extraCard(list[page].id, active) },
                )
            }
        }
    }
}

@Composable
private fun PageDots(count: Int, current: Int) {
    val description = stringResource(R.string.page_indicator, current + 1, count)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics { contentDescription = description },
        horizontalArrangement = Arrangement.Center,
    ) {
        repeat(count) { i ->
            Box(
                Modifier
                    .padding(horizontal = 3.dp)
                    .size(if (i == current) 8.dp else 6.dp)
                    .background(
                        if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        CircleShape,
                    ),
            )
        }
    }
}

/**
 * Primo avvio, nessuna località. Dentro una Surface come le altre schermate (che usano lo
 * Scaffold): senza, il testo prenderebbe il colore di default di Compose, il nero, anche sul
 * fondo scuro del tema scuro.
 */
@Composable
internal fun EmptyHome(
    locating: Boolean,
    message: String?,
    showSettings: Boolean,
    onUseLocation: () -> Unit,
    onSearch: () -> Unit,
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
                Text(
                    stringResource(R.string.empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                if (locating) {
                    CircularProgressIndicator()
                } else {
                    Button(onClick = onUseLocation, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.LocationOn, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(UiR.string.use_my_location))
                    }
                }
                OutlinedButton(onClick = onSearch, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Search, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.empty_action))
                }
                if (message != null) {
                    Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
                }
                if (showSettings) OpenAppSettingsButton()
                Text(
                    stringResource(UiR.string.location_mode_approximate_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
