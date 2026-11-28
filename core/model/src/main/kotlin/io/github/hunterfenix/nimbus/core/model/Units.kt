package io.github.hunterfenix.nimbus.core.model

enum class TemperatureUnit { Celsius, Fahrenheit }
enum class WindSpeedUnit { KilometersPerHour, MetersPerSecond, Knots }
enum class PressureUnit { Hectopascal, MillimetersOfMercury }
enum class PrecipitationUnit { Millimeters, Inches }

/** Preferenze di unità (la schermata impostazioni arriva più avanti; il default è metrico). */
data class UnitPreferences(
    val temperature: TemperatureUnit = TemperatureUnit.Celsius,
    val windSpeed: WindSpeedUnit = WindSpeedUnit.KilometersPerHour,
    val pressure: PressureUnit = PressureUnit.Hectopascal,
    val precipitation: PrecipitationUnit = PrecipitationUnit.Millimeters,
)
