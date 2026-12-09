package io.github.hunterfenix.nimbus.core.domain.snow

import io.github.hunterfenix.nimbus.core.model.CurrentConditions
import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import io.github.hunterfenix.nimbus.core.model.HourlyPoint
import io.github.hunterfenix.nimbus.core.model.WeatherCode
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Tile reali LibreWXR/RainViewer scaricati il 9 dicembre 2026 sera (schema 2, `0_1`):
 * neve in Svezia centrale (60N 14E), neve e pioggia insieme in Austria (48N 16E),
 * pioggia in Scozia (58N 2W).
 */
class SnowDetectorTest {
    private val now = Instant.parse("2026-12-09T21:00:00Z")

    // --- radar ---------------------------------------------------------------------------------

    private class Tile(val z: Int, val x: Int, val y: Int, name: String) {
        private val img = ImageIO.read(SnowDetectorTest::class.java.getResource("/radar/$name"))

        fun pixelAt(gx: Int, gy: Int): Int? {
            if (gx / 256 != x || gy / 256 != y) return null // tile non scaricato nel test
            return img.getRGB(gx - x * 256, gy - y * 256)
        }
    }

    private fun window(tile: Tile, lat: Double, lon: Double): RadarWindow {
        val size = 256 * 2.0.pow(tile.z)
        val cx = (lon + 180) / 360 * size
        val r = Math.toRadians(lat)
        val cy = (1 - ln(tan(r) + 1 / kotlin.math.cos(r)) / PI) / 2 * size
        val radius = SnowDetector.RADIUS_METERS / RadarWindow.metersPerPixel(lat, tile.z)
        return RadarWindow.analyze(cx, cy, radius, tile::pixelAt)
    }

    @Test fun `palette decodes exact table colours`() {
        // #bfffffff = neve 10 dBZ; #005588ff = pioggia 30 dBZ; #ffee00ff = pioggia 35 dBZ
        assertEquals(RadarEcho(10, snow = true), RadarPalette.classify(0xFFBFFFFF.toInt()))
        assertEquals(RadarEcho(30, snow = false), RadarPalette.classify(0xFF005588.toInt()))
        assertEquals(RadarEcho(35, snow = false), RadarPalette.classify(0xFFFFEE00.toInt()))
        assertEquals(RadarEcho(75, snow = true), RadarPalette.classify(0xFF0000FF.toInt()))
        assertNull(RadarPalette.classify(0x00000000))
    }

    @Test fun `palette tolerates rounding by nearest colour`() {
        // neve 20 dBZ #7fbfff con un'unità di errore per canale (decodifica premoltiplicata)
        assertEquals(RadarEcho(20, snow = true), RadarPalette.classify(0xFF80BEFF.toInt()))
        // pioggia debole semitrasparente (#92887164 = 5 dBZ) leggermente diversa
        val echo = RadarPalette.classify(0x64938871)
        assertNotNull(echo)
        assertFalse(echo.snow)
    }

    @Test fun `real librewxr tile shows snow over central sweden`() {
        val w = window(Tile(8, 137, 74, "librewxr_z8_137_74_snow.png"), 60.0, 14.0)
        println("SE 60N14E: $w frac=${w.wetFraction} snow=${w.snowFraction}")
        assertTrue(w.readable)
        assertTrue(w.wetFraction >= SnowDetector.MIN_WET_FRACTION)
        assertTrue(w.snowFraction >= 0.99)
    }

    @Test fun `real rainviewer tile at zoom 7 agrees`() {
        val w = window(Tile(7, 68, 37, "rainviewer_z7_68_37_snow.png"), 60.0, 14.0)
        println("RV 60N14E: $w")
        assertTrue(w.readable)
        assertTrue(w.wet > 0)
        assertTrue(w.snowFraction >= 0.99)
    }

    @Test fun `real tile over scotland is rain`() {
        val w = window(Tile(8, 126, 77, "librewxr_z8_126_77_rain.png"), 58.0, -2.0)
        println("UK 58N2W: $w")
        assertTrue(w.wet > 0)
        assertEquals(0.0, w.snowFraction)
    }

    @Test fun `mixed tile holds both palettes`() {
        val tile = Tile(8, 139, 88, "librewxr_z8_139_88_mixed.png")
        var snow = 0
        var rain = 0
        for (y in 0 until 256) for (x in 0 until 256) {
            val e = RadarPalette.classify(tile.pixelAt(139 * 256 + x, 88 * 256 + y)!!) ?: continue
            if (e.snow) snow++ else rain++
        }
        println("AT mixed tile: snow=$snow rain=$rain")
        assertTrue(snow > 0 && rain > 0)
    }

    @Test fun `window over a missing tile is not readable`() {
        val w = RadarWindow.analyze(10.0, 10.0, 5.0) { _, _ -> null }
        assertFalse(w.readable)
    }

    // --- termodinamica -----------------------------------------------------------------------

    @Test fun `stull wet bulb matches reference values`() {
        // Valore di riferimento di Stull (2011): T=20 °C, UR=50 % → Tw ≈ 13,7 °C
        assertTrue(abs(SnowDetector.wetBulb(20.0, 50.0) - 13.7) < 0.1)
        // Aria satura: Tw ≈ T
        assertTrue(abs(SnowDetector.wetBulb(0.0, 99.0) - 0.0) < 0.3)
        // +3 °C con aria secca (UR 50 %): bulbo umido sotto lo zero, la neve può arrivare al suolo
        assertTrue(SnowDetector.wetBulb(3.0, 50.0) < 0.0)
    }

    // --- verdetto ------------------------------------------------------------------------------

    private fun hour(i: Int, temp: Double, rh: Double, code: WeatherCode, snow: Double = 0.0, precip: Double = 0.0) = HourlyPoint(
        now.plusSeconds(3600L * i), temp, rh, null, null, null, precip, snow, code,
        null, null, null, null, null, null, null, null, null, null, false,
    )

    private fun forecast(temp: Double, rh: Double, code: WeatherCode, snow: Double = 0.0, precip: Double = 0.0) = Forecast(
        GeoPoint(42.0, 12.7), 400.0, ZoneId.of("Europe/Rome"),
        CurrentConditions(now.minusSeconds(600), temp, null, rh, false, precip, code, 100.0, null, null, null, null),
        emptyList(),
        (-2..4).map { hour(it, temp, rh, code, snow, precip) },
        emptyList(),
    )

    private fun radar(wet: Int, snowy: Int, total: Int = 80, dbz: Int = 18) =
        RadarWindow(total, 0, wet, snowy, List(wet) { dbz })

    @Test fun `gate is offline and needs a snow signal`() {
        assertTrue(SnowDetector.snowPossible(forecast(-1.0, 90.0, WeatherCode.SnowSlight, 0.3), now))
        assertFalse(SnowDetector.snowPossible(forecast(8.0, 80.0, WeatherCode.RainSlight, precip = 1.0), now))
        // Il modello dice pioggia ma fa freddo e secco: si guarda comunque il radar.
        assertTrue(SnowDetector.snowPossible(forecast(1.5, 60.0, WeatherCode.RainSlight, precip = 0.5), now))
        assertFalse(SnowDetector.snowPossible(forecast(-5.0, 60.0, WeatherCode.Overcast), now))
    }

    @Test fun `all three sources agree - snowing`() {
        val c = SnowDetector.evaluate(forecast(-0.5, 92.0, WeatherCode.SnowModerate, 0.8), now, radar(60, 60, dbz = 24), now.minusSeconds(600))
        assertEquals(SnowVerdict.Snowing, c.verdict)
        assertEquals(SnowIntensity.Moderate, c.intensity)
        assertEquals(0.8, c.nextHourSnowCm)
    }

    @Test fun `model snow without radar echo is a false alarm`() {
        val c = SnowDetector.evaluate(forecast(-1.0, 90.0, WeatherCode.SnowShowersSlight), now, radar(3, 3), now.minusSeconds(300))
        assertEquals(SnowVerdict.Dry, c.verdict)
    }

    @Test fun `radar snow palette but warm air is not snow`() {
        // Tw ben sopra lo zero: i fiocchi fondono prima di arrivare a terra.
        val c = SnowDetector.evaluate(forecast(4.5, 95.0, WeatherCode.SnowSlight), now, radar(60, 60), now.minusSeconds(300))
        assertEquals(SnowVerdict.Rain, c.verdict)
    }

    @Test fun `half rain half snow near zero is mixed`() {
        val c = SnowDetector.evaluate(forecast(1.2, 95.0, WeatherCode.RainSlight), now, radar(60, 25), now.minusSeconds(300))
        assertEquals(SnowVerdict.Mixed, c.verdict)
    }

    @Test fun `very cold with radar snow is snowing even if model missed it`() {
        val c = SnowDetector.evaluate(forecast(-3.0, 85.0, WeatherCode.Overcast), now, radar(70, 70, dbz = 8), now.minusSeconds(300))
        assertEquals(SnowVerdict.Snowing, c.verdict)
        assertEquals(SnowIntensity.Light, c.intensity)
    }

    @Test fun `stale or missing radar cannot verify`() {
        val f = forecast(-1.0, 90.0, WeatherCode.SnowSlight, 0.5)
        assertEquals(SnowVerdict.Unverifiable, SnowDetector.evaluate(f, now, radar(60, 60), now.minus(Duration.ofMinutes(40))).verdict)
        assertEquals(SnowVerdict.Unverifiable, SnowDetector.evaluate(f, now, null, null).verdict)
        assertEquals(SnowVerdict.Unverifiable, SnowDetector.evaluate(f, now, RadarWindow(80, 60, 20, 20, List(20) { 10 }), now).verdict)
    }

    // --- isteresi ------------------------------------------------------------------------------

    @Test fun `one notification per snowfall`() {
        val p = SnowTrackerPolicy
        assertEquals(SnowAction.Notify, p.decide(null, SnowVerdict.Snowing, now))
        assertEquals(SnowAction.StillSnowing, p.decide(now.minusSeconds(900), SnowVerdict.Snowing, now))
        assertEquals(SnowAction.Nothing, p.decide(now.minusSeconds(1800), SnowVerdict.Dry, now))
        assertEquals(SnowAction.Clear, p.decide(now.minusSeconds(3600), SnowVerdict.Dry, now))
        assertEquals(SnowAction.Nothing, p.decide(now.minusSeconds(3600), SnowVerdict.Unverifiable, now))
        assertEquals(SnowAction.Clear, p.decide(now.minus(Duration.ofHours(3)), SnowVerdict.Unverifiable, now))
        assertEquals(SnowAction.Nothing, p.decide(null, SnowVerdict.Rain, now))
    }
}
