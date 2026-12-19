package io.github.hunterfenix.nimbus.core.ui.icons

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.AcUnit
import androidx.compose.material.icons.outlined.SatelliteAlt
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Masks
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Umbrella
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.WbTwilight
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.outlined.Grass
import androidx.compose.material.icons.outlined.NightsStay
import androidx.compose.material.icons.outlined.Phishing
import androidx.compose.material.icons.outlined.SolarPower

/**
 * Icone delle schede informative: la stessa grandezza ha sempre la stessa icona, in tutte le
 * schermate, così si riconosce a colpo d'occhio. Solo icone vettoriali Material (contorno),
 * niente emoji: si colorano col tema e restano nitide a ogni densità.
 */
object InfoIcons {
    // Grandezze
    val Wind: ImageVector get() = Icons.Outlined.Air
    val Humidity: ImageVector get() = Icons.Outlined.WaterDrop
    val Pressure: ImageVector get() = Icons.Outlined.Speed
    val Clouds: ImageVector get() = Icons.Outlined.Cloud
    val Uv: ImageVector get() = Icons.Outlined.WbSunny
    val Visibility: ImageVector get() = Icons.Outlined.Visibility
    val Sun: ImageVector get() = Icons.Outlined.WbTwilight
    val Precipitation: ImageVector get() = Icons.Outlined.Umbrella

    // Sezioni
    val Nowcast: ImageVector get() = Icons.Outlined.Timer
    val Hourly: ImageVector get() = Icons.Outlined.Schedule
    val Daily: ImageVector get() = Icons.Outlined.CalendarMonth
    val Charts: ImageVector get() = Icons.AutoMirrored.Outlined.ShowChart
    val AirQuality: ImageVector get() = Icons.Outlined.Masks
    val Alerts: ImageVector get() = Icons.Outlined.WarningAmber
    val Model: ImageVector get() = Icons.Outlined.Insights
    val Activities: ImageVector get() = Icons.Outlined.Explore
    val Snow: ImageVector get() = Icons.Outlined.AcUnit
    val Satellite: ImageVector get() = Icons.Outlined.SatelliteAlt

    // Profili attività
    val Astro: ImageVector get() = Icons.Outlined.NightsStay
    val Outdoor: ImageVector get() = Icons.Outlined.Phishing
    val Garden: ImageVector get() = Icons.Outlined.Grass
    val Solar: ImageVector get() = Icons.Outlined.SolarPower
}
