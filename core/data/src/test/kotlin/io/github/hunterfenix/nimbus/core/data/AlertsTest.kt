package io.github.hunterfenix.nimbus.core.data

import io.github.hunterfenix.nimbus.core.data.alerts.AlertRepository
import io.github.hunterfenix.nimbus.core.data.alerts.RegionData
import io.github.hunterfenix.nimbus.core.model.AlertLevel
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.source.alerts.MeteoAlarmSource
import io.github.hunterfenix.nimbus.core.source.http.HttpClientFactory
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class AlertsTest {
    // I test JVM girano con la cartella del modulo come directory corrente.
    private val locator = RegionData.parse(File("src/main/assets/regions_it.json").readText())

    @Test fun `regions from bundled ISTAT boundaries`() {
        assertEquals("IT012", locator.locate(GeoPoint(41.9936, 12.7224))!!.emmaId) // Guidonia → Lazio
        assertEquals("IT013", locator.locate(GeoPoint(42.0997, 13.0880))!!.emmaId) // Carsoli → Abruzzo
        assertEquals("IT012", locator.locate(GeoPoint(42.0420, 13.0170))!!.emmaId) // Arsoli → Lazio (7 km più in là)
        assertEquals("IT018", locator.locate(GeoPoint(38.1157, 13.3615))!!.emmaId) // Palermo
        assertEquals("IT012", locator.locate(GeoPoint(41.7330, 12.2780))!!.emmaId) // Ostia, sulla costa
        assertNull(locator.locate(GeoPoint(41.0, 11.5)))                          // mare aperto
        assertNull(locator.locate(GeoPoint(48.85, 2.35)))                         // Parigi
    }

    @Test fun `alerts for a point only include its region, details fetched once`() = runTest {
        val atom = javaClass.getResource("/meteoalarm_atom.xml")!!.readText()
        val cap = javaClass.getResource("/meteoalarm_cap.xml")!!.readText()
        var detailCalls = 0
        val engine = MockEngine { req ->
            if (req.url.encodedPath.startsWith("/feeds/")) respond(atom, HttpStatusCode.OK)
            else { detailCalls++; respond(cap, HttpStatusCode.OK) }
        }
        val clock = Clock.fixed(Instant.parse("2026-11-28T23:30:00Z"), ZoneOffset.UTC)
        val repo = AlertRepository(MeteoAlarmSource(HttpClientFactory.create("t", engine, 1)), { locator }, clock, { "it" })

        val palermo = repo.alertsFor(GeoPoint(38.1157, 13.3615))
        assertEquals("Sicilia", palermo.region!!.name)
        assertTrue(palermo.alerts.isNotEmpty())
        assertTrue(palermo.alerts.all { it.level >= AlertLevel.Yellow })
        val calls = detailCalls
        repo.alertsFor(GeoPoint(38.1157, 13.3615))
        assertEquals(calls, detailCalls) // dettagli in cache

        val guidonia = repo.alertsFor(GeoPoint(41.9936, 12.7224))
        assertEquals("Lazio", guidonia.region!!.name)
        // Nel feed reale di quella sera: allerta gialla per vento sul Lazio fino alle 05:59Z.
        assertEquals(listOf("2.49.0.0.380.3.IT.261128101255.061"), guidonia.alerts.map { it.id }) // id dal CAP finto
        assertEquals(AlertLevel.Yellow, guidonia.alerts.single().level)
    }
}
