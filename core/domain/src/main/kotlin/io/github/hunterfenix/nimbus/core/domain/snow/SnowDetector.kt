package io.github.hunterfenix.nimbus.core.domain.snow

import io.github.hunterfenix.nimbus.core.model.Forecast
import io.github.hunterfenix.nimbus.core.model.WeatherCode
import java.time.Duration
import java.time.Instant
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Cosa vede il radar in un cerchio attorno alla località.
 *
 * @property total pixel nel cerchio
 * @property missing pixel di tile non scaricati (rete, fuori mappa)
 * @property wet pixel con eco ≥ [SnowDetector.WET_DBZ]
 * @property snowy pixel bagnati con palette neve
 * @property wetDbz riflettività dei pixel bagnati, ordinata (per mediana e percentili)
 */
data class RadarWindow(
    val total: Int,
    val missing: Int,
    val wet: Int,
    val snowy: Int,
    val wetDbz: List<Int>,
) {
    val valid: Int get() = total - missing
    val wetFraction: Double get() = if (valid > 0) wet.toDouble() / valid else 0.0
    val snowFraction: Double get() = if (wet > 0) snowy.toDouble() / wet else 0.0
    val medianDbz: Int? get() = wetDbz.getOrNull(wetDbz.size / 2)

    /** Almeno metà del cerchio letta: altrimenti non si può dire nulla. */
    val readable: Boolean get() = total > 0 && missing * 2 < total

    companion object {
        /**
         * Legge i pixel nel cerchio di raggio [radiusPx] attorno al pixel globale (cx, cy).
         * [pixelAt] restituisce l'ARGB del pixel globale o null se il tile manca.
         */
        fun analyze(cx: Double, cy: Double, radiusPx: Double, pixelAt: (Int, Int) -> Int?): RadarWindow {
            val r = radiusPx.coerceAtLeast(1.0)
            var total = 0
            var missing = 0
            var snowy = 0
            val dbz = ArrayList<Int>()
            for (gy in (cy - r).toInt()..(cy + r).toInt()) {
                for (gx in (cx - r).toInt()..(cx + r).toInt()) {
                    if (hypot(gx + 0.5 - cx, gy + 0.5 - cy) > r) continue
                    total++
                    val argb = pixelAt(gx, gy)
                    if (argb == null) {
                        missing++
                        continue
                    }
                    val echo = RadarPalette.classify(argb) ?: continue
                    if (echo.dbz < SnowDetector.WET_DBZ) continue
                    dbz += echo.dbz
                    if (echo.snow) snowy++
                }
            }
            return RadarWindow(total, missing, dbz.size, snowy, dbz.sorted())
        }

        /** Metri per pixel di un tile Web Mercator a 256 px, alla latitudine data. */
        fun metersPerPixel(lat: Double, zoom: Int): Double =
            2 * PI * 6378137.0 * cos(Math.toRadians(lat)) / (256 * 2.0.pow(zoom))
    }
}

enum class SnowVerdict {
    /** Radar, temperatura e modello concordano: nevica. */
    Snowing,

    /** Precipitazione con fase incerta (neve mista a pioggia, nevischio). */
    Mixed,
    Rain,
    Dry,

    /** Radar non disponibile, vecchio o fuori copertura: non si può confermare. */
    Unverifiable,
}

enum class SnowIntensity { Light, Moderate, Heavy }

data class SnowCheck(
    val verdict: SnowVerdict,
    val temperature: Double?,
    val wetBulb: Double?,
    val intensity: SnowIntensity?,
    /** Neve fresca prevista dal modello nella prossima ora (cm). */
    val nextHourSnowCm: Double?,
    val radar: RadarWindow?,
)

/**
 * Verifica "nevica davvero?" incrociando tre fonti indipendenti:
 *
 *  1. **Radar** (osservazione): c'è precipitazione sopra la località ora? Il colore dice anche
 *     la fase stimata dal fornitore radar.
 *  2. **Termodinamica**: temperatura di bulbo umido (Tw). Sotto ~1 °C i fiocchi non fondono
 *     cadendo: è il criterio di fase più affidabile con i soli dati al suolo.
 *  3. **Modello** (previsione): codice meteo o neve fresca attesi adesso.
 *
 * Il radar da solo può scambiare echi di disturbo per precipitazione; il modello da solo
 * annuncia spesso neve che non arriva (o arriva come pioggia). La notifica parte solo
 * quando radar e Tw concordano sulla neve, e il modello la prevede (o fa così freddo
 * che non può essere altro).
 */
object SnowDetector {
    /** Sotto questa soglia un eco è troppo debole per essere precipitazione al suolo. */
    const val WET_DBZ = 0

    /** Frazione del cerchio con eco per dire "precipita qui" (non un rovescio di passaggio a 2 km). */
    const val MIN_WET_FRACTION = 0.3

    /** Raggio del cerchio letto sul radar. */
    const val RADIUS_METERS = 2500.0

    /** Un fotogramma più vecchio di così non descrive "adesso". */
    val MAX_RADAR_AGE: Duration = Duration.ofMinutes(25)

    /**
     * Temperatura di bulbo umido (°C) con la formula empirica di Stull (2011),
     * errore < 0,3 °C per UR 5–99 % e T −20…50 °C.
     */
    fun wetBulb(t: Double, rh: Double): Double {
        val h = rh.coerceIn(5.0, 99.0)
        return t * atan(0.151977 * sqrt(h + 8.313659)) + atan(t + h) - atan(h - 1.676331) +
            0.00391838 * h.pow(1.5) * atan(0.023101 * h) - 4.686035
    }

    private fun WeatherCode.isSnow() = category == WeatherCode.Category.Snow

    /**
     * Filtro economico, senza rete: c'è qualche segnale di neve nella previsione in cache
     * tra un'ora fa e fra tre ore? Se no, non si scarica nemmeno il radar.
     */
    fun snowPossible(forecast: Forecast, now: Instant): Boolean {
        val from = now.minus(Duration.ofHours(1))
        val to = now.plus(Duration.ofHours(3))
        if (forecast.current?.weatherCode?.isSnow() == true) return true
        if (forecast.nowcast.any { it.time in from..to && it.weatherCode.isSnow() }) return true
        return forecast.hourly.any { h ->
            if (h.time !in from..to) return@any false
            if (h.weatherCode.isSnow() || (h.snowfall ?: 0.0) > 0.0) return@any true
            // Il modello può sbagliare la fase: freddo + precipitazione bastano per guardare il radar.
            val temp = h.temperature
            val hum = h.relativeHumidity
            val tw = if (temp != null && hum != null) wetBulb(temp, hum) else null
            tw != null && tw <= 1.5 && (h.precipitation ?: 0.0) > 0.0
        }
    }

    fun evaluate(forecast: Forecast, now: Instant, radar: RadarWindow?, radarTime: Instant?): SnowCheck {
        // Condizioni al suolo: "current" se recente, altrimenti l'ora più vicina.
        val cur = forecast.current?.takeIf { Duration.between(it.time, now).abs() <= Duration.ofMinutes(90) }
        val nearest = forecast.hourly.minByOrNull { Duration.between(it.time, now).abs() }
            ?.takeIf { Duration.between(it.time, now).abs() <= Duration.ofMinutes(90) }
        val t = cur?.temperature ?: nearest?.temperature
        val rh = cur?.relativeHumidity ?: nearest?.relativeHumidity
        val tw = if (t != null && rh != null) wetBulb(t, rh) else null

        val nextHour = forecast.hourly.firstOrNull { it.time > now && !it.time.isAfter(now.plus(Duration.ofHours(1))) }
        val modelSnowNow = cur?.weatherCode?.isSnow() == true ||
            forecast.nowcast.any { Duration.between(it.time, now).abs() <= Duration.ofMinutes(30) && it.weatherCode.isSnow() } ||
            nextHour?.let { it.weatherCode.isSnow() || (it.snowfall ?: 0.0) > 0.0 } == true ||
            nearest?.let { it.weatherCode.isSnow() || (it.snowfall ?: 0.0) > 0.0 } == true

        fun result(v: SnowVerdict, intensity: SnowIntensity? = null) =
            SnowCheck(v, t, tw, intensity, nextHour?.snowfall, radar)

        val fresh = radarTime != null && Duration.between(radarTime, now) <= MAX_RADAR_AGE
        if (radar == null || !radar.readable || !fresh) return result(SnowVerdict.Unverifiable)
        if (radar.wetFraction < MIN_WET_FRACTION) return result(SnowVerdict.Dry)

        val coldEnough = tw == null || tw <= 1.5
        val veryCold = tw != null && tw <= 0.5
        val radarSnow = radar.snowFraction >= 0.6
        val radarMixed = radar.snowFraction >= 0.2
        val snowing = (radarSnow && coldEnough && (modelSnowNow || veryCold)) ||
            (radarMixed && veryCold && modelSnowNow)
        return when {
            snowing -> result(SnowVerdict.Snowing, intensityOf(radar.medianDbz))
            // Palette neve ma aria calda (Tw > 2,5 °C): il fornitore stima la fase in quota,
            // al suolo arriva pioggia.
            radarMixed && (tw == null || tw <= 2.5) -> result(SnowVerdict.Mixed)
            tw != null && tw <= 2.0 -> result(SnowVerdict.Mixed)
            else -> result(SnowVerdict.Rain)
        }
    }

    /**
     * Relazione Z-S per la neve (Z = 2000·S², S in mm/h di acqua equivalente):
     * 20 dBZ ≈ 0,2 mm/h (≈ 2 mm di neve l'ora), 30 dBZ ≈ 0,7 mm/h (≈ 7 mm/h, nevicata intensa).
     */
    fun intensityOf(dbz: Int?): SnowIntensity? = when {
        dbz == null -> null
        dbz < 20 -> SnowIntensity.Light
        dbz < 30 -> SnowIntensity.Moderate
        else -> SnowIntensity.Heavy
    }
}

/** Cosa fare per una località dopo il controllo, dato l'ultimo istante in cui la neve era confermata. */
enum class SnowAction { Notify, StillSnowing, Clear, Nothing }

/**
 * Isteresi: una notifica all'inizio della nevicata, non una ogni 15 minuti. Lo stato si azzera
 * dopo un'ora senza conferme (o tre ore senza poter verificare), così una nuova nevicata più
 * tardi viene di nuovo notificata.
 */
object SnowTrackerPolicy {
    val QUIET: Duration = Duration.ofMinutes(60)
    val BLIND: Duration = Duration.ofHours(3)

    fun decide(lastConfirmed: Instant?, verdict: SnowVerdict, now: Instant): SnowAction = when {
        verdict == SnowVerdict.Snowing -> if (lastConfirmed == null) SnowAction.Notify else SnowAction.StillSnowing
        lastConfirmed == null -> SnowAction.Nothing
        verdict == SnowVerdict.Unverifiable ->
            if (Duration.between(lastConfirmed, now) >= BLIND) SnowAction.Clear else SnowAction.Nothing
        Duration.between(lastConfirmed, now) >= QUIET -> SnowAction.Clear
        else -> SnowAction.Nothing
    }
}
