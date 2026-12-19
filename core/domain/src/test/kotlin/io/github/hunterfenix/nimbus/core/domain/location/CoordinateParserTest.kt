package io.github.hunterfenix.nimbus.core.domain.location

import io.github.hunterfenix.nimbus.core.model.GeoPoint
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CoordinateParserTest {
    private fun assertPoint(text: String, lat: Double, lon: Double) {
        val p = assertNotNull(CoordinateParser.parse(text), text)
        assertTrue(abs(p.latitude - lat) < 1e-4 && abs(p.longitude - lon) < 1e-4, "$text → $p")
    }

    @Test fun `decimal pairs with any separator`() {
        // Campo Imperatore (Gran Sasso)
        for (t in listOf("42.4425, 13.5586", "42.4425 13.5586", "42.4425,13.5586", "42.4425;13.5586", " 42.4425 , 13.5586 ", "+42.4425 +13.5586")) {
            assertPoint(t, 42.4425, 13.5586)
        }
        assertPoint("-33.8568, 151.2153", -33.8568, 151.2153)
        assertPoint("42, 13.5", 42.0, 13.5)
    }

    @Test fun `italian decimal comma`() {
        assertPoint("42,4425 13,5586", 42.4425, 13.5586)
        assertPoint("42,4425; 13,5586", 42.4425, 13.5586)
        assertPoint("42,4425, 13,5586", 42.4425, 13.5586)
    }

    @Test fun `hemisphere letters before or after, in any order`() {
        assertPoint("42.4425N 13.5586E", 42.4425, 13.5586)
        assertPoint("N 42.4425 E 13.5586", 42.4425, 13.5586)
        assertPoint("13.5586E, 42.4425N", 42.4425, 13.5586)
        assertPoint("33.86 S, 151.21 E", -33.86, 151.21)
        assertPoint("40.7128 n 74.0060 w", 40.7128, -74.006)
    }

    @Test fun `degrees minutes seconds`() {
        assertPoint("42°26'33\"N 13°33'31\"E", 42.4425, 13.55861)
        assertPoint("42° 26′ 33″ N, 13° 33′ 31″ E", 42.4425, 13.55861)
        assertPoint("42° 26.55' N, 13° 33.516' E", 42.4425, 13.5586)
    }

    @Test fun `links from maps apps`() {
        assertPoint("geo:42.4425,13.5586", 42.4425, 13.5586)
        assertPoint("geo:42.4425,13.5586?z=14", 42.4425, 13.5586)
        assertPoint("https://www.google.com/maps/place/Campo+Imperatore/@42.4425,13.5586,15z", 42.4425, 13.5586)
    }

    @Test fun `place names and junk are not coordinates`() {
        for (t in listOf("Roma", "Via XX Settembre 12", "Guidonia", "12 3", "A24", "95.0, 13.0", "42.0, 190.0",
            "42°61'N 13°E", "N 42.1 S 13.2", "-42.1 S, 13 E", "1.2.3", "42.4425")) {
            assertNull(CoordinateParser.parse(t), t)
        }
    }

    @Test fun `display name has four decimals`() {
        assertEquals("42.4425, 13.5586", CoordinateParser.format(GeoPoint(42.44251, 13.55859)))
    }
}
