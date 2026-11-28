package io.github.hunterfenix.nimbus.core.domain.air

import io.github.hunterfenix.nimbus.core.domain.air.AirQualityScale.Pollutant
import io.github.hunterfenix.nimbus.core.domain.air.AirQualityScale.PollenLevel
import io.github.hunterfenix.nimbus.core.model.AqiLevel
import io.github.hunterfenix.nimbus.core.model.Pollen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AirQualityScaleTest {
    @Test fun `eaqi classes with upper bound exclusive`() {
        assertEquals(AqiLevel.Good, AirQualityScale.level(19.9, Pollutant.Aqi))
        assertEquals(AqiLevel.Fair, AirQualityScale.level(20.0, Pollutant.Aqi))
        assertEquals(AqiLevel.Fair, AirQualityScale.level(38.0, Pollutant.Aqi)) // Guidonia stanotte
        assertEquals(AqiLevel.VeryPoor, AirQualityScale.level(99.0, Pollutant.Aqi))
        assertEquals(AqiLevel.ExtremelyPoor, AirQualityScale.level(100.0, Pollutant.Aqi))
        assertNull(AirQualityScale.level(null, Pollutant.Aqi))
    }

    @Test fun `pollutant tables`() {
        assertEquals(AqiLevel.Fair, AirQualityScale.level(13.9, Pollutant.Pm25))
        assertEquals(AqiLevel.Moderate, AirQualityScale.level(15.0, Pollutant.Pm25))
        assertEquals(AqiLevel.Fair, AirQualityScale.level(15.7, Pollutant.Pm10))
        assertEquals(AqiLevel.Good, AirQualityScale.level(20.0, Pollutant.Ozone))
        assertEquals(AqiLevel.Poor, AirQualityScale.level(130.0, Pollutant.SulphurDioxide))
    }

    @Test fun `pollen levels depend on the species`() {
        assertEquals(PollenLevel.None, AirQualityScale.pollenLevel(0.0, Pollen.Grass))
        assertEquals(PollenLevel.High, AirQualityScale.pollenLevel(30.0, Pollen.Grass))
        assertEquals(PollenLevel.Low, AirQualityScale.pollenLevel(5.0, Pollen.Birch))
    }
}
