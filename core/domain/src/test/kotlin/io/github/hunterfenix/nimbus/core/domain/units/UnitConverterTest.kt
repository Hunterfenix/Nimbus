package io.github.hunterfenix.nimbus.core.domain.units

import io.github.hunterfenix.nimbus.core.model.PrecipitationUnit
import io.github.hunterfenix.nimbus.core.model.PressureUnit
import io.github.hunterfenix.nimbus.core.model.TemperatureUnit
import io.github.hunterfenix.nimbus.core.model.WindSpeedUnit
import kotlin.test.Test
import kotlin.test.assertEquals

class UnitConverterTest {
    @Test fun temperature() {
        assertEquals(32.0, UnitConverter.temperature(0.0, TemperatureUnit.Fahrenheit), 1e-9)
        assertEquals(-40.0, UnitConverter.temperature(-40.0, TemperatureUnit.Fahrenheit), 1e-9)
        assertEquals(21.5, UnitConverter.temperature(21.5, TemperatureUnit.Celsius), 1e-9)
    }

    @Test fun wind() {
        assertEquals(10.0, UnitConverter.windSpeed(36.0, WindSpeedUnit.MetersPerSecond), 1e-9)
        assertEquals(10.0, UnitConverter.windSpeed(18.52, WindSpeedUnit.Knots), 1e-9)
        assertEquals(10.0, UnitConverter.windSpeed(16.09344, WindSpeedUnit.MilesPerHour), 1e-9)
    }

    @Test fun pressureAndPrecipitation() {
        assertEquals(760.0, UnitConverter.pressure(1013.25, PressureUnit.MillimetersOfMercury), 0.01)
        assertEquals(29.92, UnitConverter.pressure(1013.25, PressureUnit.InchesOfMercury), 0.01)
        assertEquals(9.0, UnitConverter.temperatureDelta(5.0, TemperatureUnit.Fahrenheit), 1e-9) // ampiezza, non temperatura
        assertEquals(1.0, UnitConverter.precipitation(25.4, PrecipitationUnit.Inches), 1e-9)
    }

    @Test fun compass() {
        assertEquals(0, UnitConverter.compassSector(0.0))      // N
        assertEquals(0, UnitConverter.compassSector(355.0))    // N
        assertEquals(4, UnitConverter.compassSector(90.0))     // E
        assertEquals(1, UnitConverter.compassSector(11.25))    // NNE (bordo incluso)
        assertEquals(12, UnitConverter.compassSector(-90.0))   // W
        assertEquals(8, UnitConverter.compassSector(180.0))    // S
    }
}
