package io.github.hunterfenix.nimbus.widget

import android.content.Context
import io.github.hunterfenix.nimbus.core.data.repository.ForecastRepository
import io.github.hunterfenix.nimbus.core.data.repository.LocationRepository
import io.github.hunterfenix.nimbus.core.domain.forecast.ForecastSelectors
import io.github.hunterfenix.nimbus.core.model.UnitPreferences
import io.github.hunterfenix.nimbus.core.model.WeatherCode
import io.github.hunterfenix.nimbus.core.ui.format.WeatherFormatter
import io.github.hunterfenix.nimbus.core.ui.weather.iconRes
import io.github.hunterfenix.nimbus.core.ui.weather.labelRes
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import org.koin.core.context.GlobalContext
import io.github.hunterfenix.nimbus.core.ui.R as UiR
import io.github.hunterfenix.nimbus.core.ui.locale.AppLocales
import io.github.hunterfenix.nimbus.core.data.settings.SettingsRepository
import io.github.hunterfenix.nimbus.core.ui.units.RegionalUnits

/**
 * Tutto ciò che un widget mostra, già formattato in stringhe.
 * Le composable di Glance diventano RemoteViews (disegnate dal launcher): conviene che
 * ricevano solo testo e id di risorse, senza logica.
 */
data class WidgetSnapshot(
    val locationName: String,
    val temperature: String,
    val condition: String,
    val iconRes: Int,
    val maxMin: String,
    val updatedAt: String,
    val hours: List<Cell>,
    val days: List<Cell>,
) {
    data class Cell(val label: String, val iconRes: Int, val value: String, val extra: String?)
}

sealed interface WidgetContentState {
    data object NoLocation : WidgetContentState
    data class NoData(val locationName: String) : WidgetContentState
    data class Ready(val snapshot: WidgetSnapshot) : WidgetContentState
}

internal object WidgetSnapshotLoader {

    /** Oltre questa età il blocco "current" è vecchio: meglio l'ora corrente della serie oraria. */
    private val CURRENT_MAX_AGE: Duration = Duration.ofMinutes(45)

    suspend fun load(context: Context, now: Instant = Instant.now()): WidgetContentState {
        val koin = GlobalContext.get()
        val location = koin.get<LocationRepository>().primary() ?: return WidgetContentState.NoLocation
        val name = if (location.isDeviceLocation) context.getString(UiR.string.my_location) else location.name
        val state = koin.get<ForecastRepository>().observe(location.id).first()
        val forecast = state.forecast ?: return WidgetContentState.NoData(name)

        val locale = AppLocales.resolve(context.resources)
        val units = RegionalUnits.resolve(koin.get<SettingsRepository>().unitSettings.first())
        val fmt = WeatherFormatter(units, locale)
        val zone = forecast.zone
        val hour = ForecastSelectors.currentHour(forecast, now)
        val current = forecast.current?.takeIf { Duration.between(it.time, now) < CURRENT_MAX_AGE }
        val today = ForecastSelectors.today(forecast, now)
        val code = current?.weatherCode?.takeIf { it != WeatherCode.Unknown } ?: hour?.weatherCode
            ?: return WidgetContentState.NoData(name)
        val isDay = current?.isDay ?: hour?.isDay ?: true

        val hours = ForecastSelectors.upcomingHours(forecast, now, 7).drop(1).map { h ->
            WidgetSnapshot.Cell(
                label = fmt.hour(h.time, zone),
                iconRes = h.weatherCode.iconRes(h.isDay),
                value = fmt.temperature(h.temperature),
                extra = h.precipitationProbability?.takeIf { it >= 20 }?.let(fmt::percent),
            )
        }
        val days = ForecastSelectors.upcomingDays(forecast, now).take(4).mapIndexed { i, d ->
            WidgetSnapshot.Cell(
                label = if (i == 0) context.getString(R.string.widget_today) else fmt.weekdayShort(d.date),
                iconRes = d.weatherCode.iconRes(true),
                value = "${fmt.temperature(d.temperatureMax)} / ${fmt.temperature(d.temperatureMin)}",
                extra = d.precipitationProbabilityMax?.takeIf { it >= 20 }?.let(fmt::percent),
            )
        }

        return WidgetContentState.Ready(
            WidgetSnapshot(
                locationName = name,
                temperature = fmt.temperature(current?.temperature ?: hour?.temperature),
                condition = context.getString(code.labelRes()),
                iconRes = code.iconRes(isDay),
                maxMin = today?.let { "${fmt.temperature(it.temperatureMax)} / ${fmt.temperature(it.temperatureMin)}" }.orEmpty(),
                // Ora del DATO (download), nel fuso del telefono: è quella che interessa a chi guarda.
                updatedAt = context.getString(R.string.widget_updated, fmt.time(state.fetchedAt, ZoneId.systemDefault())),
                hours = hours,
                days = days,
            ),
        )
    }
}
