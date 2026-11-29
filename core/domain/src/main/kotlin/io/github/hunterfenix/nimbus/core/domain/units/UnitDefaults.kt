package io.github.hunterfenix.nimbus.core.domain.units

import io.github.hunterfenix.nimbus.core.model.PrecipitationUnit
import io.github.hunterfenix.nimbus.core.model.PressureUnit
import io.github.hunterfenix.nimbus.core.model.TemperatureUnit
import io.github.hunterfenix.nimbus.core.model.UnitPreferences
import io.github.hunterfenix.nimbus.core.model.WindSpeedUnit

/**
 * Unità abituali nei bollettini meteo di una regione (codice paese ISO 3166-1), usate quando
 * l'utente lascia "automatico":
 *  - Stati Uniti e territori, Liberia, Myanmar: °F, mph, inHg, pollici;
 *  - Regno Unito: °C, mph, hPa (millibar), mm;
 *  - paesi nordici: vento in m/s;
 *  - Russia, Bielorussia, Ucraina, Kazakistan: vento in m/s e pressione in mmHg;
 *  - tutti gli altri: °C, km/h, hPa, mm.
 */
object UnitDefaults {
    private val US_CUSTOMARY = setOf("US", "PR", "GU", "VI", "AS", "MP", "UM", "LR", "MM")
    private val FAHRENHEIT = US_CUSTOMARY + setOf("BS", "BZ", "KY", "PW", "FM", "MH")
    private val MPH = US_CUSTOMARY + setOf("GB", "IM", "JE", "GG")
    private val METERS_PER_SECOND = setOf("NO", "SE", "FI", "DK", "IS", "RU", "BY", "UA", "KZ")
    private val MMHG = setOf("RU", "BY", "UA", "KZ")

    fun forRegion(countryCode: String?): UnitPreferences {
        val c = countryCode?.uppercase().orEmpty()
        return UnitPreferences(
            temperature = if (c in FAHRENHEIT) TemperatureUnit.Fahrenheit else TemperatureUnit.Celsius,
            windSpeed = when (c) {
                in MPH -> WindSpeedUnit.MilesPerHour
                in METERS_PER_SECOND -> WindSpeedUnit.MetersPerSecond
                else -> WindSpeedUnit.KilometersPerHour
            },
            pressure = when (c) {
                in US_CUSTOMARY -> PressureUnit.InchesOfMercury
                in MMHG -> PressureUnit.MillimetersOfMercury
                else -> PressureUnit.Hectopascal
            },
            precipitation = if (c in US_CUSTOMARY) PrecipitationUnit.Inches else PrecipitationUnit.Millimeters,
        )
    }
}
