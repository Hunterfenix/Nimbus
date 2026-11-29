package io.github.hunterfenix.nimbus.feature.forecast

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.hunterfenix.nimbus.core.ui.chart.AxisSpec
import io.github.hunterfenix.nimbus.core.ui.chart.ChartLayer
import io.github.hunterfenix.nimbus.core.ui.chart.TimeSeriesChart
import io.github.hunterfenix.nimbus.core.ui.theme.NimbusTheme
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Toccare e trascinare sui grafici: valori visibili, senza rubare i gesti a pager e lista. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "en-rUS-w412dp-h900dp-xxhdpi")
class ChartTouchTest {
    @get:Rule val compose = createComposeRule()

    private val start = Instant.parse("2026-11-29T00:00:00Z")
    private val times = (0 until 24).map { start.plusSeconds(3600L * it) }
    private val values = (0 until 24).map { it.toDouble() }

    private val showsValues = SemanticsMatcher("shows the selected values") {
        it.config.getOrNull(SemanticsProperties.StateDescription)?.contains("temperature: ") == true
    }
    private val showsNothing = SemanticsMatcher("shows no selected values") {
        it.config.getOrNull(SemanticsProperties.StateDescription) == null
    }

    @Composable
    private fun Chart() {
        TimeSeriesChart(
            times, ZoneOffset.UTC,
            layers = listOf(ChartLayer.Line(values, Color.Blue, name = "temperature", format = { "${it.toInt()}°" })),
            left = AxisSpec(),
            contentDescription = "chart",
            tooltipTime = { "h" + it.atZone(ZoneOffset.UTC).hour },
        )
    }

    @Test fun `horizontal drag shows values and does not change the pager page`() {
        lateinit var pager: PagerState
        compose.setContent {
            NimbusTheme(dynamicColor = false) {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    pager = rememberPagerState { 2 }
                    HorizontalPager(pager, Modifier.fillMaxSize()) { Box { Chart() } }
                }
            }
        }
        compose.onNodeWithContentDescription("chart").performTouchInput {
            swipe(centerRight.copy(x = width * 0.9f), centerLeft.copy(x = width * 0.2f), durationMillis = 400)
        }
        compose.waitForIdle()
        assertEquals(0, pager.currentPage, "dragging on the chart must not swipe to the next location")
        compose.onNodeWithContentDescription("chart").assert(showsValues)

        // Poco dopo aver alzato il dito il riquadro sparisce.
        compose.mainClock.advanceTimeBy(3_000)
        compose.onNodeWithContentDescription("chart").assert(showsNothing)
    }

    @Test fun `tap shows the value of that hour`() {
        compose.setContent { NimbusTheme(dynamicColor = false) { Chart() } }
        compose.onNodeWithContentDescription("chart").performTouchInput { click(center) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("chart").assert(
            SemanticsMatcher("has an hour and a value") {
                val s = it.config.getOrNull(SemanticsProperties.StateDescription).orEmpty()
                s.startsWith("h") && s.contains("temperature: ") && s.contains("°")
            },
        )
    }

    @Test fun `vertical swipe on the chart still scrolls the page`() {
        lateinit var list: LazyListState
        compose.setContent {
            NimbusTheme(dynamicColor = false) {
                list = rememberLazyListState()
                LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
                    item { Spacer(Modifier.height(100.dp)) }
                    item { Chart() }
                    item { Spacer(Modifier.height(2000.dp)) }
                }
            }
        }
        compose.onNodeWithContentDescription("chart").performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertTrue(list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0, "the list did not scroll")
        // Il grafico può essere uscito dallo schermo: se c'è ancora, non deve mostrare valori.
        compose.onAllNodesWithContentDescription("chart").fetchSemanticsNodes().forEach {
            assertEquals(null, it.config.getOrNull(SemanticsProperties.StateDescription))
        }
    }
}
