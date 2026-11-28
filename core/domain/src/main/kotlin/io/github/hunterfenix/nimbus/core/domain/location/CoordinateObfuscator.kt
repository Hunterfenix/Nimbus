package io.github.hunterfenix.nimbus.core.domain.location

import io.github.hunterfenix.nimbus.core.model.GeoPoint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToLong

/**
 * Riduce la precisione delle coordinate prima che lascino il telefono.
 *
 * Perché una griglia e non un rumore casuale: se a ogni richiesta aggiungessimo uno
 * spostamento random, un osservatore (il server meteo) potrebbe fare la media di molte
 * richieste e ricostruire la posizione vera. Con lo "snap" al centro di una cella fissa,
 * tutti i punti della stessa cella producono SEMPRE lo stesso output: dalle richieste
 * non si ricava nulla oltre alla cella. Bonus: le coordinate identiche rendono la cache
 * efficace, e i modelli meteo più fini (ICON-2I, ~2.2 km) non distinguono comunque
 * punti più vicini della loro maglia.
 *
 * Perché celle in km e non "arrotonda a 2 decimali": 0.01° di longitudine valgono
 * 1.11 km all'equatore ma 0.83 km a Guidonia (42° N) e 0.56 km in Norvegia. Qui il
 * passo in longitudine è scalato per cos(latitudine) della fascia, così la cella è
 * ~quadrata ovunque. Il coseno si calcola sulla fascia di latitudine GIÀ arrotondata,
 * altrimenti due punti nella stessa fascia userebbero passi diversi e la griglia non
 * sarebbe deterministica.
 *
 * Errore massimo: metà diagonale della cella = cellKm · √2 / 2 (≈1.41 km per 2 km).
 */
object CoordinateObfuscator {

    /** Lunghezza media di un grado di latitudine (WGS84), in km. */
    private const val KM_PER_DEGREE_LAT = 111.32

    /** Limite oltre il quale cos(lat) → 0 e la cella in longitudine esploderebbe. */
    private const val MAX_ABS_LAT = 89.0

    const val DEFAULT_CELL_KM = 2.0

    fun approximate(point: GeoPoint, cellKm: Double = DEFAULT_CELL_KM): GeoPoint {
        require(cellKm > 0.0) { "cellKm must be positive" }

        val latStep = cellKm / KM_PER_DEGREE_LAT
        val lat = snapToCellCenter(point.latitude, latStep).coerceIn(-MAX_ABS_LAT, MAX_ABS_LAT)

        val lonStep = cellKm / (KM_PER_DEGREE_LAT * cos(lat * PI / 180.0))
        val lon = wrapLongitude(snapToCellCenter(point.longitude, lonStep))

        return GeoPoint(roundDecimals(lat, 4), roundDecimals(lon, 4))
    }

    /** Coordinate "esatte": 4 decimali (~11 m), sufficiente per qualunque modello meteo. */
    fun precise(point: GeoPoint): GeoPoint =
        GeoPoint(roundDecimals(point.latitude, 4), roundDecimals(point.longitude, 4))

    private fun snapToCellCenter(value: Double, step: Double): Double =
        (floor(value / step) + 0.5) * step

    private fun wrapLongitude(lon: Double): Double {
        var l = lon
        while (l > 180.0) l -= 360.0
        while (l < -180.0) l += 360.0
        return l
    }

    private fun roundDecimals(value: Double, decimals: Int): Double {
        var factor = 1.0
        repeat(decimals) { factor *= 10.0 }
        return (value * factor).roundToLong() / factor
    }
}
