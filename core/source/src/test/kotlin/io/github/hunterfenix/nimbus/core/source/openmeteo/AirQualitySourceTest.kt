package io.github.hunterfenix.nimbus.core.source.openmeteo

import io.github.hunterfenix.nimbus.core.model.Pollen
import io.github.hunterfenix.nimbus.core.source.http.HttpClientFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AirQualitySourceTest {
    @Test fun `real air quality response`() {
        val raw = javaClass.getResource("/air_quality_real.json")!!.readText()
        val aq = OpenMeteoAirQualitySource(HttpClientFactory.create("t")).parse(raw)
        assertEquals("Europe/Rome", aq.zone.id)
        assertEquals(38.0, aq.current!!.europeanAqi)
        assertEquals(13.9, aq.current!!.pm25)
        assertEquals(96, aq.hourly.size) // 4 giorni
        // Pollini: a novembre 0, e null oltre il loro orizzonte (ultime 22 ore).
        assertEquals(0.0, aq.hourly.first().pollen[Pollen.Grass])
        assertNull(aq.hourly.last().pollen[Pollen.Olive])
    }
}
