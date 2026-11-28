package io.github.hunterfenix.nimbus.core.domain.weather

import io.github.hunterfenix.nimbus.core.model.WeatherCode
import kotlin.test.Test
import kotlin.test.assertEquals

class WeatherCodeTest {
    @Test fun `known codes map to their category`() {
        assertEquals(WeatherCode.ClearSky, WeatherCode.fromWmo(0))
        assertEquals(WeatherCode.Category.Thunderstorm, WeatherCode.fromWmo(99).category)
        assertEquals(WeatherCode.Category.Showers, WeatherCode.fromWmo(81).category)
    }

    @Test fun `unknown and null codes never crash`() {
        assertEquals(WeatherCode.Unknown, WeatherCode.fromWmo(42))
        assertEquals(WeatherCode.Unknown, WeatherCode.fromWmo(null))
    }

    @Test fun `wmo codes are unique`() {
        val codes = WeatherCode.entries.map { it.wmo }
        assertEquals(codes.size, codes.toSet().size)
    }
}
