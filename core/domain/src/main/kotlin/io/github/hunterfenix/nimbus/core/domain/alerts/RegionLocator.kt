package io.github.hunterfenix.nimbus.core.domain.alerts

import io.github.hunterfenix.nimbus.core.model.AlertRegion
import io.github.hunterfenix.nimbus.core.model.GeoPoint
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Trova la regione (zona MeteoAlarm) di un punto con i confini regionali semplificati
 * (ISTAT 2026, ~8500 vertici in tutto). Tutto offline: nessuna richiesta in più, e funziona
 * anche per "La mia posizione", che non ha nome di regione.
 *
 * Algoritmo "ray casting": si traccia una semiretta dal punto verso est e si contano gli
 * attraversamenti del contorno; dispari = dentro. Per un punto appena in mare (la costa è
 * semplificata a ~300 m) si usa la regione col vertice più vicino entro [maxCoastKm].
 */
class RegionLocator(private val regions: List<Region>, private val maxCoastKm: Double = 5.0) {

    /** [rings] = contorni con coordinate appiattite (lat0, lon0, lat1, lon1, …). */
    class Region(val region: AlertRegion, val rings: List<DoubleArray>)

    fun locate(p: GeoPoint): AlertRegion? {
        regions.firstOrNull { r -> r.rings.any { contains(it, p.latitude, p.longitude) } }?.let { return it.region }
        // Vicino alla costa: vertice più vicino (distanza approssimata in km, ok su pochi km).
        val kmPerLon = 111.32 * cos(Math.toRadians(p.latitude))
        var best: Region? = null
        var bestKm = Double.MAX_VALUE
        for (r in regions) for (ring in r.rings) {
            var i = 0
            while (i < ring.size) {
                val d = hypot((ring[i] - p.latitude) * 111.32, (ring[i + 1] - p.longitude) * kmPerLon)
                if (d < bestKm) {
                    bestKm = d
                    best = r
                }
                i += 2
            }
        }
        return best?.takeIf { bestKm <= maxCoastKm }?.region
    }

    private fun contains(ring: DoubleArray, lat: Double, lon: Double): Boolean {
        var inside = false
        val n = ring.size / 2
        var j = n - 1
        for (i in 0 until n) {
            val yi = ring[2 * i]
            val xi = ring[2 * i + 1]
            val yj = ring[2 * j]
            val xj = ring[2 * j + 1]
            if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) inside = !inside
            j = i
        }
        return inside
    }
}
