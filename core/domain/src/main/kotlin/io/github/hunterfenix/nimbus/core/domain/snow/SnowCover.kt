package io.github.hunterfenix.nimbus.core.domain.snow

import java.time.LocalDate
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Classe di un pixel del prodotto NDSI Snow Cover (MODIS/VIIRS) come lo disegna NASA GIBS. */
sealed interface CoverPixel {
    /** Neve vista: [ndsi] = indice NDSI × 100 (più alto = copertura più piena). */
    data class Snow(val ndsi: Int) : CoverPixel
    data object Bare : CoverPixel
    data object Cloud : CoverPixel
    data object Water : CoverPixel

    /** Notte, dati mancanti, nessuna decisione, sensore saturo, riempimento. */
    data object Unknown : CoverPixel
}

/**
 * Palette ufficiale GIBS "MODIS_NDSI_Snow_Cover" (usata anche per VIIRS):
 * https://gibs.earthdata.nasa.gov/colormaps/v1.3/MODIS_NDSI_Snow_Cover.xml
 * Valori 1–100 = NDSI della neve; 0 = suolo senza neve; 200+ = classificazioni.
 */
object SnowCoverPalette {
    private val NDSI = intArrayOf(
        0xF0F080, 0xF0F081, 0xF0F082, 0xF0F083, 0xF0F084, 0xF0F085, 0xF0F086, 0xF0F087, 0xF0F088, 0xF0F089,
        0xF0F08A, 0xF0F08B, 0xF0F08C, 0xF0F08D, 0xF0F08E, 0xF0F08F, 0xF0F090, 0xF0F091, 0xF0F092, 0xF0F093,
        0xF0D280, 0xF0D281, 0xF0D282, 0xF0D283, 0xF0D284, 0xF0D285, 0xF0D286, 0xF0D287, 0xF0D288, 0xF0D289,
        0xF0D28A, 0xF0D28B, 0xF0D28C, 0xF0D28D, 0xF0D28E, 0xF0D28F, 0xF0D290, 0xF0D291, 0xF0D292, 0xF0D293,
        0xF0B480, 0xF0B481, 0xF0B482, 0xF0B483, 0xF0B484, 0xF0B485, 0xF0B486, 0xF0B487, 0xF0B488, 0xF0B489,
        0xF0B48A, 0xF0B48B, 0xF0B48C, 0xF0B48D, 0xF0B48E, 0xF0B48F, 0xF0B490, 0xF0B491, 0xF0B492, 0xF0B493,
        0xF09680, 0xF09681, 0xF09682, 0xF09683, 0xF09684, 0xF09685, 0xF09686, 0xF09687, 0xF09688, 0xF09689,
        0xF0968A, 0xF0968B, 0xF0968C, 0xF0968D, 0xF0968E, 0xF0968F, 0xF09690, 0xF09691, 0xF09692, 0xF09693,
        0xF07880, 0xF07980, 0xF07A80, 0xF07B80, 0xF07C80, 0xF07D80, 0xF07E80, 0xF07F80, 0xF08080, 0xF08081,
        0xF08181, 0xF08182, 0xF08282, 0xF08283, 0xF08383, 0xF08384, 0xF08484, 0xF08485, 0xF08585, 0xFF0000,
    )

    private val byColor: Map<Int, CoverPixel> = buildMap {
        NDSI.forEachIndexed { i, c -> put(c, CoverPixel.Snow(i + 1)) }
        put(0x00FF00, CoverPixel.Bare) // 0: nessuna neve
        put(0x00BFFF, CoverPixel.Cloud) // 250
        put(0x0000FF, CoverPixel.Water) // 237: acque interne
        put(0x232375, CoverPixel.Water) // 239: oceano
    }

    fun classify(rgb: Int): CoverPixel = byColor[rgb and 0xFFFFFF] ?: CoverPixel.Unknown
}

/** Conteggio dei pixel in un cerchio attorno alla località, per un sensore e un giorno. */
data class CoverSample(val snow: Int, val bare: Int, val cloud: Int, val water: Int, val unknown: Int, val meanNdsi: Int?) {
    val total: Int get() = snow + bare + cloud + water + unknown
    val clear: Int get() = snow + bare
    val snowFraction: Double get() = if (clear > 0) snow.toDouble() / clear else 0.0

    /** Abbastanza terreno visibile (non nuvole, non acqua) per dire qualcosa. */
    val usable: Boolean get() = clear >= 2 && clear * 5 >= total

    companion object {
        /** [rgbAt] restituisce il colore del pixel globale (x, y), o null se il tile manca. */
        fun analyze(cx: Double, cy: Double, radiusPx: Double, rgbAt: (Int, Int) -> Int?): CoverSample {
            val r = radiusPx.coerceAtLeast(1.0)
            var snow = 0
            var bare = 0
            var cloud = 0
            var water = 0
            var unknown = 0
            var ndsiSum = 0
            for (gy in (cy - r).toInt()..(cy + r).toInt()) {
                for (gx in (cx - r).toInt()..(cx + r).toInt()) {
                    if (hypot(gx + 0.5 - cx, gy + 0.5 - cy) > r) continue
                    val rgb = rgbAt(gx, gy)
                    when (val p = if (rgb == null) CoverPixel.Unknown else SnowCoverPalette.classify(rgb)) {
                        is CoverPixel.Snow -> if (p.ndsi >= SnowCover.MIN_NDSI) {
                            snow++
                            ndsiSum += p.ndsi
                        } else {
                            bare++ // NDSI < 0,1: soglia standard del prodotto MOD10/VNP10
                        }
                        CoverPixel.Bare -> bare++
                        CoverPixel.Cloud -> cloud++
                        CoverPixel.Water -> water++
                        CoverPixel.Unknown -> unknown++
                    }
                }
            }
            return CoverSample(snow, bare, cloud, water, unknown, if (snow > 0) (ndsiSum.toDouble() / snow).roundToInt() else null)
        }
    }
}

enum class GroundSnow { Snow, Patchy, None }

data class CoverObservation(val date: LocalDate, val sensor: String, val sample: CoverSample)

/** Esito: cosa si è visto e quando; [observation] null = nuvole su tutti i giorni guardati. */
data class SnowCoverResult(val ground: GroundSnow?, val observation: CoverObservation?, val daysSearched: Int)

/**
 * Neve al suolo dal satellite. I sensori ottici (MODIS su Aqua, VIIRS su NOAA-20 e NOAA-21)
 * passano una volta al giorno di giorno: con il cielo coperto non vedono il suolo. Si guarda
 * quindi il giorno più recente in cui almeno un sensore ha visto il terreno attorno al punto;
 * a parità di giorno vince il sensore che ha visto più pixel sereni.
 */
object SnowCover {
    /** NDSI ≥ 0,1: sotto, il prodotto non considera il pixel innevato. */
    const val MIN_NDSI = 10

    /** Raggio del cerchio: piccolo, perché in montagna la neve sta sulle creste e non a valle. */
    const val RADIUS_METERS = 1000.0

    /** Quanti giorni indietro cercare un cielo sereno. */
    const val MAX_DAYS = 8

    fun ground(sample: CoverSample): GroundSnow? = when {
        !sample.usable -> null
        sample.snowFraction >= 0.5 -> GroundSnow.Snow
        sample.snowFraction >= 0.15 -> GroundSnow.Patchy
        else -> GroundSnow.None
    }

    fun best(observations: List<CoverObservation>): CoverObservation? = observations
        .filter { it.sample.usable }
        .maxWithOrNull(compareBy<CoverObservation> { it.date }.thenBy { it.sample.clear })

    fun result(observations: List<CoverObservation>, daysSearched: Int): SnowCoverResult {
        val best = best(observations)
        return SnowCoverResult(best?.let { ground(it.sample) }, best, daysSearched)
    }
}
