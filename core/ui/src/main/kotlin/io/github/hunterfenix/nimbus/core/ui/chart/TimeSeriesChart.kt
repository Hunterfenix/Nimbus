package io.github.hunterfenix.nimbus.core.ui.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.stateDescription
import kotlinx.coroutines.delay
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

/**
 * Uno "strato" del grafico. Tutti gli strati condividono l'asse X (una colonna per ora).
 *
 * [name] e il formato servono al riquadro che compare toccando il grafico: gli strati con un
 * nome vi compaiono come "nome: valore". Senza formato si usa quello dell'asse.
 */
sealed interface ChartLayer {
    val name: String?

    /** Linea; i null interrompono il tratto (niente interpolazione inventata). */
    data class Line(
        val values: List<Double?>,
        val color: Color,
        val width: Dp = 2.dp,
        val dashed: Boolean = false,
        val axis: Axis = Axis.Left,
        val dotted: Boolean = false,
        override val name: String? = null,
        val format: ((Double) -> String)? = null,
    ) : ChartLayer {
        internal val dash: LineDash
            get() = when {
                dotted -> LineDash.Dotted
                dashed -> LineDash.Dashed
                else -> LineDash.Solid
            }
    }

    /** Area tra due serie (es. P10–P90 dell'ensemble). */
    data class Band(
        val low: List<Double?>,
        val high: List<Double?>,
        val color: Color,
        override val name: String? = null,
        val format: ((Double) -> String)? = null,
    ) : ChartLayer

    data class Bars(
        val values: List<Double?>,
        val color: Color,
        val axis: Axis = Axis.Left,
        override val name: String? = null,
        val format: ((Double) -> String)? = null,
    ) : ChartLayer

    /** Frecce della direzione del vento in alto, una ogni [every] ore. Il formato riceve i gradi. */
    data class Arrows(
        val directionsFrom: List<Double?>,
        val color: Color,
        val every: Int = 3,
        override val name: String? = null,
        val format: ((Double) -> String)? = null,
    ) : ChartLayer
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
 *
 * Toccando il grafico, o trascinando il dito in orizzontale, compare un cursore con l'ora
 * ([tooltipTime]) e i valori degli strati con un nome. Il trascinamento verticale resta allo
 * scorrimento della pagina; quello orizzontale non cambia pagina nel pager delle località.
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
    tooltipTime: (Instant) -> String = { dayLabel(it) + " " + hourLabel(it) },
) {
    val measurer = rememberTextMeasurer()
    val colors = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = colors.onSurfaceVariant)
    val tooltipTitleStyle = MaterialTheme.typography.labelLarge.copy(color = colors.onSurface)
    val tooltipRowStyle = MaterialTheme.typography.labelMedium.copy(color = colors.onSurface)
    val ranges = remember(layers, left, right) {
        Axis.entries.associateWith { axis -> range(layers, axis, if (axis == Axis.Left) left else right) }
    }
    val hasRightAxis = right != null
    val hasArrows = layers.any { it is ChartLayer.Arrows }
    val interactive = times.isNotEmpty() && layers.any { it.name != null }

    // Colonna selezionata col dito; sparisce poco dopo aver alzato il dito.
    var selected by remember(times) { mutableStateOf<Int?>(null) }
    var dragging by remember { mutableStateOf(false) }
    var hideRequest by remember { mutableIntStateOf(0) }
    LaunchedEffect(hideRequest, dragging) {
        if (!dragging && selected != null) {
            delay(TOOLTIP_LINGER_MS)
            selected = null
        }
    }
    val haptics = LocalHapticFeedback.current
    val tooltip = selected?.let { i -> tooltipRows(i, layers, left, right) }
    val tooltipTitle = selected?.let { tooltipTime(times[it]) }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            // Un grafico è un'immagine: per TalkBack conta la descrizione riassuntiva, più i
            // valori dell'ora selezionata quando c'è.
            .semantics {
                this.contentDescription = contentDescription
                if (tooltip != null && tooltipTitle != null) {
                    stateDescription = (listOf(tooltipTitle) + tooltip.map { it.text }).joinToString(", ")
                }
            }
            .pointerInput(times.size, hasRightAxis, hasArrows, interactive) {
                if (!interactive) return@pointerInput
                fun indexAt(x: Float): Int {
                    val plot = plotArea(size.width.toFloat(), size.height.toFloat(), hasRightAxis, hasArrows, times.size)
                    return floor((x - plot.left) / plot.slot).toInt().coerceIn(0, times.size - 1)
                }
                fun select(i: Int) {
                    if (selected != i) {
                        selected = i
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // Metà della soglia di trascinamento: si decide la direzione prima del pager
                    // (orizzontale) e della lista (verticale), che usano la soglia intera.
                    val slop = viewConfiguration.touchSlop / 2
                    var total = Offset.Zero
                    var tracking = false
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (!tracking && total.getDistance() < slop * 2) select(indexAt(down.position.x)) // tocco
                            dragging = false
                            hideRequest++
                            break
                        }
                        total += change.positionChange()
                        if (!tracking) {
                            if (abs(total.x) > slop && abs(total.x) > abs(total.y)) {
                                tracking = true
                                dragging = true
                            } else if (abs(total.y) > slop && abs(total.y) >= abs(total.x)) {
                                break // scorrimento verticale: lo gestisce la lista
                            }
                        }
                        if (tracking) {
                            select(indexAt(change.position.x))
                            change.consume()
                        }
                    }
                }
            },
    ) {
        if (times.isEmpty()) return@Canvas
        val plot = plotArea(size.width, size.height, hasRightAxis, hasArrows, times.size)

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

        val i = selected
        if (i != null && i < times.size && tooltip != null && tooltipTitle != null) {
            drawCursor(i, layers, ranges, plot, colors.onSurface, colors.surface)
            drawTooltipBox(
                plot.center(i), plot, tooltipTitle, tooltip, measurer, tooltipTitleStyle, tooltipRowStyle,
                background = colors.surfaceContainerHighest, border = colors.outlineVariant,
            )
        }
    }
}

private const val TOOLTIP_LINGER_MS = 2_500L

/** Geometria dell'area dei dati: la stessa per il disegno e per tradurre il tocco in colonna. */
private fun Density.plotArea(width: Float, height: Float, hasRightAxis: Boolean, hasArrows: Boolean, n: Int): PlotArea {
    val padL = 34.dp.toPx()
    val padR = if (hasRightAxis) 34.dp.toPx() else 6.dp.toPx()
    val padT = (if (hasArrows) 18.dp else 6.dp).toPx()
    val padB = 18.dp.toPx()
    return PlotArea(padL, padT, width - padL - padR, height - padT - padB, n)
}

/** Una riga del riquadro: campione (colore e tratto, come nella legenda) e "nome: valore". */
internal class TooltipRow(val color: Color?, val mark: LegendMark, val text: String)

/**
 * Righe del riquadro per la colonna [i]: prima linee e barre nell'ordine degli strati, poi
 * bande e direzione del vento. Gli strati senza nome o senza dato in quell'ora non compaiono.
 */
internal fun tooltipRows(i: Int, layers: List<ChartLayer>, left: AxisSpec, right: AxisSpec?): List<TooltipRow> {
    fun axisFormat(axis: Axis) = (if (axis == Axis.Right) right ?: left else left).format
    val series = layers.mapNotNull { layer ->
        val name = layer.name ?: return@mapNotNull null
        when (layer) {
            is ChartLayer.Line -> layer.values.getOrNull(i)?.let { v ->
                val mark = when (layer.dash) {
                    LineDash.Solid -> LegendMark.Line
                    LineDash.Dashed -> LegendMark.Dashed
                    LineDash.Dotted -> LegendMark.Dotted
                }
                TooltipRow(layer.color, mark, name + ": " + (layer.format ?: axisFormat(layer.axis))(v))
            }
            is ChartLayer.Bars -> layer.values.getOrNull(i)?.let { v ->
                TooltipRow(layer.color, LegendMark.Block, name + ": " + (layer.format ?: axisFormat(layer.axis))(v))
            }
            else -> null
        }
    }
    val extras = layers.mapNotNull { layer ->
        val name = layer.name ?: return@mapNotNull null
        when (layer) {
            is ChartLayer.Band -> {
                val lo = layer.low.getOrNull(i)
                val hi = layer.high.getOrNull(i)
                if (lo == null || hi == null) {
                    null
                } else {
                    val f = layer.format ?: left.format
                    TooltipRow(layer.color, LegendMark.Block, name + ": " + f(min(lo, hi)) + " – " + f(max(lo, hi)))
                }
            }
            is ChartLayer.Arrows -> layer.directionsFrom.getOrNull(i)?.let { d ->
                val f = layer.format ?: { deg: Double -> deg.toInt().toString() + "°" }
                TooltipRow(null, LegendMark.Line, name + ": " + f(d))
            }
            else -> null
        }
    }
    return series + extras
}

/** Cursore verticale sulla colonna [i] e un punto su ogni linea, con un anello del colore di fondo. */
private fun DrawScope.drawCursor(
    i: Int,
    layers: List<ChartLayer>,
    ranges: Map<Axis, Range?>,
    plot: PlotArea,
    lineColor: Color,
    ring: Color,
) {
    val x = plot.center(i)
    drawLine(lineColor.copy(alpha = 0.6f), Offset(x, plot.top), Offset(x, plot.bottom), 1.dp.toPx())
    layers.filterIsInstance<ChartLayer.Line>().forEach { line ->
        val v = line.values.getOrNull(i) ?: return@forEach
        val r = ranges[line.axis] ?: return@forEach
        val c = Offset(x, r.y(v, plot))
        drawCircle(ring, 6.dp.toPx(), c)
        drawCircle(line.color, 4.dp.toPx(), c)
    }
}

/** Riquadro con ora e valori, accanto al cursore e sempre dentro il grafico. */
private fun DrawScope.drawTooltipBox(
    cursorX: Float,
    plot: PlotArea,
    title: String,
    rows: List<TooltipRow>,
    measurer: TextMeasurer,
    titleStyle: TextStyle,
    rowStyle: TextStyle,
    background: Color,
    border: Color,
) {
    val pad = 8.dp.toPx()
    val gap = 2.dp.toPx()
    val swatchW = 14.dp.toPx()
    val swatchGap = 6.dp.toPx()
    val titleLayout = measurer.measure(title, titleStyle)
    val rowLayouts = rows.map { measurer.measure(it.text, rowStyle) }
    val rowsW = rowLayouts.maxOfOrNull { swatchW + swatchGap + it.size.width } ?: 0f
    val w = max(titleLayout.size.width.toFloat(), rowsW) + pad * 2
    val h = pad * 2 + titleLayout.size.height + rowLayouts.sumOf { (it.size.height + gap).toDouble() }.toFloat()
    val offset = 12.dp.toPx()
    val preferred = if (cursorX + offset + w <= size.width) cursorX + offset else cursorX - offset - w
    val x = preferred.coerceIn(0f, max(0f, size.width - w))
    val y = plot.top
    val corner = CornerRadius(8.dp.toPx())

    drawRoundRect(background, Offset(x, y), Size(w, h), corner)
    drawRoundRect(border, Offset(x, y), Size(w, h), corner, style = Stroke(1.dp.toPx()))
    drawText(titleLayout, topLeft = Offset(x + pad, y + pad))
    var rowY = y + pad + titleLayout.size.height + gap
    rows.forEachIndexed { k, row ->
        val layout = rowLayouts[k]
        row.color?.let { drawSwatch(it, row.mark, Offset(x + pad, rowY + layout.size.height / 2f), swatchW) }
        drawText(layout, topLeft = Offset(x + pad + swatchW + swatchGap, rowY))
        rowY += layout.size.height + gap
    }
}

private fun DrawScope.drawSwatch(color: Color, mark: LegendMark, start: Offset, width: Float) {
    val stroke = 2.5.dp.toPx()
    val end = Offset(start.x + width, start.y)
    when (mark) {
        LegendMark.Block -> drawRoundRect(
            color, Offset(start.x, start.y - 4.dp.toPx()), Size(width, 8.dp.toPx()), CornerRadius(2.dp.toPx()),
        )
        LegendMark.Line -> drawLine(color, start, end, stroke, StrokeCap.Round)
        LegendMark.Dashed -> drawLine(color, start, end, stroke, StrokeCap.Round, dashEffect(LineDash.Dashed, this))
        LegendMark.Dotted -> drawLine(color, start, end, stroke, StrokeCap.Round, dashEffect(LineDash.Dotted, this))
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
