package io.github.hunterfenix.nimbus.skeleton

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hunterfenix.nimbus.BuildConfig
import io.github.hunterfenix.nimbus.R
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import java.util.Locale
import org.koin.androidx.compose.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkeletonScreen(viewModel: SkeletonViewModel = koinViewModel()) {
    // collectAsStateWithLifecycle smette di raccogliere quando l'app va in background.
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(PaddingValues(horizontal = 16.dp, vertical = 8.dp)),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.skeleton_subtitle), style = MaterialTheme.typography.titleMedium)

            InfoCard(stringResource(R.string.privacy_card_title)) {
                Text(stringResource(R.string.privacy_card_body, state.cellKm), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.coords_exact, state.exact.format()))
                Text(stringResource(R.string.coords_sent, state.sent.format()))
                Text(stringResource(R.string.coords_error, state.offsetKm))
            }

            InfoCard(stringResource(R.string.build_card_title)) {
                Text(stringResource(R.string.build_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, BuildConfig.BUILD_TYPE))
                val targetSdk = LocalContext.current.applicationInfo.targetSdkVersion
                Text(stringResource(R.string.build_sdk, Build.VERSION.SDK_INT, targetSdk))
                val dyn = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                Text(stringResource(R.string.build_dynamic_color, stringResource(if (dyn) R.string.yes else R.string.no)))
            }
        }
    }
}

@Composable
private fun InfoCard(title: String, content: @Composable () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // heading(): TalkBack permette di saltare da un titolo all'altro.
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            content()
        }
    }
}

private fun GeoPoint.format(): String = String.format(Locale.ROOT, "%.4f, %.4f", latitude, longitude)
