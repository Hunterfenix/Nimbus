package io.github.hunterfenix.nimbus.widget.radar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TileMathTest {
    @Test fun `Guidonia falls in the expected tiles`() {
        // Verificati a mano e con le richieste reali ai server radar: z7 → 68/47, z10 → 548/380.
        val (x7, y7) = TileMath.pixel(41.99, 12.72, 7)
        assertEquals(68, TileMath.tileOf(x7))
        assertEquals(47, TileMath.tileOf(y7))
        val (x10, y10) = TileMath.pixel(41.99, 12.72, 10)
        assertEquals(548, TileMath.tileOf(x10))
        assertEquals(380, TileMath.tileOf(y10))
    }

    @Test fun `tile edges are consistent`() {
        val top = TileMath.tileTopLat(47, 7)
        val bottom = TileMath.tileTopLat(48, 7)
        assertTrue(41.99 < top && 41.99 > bottom)
        assertEquals(0.0, TileMath.pixel(85.0511, -180.0, 3).second, 0.5) // angolo in alto a sinistra
    }

    @Test fun `bbox in epsg 3857 matches the DPC probe tile`() {
        assertEquals("1252344.2714,5009377.0857,1878516.4071,5635549.2214", TileMath.bbox3857(6, 34, 23))
    }

    @Test fun `templates are filled for xyz and wms`() {
        assertEquals("https://h/v2/radar/1/256/8/137/95/2/1_1.png", TileMath.fill("https://h/v2/radar/1/256/{z}/{x}/{y}/2/1_1.png", 8, 137, 95))
        val wms = TileMath.fill("https://w?bbox={bbox-epsg-3857}&time=T", 6, 34, 23)
        assertEquals("https://w?bbox=1252344.2714,5009377.0857,1878516.4071,5635549.2214&time=T", wms)
    }
}
