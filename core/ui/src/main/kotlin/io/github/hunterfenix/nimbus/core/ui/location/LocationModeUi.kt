package io.github.hunterfenix.nimbus.core.ui.location

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.hunterfenix.nimbus.core.model.LocationMode
import io.github.hunterfenix.nimbus.core.model.SavedLocation
import io.github.hunterfenix.nimbus.core.ui.R
import java.util.Locale

private fun Context.granted(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

/**
 * Restituisce una funzione "scegli modalità" che, se serve, chiede prima il permesso.
 * [onResult] riceve la modalità EFFETTIVA (es. l'utente chiede "Esatta" ma nel dialogo di
 * Android sceglie "Approssimativa" → Approximate) oppure null se ha negato tutto.
 *
 * Permessi: per "approssimata" si chiede SOLO ACCESS_COARSE_LOCATION; per "esatta" Android 12+
 * vuole FINE e COARSE insieme (il dialogo mostra entrambe le opzioni).
 */
@Composable
fun rememberLocationModeRequest(onResult: (LocationMode?) -> Unit): (LocationMode) -> Unit {
    val context = LocalContext.current
    var requested by remember { mutableStateOf(LocationMode.Off) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val fine = result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            context.granted(Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = fine || result[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            context.granted(Manifest.permission.ACCESS_COARSE_LOCATION)
        onResult(
            when {
                !coarse -> null
                requested == LocationMode.Precise && fine -> LocationMode.Precise
                else -> LocationMode.Approximate
            },
        )
    }
    return { mode ->
        requested = mode
        when (mode) {
            LocationMode.Off -> onResult(LocationMode.Off)
            LocationMode.Approximate ->
                if (context.granted(Manifest.permission.ACCESS_COARSE_LOCATION) ||
                    context.granted(Manifest.permission.ACCESS_FINE_LOCATION)
                ) {
                    onResult(LocationMode.Approximate)
                } else {
                    launcher.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION))
                }
            LocationMode.Precise ->
                if (context.granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
                    onResult(LocationMode.Precise)
                } else {
                    launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }
        }
    }
}

/** Selettore Disattivata / Approssimata / Esatta con spiegazione della modalità scelta. */
@Composable
fun LocationModeSelector(mode: LocationMode, onSelect: (LocationMode) -> Unit, modifier: Modifier = Modifier) {
    val options = listOf(
        LocationMode.Off to R.string.location_mode_off,
        LocationMode.Approximate to R.string.location_mode_approximate,
        LocationMode.Precise to R.string.location_mode_precise,
    )
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, (m, label) ->
                SegmentedButton(
                    selected = mode == m,
                    onClick = { onSelect(m) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                ) { Text(stringResource(label)) }
            }
        }
        Text(
            stringResource(
                when (mode) {
                    LocationMode.Off -> R.string.location_mode_off_desc
                    LocationMode.Approximate -> R.string.location_mode_approximate_desc
                    LocationMode.Precise -> R.string.location_mode_precise_desc
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Pulsante per aprire la pagina dell'app nelle impostazioni (permesso negato "per sempre"). */
@Composable
fun OpenAppSettingsButton() {
    val context = LocalContext.current
    TextButton(onClick = {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }) { Text(stringResource(R.string.location_open_settings)) }
}

/** Nome da mostrare: per la posizione del telefono è localizzato, non salvato nel DB. */
@Composable
fun SavedLocation.displayName(): String = if (isDeviceLocation) stringResource(R.string.my_location) else name

/** Sottotitolo: per la posizione del telefono le coordinate ("≈" e 3 decimali se approssimate). */
fun SavedLocation.displaySubtitle(mode: LocationMode = LocationMode.Approximate): String = when {
    !isDeviceLocation -> subtitle
    mode == LocationMode.Precise -> String.format(Locale.ROOT, "%.4f, %.4f", point.latitude, point.longitude)
    else -> String.format(Locale.ROOT, "≈ %.3f, %.3f", point.latitude, point.longitude)
}
