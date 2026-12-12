package com.zirakusa.filem

import com.zirakusa.filem.ui.components.SegmentBarRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** La barra de carga de segmentos: nunca marca más de lo hecho y, sin avance conocido, no pasa del 90 %. */
class SegmentBarTest {
    @Test fun theBarNeverClaimsMoreThanWasDone() {
        assertEquals(1, SegmentBarRules.fixedFor(0f, 20))
        assertEquals(9, SegmentBarRules.fixedFor(0.49f, 20))
        assertEquals(20, SegmentBarRules.fixedFor(1f, 20))
        assertEquals(20, SegmentBarRules.fixedFor(3f, 20))
        assertEquals(18, SegmentBarRules.waitingCap(20))
        assertEquals(listOf(3, 4, 2, 3), (0..3).map { SegmentBarRules.burstSpan(it, 5, 20) })
        assertEquals(1, SegmentBarRules.burstSpan(1, 19, 20))
        assertEquals(0, SegmentBarRules.burstSpan(0, 20, 20))
        assertTrue(SegmentBarRules.burstAlpha(0, 3, 1f) > SegmentBarRules.burstAlpha(2, 3, 1f))
        assertEquals(0f, SegmentBarRules.burstAlpha(0, 3, 0f))
    }
}
