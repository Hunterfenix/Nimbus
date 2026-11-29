package io.github.hunterfenix.nimbus.core.ui.chart

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals

class TooltipRowsTest {
    private val left = AxisSpec(format = { "${it.toInt()}L" })
    private val right = AxisSpec(format = { "${it.toInt()}R" })

    @Test fun `named series in layer order, then band and direction`() {
        val layers = listOf(
            ChartLayer.Band(listOf(8.0), listOf(12.0), Color.Blue, name = "range", format = { "$it°" }),
            ChartLayer.Line(listOf(10.0), Color.Blue, name = "temperature", format = { "$it°" }),
            ChartLayer.Line(listOf(70.0), Color.Green, dashed = true, axis = Axis.Right, name = "humidity"),
            ChartLayer.Arrows(listOf(225.0), Color.Gray, name = "direction", format = { "SW" }),
        )
        val rows = tooltipRows(0, layers, left, right)
        assertEquals(listOf("temperature: 10.0°", "humidity: 70R", "range: 8.0° – 12.0°", "direction: SW"), rows.map { it.text })
        assertEquals(LegendMark.Dashed, rows[1].mark) // il campione riproduce il tratto della linea
    }

    @Test fun `unnamed layers and missing values are skipped`() {
        val layers = listOf(
            ChartLayer.Line(listOf(1.0, null), Color.Blue, name = "a"),
            ChartLayer.Line(listOf(2.0, 3.0), Color.Red), // senza nome: non compare
            ChartLayer.Bars(listOf(null, 4.0), Color.Green, name = "b"),
        )
        assertEquals(listOf("a: 1L"), tooltipRows(0, layers, left, null).map { it.text })
        assertEquals(listOf("b: 4L"), tooltipRows(1, layers, left, null).map { it.text })
    }

    @Test fun `band shows low and high in order even if swapped`() {
        val band = ChartLayer.Band(listOf(12.0), listOf(8.0), Color.Blue, name = "range")
        assertEquals("range: 8L – 12L", tooltipRows(0, listOf(band), left, null).single().text)
    }
}
