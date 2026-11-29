package io.github.hunterfenix.nimbus.core.ui.units

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import io.github.hunterfenix.nimbus.core.domain.units.UnitDefaults
import io.github.hunterfenix.nimbus.core.model.UnitPreferences
import io.github.hunterfenix.nimbus.core.model.UnitSettings
import io.github.hunterfenix.nimbus.core.ui.format.WeatherFormatter
import io.github.hunterfenix.nimbus.core.ui.locale.rememberAppLocale

/** Unità con cui mostrare i dati, risolte (scelte dell'utente + default della regione). */
val LocalUnitPreferences = compositionLocalOf { UnitPreferences() }

/** Formattatore con le unità scelte e la lingua mostrata dall'app. */
@Composable
fun rememberWeatherFormatter(): WeatherFormatter {
    val locale = rememberAppLocale()
    val units = LocalUnitPreferences.current
    return remember(locale, units) { WeatherFormatter(units, locale) }
}

/**
 * Unità di default dalla REGIONE del telefono, non dalla lingua dell'app: chi vive negli Stati
 * Uniti e usa l'app in italiano vuole comunque i °F. Si leggono le impostazioni di sistema
 * ([Resources.getSystem]), che non risentono della lingua scelta per la sola app.
 */
object RegionalUnits {
    fun phoneRegion(): String? {
        val locales = Resources.getSystem().configuration.locales
        return (0 until locales.size()).map { locales[it] }.firstOrNull { it.country.isNotEmpty() }?.country
    }

    fun defaults(): UnitPreferences = UnitDefaults.forRegion(phoneRegion())

    fun resolve(settings: UnitSettings): UnitPreferences = settings.resolve(defaults())
}
