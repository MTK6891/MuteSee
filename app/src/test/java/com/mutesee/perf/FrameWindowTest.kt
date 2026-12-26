package com.mutesee.perf

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameWindowTest {
    @Test fun unavailableGpuTimeAndNewWindowsAreHandledSeparately() {
        val stage = FrameStage()
        stage.record(-1)
        assertEquals(-1.0, stage.takeP95Ms(), 0.0)
        repeat(19) { stage.record(4_000_000) }
        stage.record(30_000_000)
        assertEquals(4.0, stage.takeP95Ms(), 0.0)
        assertEquals(-1.0, stage.takeP95Ms(), 0.0)
    }

    @Test fun dynamicDeadlinesAndLostReportsDoNotInventFrames() {
        val meter = FrameWindow()
        repeat(18) { meter.record(8_000_000, 8_333_333, 0) }
        meter.record(12_000_000, 16_666_667, 0)
        meter.record(30_000_000, 8_333_333, 2)
        assertEquals(FrameWindow.Sample(10.0,20,1,12.0,30.0,2), meter.take(2_000_000_000))
        assertEquals(FrameWindow.Sample(0.0,0,0,0.0,0.0,0), meter.take(1_000_000_000))
    }
}
