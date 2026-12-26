package com.mutesee.core.ocr

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import java.io.Closeable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private class BitmapPixels(val bitmap: Bitmap) : PixelSource {
    override val width get() = bitmap.width
    override val height get() = bitmap.height
    override fun get(x: Int, y: Int, w: Int, h: Int, dest: IntArray) =
        bitmap.getPixels(dest, 0, w, x, y, w, h)
}

/**
 * Detect regular music rows before loading a model. Only one engine runs at a time.
 * Unknown layouts, uncertain readings and unavailable native runtimes use the existing recognizer.
 */
class PlaylistOcrEngine(context: Context) : OcrEngine, Closeable {
    private val assets = context.applicationContext.assets
    private val fallback = lazy { MlKitOcrEngine() }
    private val gate = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var expiry: Job? = null
    private var reader: LineReader? = null
    private var unavailable = false

    override suspend fun recognize(bitmap: Bitmap): OcrResult = withContext(Dispatchers.Default) {
        gate.withLock {
            expiry?.cancel()
            try {
                val local = if (unavailable) null else try {
                    recognizeRows(bitmap)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: LinkageError) {
                    unavailable = true
                    Log.w("PlaylistOCR", "Native runtime unavailable", e)
                    null
                } catch (e: Exception) {
                    Log.w("PlaylistOCR", "Row recognition failed, using full image", e)
                    null
                }
                if (local != null) return@withLock local
                releaseReader()
                currentCoroutineContext().ensureActive()
                fallback.value.recognize(bitmap)
            } finally {
                if (reader != null) expiry = scope.launch {
                    delay(20_000)
                    gate.withLock { currentCoroutineContext().ensureActive(); releaseReader() }
                }
            }
        }
    }

    private suspend fun recognizeRows(bitmap: Bitmap): OcrResult? {
        val src = BitmapPixels(bitmap)
        val rows = PlaylistLayout.rows(src)
        if (rows.size !in 4..100) return null
        val ctx = currentCoroutineContext()
        val credits = rows.map {
            ctx.ensureActive()
            PlaylistRead.artistBox(src, it.credit)
        }
        if (!PlaylistRead.supported(src, rows, credits)) return null
        ctx.ensureActive()
        val engine = reader ?: withContext(Dispatchers.IO) {
            val dictionary = assets.open("playlist/dictionary.txt").bufferedReader().use { it.readLines() }
            val model = assets.open("playlist/inference.onnx").use { it.readBytes() }
            LineReader(model, dictionary).also { reader = it }
        }
        val result = PlaylistRead.scan(src, rows, credits, engine) { ctx.ensureActive() } ?: return null
        val tracks = TrackParser.parse(result)
        if (tracks.tracks.size < rows.size - 1 || tracks.tracks.count { it.artist.isBlank() } > rows.size/5) return null
        return result.copy(playlist = tracks)
    }

    private fun releaseReader() {
        reader?.close()
        reader = null
    }

    /** Called by the debug probe after its last image. */
    override fun close() {
        scope.cancel()
        if (gate.tryLock()) {
            try {
                releaseReader()
                if (fallback.isInitialized()) fallback.value.close()
            } finally { gate.unlock() }
        }
    }
}
