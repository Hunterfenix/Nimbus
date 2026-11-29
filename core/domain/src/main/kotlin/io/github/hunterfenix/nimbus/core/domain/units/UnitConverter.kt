package io.github.hunterfenix.nimbus.core.domain.units

import io.github.hunterfenix.nimbus.core.model.PrecipitationUnit
import io.github.hunterfenix.nimbus.core.model.PressureUnit
import io.github.hunterfenix.nimbus.core.model.TemperatureUnit
import io.github.hunterfenix.nimbus.core.model.WindSpeedUnit

/**
 * Conversioni dalle unità "di lavoro" (°C, km/h, hPa, mm) a quelle scelte dall'utente.
 * Chiediamo SEMPRE i dati in metrico all'API: così la cache resta valida se l'utente
 * cambia unità, e il confronto tra modelli/fonti avviene sempre sulle stesse unità.
 */
object UnitConverter {
    fun temperature(celsius: Double, unit: TemperatureUnit): Double = when (unit) {
        TemperatureUnit.Celsius -> celsius
        TemperatureUnit.Fahrenheit -> celsius * 9.0 / 5.0 + 32.0
    }

    fun windSpeed(kmh: Double, unit: WindSpeedUnit): Double = when (unit) {
        WindSpeedUnit.KilometersPerHour -> kmh
        WindSpeedUnit.MetersPerSecond -> kmh / 3.6
        WindSpeedUnit.MilesPerHour -> kmh / 1.609344
        WindSpeedUnit.Knots -> kmh / 1.852 // 1 nodo = 1 miglio nautico (1852 m) all'ora
    }

    fun pressure(hPa: Double, unit: PressureUnit): Double = when (unit) {
        PressureUnit.Hectopascal -> hPa
        PressureUnit.MillimetersOfMercury -> hPa * 0.750061683
        PressureUnit.InchesOfMercury -> hPa * 0.0295299831
    }

    fun precipitation(mm: Double, unit: PrecipitationUnit): Double = when (unit) {
        PrecipitationUnit.Millimeters -> mm
        PrecipitationUnit.Inches -> mm / 25.4
    }

    /** Differenza di temperatura (es. ampiezza di un asse): senza lo scarto dello zero dei °F. */
    fun temperatureDelta(celsius: Double, unit: TemperatureUnit): Double = when (unit) {
        TemperatureUnit.Celsius -> celsius
        TemperatureUnit.Fahrenheit -> celsius * 9.0 / 5.0
    }

    /** Punto cardinale a 16 settori: (gradi + 11.25) / 22.5, modulo 16. 0° = da Nord. */
    fun compassSector(degrees: Double): Int = (((degrees % 360 + 360) % 360 + 11.25) / 22.5).toInt() % 16
}
