package io.github.hunterfenix.nimbus.widget.radar

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

/**
 * Matematica delle "slippy map" (Web Mercator, EPSG:3857), la stessa di OSM e dei radar.
 * A zoom z il mondo è un quadrato di 256·2^z pixel; il tile (x, y) copre i pixel
 * [256x, 256x+256) × [256y, 256y+256).
 */
internal object TileMath {
    const val TILE = 256
    private const val R = 6378137.0 // raggio WGS84 usato da Web Mercator
    private val HALF_WORLD = PI * R

    /** Coordinate in pixel "globali" (a quello zoom) di un punto lat/lon. */
    fun pixel(lat: Double, lon: Double, z: Int): Pair<Double, Double> {
        val size = TILE * 2.0.pow(z)
        val x = (lon + 180.0) / 360.0 * size
        val r = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        val y = (1.0 - ln(tan(r) + 1.0 / kotlin.math.cos(r)) / PI) / 2.0 * size
        return x to y
    }

    fun tileOf(pixel: Double) = floor(pixel / TILE).toInt()

    /** Latitudine del bordo superiore del tile y (utile nei test). */
    fun tileTopLat(y: Int, z: Int): Double = Math.toDegrees(atan(sinh(PI * (1 - 2.0 * y / 2.0.pow(z)))))

    /** Estensione del tile in EPSG:3857 (metri) nel formato "minx,miny,maxx,maxy" per i WMS. */
    fun bbox3857(z: Int, x: Int, y: Int): String {
        val size = 2 * HALF_WORLD / 2.0.pow(z)
        val minX = -HALF_WORLD + x * size
        val maxY = HALF_WORLD - y * size
        return "%.4f,%.4f,%.4f,%.4f".format(java.util.Locale.ROOT, minX, maxY - size, minX + size, maxY)
    }

    /** Riempie un modello di URL MapLibre ({z}/{x}/{y} oppure {bbox-epsg-3857}). */
    fun fill(template: String, z: Int, x: Int, y: Int): String = template
        .replace("{z}", z.toString()).replace("{x}", x.toString()).replace("{y}", y.toString())
        .replace("{bbox-epsg-3857}", bbox3857(z, x, y))
}
