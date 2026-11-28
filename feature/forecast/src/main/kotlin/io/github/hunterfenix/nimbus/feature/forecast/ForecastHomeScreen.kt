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
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
    viewModel: HomeViewModel = koinViewModel(),
) {
    val locations by viewModel.locations.collectAsStateWithLifecycle()
    val list = locations

    when {
        list == null -> Box(Modifier.fillMaxSize()) // primo frame: il DB risponde in pochi ms
        list.isEmpty() -> EmptyHome(onOpenLocations)
        else -> LocationsPager(list, targetLocationId, onOpenLocations)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocationsPager(list: List<SavedLocation>, targetLocationId: Long?, onOpenLocations: () -> Unit) {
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
                        Text(current.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            current.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenLocations) {
                        Icon(Icons.AutoMirrored.Filled.List, stringResource(R.string.action_locations))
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
                ForecastPage(
                    locationId = list[page].id,
                    // Solo la pagina "ferma" sullo schermo aggiorna: scorrere non scarica nulla.
                    isActive = pager.settledPage == page,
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

@Composable
private fun EmptyHome(onOpenLocations: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onOpenLocations) { Text(stringResource(R.string.empty_action)) }
        }
    }
}
