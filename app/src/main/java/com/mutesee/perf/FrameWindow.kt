package com.mutesee.perf

import kotlin.math.ceil

/** Debug-only, allocation-free on the per-frame path. A missing metric is not a zero. */
internal class FrameStage {
    private val times = LongArray(512)
    private var size = 0

    fun record(nanos: Long) {
        if (nanos >= 0 && size < times.size) times[size++] = nanos
    }

    fun takeP95Ms(): Double {
        if (size == 0) return -1.0
        java.util.Arrays.sort(times, 0, size)
        val p95 = times[ceil(size * .95).toInt() - 1] / 1e6
        size = 0
        return p95
    }
}

/** One reporting window, owned by the frame metrics thread. All inputs in nanoseconds. */
internal class FrameWindow {
    private val times = LongArray(512)
    private var count = 0
    private var late = 0
    private var lost = 0
    private var worst = 0L

    fun record(ns: Long, deadline: Long, droppedReports: Int) {
        lost += droppedReports.coerceAtLeast(0)
        if (ns <= 0 || deadline <= 0) return
        if (count == times.size) { lost++; return }
        times[count++] = ns
        if (ns > deadline) late++
        worst = maxOf(worst, ns)
    }

    data class Sample(val fps: Double, val frames: Int, val late: Int, val p95: Double, val max: Double, val lost: Int)

    fun take(elapsedNs: Long): Sample {
        require(elapsedNs > 0)
        java.util.Arrays.sort(times, 0, count)
        val rank = ceil(count * 0.95).toInt()
        val p95 = if (rank == 0) 0L else times[rank - 1]
        val sample = Sample(count * 1e9 / elapsedNs, count, late, p95 / 1e6, worst / 1e6, lost)
        count = 0
        late = 0
        lost = 0
        worst = 0L
        return sample
    }
}
