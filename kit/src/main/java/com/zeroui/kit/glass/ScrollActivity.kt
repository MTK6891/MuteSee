package com.zeroui.kit.glass

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * Whether a scroll is currently moving the page under the user's finger.
 *
 * Glass surfaces read [active] inside their backdrop effects, which the backdrop node
 * observes at draw time; toggling it therefore invalidates only those draw nodes and
 * never recomposes a list. While the page is moving, the most expensive pass of the
 * liquid material — the edge lens / refraction — is skipped and the plain blur stays,
 * which is hard to tell apart in motion. It returns as soon as the scroll settles.
 */
object ScrollActivity {
    /** 1 while the page is moving, 0 once it has settled for [SettleDelayMs]. */
    var active by mutableIntStateOf(0)
        private set

    private const val SettleDelayMs = 140L
    private const val MinEventGapNanos = 8_000_000L

    private var handler: Handler? = null
    private var settle: Runnable? = null
    private var lastNoteNanos = 0L

    /** Called from the main thread for every scroll delta, drag or fling. */
    fun note() {
        val now = System.nanoTime()
        if (now - lastNoteNanos < MinEventGapNanos) return
        lastNoteNanos = now
        if (active == 0) active = 1
        val h = handler ?: Handler(Looper.getMainLooper()).also { handler = it }
        settle?.let(h::removeCallbacks)
        val r = Runnable {
            active = 0
            settle = null
        }
        settle = r
        h.postDelayed(r, SettleDelayMs)
    }
}
