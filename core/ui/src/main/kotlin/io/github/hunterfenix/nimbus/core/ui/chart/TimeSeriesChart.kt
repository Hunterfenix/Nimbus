package io.github.hunterfenix.nimbus.core.ui.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

enum class Axis { Left, Right }

internal enum class LineDash { Solid, Dashed, Dotted }

/**
 * Tratteggio in dp, non in pixel: con intervalli in pixel su uno schermo ad alta densità
 * (3-4 px per dp) i trattini diventano così corti che la linea sembra continua.
 */
internal fun dashEffect(dash: LineDash, density: Density): PathEffect? = with(density) {
    when (dash) {
        LineDash.Solid -> null
        LineDash.Dashed -> PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
        // Trattini quasi nulli + estremità tonde = puntini larghi quanto la linea.
        LineDash.Dotted -> PathEffect.dashPathEffect(floatArrayOf(0.01f, 4.5.dp.toPx()))
    }
}

/** Uno "strato" del grafico. Tutti gli strati condividono l'asse X (una colonna per ora). */
sealed interface ChartLayer {
    /** Linea; i null interrompono il tratto (niente interpolazione inventata). */
    data class Line(
        val values: List<Double?>,
        val color: Color,
        val width: Dp = 2.dp,
        val dashed: Boolean = false,
        val axis: Axis = Axis.Left,
        val dotted: Boolean = false,
    ) : ChartLayer {
        internal val dash: LineDash
            get() = when {
                dotted -> LineDash.Dotted
                dashed -> LineDash.Dashed
                else -> LineDash.Solid
            }
    }

    /** Area tra due serie (es. P10–P90 dell'ensemble). */
    data class Band(val low: List<Double?>, val high: List<Double?>, val color: Color) : ChartLayer

    data class Bars(val values: List<Double?>, val color: Color, val axis: Axis = Axis.Left) : ChartLayer

    /** Frecce della direzione del vento in alto, una ogni [every] ore. */
    data class Arrows(val directionsFrom: List<Double?>, val color: Color, val every: Int = 3) : ChartLayer
}

/**
 * Asse Y. [min]/[max] fissi (es. 0–100 %) oppure null = dai dati. [minSpan] evita che una
 * serie quasi piatta (pressione 1015–1016) venga "zoomata" fino a sembrare una montagna.
 */
data class AxisSpec(
    val min: Double? = null,
    val max: Double? = null,
    val minSpan: Double = 1.0,
    val format: (Double) -> String = { it.toInt().toString() },
)

/**
 * Grafico temporale disegnato a mano in Canvas (niente librerie: ~0 KB e pieno controllo).
 * Ogni ora occupa una "colonna" di larghezza uguale; i valori orari sono al centro della colonna.
 */
@Composable
fun TimeSeriesChart(
    times: List<Instant>,
    zone: ZoneId,
    layers: List<ChartLayer>,
    left: AxisSpec,
    contentDescription: String,
    modifier: Modifier = Modifier,
    right: AxisSpec? = null,
    isNight: List<Boolean>? = null,
    now: Instant? = null,
    height: Dp = 170.dp,
    hourLabel: (Instant) -> String = { "%02d".format(it.atZone(zone).hour) },
    dayLabel: (Instant) -> String = { it.atZone(zone).dayOfWeek.name.take(3) },
) {
    val measurer = rememberTextMeasurer()
    val colors = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
    val ranges = remember(layers, left, right) {
        Axis.entries.associateWith { axis -> range(layers, axis, if (axis == Axis.Left) left else right) }
    }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            // Un grafico è un'immagine: per TalkBack conta la descrizione riassuntiva.
            .semantics { this.contentDescription = contentDescription },
    ) {
        if (times.isEmpty()) return@Canvas
        val padL = 34.dp.toPx()
        val padR = if (right != null) 34.dp.toPx() else 6.dp.toPx()
        val padT = (if (layers.any { it is ChartLayer.Arrows }) 18.dp else 6.dp).toPx()
        val padB = 18.dp.toPx()
        val plot = PlotArea(padL, padT, size.width - padL - padR, size.height - padT - padB, times.size)

        // Notte: fasce in tinta tenue, aiutano a leggere il ciclo giorno/notte.
        isNight?.forEachIndexed { i, night ->
            if (night) drawRect(colors.surfaceVariant.copy(alpha = 0.55f), Offset(plot.colLeft(i), plot.top), Size(plot.slot, plot.height))
        }

        val leftRange = ranges.getValue(Axis.Left)
        val rightRange = ranges[Axis.Right]
        leftRange?.let { r -> drawGridAndLabels(r, left, plot, measurer, labelStyle, colors.outlineVariant, rightSide = false) }
        if (right != null && rightRange != null) {
            drawGridAndLabels(rightRange, right, plot, measurer, labelStyle, null, rightSide = true)
        }
        drawTimeAxis(times, zone, plot, measurer, labelStyle, colors.outlineVariant, hourLabel, dayLabel)

        for (layer in layers) {
            when (layer) {
                is ChartLayer.Band -> leftRange?.let { drawBand(layer, plot, it) }
                is ChartLayer.Bars -> (if (layer.axis == Axis.Left) leftRange else rightRange)?.let { drawBars(layer, plot, it) }
                is ChartLayer.Line -> (if (layer.axis == Axis.Left) leftRange else rightRange)?.let { drawLine(layer, plot, it) }
                is ChartLayer.Arrows -> drawArrows(layer, plot)
            }
        }

        // "Adesso": linea verticale tratteggiata.
        if (now != null && times.size > 1) {
            val stepSec = (times[1].epochSecond - times[0].epochSecond).toDouble()
            val f = (now.epochSecond - times[0].epochSecond) / stepSec
            if (f >= 0 && f <= times.size - 1) {
                val x = plot.center(0) + (f * plot.slot).toFloat()
                drawLine(
                    colors.onSurfaceVariant, Offset(x, plot.top), Offset(x, plot.bottom), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx())),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------

internal class PlotArea(val left: Float, val top: Float, val width: Float, val height: Float, val n: Int) {
    val slot = width / n
    val bottom get() = top + height
    fun colLeft(i: Int) = left + i * slot
    fun center(i: Int) = left + (i + 0.5f) * slot
}

/** Range "pulito" dell'asse: minimo e massimo arrotondati a multipli del passo delle tacche. */
internal data class Range(val min: Double, val max: Double, val step: Double) {
    fun y(v: Double, plot: PlotArea): Float = (plot.bottom - (v - min) / (max - min) * plot.height).toFloat()
}

private fun range(layers: List<ChartLayer>, axis: Axis, spec: AxisSpec?): Range? {
    if (spec == null) return null
    val values = layers.flatMap { l ->
        when (l) {
            is ChartLayer.Line -> if (l.axis == axis) l.values else emptyList()
            is ChartLayer.Bars -> if (l.axis == axis) l.values else emptyList()
            is ChartLayer.Band -> if (axis == Axis.Left) l.low + l.high else emptyList()
            is ChartLayer.Arrows -> emptyList()
        }
    }.filterNotNull()
    if (values.isEmpty() && (spec.min == null || spec.max == null)) return null
    var lo = spec.min ?: values.min()
    var hi = spec.max ?: values.max()
    if (hi - lo < spec.minSpan) {
        val mid = (hi + lo) / 2
        lo = if (spec.min != null) lo else mid - spec.minSpan / 2
        hi = if (spec.max != null) hi else lo + spec.minSpan
    }
    return niceRange(lo, hi, spec)
}

/** "Nice numbers": passo = 1, 2, 2.5 o 5 × 10^n, così le etichette sono tonde. */
internal fun niceStep(span: Double, ticks: Int = 4): Double {
    val raw = span / ticks
    val mag = 10.0.pow(floor(log10(raw)))
    val norm = raw / mag
    val nice = when {
        norm <= 1.0 -> 1.0
        norm <= 2.0 -> 2.0
        norm <= 2.5 -> 2.5
        norm <= 5.0 -> 5.0
        else -> 10.0
    }
    return nice * mag
}

private fun niceRange(lo: Double, hi: Double, spec: AxisSpec): Range {
    val step = niceStep(max(hi - lo, 1e-9))
    val min = spec.min ?: (floor(lo / step) * step)
    val max = spec.max ?: (ceil(hi / step) * step).let { if (it <= min) min + step else it }
    return Range(min, max, step)
}

private fun DrawScope.drawGridAndLabels(
    r: Range, spec: AxisSpec, plot: PlotArea, measurer: TextMeasurer, style: TextStyle, gridColor: Color?, rightSide: Boolean,
) {
    var v = r.min
    var guard = 0
    while (v <= r.max + r.step / 1000 && guard++ < 20) {
        val y = r.y(v, plot)
        if (gridColor != null) drawLine(gridColor, Offset(plot.left, y), Offset(plot.left + plot.width, y), 1f)
        val layout = measurer.measure(spec.format(v), style)
        val x = if (rightSide) plot.left + plot.width + 4.dp.toPx() else plot.left - layout.size.width - 4.dp.toPx()
        drawText(layout, topLeft = Offset(x, y - layout.size.height / 2f))
        v += r.step
    }
}

private fun DrawScope.drawTimeAxis(
    times: List<Instant>, zone: ZoneId, plot: PlotArea, measurer: TextMeasurer, style: TextStyle, color: Color,
    hourLabel: (Instant) -> String, dayLabel: (Instant) -> String,
) {
    // Etichette ogni 6 ore; a mezzanotte linea verticale e nome del giorno.
    val every = if (times.size > 72) 12 else 6
    times.forEachIndexed { i, t ->
        val h = t.atZone(zone).hour
        if (h == 0 && i > 0) {
            val x = plot.colLeft(i)
            drawLine(color, Offset(x, plot.top), Offset(x, plot.bottom), 1.5f)
        }
        if (h % every == 0) {
            val text = if (h == 0) dayLabel(t) else hourLabel(t)
            val layout = measurer.measure(text, style)
            val x = (plot.center(i) - layout.size.width / 2f).coerceIn(0f, size.width - layout.size.width)
            drawText(layout, topLeft = Offset(x, plot.bottom + 2.dp.toPx()))
        }
    }
}

/** Segmenti continui (senza null) di una serie, come liste di (indice, valore). */
private fun segments(values: List<Double?>): List<List<Pair<Int, Double>>> {
    val out = mutableListOf<MutableList<Pair<Int, Double>>>()
    var current: MutableList<Pair<Int, Double>>? = null
    values.forEachIndexed { i, v ->
        if (v == null) {
            current = null
        } else {
            val seg = current ?: mutableListOf<Pair<Int, Double>>().also { out += it }
            seg.add(i to v)
            current = seg
        }
    }
    return out
}

private fun DrawScope.drawLine(layer: ChartLayer.Line, plot: PlotArea, r: Range) {
    val effect = dashEffect(layer.dash, this)
    for (seg in segments(layer.values)) {
        if (seg.size == 1) {
            val (i, v) = seg[0]
            drawCircle(layer.color, layer.width.toPx(), Offset(plot.center(i), r.y(v, plot)))
            continue
        }
        val path = Path()
        seg.forEachIndexed { k, (i, v) ->
            val x = plot.center(i)
            val y = r.y(v, plot)
            if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, layer.color, style = Stroke(layer.width.toPx(), cap = StrokeCap.Round, pathEffect = effect))
    }
}

private fun DrawScope.drawBand(layer: ChartLayer.Band, plot: PlotArea, r: Range) {
    val pairs = layer.low.indices.map { i ->
        val lo = layer.low.getOrNull(i)
        val hi = layer.high.getOrNull(i)
        if (lo != null && hi != null) min(lo, hi) to max(lo, hi) else null
    }
    for (seg in segments(pairs.map { it?.first })) {
        val idx = seg.map { it.first }.filter { pairs[it] != null }
        if (idx.size < 2) continue
        val path = Path()
        idx.forEachIndexed { k, i -> if (k == 0) path.moveTo(plot.center(i), r.y(pairs[i]!!.second, plot)) else path.lineTo(plot.center(i), r.y(pairs[i]!!.second, plot)) }
        idx.asReversed().forEach { i -> path.lineTo(plot.center(i), r.y(pairs[i]!!.first, plot)) }
        path.close()
        drawPath(path, layer.color)
    }
}

private fun DrawScope.drawBars(layer: ChartLayer.Bars, plot: PlotArea, r: Range) {
    val w = plot.slot * 0.7f
    val base = r.y(max(r.min, 0.0), plot)
    layer.values.forEachIndexed { i, v ->
        if (v == null || abs(v) < 1e-9) return@forEachIndexed
        val y = r.y(v, plot)
        drawRect(layer.color, Offset(plot.center(i) - w / 2, min(y, base)), Size(w, abs(base - y)))
    }
}

private fun DrawScope.drawArrows(layer: ChartLayer.Arrows, plot: PlotArea) {
    val s = 6.dp.toPx()
    layer.directionsFrom.forEachIndexed { i, dir ->
        if (dir == null || i % layer.every != 0) return@forEachIndexed
        val c = Offset(plot.center(i), plot.top - 9.dp.toPx())
        // La direzione è DA DOVE soffia: la freccia punta dove va (+180°).
        rotate((dir + 180).toFloat(), pivot = c) {
            val p = Path().apply {
                moveTo(c.x, c.y - s)
                lineTo(c.x + s * 0.7f, c.y + s)
                lineTo(c.x, c.y + s * 0.45f)
                lineTo(c.x - s * 0.7f, c.y + s)
                close()
            }
            drawPath(p, layer.color)
        }
    }
}
