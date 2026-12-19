package io.github.hunterfenix.nimbus.core.domain.location

import io.github.hunterfenix.nimbus.core.model.GeoPoint
import java.util.Locale

/**
 * Riconosce coordinate scritte nella ricerca località, così si può salvare un punto preciso
 * (una vetta, un rifugio, una webcam) che il geocoding non conosce.
 *
 * Formati accettati:
 *  - decimali: `42.4425, 13.5586` · `42.4425 13.5586` · `42.4425;13.5586` · `-33.86, 151.21`
 *  - virgola decimale all'italiana: `42,4425 13,5586` · `42,4425; 13,5586`
 *  - emisferi: `42.4425N 13.5586E` · `N 42.4425 E 13.5586` · `33.86 S, 151.21 E` (W e S negativi;
 *    con le lettere l'ordine non conta: `13.5586E 42.4425N`)
 *  - gradi, minuti, secondi: `42°26'33"N 13°33'31"E` · `42° 26.55' N, 13° 33.52' E`
 *  - link: `geo:42.4425,13.5586` e gli URL delle mappe con `@42.4425,13.5586,15z`
 *
 * Tutto il testo deve essere coordinate e separatori: "Via XX Settembre 12" non è una coordinata.
 */
object CoordinateParser {
    // Numero con eventuali minuti e secondi (i minuti e secondi richiedono il simbolo dei gradi).
    private const val NUM = """([+-]?\d{1,3}(?:[.,]\d+)?)(?:\s*°(?:\s*(\d{1,2}(?:[.,]\d+)?)\s*'(?:\s*(\d{1,2}(?:[.,]\d+)?)\s*")?)?)?"""

    // Lettera davanti ("N 42.4") OPPURE dietro ("42.4 N"): con due rami alternativi la "E" di
    // "N 42.4 E 13.5" va al numero che segue, non a quello prima.
    private val PART = Regex("""([NSEW])\s*$NUM|$NUM\s*([NSEW])?""", RegexOption.IGNORE_CASE)

    private val SEPARATORS = Regex("""[\s,;/]*""")
    private val AT_URL = Regex("""@([+-]?\d{1,3}\.\d+),([+-]?\d{1,3}\.\d+)""")

    fun parse(text: String): GeoPoint? {
        var s = text.trim()
        AT_URL.find(s)?.let { return build(it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }
        if (s.startsWith("geo:", ignoreCase = true)) s = s.substring(4).substringBefore('?').substringBefore(";u=")
        s = s.replace('′', '\'').replace('’', '\'').replace('″', '"').replace("''", "\"").replace('º', '°')

        val parts = PART.findAll(s).toList()
        if (parts.size != 2) return null
        if (!SEPARATORS.matches(PART.replace(s, ""))) return null

        data class Part(val value: Double, val hemisphere: Char?, val marked: Boolean)
        val decoded = parts.map { m ->
            val g = m.groupValues
            val prefixed = g[1].isNotEmpty()
            val hemi = (if (prefixed) g[1] else g[8]).uppercase().firstOrNull()
            val deg = if (prefixed) g[2] else g[5]
            val min = if (prefixed) g[3] else g[6]
            val sec = if (prefixed) g[4] else g[7]
            val d = deg.num() ?: return null
            val minutes = min.num() ?: 0.0
            val seconds = sec.num() ?: 0.0
            if (minutes >= 60 || seconds >= 60) return null
            var v = kotlin.math.abs(d) + minutes / 60 + seconds / 3600
            if (deg.startsWith("-") || hemi == 'S' || hemi == 'W') v = -v
            if (hemi != null && deg.startsWith("-")) return null // "-42 S": ambiguo
            val marked = hemi != null || '°' in m.value || deg.contains('.') || deg.contains(',')
            Part(v, hemi, marked)
        }
        // Due interi senza nessun indizio ("12 3") sono più probabilmente testo che coordinate.
        if (decoded.none { it.marked }) return null

        val (a, b) = decoded
        val latFirst = when {
            a.hemisphere in LAT && b.hemisphere in LON -> true
            a.hemisphere in LON && b.hemisphere in LAT -> false
            a.hemisphere == null && b.hemisphere == null -> true
            a.hemisphere in LAT && b.hemisphere == null -> true
            a.hemisphere == null && b.hemisphere in LON -> true
            a.hemisphere in LON && b.hemisphere == null -> false
            a.hemisphere == null && b.hemisphere in LAT -> false
            else -> return null // "N … S"
        }
        return if (latFirst) build(a.value, b.value) else build(b.value, a.value)
    }

    /** Nome leggibile per un punto senza toponimo: 4 decimali ≈ 11 m. */
    fun format(p: GeoPoint): String = String.format(Locale.ROOT, "%.4f, %.4f", p.latitude, p.longitude)

    private val LAT = setOf('N', 'S')
    private val LON = setOf('E', 'W')

    private fun String.num(): Double? = if (isEmpty()) null else replace(',', '.').toDoubleOrNull()

    private fun build(lat: Double, lon: Double): GeoPoint? =
        if (lat in -90.0..90.0 && lon in -180.0..180.0) GeoPoint(lat, lon) else null
}
