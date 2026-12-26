package com.mutesee.debug

import android.app.Activity
import android.os.Bundle
import android.util.Base64
import android.util.Log
import com.mutesee.core.ocr.ImagePrep
import com.mutesee.core.ocr.PlaylistOcrEngine
import com.mutesee.core.ocr.OcrResult
import com.mutesee.feature.recognize.parseScreenshot
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Debug-only OCR probe for the recognition QA corpus. Trigger with:
 * adb shell am start -n com.mutesee/.debug.OcrProbeActivity
 * Reads images from external files dir "ocrqa" and writes one raw TSV dump + parsed list per
 * image into filesDir/ocrprobe.
 */
class OcrProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appContext = applicationContext
        Thread({
            val engine = PlaylistOcrEngine(appContext)
            try {
                val inputDir = File(appContext.filesDir, "ocrqa")
                val outDir = File(appContext.filesDir, "ocrprobe").apply { mkdirs() }
                val files = inputDir.listFiles()
                    ?.filter { it.isFile && it.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp") }
                    ?.sortedBy { it.name }
                    .orEmpty()
                Log.i(TAG, "START dir=${inputDir.absolutePath} files=${files.size}")
                for (file in files) {
                    val started = System.currentTimeMillis()
                    try {
                        val bitmap = ImagePrep.decodeFile(file)
                        if (bitmap == null) {
                            Log.w(TAG, "SKIP ${file.name}: decode failed")
                            continue
                        }
                        val result = runBlocking { engine.recognize(bitmap) }
                        val parsed = parseScreenshot(result)
                        val elapsed = System.currentTimeMillis() - started
                        val name = file.nameWithoutExtension
                        File(outDir, "$name.tsv").writeText(dump(result), Charsets.UTF_8)
                        File(outDir, "$name.tracks.tsv").writeText(
                            parsed.tracks.joinToString("\n") { "${it.title}\t${it.artist}\t${it.album}" },
                            Charsets.UTF_8,
                        )
                        Log.i(
                            TAG,
                            "DONE ${file.name} bitmap=${bitmap.width}x${bitmap.height} blocks=${result.blocks.size} " +
                                "tracks=${parsed.tracks.size} grid=${result.playlist != null} elapsed=${elapsed}ms",
                        )
                        bitmap.recycle()
                    } catch (e: Exception) {
                        Log.e(TAG, "FAILED ${file.name}: ${e.message}", e)
                    }
                }
                Log.i(TAG, "ALL DONE")
            } finally {
                try { engine.close() } catch (e: Exception) { Log.w(TAG, "OCR cleanup", e) }
                runOnUiThread { finish() }
            }
        }, "mutesee-ocr-probe").start()
    }

    private fun dump(result: OcrResult): String {
        val sb = StringBuilder()
        sb.append("IMAGE\t").append(result.imageWidth).append('\t').append(result.imageHeight).append('\n')
        for (block in result.blocks) {
            sb.append("BLOCK\t")
                .append(block.left).append('\t')
                .append(block.top).append('\t')
                .append(block.right).append('\t')
                .append(block.bottom).append('\t')
                .append(block.confidence).append('\t')
                .append(b64(block.text)).append('\n')
            for (symbol in block.symbols) {
                sb.append("SYMBOL\t")
                    .append(symbol.left).append('\t')
                    .append(symbol.top).append('\t')
                    .append(symbol.right).append('\t')
                    .append(symbol.bottom).append('\t')
                    .append(b64(symbol.text)).append('\n')
            }
        }
        return sb.toString()
    }

    private fun b64(text: String): String =
        Base64.encodeToString(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    private companion object {
        const val TAG = "SongShotOcrProbe"
    }
}
