package com.mutesee.debug

import android.app.Activity
import android.os.Bundle
import android.util.Log
import com.mutesee.core.source.SourceEngine
import com.mutesee.core.source.tools.SourceProbe
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Debug-only engine probe. Trigger with:
 * adb shell am start -n com.mutesee/.debug.EngineProbeActivity --es keyword 晴天
 * Writes app files/probe.json and logs a one-line summary per platform.
 */
class EngineProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val keyword = intent?.getStringExtra("keyword")?.takeIf { it.isNotBlank() } ?: "晴天"
        val appContext = applicationContext
        Thread({
            val started = System.currentTimeMillis()
            try {
                Log.i(TAG, "START keyword=$keyword")
                val engine = SourceEngine()
                val report = runBlocking {
                    SourceProbe.run(engine, keyword) { outcome ->
                        Log.i(
                            TAG,
                            "SEARCH ${outcome.source} ok=${outcome.isSuccess} count=${outcome.result?.count ?: -1} " +
                                "elapsed=${System.currentTimeMillis() - started}ms " +
                                (outcome.error?.let { "code=${it.code} msg=${it.message}" } ?: ""),
                        )
                    }
                }
                val json = SourceProbe.pretty(report)
                File(appContext.filesDir, "probe.json").writeText(json, Charsets.UTF_8)
                Log.i(TAG, "DONE len=${json.length} elapsed=${System.currentTimeMillis() - started}ms")
            } catch (e: Exception) {
                Log.e(TAG, "FAILED: ${e.message}", e)
            } finally {
                runOnUiThread { finish() }
            }
        }, "mutesee-probe").start()
    }

    private companion object {
        const val TAG = "SongShotProbe"
    }
}
