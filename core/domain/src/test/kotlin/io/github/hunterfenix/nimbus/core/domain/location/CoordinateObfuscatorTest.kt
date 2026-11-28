package io.github.hunterfenix.nimbus.core.domain.location

import io.github.hunterfenix.nimbus.core.model.GeoPoint
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class CoordinateObfuscatorTest {

    private val guidonia = GeoPoint(41.9990, 12.7230)

    @Test
    fun `approximate point stays within half cell diagonal`() {
        val cellKm = 2.0
        val maxErrorKm = cellKm * sqrt(2.0) / 2 + 0.05 // tolleranza per l'arrotondamento a 4 decimali
        val samples = listOf(guidonia, GeoPoint(45.4642, 9.19), GeoPoint(-33.86, 151.21),
            GeoPoint(64.14, -21.94), GeoPoint(0.0, 0.0), GeoPoint(37.5, -122.3))
        for (p in samples) {
            val a = CoordinateObfuscator.approximate(p, cellKm)
            val d = haversineKm(p, a)
            assertTrue(d <= maxErrorKm, "$p -> $a is $d km away")
        }
    }

    @Test
    fun `nearby points in the same cell map to identical output`() {
        // ~150 m di distanza: devono cadere quasi sempre nella stessa cella da 2 km.
        val a = CoordinateObfuscator.approximate(GeoPoint(41.9990, 12.7230))
        val b = CoordinateObfuscator.approximate(GeoPoint(41.9995, 12.7245))
        assertEquals(a, b)
    }

    @Test
    fun `output is deterministic`() {
        repeat(5) { assertEquals(CoordinateObfuscator.approximate(guidonia), CoordinateObfuscator.approximate(guidonia)) }
    }

    @Test
    fun `approximation actually changes the coordinates`() {
        assertNotEquals(CoordinateObfuscator.precise(guidonia), CoordinateObfuscator.approximate(guidonia))
    }

    @Test
    fun `longitude wraps at antimeridian and latitude is clamped near poles`() {
        val east = CoordinateObfuscator.approximate(GeoPoint(10.0, 179.999))
        assertTrue(east.longitude in -180.0..180.0)
        val pole = CoordinateObfuscator.approximate(GeoPoint(89.999, 45.0))
        assertTrue(pole.latitude <= 89.0)
    }

    @Test
    fun `precise keeps four decimals`() {
        assertEquals(GeoPoint(41.9990, 12.7231), CoordinateObfuscator.precise(GeoPoint(41.999012, 12.723149)))
    }

    private fun haversineKm(a: GeoPoint, b: GeoPoint): Double {
        val r = 6371.0088
        val dLat = (b.latitude - a.latitude) * PI / 180
        val dLon = (b.longitude - a.longitude) * PI / 180
        val h = sin(dLat / 2).let { it * it } +
            cos(a.latitude * PI / 180) * cos(b.latitude * PI / 180) * sin(dLon / 2).let { it * it }
        return 2 * r * asin(sqrt(h))
    }
}
