package io.github.hunterfenix.nimbus.core.source.radar

import io.github.hunterfenix.nimbus.core.model.RadarProvider
import io.github.hunterfenix.nimbus.core.source.http.HttpClientFactory
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class RadarSourcesTest {
    private fun text(name: String) = javaClass.getResource("/$name")!!.readText()
    private fun bytes(name: String) = javaClass.getResource("/$name")!!.readBytes()

    @Test fun `real LibreWXR metadata has past and nowcast frames`() {
        val src = RainViewerApiSource(HttpClientFactory.create("t"), RadarProvider.LibreWxr, { "" }, 12, "LibreWXR")
        val t = src.parse(text("radar_librewxr_real.json"))
        assertEquals(12, t.frames.count { !it.nowcast })
        assertEquals(6, t.frames.count { it.nowcast })
        assertEquals(t.frames.sortedBy { it.time }, t.frames)
        assertTrue(t.frames.last().nowcast) // il nowcast viene dopo il passato
        val f = t.frames.first()
        assertEquals("https://api.librewxr.net/v2/radar/${f.time.epochSecond}/256/{z}/{x}/{y}/2/1_1.png", f.tileUrl)
        // passo di 10 minuti
        assertEquals(600, t.frames[1].time.epochSecond - t.frames[0].time.epochSecond)
    }

    @Test fun `real RainViewer metadata uses the tile cache host and has no nowcast`() {
        val src = RainViewerApiSource(HttpClientFactory.create("t"), RadarProvider.RainViewer, { "" }, 7, "RainViewer")
        val t = src.parse(text("radar_rainviewer_real.json"))
        assertEquals(13, t.frames.size)
        assertFalse(t.frames.any { it.nowcast })
        assertTrue(t.frames.first().tileUrl.startsWith("https://tilecache.rainviewer.com/v2/radar/"))
        assertEquals(7, t.maxZoom)
    }

    @Test fun `probe bbox is the epsg 3857 extent of tile z6 34 23`() {
        val r = 6378137.0 * PI
        val size = 2 * r / 2.0.pow(6)
        val expected = listOf(-r + 34 * size, r - 24 * size, -r + 35 * size, r - 23 * size)
        val actual = DpcRadarSource.PROBE_BBOX.split(",").map { it.toDouble() }
        expected.zip(actual).forEach { (e, a) -> assertEquals(e, a, 0.01) }
    }

    @Test fun `dpc finds the latest available frame by comparing with the missing tile`() = runTest {
        // Adesso 23:01Z → griglia 23:00. Disponibili fino alle 22:45 (latenza ~15'), come dal vivo.
        val clock = Clock.fixed(Instant.parse("2026-11-28T23:01:00Z"), ZoneOffset.UTC)
        val requested = mutableListOf<String>()
        val engine = MockEngine { req ->
            val time = Instant.parse(req.url.parameters["time"]!!.replace(".000Z", "Z"))
            requested += req.url.parameters["time"]!!
            val available = time <= Instant.parse("2026-11-28T22:45:00Z")
            respond(if (available) bytes("dpc_frame_tile.png") else bytes("dpc_missing_tile.png"), HttpStatusCode.OK)
        }
        val src = DpcRadarSource(HttpClientFactory.create("t", engine, 1), clock)
        val t = src.timeline()
        assertEquals(Instant.parse("2026-11-28T22:45:00Z"), t.frames.last().time)
        assertEquals(12, t.frames.size)
        assertEquals(Duration.ofMinutes(110), Duration.between(t.frames.first().time, t.frames.last().time))
        assertTrue(t.frames.last().tileUrl.contains("time=2026-11-28T22:45:00.000Z"))
        assertTrue(t.frames.last().tileUrl.contains("bbox={bbox-epsg-3857}"))
        assertTrue(t.frames.last().tileUrl.contains("srs=EPSG:3857"))
        // Sonde: 1 futura + 22:50 (assente) + 22:45 (presente)
        assertEquals(listOf("2026-11-29T02:00:00.000Z", "2026-11-28T22:50:00.000Z", "2026-11-28T22:45:00.000Z"), requested)
    }
}
