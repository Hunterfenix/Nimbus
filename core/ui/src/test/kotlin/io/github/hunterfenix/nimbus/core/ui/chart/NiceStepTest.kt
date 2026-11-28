package io.github.hunterfenix.nimbus.core.ui.chart

import kotlin.test.Test
import kotlin.test.assertEquals

class NiceStepTest {
    @Test fun `steps are round numbers`() {
        assertEquals(2.0, niceStep(7.3))      // 7.3/4 = 1.8 → 2
        assertEquals(5.0, niceStep(18.0))     // 4.5 → 5
        assertEquals(2.5, niceStep(9.0))      // 2.25 → 2.5
        assertEquals(0.5, niceStep(1.6))      // 0.4 → 0.5
        assertEquals(10.0, niceStep(32.0))    // 8 → 10
        assertEquals(25.0, niceStep(100.0))   // 25 → 25 (0–100 %)
    }
}
