package com.mutesee.perf

import android.app.Activity
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.FrameMetrics
import android.view.Gravity
import android.view.Window
import android.view.WindowManager
import android.widget.TextView
import java.util.Locale

/** Main window only. A separate, noninteractive app panel keeps HUD updates out of the sample. */
internal class FrameMeter(private val activity: Activity) {
    private val window = activity.window
    private val thread = HandlerThread("MuteSee-frames").apply { start() }
    private val worker = Handler(thread.looper)
    private val stats = FrameWindow()
    private val layout = FrameStage()
    private val draw = FrameStage()
    private val gpu = FrameStage()
    private val density = activity.resources.displayMetrics.density
    private val panel = TextView(activity).apply {
        typeface = Typeface.MONOSPACE
        textSize = 11f
        setTextColor(Color.WHITE)
        background = GradientDrawable().apply { setColor(0xd620272e.toInt()); cornerRadius = 9f * density }
        val pad = (7 * density).toInt()
        setPadding(pad, pad, pad, pad)
        importantForAccessibility = TextView.IMPORTANT_FOR_ACCESSIBILITY_NO
        text = "FPS …"
    }
    @Volatile private var active = false
    @Volatile private var hz = 60f
    private var since = 0L
    private val listener = Window.OnFrameMetricsAvailableListener { _, metrics, lost ->
        if (active && metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) != 1L) {
            val allowed = if (Build.VERSION.SDK_INT >= 31) metrics.getMetric(FrameMetrics.DEADLINE) else 0L
            val budget = if (allowed > 0) allowed else (1e9 / hz).toLong()
            val duration = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            stats.record(duration, budget, lost)
            if (duration > 0L) {
                layout.record(metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION))
                draw.record(metrics.getMetric(FrameMetrics.DRAW_DURATION))
                if (Build.VERSION.SDK_INT >= 31) gpu.record(metrics.getMetric(FrameMetrics.GPU_DURATION))
            }
        }
    }
    private val tick = object : Runnable {
        override fun run() {
            if (!active) return
            val now = System.nanoTime()
            val s = stats.take((now - since).coerceAtLeast(1))
            since = now
            val rate = hz
            val label = if (s.frames == 0) "IDLE  ·  ${rate.toInt()} Hz" else String.format(
                Locale.ROOT, "%.0f FPS  ·  %.0f Hz\nP95 %.1f ms  ·  %.0f%% late%s",
                s.fps, rate, s.p95, 100.0 * s.late / s.frames, if (s.lost > 0) " *" else "",
            )
            if (s.frames > 0) Log.i("MuteSeeFrames",
                "hz=$rate frames=${s.frames} fps=${s.fps} late=${s.late} p95Ms=${s.p95} maxMs=${s.max} reportsLost=${s.lost}" +
                    " layoutP95Ms=${layout.takeP95Ms()} drawP95Ms=${draw.takeP95Ms()} gpuP95Ms=${gpu.takeP95Ms()}")
            window.decorView.post {
                if (active) {
                    hz = refreshRate()
                    if (panel.text.toString() != label) panel.text = label
                }
            }
            if (active) worker.postDelayed(this, 1000L)
        }
    }

    private fun refreshRate() = window.decorView.display?.refreshRate?.takeIf { it > 0f } ?: 60f

    fun start() {
        val decor = window.decorView
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            token = decor.windowToken
            gravity = Gravity.TOP or Gravity.END
            x = (8 * density).toInt()
            y = (42 * density).toInt()
        }
        try {
            activity.windowManager.addView(panel, lp)
            hz = refreshRate()
            since = System.nanoTime()
            active = true
            window.addOnFrameMetricsAvailableListener(listener, worker)
            worker.postDelayed(tick, 1000L)
        } catch (error: RuntimeException) {
            Log.w("MuteSeeFrames", "Unable to attach frame meter", error)
            stop()
        }
    }

    fun stop() {
        if (active) {
            active = false
            try {
                window.removeOnFrameMetricsAvailableListener(listener)
            } catch (error: RuntimeException) {
                Log.w("MuteSeeFrames", "Frame listener already detached", error)
            }
        }
        worker.removeCallbacksAndMessages(null)
        thread.quitSafely()
        if (panel.parent != null) activity.windowManager.removeViewImmediate(panel)
    }
}
