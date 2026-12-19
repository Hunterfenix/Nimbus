package io.github.hunterfenix.nimbus.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.hunterfenix.nimbus.feature.forecast.ForecastHomeScreen
import io.github.hunterfenix.nimbus.feature.forecast.compare.CompareScreen
import io.github.hunterfenix.nimbus.BuildConfig
import io.github.hunterfenix.nimbus.feature.locations.LocationsScreen
import io.github.hunterfenix.nimbus.feature.radar.RadarScreen
import io.github.hunterfenix.nimbus.feature.activities.ActivitiesScreen
import io.github.hunterfenix.nimbus.feature.activities.ActivitiesSummaryCard
import io.github.hunterfenix.nimbus.feature.activities.SnowCoverCard
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.unit.dp
import io.github.hunterfenix.nimbus.feature.settings.SettingsScreen
import kotlinx.serialization.Serializable

/**
 * Navigation 3: il back stack è una semplice lista di "chiavi" che possediamo noi.
 * Navigare = aggiungere/togliere elementi dalla lista; NavDisplay mostra l'ultima.
 * Le chiavi sono @Serializable così il back stack sopravvive alla morte del processo.
 */
@Serializable
data class HomeRoute(val targetLocationId: Long? = null) : NavKey

@Serializable
data object LocationsRoute : NavKey

@Serializable
data object SettingsRoute : NavKey

@Serializable
data class CompareRoute(val locationId: Long) : NavKey

@Serializable
data class RadarRoute(val focusLocationId: Long? = null) : NavKey

/** [tab] = indice di [io.github.hunterfenix.nimbus.feature.activities.ActivityTab]. */
@Serializable
data class ActivitiesRoute(val locationId: Long, val tab: Int = 0) : NavKey

@Composable
fun NimbusNavigation(openRadar: Boolean = false) {
    val backStack = if (openRadar) rememberNavBackStack(HomeRoute(), RadarRoute()) else rememberNavBackStack(HomeRoute())

    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryDecorators = listOf(
            // Stato "rememberSaveable" separato per ogni schermata del back stack…
            rememberSaveableStateHolderNavEntryDecorator(),
            // …e un ViewModelStore per schermata: i ViewModel vengono distrutti quando la
            // schermata esce dal back stack, non solo quando si chiude l'Activity.
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<HomeRoute> { key ->
                ForecastHomeScreen(
                    targetLocationId = key.targetLocationId,
                    onOpenLocations = { backStack.add(LocationsRoute) },
                    onOpenCompare = { id -> backStack.add(CompareRoute(id)) },
                    onOpenRadar = { id -> backStack.add(RadarRoute(id)) },
                    onOpenSettings = { backStack.add(SettingsRoute) },
                    extraCard = { id, active ->
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            SnowCoverCard(id, active)
                            ActivitiesSummaryCard(id, active, onOpen = { tab -> backStack.add(ActivitiesRoute(id, tab)) })
                        }
                    },
                )
            }
            entry<RadarRoute> { key ->
                RadarScreen(
                    focusLocationId = key.focusLocationId,
                    userAgent = "Nimbus/${BuildConfig.VERSION_NAME}",
                    onBack = { backStack.removeLastOrNull() },
                )
            }
            entry<ActivitiesRoute> { key ->
                ActivitiesScreen(locationId = key.locationId, initialTab = key.tab, onBack = { backStack.removeLastOrNull() })
            }
            entry<SettingsRoute> {
                SettingsScreen(appVersion = BuildConfig.VERSION_NAME, onBack = { backStack.removeLastOrNull() })
            }
            entry<CompareRoute> { key ->
                CompareScreen(locationId = key.locationId, onBack = { backStack.removeLastOrNull() })
            }
            entry<LocationsRoute> {
                LocationsScreen(
                    onBack = { backStack.removeLastOrNull() },
                    onOpenSettings = { backStack.add(SettingsRoute) },
                    onLocationSelected = { id ->
                        // Torna alla home puntando la località scelta (o appena aggiunta).
                        backStack.clear()
                        backStack.add(HomeRoute(id))
                    },
                )
            }
        },
    )
}
