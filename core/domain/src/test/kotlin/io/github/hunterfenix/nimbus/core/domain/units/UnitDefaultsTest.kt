package io.github.hunterfenix.nimbus.core.domain.units

import io.github.hunterfenix.nimbus.core.model.PrecipitationUnit
import io.github.hunterfenix.nimbus.core.model.PressureUnit
import io.github.hunterfenix.nimbus.core.model.TemperatureUnit
import io.github.hunterfenix.nimbus.core.model.UnitPreferences
import io.github.hunterfenix.nimbus.core.model.UnitSettings
import io.github.hunterfenix.nimbus.core.model.WindSpeedUnit
import kotlin.test.Test
import kotlin.test.assertEquals

class UnitDefaultsTest {
    @Test fun `united states use customary units`() = assertEquals(
        UnitPreferences(TemperatureUnit.Fahrenheit, WindSpeedUnit.MilesPerHour, PressureUnit.InchesOfMercury, PrecipitationUnit.Inches),
        UnitDefaults.forRegion("US"),
    )

    @Test fun `united kingdom mixes celsius and mph`() = assertEquals(
        UnitPreferences(TemperatureUnit.Celsius, WindSpeedUnit.MilesPerHour, PressureUnit.Hectopascal, PrecipitationUnit.Millimeters),
        UnitDefaults.forRegion("gb"),
    )

    @Test fun `nordic and eastern conventions`() {
        assertEquals(WindSpeedUnit.MetersPerSecond, UnitDefaults.forRegion("NO").windSpeed)
        assertEquals(PressureUnit.Hectopascal, UnitDefaults.forRegion("NO").pressure)
        assertEquals(PressureUnit.MillimetersOfMercury, UnitDefaults.forRegion("RU").pressure)
    }

    @Test fun `everyone else and unknown regions are metric`() {
        assertEquals(UnitPreferences(), UnitDefaults.forRegion("IT"))
        assertEquals(UnitPreferences(), UnitDefaults.forRegion(""))
        assertEquals(UnitPreferences(), UnitDefaults.forRegion(null))
    }

    @Test fun `explicit choices override the regional defaults one by one`() {
        val resolved = UnitSettings(temperature = TemperatureUnit.Celsius).resolve(UnitDefaults.forRegion("US"))
        assertEquals(TemperatureUnit.Celsius, resolved.temperature)
        assertEquals(WindSpeedUnit.MilesPerHour, resolved.windSpeed) // il resto resta automatico
    }
}
