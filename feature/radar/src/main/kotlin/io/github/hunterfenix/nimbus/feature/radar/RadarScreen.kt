package io.github.hunterfenix.nimbus.feature.radar

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.RadarProvider
import io.github.hunterfenix.nimbus.core.source.SourceError
import io.github.hunterfenix.nimbus.core.source.radar.DpcRadarSource
import io.github.hunterfenix.nimbus.core.ui.format.WeatherFormatter
import java.time.Duration
import java.time.ZoneId
import kotlin.math.roundToInt
import org.koin.androidx.compose.koinViewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module
import io.github.hunterfenix.nimbus.core.ui.R as UiR

val radarFeatureModule = module {
    viewModelOf(::RadarViewModel)
}

/** Centro Italia: dove aprire la mappa se non c'è nessuna località. */
private val ITALY_CENTER = GeoPoint(42.5, 12.5)

@Composable
fun RadarScreen(focusLocationId: Long?, userAgent: String, onBack: () -> Unit, viewModel: RadarViewModel = koinViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val places by viewModel.locations.collectAsStateWithLifecycle()
    val controller = remember { RadarMapController() }
    val dark = isSystemInDarkTheme()
    val focus = places.firstOrNull { it.id == focusLocationId } ?: places.firstOrNull()

    LaunchedEffect(state.timeline) { controller.setTimeline(state.timeline) }
    LaunchedEffect(state.frameIndex, state.opacity, state.timeline) { controller.show(state.frameIndex, state.opacity) }
    LaunchedEffect(places) { controller.setPlaces(places) }
    LaunchedEffect(focus?.id) { focus?.let { controller.center(it.point, 8.0) } }

    Box(Modifier.fillMaxSize()) {
        RadarMap(controller, dark, focus?.point ?: ITALY_CENTER, userAgent, Modifier.fillMaxSize())

        Row(Modifier.statusBarsPadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledIconButton(
                onClick = onBack,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.radar_back), tint = MaterialTheme.colorScheme.onSurface)
            }
        }

        ControlPanel(
            state = state,
            onTogglePlay = viewModel::togglePlay,
            onFrame = viewModel::selectFrame,
            onOpacity = viewModel::setOpacity,
            onProvider = viewModel::setProvider,
            onRefresh = { viewModel.refresh() },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

@Composable
private fun ControlPanel(
    state: RadarUiState,
    onTogglePlay: () -> Unit,
    onFrame: (Int) -> Unit,
    onOpacity: (Float) -> Unit,
    onProvider: (RadarProvider) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = LocalConfiguration.current.locales[0]
    val fmt = remember(locale) { WeatherFormatter(locale = locale) }
    val context = LocalContext.current
    val frames = state.timeline?.frames.orEmpty()
    val frame = frames.getOrNull(state.frameIndex)

    Card(
        modifier = modifier.fillMaxWidth().navigationBarsPadding().padding(8.dp),
        // contentColor esplicito: con uno sfondo semitrasparente Material non riconosce più il
        // colore del tema e ripiegherebbe sul nero di default (testo e icone invisibili al buio).
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())

            // Ora del fotogramma + distanza da adesso; il nowcast è evidenziato: è una PREVISIONE.
            if (frame != null) {
                val minutes = Duration.between(state.now, frame.time).toMinutes()
                val rel = if (minutes >= 0) "+$minutes min" else "$minutes min"
                Text(
                    text = if (frame.nowcast) stringResource(R.string.radar_frame_nowcast, fmt.time(frame.time, ZoneId.systemDefault()), rel)
                    else stringResource(R.string.radar_frame_observed, fmt.time(frame.time, ZoneId.systemDefault()), rel),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (frame.nowcast) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface,
                )
            }
            state.error?.let { Text(errorText(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onTogglePlay, enabled = frames.size > 1) {
                    if (state.playing) {
                        Icon(painterResource(R.drawable.ic_pause), stringResource(R.string.radar_pause))
                    } else {
                        Icon(Icons.Filled.PlayArrow, stringResource(R.string.radar_play))
                    }
                }
                if (frames.size > 1) {
                    val label = frame?.let { fmt.time(it.time, ZoneId.systemDefault()) }.orEmpty()
                    val sliderName = stringResource(R.string.radar_time)
                    ValueSlider(
                        value = state.frameIndex.toFloat(),
                        onValueChange = { onFrame(it.roundToInt()) },
                        range = 0f..frames.lastIndex.toFloat(),
                        steps = (frames.size - 2).coerceAtLeast(0),
                        modifier = Modifier.weight(1f).semantics {
                            contentDescription = sliderName
                            stateDescription = label
                        },
                    )
                } else {
                    Box(Modifier.weight(1f))
                }
                IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, stringResource(R.string.radar_refresh)) }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.radar_opacity), style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(72.dp))
                ValueSlider(value = state.opacity, onValueChange = onOpacity, range = 0.1f..1f, modifier = Modifier.weight(1f))
            }

            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RadarProvider.entries.forEach { p ->
                    FilterChip(
                        selected = state.provider == p,
                        onClick = { onProvider(p) },
                        label = { Text(stringResource(providerLabel(p))) },
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.radar_attribution, state.timeline?.attribution ?: stringResource(providerLabel(state.provider))),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, DpcRadarSource.VIEWER_URL.toUri()))
                }) { Text(stringResource(R.string.radar_open_dpc)) }
            }
        }
    }
}

/**
 * Slider "controllato" dal ViewModel sopra la nuova API di Material 3 (SliderState):
 * lo stato interno segue il valore esterno, e ogni trascinamento lo riporta al ViewModel.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ValueSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0,
) {
    val sliderState = remember(steps, range) { SliderState(value, steps, range) }
    SideEffect { if (sliderState.value != value) sliderState.value = value }
    Slider(
        state = sliderState,
        onValueChange = { v ->
            sliderState.value = v
            onValueChange(v)
        },
        modifier = modifier,
    )
}

private fun providerLabel(p: RadarProvider) = when (p) {
    RadarProvider.LibreWxr -> R.string.radar_provider_librewxr
    RadarProvider.RainViewer -> R.string.radar_provider_rainviewer
    RadarProvider.Dpc -> R.string.radar_provider_dpc
}

@Composable
private fun errorText(e: SourceError) = when (e) {
    SourceError.Network -> stringResource(R.string.radar_error_network)
    is SourceError.RateLimited -> stringResource(R.string.radar_error_rate)
    else -> stringResource(R.string.radar_error_generic)
}

/** Icona radar condivisa (per il pulsante nella schermata principale). */
val RadarIconRes = UiR.drawable.ic_radar
