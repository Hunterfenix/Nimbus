package io.github.hunterfenix.nimbus.core.domain.snow

import java.time.LocalDate
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Tile reali NASA GIBS (z8, tile 137/94: Gran Sasso, Abruzzo, Marche meridionali) scaricati il
 * 19 dicembre 2026. Campo Imperatore aveva neve (confermata dalle webcam).
 */
class SnowCoverTest {
    private val campoImperatore = 42.4425 to 13.5586
    private val teramo = 42.6589 to 13.7040 // collina, 260 m

    private fun bytes(layer: String, day: String) =
        SnowCoverTest::class.java.getResourceAsStream("/snowcover/${layer}_${day}_z8_137_94.png")!!.readBytes()

    private fun sample(layer: String, day: String, point: Pair<Double, Double>): CoverSample {
        val img = assertNotNull(PngDecoder.decode(bytes(layer, day)))
        val (lat, lon) = point
        val size = 256 * 2.0.pow(8)
        val cx = (lon + 180) / 360 * size
        val r = Math.toRadians(lat)
        val cy = (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * size
        val radius = SnowCover.RADIUS_METERS / RadarWindow.metersPerPixel(lat, 8)
        return CoverSample.analyze(cx, cy, radius) { gx, gy ->
            if (gx / 256 != 137 || gy / 256 != 94) null else img.rgbAt(gx - 137 * 256, gy - 94 * 256)
        }
    }

    @Test fun `png decoder matches the reference decoder on every pixel`() {
        // ImageIO (JDK) come riferimento: stessi colori di palette, anche per i pixel trasparenti.
        for (layer in listOf("MODIS_Aqua_NDSI_Snow_Cover" to "2026-12-19", "VIIRS_NOAA20_NDSI_Snow_Cover" to "2026-12-16")) {
            val raw = bytes(layer.first, layer.second)
            val ours = assertNotNull(PngDecoder.decode(raw))
            val ref = ImageIO.read(raw.inputStream())
            val cm = ref.colorModel as java.awt.image.IndexColorModel
            for (y in 0 until 256) for (x in 0 until 256) {
                val idx = ref.raster.getSample(x, y, 0)
                val expected = (cm.getRed(idx) shl 16) or (cm.getGreen(idx) shl 8) or cm.getBlue(idx)
                assertEquals(expected, ours.rgbAt(x, y), "$layer ($x,$y)")
            }
        }
    }

    @Test fun `garbage is not an image`() {
        assertNull(PngDecoder.decode(byteArrayOf(1, 2, 3)))
        assertNull(PngDecoder.decode(bytes("MODIS_Aqua_NDSI_Snow_Cover", "2026-12-19").copyOf(200)))
    }

    @Test fun `palette classes`() {
        assertEquals(CoverPixel.Snow(68), SnowCoverPalette.classify(0xF09687))
        assertEquals(CoverPixel.Snow(100), SnowCoverPalette.classify(0xFF0000))
        assertEquals(CoverPixel.Cloud, SnowCoverPalette.classify(0x00BFFF))
        assertEquals(CoverPixel.Bare, SnowCoverPalette.classify(0x00FF00))
        assertEquals(CoverPixel.Water, SnowCoverPalette.classify(0x232375))
        assertEquals(CoverPixel.Unknown, SnowCoverPalette.classify(0xBD00BD)) // notte
    }

    @Test fun `campo imperatore under snow on clear days`() {
        val aqua19 = sample("MODIS_Aqua_NDSI_Snow_Cover", "2026-12-19", campoImperatore)
        val aqua14 = sample("MODIS_Aqua_NDSI_Snow_Cover", "2026-12-14", campoImperatore)
        val n21 = sample("VIIRS_NOAA21_NDSI_Snow_Cover", "2026-12-17", campoImperatore)
        println("CI aqua 19: $aqua19\nCI aqua 14: $aqua14\nCI n21 17: $n21")
        assertEquals(GroundSnow.Snow, SnowCover.ground(aqua14))
        assertTrue(aqua19.snow > 0)
    }

    @Test fun `overcast day says nothing`() {
        val s = sample("VIIRS_NOAA20_NDSI_Snow_Cover", "2026-12-19", campoImperatore)
        println("CI n20 19: $s")
        assertEquals(0, s.clear)
        assertNull(SnowCover.ground(s))
    }

    @Test fun `hills near teramo are bare`() {
        val s = sample("VIIRS_NOAA20_NDSI_Snow_Cover", "2026-12-16", teramo)
        println("Teramo n20 16: $s")
        assertEquals(GroundSnow.None, SnowCover.ground(s))
    }

    @Test fun `most recent clear observation wins`() {
        val day = LocalDate.of(2026, 12, 19)
        val obs = listOf(
            CoverObservation(day, "NOAA-20", sample("VIIRS_NOAA20_NDSI_Snow_Cover", "2026-12-19", campoImperatore)), // nuvole
            CoverObservation(day.minusDays(2), "NOAA-21", sample("VIIRS_NOAA21_NDSI_Snow_Cover", "2026-12-17", campoImperatore)),
            CoverObservation(day.minusDays(5), "Aqua", sample("MODIS_Aqua_NDSI_Snow_Cover", "2026-12-14", campoImperatore)),
        )
        val r = SnowCover.result(obs, daysSearched = 6)
        println("result: $r")
        assertNotNull(r.observation)
        assertTrue(r.observation!!.date < day) // il 19 era coperto
    }
}
