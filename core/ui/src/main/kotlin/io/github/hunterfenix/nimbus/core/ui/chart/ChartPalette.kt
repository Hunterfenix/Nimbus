package io.github.hunterfenix.nimbus.core.ui.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Colori delle serie nei grafici, INDIPENDENTI dal tema dinamico (Material You).
 *
 * I colori dinamici derivano dallo sfondo del telefono e dal produttore: con certi sfondi
 * `primary` e `tertiary` escono quasi uguali e due linee diventano indistinguibili. I grafici
 * quindi usano una palette fissa, con tonalità scelte per restare separate anche con le forme
 * più comuni di daltonismo, e una variante per il tema scuro (non un'inversione automatica).
 *
 * L'ordine degli slot è fisso: la prima serie di un grafico usa [series1], la seconda
 * [series2], la terza [series3]. Tre serie al massimo per grafico; oltre servono più grafici.
 */
@Immutable
data class ChartPalette(
    val series1: Color,
    val series2: Color,
    val series3: Color,
) {
    companion object {
        val Light = ChartPalette(
            series1 = Color(0xFF257DE0), // blu
            series2 = Color(0xFFF47230), // arancio
            series3 = Color(0xFF00B894), // acquamarina
        )
        val Dark = ChartPalette(
            series1 = Color(0xFF338CED),
            series2 = Color(0xFFE76624),
            series3 = Color(0xFF00A888),
        )
    }
}

/** Palette adatta alla superficie corrente (chiara o scura), qualunque sia il tema dinamico. */
@Composable
fun chartPalette(): ChartPalette =
    if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) ChartPalette.Dark else ChartPalette.Light

/** Come appare una serie nella legenda: deve corrispondere a come è disegnata nel grafico. */
enum class LegendMark { Line, Dashed, Dotted, Block }

data class LegendItem(val color: Color, val label: String, val mark: LegendMark = LegendMark.Line)

/**
 * Legenda dei grafici. Il campione riproduce colore E tratto (continuo, tratteggiato,
 * punteggiato, area), così l'identità di una serie non dipende solo dal colore. Le voci
 * vanno a capo sugli schermi stretti o con caratteri grandi invece di uscire dalla scheda.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChartLegend(vararg items: LegendItem, modifier: Modifier = Modifier) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                LegendSwatch(item.color, item.mark)
                Spacer(Modifier.width(6.dp))
                Text(item.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun LegendSwatch(color: Color, mark: LegendMark, width: Dp = 24.dp, height: Dp = 12.dp) {
    Canvas(Modifier.size(width, height).clearAndSetSemantics { }) {
        val y = size.height / 2
        val stroke = 2.5.dp.toPx()
        when (mark) {
            LegendMark.Block -> drawRoundRect(
                color, Offset(0f, size.height * 0.15f), Size(size.width, size.height * 0.7f), CornerRadius(2.dp.toPx()),
            )
            LegendMark.Line -> drawLine(color, Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round)
            LegendMark.Dashed -> drawLine(
                color, Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round, dashEffect(LineDash.Dashed, this),
            )
            LegendMark.Dotted -> drawLine(
                color, Offset(stroke / 2, y), Offset(size.width, y), stroke, StrokeCap.Round, dashEffect(LineDash.Dotted, this),
            )
        }
    }
}
