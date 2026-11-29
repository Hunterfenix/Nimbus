package io.github.hunterfenix.nimbus.core.model

enum class TemperatureUnit { Celsius, Fahrenheit }
enum class WindSpeedUnit { KilometersPerHour, MetersPerSecond, MilesPerHour, Knots }
enum class PressureUnit { Hectopascal, MillimetersOfMercury, InchesOfMercury }
enum class PrecipitationUnit { Millimeters, Inches }

/** Unità effettivamente usate per mostrare i dati (i dati restano sempre metrici). */
data class UnitPreferences(
    val temperature: TemperatureUnit = TemperatureUnit.Celsius,
    val windSpeed: WindSpeedUnit = WindSpeedUnit.KilometersPerHour,
    val pressure: PressureUnit = PressureUnit.Hectopascal,
    val precipitation: PrecipitationUnit = PrecipitationUnit.Millimeters,
)

/**
 * Scelte dell'utente: null = automatico, cioè l'unità abituale nella regione del telefono
 * (vedi UnitDefaults). Si salvano le scelte, non le unità risolte, così un telefono portato
 * in un altro paese segue le nuove convenzioni finché l'utente non ne ha fissata una.
 */
data class UnitSettings(
    val temperature: TemperatureUnit? = null,
    val windSpeed: WindSpeedUnit? = null,
    val pressure: PressureUnit? = null,
    val precipitation: PrecipitationUnit? = null,
) {
    fun resolve(defaults: UnitPreferences) = UnitPreferences(
        temperature = temperature ?: defaults.temperature,
        windSpeed = windSpeed ?: defaults.windSpeed,
        pressure = pressure ?: defaults.pressure,
        precipitation = precipitation ?: defaults.precipitation,
    )
}
