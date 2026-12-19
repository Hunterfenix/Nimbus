package io.github.hunterfenix.nimbus.feature.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hunterfenix.nimbus.core.data.location.DeviceLocationStatus
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import io.github.hunterfenix.nimbus.core.model.Appearance
import io.github.hunterfenix.nimbus.core.model.LocationMode
import io.github.hunterfenix.nimbus.core.model.ThemeMode
import io.github.hunterfenix.nimbus.core.ui.locale.AppLanguage
import io.github.hunterfenix.nimbus.core.ui.locale.AppLocales
import io.github.hunterfenix.nimbus.core.ui.location.LocationModeSelector
import io.github.hunterfenix.nimbus.core.ui.location.OpenAppSettingsButton
import io.github.hunterfenix.nimbus.core.ui.location.rememberLocationModeRequest
import org.koin.androidx.compose.koinViewModel
import io.github.hunterfenix.nimbus.core.ui.R as UiR
import androidx.compose.ui.platform.LocalConfiguration
import io.github.hunterfenix.nimbus.core.model.PrecipitationUnit
import io.github.hunterfenix.nimbus.core.model.PressureUnit
import io.github.hunterfenix.nimbus.core.model.TemperatureUnit
import io.github.hunterfenix.nimbus.core.model.UnitPreferences
import io.github.hunterfenix.nimbus.core.model.UnitSettings
import io.github.hunterfenix.nimbus.core.model.WindSpeedUnit
import io.github.hunterfenix.nimbus.core.ui.units.RegionalUnits

const val SOURCE_CODE_URL = "https://github.com/Hunterfenix/Nimbus"
private const val LICENSE_URL = "https://www.gnu.org/licenses/gpl-3.0.html"

/** Tutto ciò che la schermata impostazioni mostra. */
data class SettingsUiState(
    val appVersion: String,
    val language: AppLanguage = AppLanguage.System,
    val appearance: Appearance? = null,
    val forecastDays: Int = SettingsRepository.DEFAULT_FORECAST_DAYS,
    val unitSettings: UnitSettings = UnitSettings(),
    /** Unità della regione del telefono: quelle usate dove l'utente lascia "automatica". */
    val unitDefaults: UnitPreferences = UnitPreferences(),
    val locationMode: LocationMode = LocationMode.Off,
    val locationStatus: DeviceLocationStatus = DeviceLocationStatus.Idle,
    val locationDenied: Boolean = false,
    val alertsOn: Boolean = false,
    val snowTrackerOn: Boolean = false,
    val snowCoverOn: Boolean = false,
    val notificationsDenied: Boolean = false,
    val gadgetbridge: SettingsViewModel.GadgetbridgeUi = SettingsViewModel.GadgetbridgeUi(),
)

/** Azioni della schermata impostazioni (i permessi sono già gestiti da chi le fornisce). */
class SettingsActions(
    val onBack: () -> Unit = {},
    val onLanguage: (AppLanguage) -> Unit = {},
    val onTheme: (ThemeMode) -> Unit = {},
    val onDynamicColor: (Boolean) -> Unit = {},
    val onForecastDays: (Int) -> Unit = {},
    val onUnits: (UnitSettings) -> Unit = {},
    val onLocationMode: (LocationMode) -> Unit = {},
    val onAlerts: (Boolean) -> Unit = {},
    val onSnowTracker: (Boolean) -> Unit = {},
    val onSnowCover: (Boolean) -> Unit = {},
    val onGadgetbridge: (Boolean) -> Unit = {},
    val onSendGadgetbridge: () -> Unit = {},
    val onOpenUrl: (String) -> Unit = {},
)

/**
 * Impostazioni dell'app, raggruppate per argomento invece che sparse nelle schermate:
 * generali (lingua, tema), posizione, notifiche, dispositivi collegati, informazioni.
 */
@Composable
fun SettingsScreen(
    appVersion: String,
    onBack: () -> Unit,
    viewModel: SettingsViewModel = koinViewModel(),
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val uriHandler = LocalUriHandler.current
    // Letta dal sistema (o dalle preferenze prima di Android 13): cambiando lingua l'Activity
    // viene ricreata e questo valore si rilegge.
    val language = remember { AppLocales.selected(context) }
    val appearance by viewModel.appearance.collectAsStateWithLifecycle()
    val forecastDays by viewModel.forecastDays.collectAsStateWithLifecycle()
    val unitSettings by viewModel.unitSettings.collectAsStateWithLifecycle()
    val unitDefaults = remember(LocalConfiguration.current) { RegionalUnits.defaults() }
    val locationMode by viewModel.locationMode.collectAsStateWithLifecycle()
    val locationStatus by viewModel.locationStatus.collectAsStateWithLifecycle()
    val locationDenied by viewModel.permissionDenied.collectAsStateWithLifecycle()
    val alertsOn by viewModel.alertNotifications.collectAsStateWithLifecycle()
    val snowTrackerOn by viewModel.snowTracker.collectAsStateWithLifecycle()
    val snowCoverOn by viewModel.snowCover.collectAsStateWithLifecycle()
    val gadgetbridge by viewModel.gadgetbridge.collectAsStateWithLifecycle()
    val requestLocationMode = rememberLocationModeRequest(viewModel::onLocationModeChosen)
    var notificationsDenied by rememberSaveable { mutableStateOf(false) }
    // Due interruttori condividono lo stesso permesso: si ricorda quale l'ha chiesto.
    var permissionFor by rememberSaveable { mutableStateOf(NOTIFY_ALERTS) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsDenied = !granted
        if (granted) {
            if (permissionFor == NOTIFY_SNOW) viewModel.setSnowTracker(true) else viewModel.setAlertNotifications(true)
        }
    }
    fun withNotificationPermission(target: String, on: Boolean, apply: (Boolean) -> Unit) {
        val needsPermission = on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            permissionFor = target
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            apply(on)
        }
    }
    LifecycleResumeEffect(Unit) {
        viewModel.checkGadgetbridge() // può essere stato installato nel frattempo
        onPauseOrDispose { }
    }

    SettingsContent(
        state = SettingsUiState(
            appVersion = appVersion,
            language = language,
            appearance = appearance,
            forecastDays = forecastDays,
            unitSettings = unitSettings,
            unitDefaults = unitDefaults,
            locationMode = locationMode,
            locationStatus = locationStatus,
            locationDenied = locationDenied,
            alertsOn = alertsOn,
            snowTrackerOn = snowTrackerOn,
            snowCoverOn = snowCoverOn,
            notificationsDenied = notificationsDenied,
            gadgetbridge = gadgetbridge,
        ),
        actions = SettingsActions(
            onBack = onBack,
            onLanguage = { choice ->
                if (choice != language) {
                    AppLocales.select(context, choice)
                    // Da Android 13 il sistema ricrea l'Activity da solo.
                    if (AppLocales.needsManualRecreate) activity?.recreate()
                }
            },
            onTheme = viewModel::setThemeMode,
            onDynamicColor = viewModel::setDynamicColor,
            onForecastDays = viewModel::setForecastDays,
            onUnits = viewModel::setUnitSettings,
            onLocationMode = requestLocationMode,
            onAlerts = { on -> withNotificationPermission(NOTIFY_ALERTS, on, viewModel::setAlertNotifications) },
            onSnowTracker = { on -> withNotificationPermission(NOTIFY_SNOW, on, viewModel::setSnowTracker) },
            onSnowCover = viewModel::setSnowCover,
            onGadgetbridge = viewModel::setGadgetbridge,
            onSendGadgetbridge = viewModel::sendGadgetbridgeNow,
            onOpenUrl = { uriHandler.openUri(it) },
        ),
    )
}

/** Contenuto senza stato della schermata impostazioni (è ciò che renderizzano gli screenshot test). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsContent(state: SettingsUiState, actions: SettingsActions) {
    val language = state.language
    val appearance = state.appearance
    val locationMode = state.locationMode
    val locationStatus = state.locationStatus
    val locationDenied = state.locationDenied
    val gadgetbridge = state.gadgetbridge
    var dialog by rememberSaveable { mutableStateOf<SettingsDialog?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = actions.onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.settings_back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 32.dp)) {
            // --- Generali
            item { SectionHeader(stringResource(R.string.settings_section_general)) }
            item {
                SettingRow(stringResource(R.string.settings_language), languageLabel(language)) { dialog = SettingsDialog.Language }
            }
            appearance?.let { a ->
                item {
                    SettingRow(stringResource(R.string.settings_theme), themeLabel(a.theme)) { dialog = SettingsDialog.Theme }
                }
                // I colori dallo sfondo esistono solo da Android 12.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    item {
                        SwitchRow(
                            title = stringResource(R.string.settings_dynamic_color),
                            description = stringResource(R.string.settings_dynamic_color_desc),
                            checked = a.dynamicColor,
                            onCheckedChange = actions.onDynamicColor,
                        )
                    }
                }
            }

            // --- Previsione
            item { Divider() }
            item { SectionHeader(stringResource(R.string.settings_section_forecast)) }
            item {
                SettingRow(
                    stringResource(R.string.settings_forecast_days),
                    pluralStringResource(R.plurals.settings_days, state.forecastDays, state.forecastDays),
                ) { dialog = SettingsDialog.ForecastDays }
            }
            item {
                SwitchRow(
                    title = stringResource(R.string.settings_snow_cover),
                    description = stringResource(R.string.settings_snow_cover_desc),
                    checked = state.snowCoverOn,
                    onCheckedChange = actions.onSnowCover,
                )
            }

            // --- Unità di misura
            item { Divider() }
            item { SectionHeader(stringResource(R.string.settings_section_units)) }
            item {
                SettingRow(
                    stringResource(R.string.settings_unit_temperature),
                    unitChoiceLabel(state.unitSettings.temperature, state.unitDefaults.temperature) { temperatureUnitLabel(it) },
                ) { dialog = SettingsDialog.Temperature }
            }
            item {
                SettingRow(
                    stringResource(R.string.settings_unit_wind),
                    unitChoiceLabel(state.unitSettings.windSpeed, state.unitDefaults.windSpeed) { windUnitLabel(it) },
                ) { dialog = SettingsDialog.Wind }
            }
            item {
                SettingRow(
                    stringResource(R.string.settings_unit_pressure),
                    unitChoiceLabel(state.unitSettings.pressure, state.unitDefaults.pressure) { pressureUnitLabel(it) },
                ) { dialog = SettingsDialog.Pressure }
            }
            item {
                SettingRow(
                    stringResource(R.string.settings_unit_precipitation),
                    unitChoiceLabel(state.unitSettings.precipitation, state.unitDefaults.precipitation) { precipitationUnitLabel(it) },
                ) { dialog = SettingsDialog.Precipitation }
            }

            // --- Posizione
            item { Divider() }
            item { SectionHeader(stringResource(UiR.string.location_mode_title)) }
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LocationModeSelector(locationMode, actions.onLocationMode)
                    locationProblem(locationMode, locationStatus, locationDenied)?.let {
                        Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (locationDenied || (locationMode != LocationMode.Off && locationStatus == DeviceLocationStatus.NoPermission)) {
                        OpenAppSettingsButton()
                    }
                    if (locationMode != LocationMode.Off) {
                        Text(
                            stringResource(UiR.string.location_background_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // --- Notifiche
            item { Divider() }
            item { SectionHeader(stringResource(R.string.settings_section_notifications)) }
            item {
                SwitchRow(
                    title = stringResource(R.string.settings_alerts),
                    description = stringResource(R.string.settings_alerts_desc),
                    checked = state.alertsOn,
                    onCheckedChange = actions.onAlerts,
                )
            }
            item {
                SwitchRow(
                    title = stringResource(R.string.settings_snow_tracker),
                    description = stringResource(R.string.settings_snow_tracker_desc),
                    checked = state.snowTrackerOn,
                    onCheckedChange = actions.onSnowTracker,
                )
            }
            if (state.notificationsDenied) {
                item {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        Text(
                            stringResource(R.string.settings_notifications_blocked),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        OpenAppSettingsButton()
                    }
                }
            }

            // --- Dispositivi collegati
            item { Divider() }
            item { SectionHeader(stringResource(R.string.settings_section_devices)) }
            item {
                SwitchRow(
                    title = stringResource(R.string.gadgetbridge_title),
                    description = stringResource(
                        when {
                            !gadgetbridge.available -> R.string.gadgetbridge_missing
                            gadgetbridge.enabled -> R.string.gadgetbridge_on
                            else -> R.string.gadgetbridge_off
                        },
                    ),
                    checked = gadgetbridge.enabled,
                    enabled = gadgetbridge.available || gadgetbridge.enabled,
                    onCheckedChange = actions.onGadgetbridge,
                )
            }
            if (gadgetbridge.enabled && gadgetbridge.available) {
                item {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            gadgetbridge.lastSent?.let {
                                if (it > 0) pluralStringResource(R.plurals.gadgetbridge_sent, it, it) else stringResource(R.string.gadgetbridge_nothing)
                            }.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = actions.onSendGadgetbridge) { Text(stringResource(R.string.gadgetbridge_send_now)) }
                    }
                }
            }

            // --- Informazioni
            item { Divider() }
            item { SectionHeader(stringResource(R.string.settings_section_about)) }
            item { SettingRow(stringResource(R.string.settings_version), state.appVersion, onClick = null) }
            item { SettingRow(stringResource(R.string.settings_privacy), stringResource(R.string.settings_privacy_desc), onClick = null) }
            item {
                SettingRow(stringResource(R.string.settings_source), SOURCE_CODE_URL.removePrefix("https://")) {
                    actions.onOpenUrl(SOURCE_CODE_URL)
                }
            }
            item {
                SettingRow(stringResource(R.string.settings_license), stringResource(R.string.settings_license_desc)) {
                    actions.onOpenUrl(LICENSE_URL)
                }
            }
            item { SettingRow(stringResource(R.string.settings_data), stringResource(R.string.settings_data_desc), onClick = null) }
        }
    }

    when (dialog) {
        SettingsDialog.Language -> ChoiceDialog(
            title = stringResource(R.string.settings_language),
            options = AppLanguage.entries,
            selected = language,
            label = { languageLabel(it) },
            onDismiss = { dialog = null },
            onSelect = { choice ->
                dialog = null
                actions.onLanguage(choice)
            },
        )
        SettingsDialog.Theme -> ChoiceDialog(
            title = stringResource(R.string.settings_theme),
            options = ThemeMode.entries,
            selected = appearance?.theme ?: ThemeMode.System,
            label = { themeLabel(it) },
            onDismiss = { dialog = null },
            onSelect = { choice ->
                dialog = null
                actions.onTheme(choice)
            },
        )
        SettingsDialog.ForecastDays -> ChoiceDialog(
            title = stringResource(R.string.settings_forecast_days),
            options = SettingsRepository.FORECAST_DAY_OPTIONS,
            selected = state.forecastDays,
            label = { pluralStringResource(R.plurals.settings_days, it, it) },
            onDismiss = { dialog = null },
            onSelect = { choice ->
                dialog = null
                actions.onForecastDays(choice)
            },
        )
        SettingsDialog.Temperature -> UnitDialog(
            R.string.settings_unit_temperature, TemperatureUnit.entries, state.unitSettings.temperature, state.unitDefaults.temperature,
            label = { temperatureUnitLabel(it) },
            onDismiss = { dialog = null },
        ) { dialog = null; actions.onUnits(state.unitSettings.copy(temperature = it)) }
        SettingsDialog.Wind -> UnitDialog(
            R.string.settings_unit_wind, WindSpeedUnit.entries, state.unitSettings.windSpeed, state.unitDefaults.windSpeed,
            label = { windUnitLabel(it) },
            onDismiss = { dialog = null },
        ) { dialog = null; actions.onUnits(state.unitSettings.copy(windSpeed = it)) }
        SettingsDialog.Pressure -> UnitDialog(
            R.string.settings_unit_pressure, PressureUnit.entries, state.unitSettings.pressure, state.unitDefaults.pressure,
            label = { pressureUnitLabel(it) },
            onDismiss = { dialog = null },
        ) { dialog = null; actions.onUnits(state.unitSettings.copy(pressure = it)) }
        SettingsDialog.Precipitation -> UnitDialog(
            R.string.settings_unit_precipitation, PrecipitationUnit.entries, state.unitSettings.precipitation, state.unitDefaults.precipitation,
            label = { precipitationUnitLabel(it) },
            onDismiss = { dialog = null },
        ) { dialog = null; actions.onUnits(state.unitSettings.copy(precipitation = it)) }
        null -> Unit
    }
}

private enum class SettingsDialog { Language, Theme, ForecastDays, Temperature, Wind, Pressure, Precipitation }

/** "Automatica: Celsius (°C)" se l'utente non ha scelto, altrimenti l'unità scelta. */
@Composable
private fun <U> unitChoiceLabel(choice: U?, default: U, label: @Composable (U) -> String): String =
    if (choice == null) stringResource(R.string.settings_unit_automatic, label(default)) else label(choice)

/** Scelta di un'unità: la prima voce è "automatica" (null), con l'unità della regione tra parentesi. */
@Composable
private fun <U : Any> UnitDialog(
    title: Int,
    units: List<U>,
    selected: U?,
    default: U,
    label: @Composable (U) -> String,
    onDismiss: () -> Unit,
    onSelect: (U?) -> Unit,
) {
    ChoiceDialog(
        title = stringResource(title),
        options = listOf<U?>(null) + units,
        selected = selected,
        label = { u -> if (u == null) stringResource(R.string.settings_unit_automatic, label(default)) else label(u) },
        onDismiss = onDismiss,
        onSelect = onSelect,
    )
}

@Composable
private fun temperatureUnitLabel(u: TemperatureUnit) = stringResource(
    when (u) {
        TemperatureUnit.Celsius -> R.string.unit_celsius
        TemperatureUnit.Fahrenheit -> R.string.unit_fahrenheit
    },
)

@Composable
private fun windUnitLabel(u: WindSpeedUnit) = stringResource(
    when (u) {
        WindSpeedUnit.KilometersPerHour -> R.string.unit_kmh
        WindSpeedUnit.MetersPerSecond -> R.string.unit_ms
        WindSpeedUnit.MilesPerHour -> R.string.unit_mph
        WindSpeedUnit.Knots -> R.string.unit_knots
    },
)

@Composable
private fun pressureUnitLabel(u: PressureUnit) = stringResource(
    when (u) {
        PressureUnit.Hectopascal -> R.string.unit_hpa
        PressureUnit.MillimetersOfMercury -> R.string.unit_mmhg
        PressureUnit.InchesOfMercury -> R.string.unit_inhg
    },
)

@Composable
private fun precipitationUnitLabel(u: PrecipitationUnit) = stringResource(
    when (u) {
        PrecipitationUnit.Millimeters -> R.string.unit_mm
        PrecipitationUnit.Inches -> R.string.unit_inches
    },
)

private fun locationProblem(mode: LocationMode, status: DeviceLocationStatus, denied: Boolean): Int? = when {
    denied -> UiR.string.location_status_no_permission
    mode == LocationMode.Off -> null
    status == DeviceLocationStatus.Locating -> UiR.string.location_status_locating
    status == DeviceLocationStatus.NoPermission -> UiR.string.location_status_no_permission
    status == DeviceLocationStatus.LocationDisabled -> UiR.string.location_status_disabled
    status == DeviceLocationStatus.NotFound -> UiR.string.location_status_not_found
    else -> null
}

/** Le lingue si mostrano nella loro lingua ("Italiano", "English"): così le trova anche chi non capisce quella attuale. */
@Composable
private fun languageLabel(language: AppLanguage): String = when (language) {
    AppLanguage.System -> stringResource(R.string.settings_language_system)
    AppLanguage.English -> "English"
    AppLanguage.Italian -> "Italiano"
}

@Composable
private fun themeLabel(mode: ThemeMode): String = stringResource(
    when (mode) {
        ThemeMode.System -> R.string.settings_theme_system
        ThemeMode.Light -> R.string.settings_theme_light
        ThemeMode.Dark -> R.string.settings_theme_dark
    },
)

@Composable
private fun Divider() {
    HorizontalDivider(Modifier.padding(top = 8.dp))
}

@Composable
internal fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

/** Riga con titolo e valore attuale; [onClick] null = solo informativa. */
@Composable
internal fun SettingRow(title: String, value: String?, onClick: (() -> Unit)?) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = value?.let { { Text(it) } },
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
    )
}

/** Riga con interruttore: si attiva toccando tutta la riga, non solo lo switch. */
@Composable
internal fun SwitchRow(
    title: String,
    description: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = description?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        modifier = Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
    )
}

@Composable
internal fun <T> ChoiceDialog(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.selectableGroup()) {
                options.forEach { option ->
                    ListItem(
                        headlineContent = { Text(label(option)) },
                        leadingContent = { RadioButton(selected = option == selected, onClick = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = option == selected, role = Role.RadioButton) { onSelect(option) },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_cancel)) } },
    )
}

private const val NOTIFY_ALERTS = "alerts"
private const val NOTIFY_SNOW = "snow"
