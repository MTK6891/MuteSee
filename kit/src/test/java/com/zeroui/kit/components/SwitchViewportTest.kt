package com.zeroui.kit.components

import org.junit.Assert.*
import org.junit.Test

class SwitchViewportTest {
    @Test fun retainsVisibleControlsAndPreloadsBeforeEntry() {
        for (y in -100..1200) assertTrue(keepSwitchActive(y.toFloat(), 100, 1200, false))
        assertTrue(keepSwitchActive(1570f, 100, 1200, false))
        assertTrue(keepSwitchActive(-450f, 100, 1200, false))
        assertFalse(keepSwitchActive(1900f, 100, 1200, true))
        assertFalse(keepSwitchActive(-750f, 100, 1200, true))
    }

    @Test fun hysteresisAvoidsTogglingOnSmallReversals() {
        assertTrue(keepSwitchActive(1700f, 100, 1200, true))
        assertFalse(keepSwitchActive(1700f, 100, 1200, false))
        assertTrue(keepSwitchActive(Float.NaN, 100, 1200, false))
        assertTrue(keepSwitchActive(0f, 0, 0, false))
    }
}
