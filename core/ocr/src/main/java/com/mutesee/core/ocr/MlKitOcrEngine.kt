package com.mutesee.core.ocr

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.math.min
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * ML Kit bundled text recognition; runs fully on device without a model download.
 *
 * Align the three model readings by row. Retry only small regions when the text or
 * symbol boxes indicate missing characters.
 */
class MlKitOcrEngine : OcrEngine {
    private val zhRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }
    private val jaRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }
    private val koRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }

    override suspend fun recognize(bitmap: Bitmap): OcrResult {
        if (isTallScreenshot(bitmap)) return recognizeTiled(bitmap)
        // ML Kit's Chinese model is noticeably more accurate on larger text. Small phone
        // screenshots (e.g. 720x1280) lose thin strokes, so upscale towards 2400px first.
        val working = upscale(bitmap)
        return try {
            OcrResult(process(working), working.width, working.height)
        } finally {
            if (working !== bitmap) working.recycle()
        }
    }

    private fun isTallScreenshot(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        return w > 0 && h > w * TallAspect && h > TightTileHeight
    }

    /**
     * Long scrolling screenshots (playlists saved as one tall image) cannot be recognised in
     * one pass: ML Kit shrinks them so aggressively that the text becomes unreadable. Cut the
     * image into overlapping vertical tiles at a readable scale, run OCR per tile and keep each
     * block only from the tile that owns its vertical center, so no line is duplicated or cut.
     */
    private suspend fun recognizeTiled(bitmap: Bitmap): OcrResult {
        val w = bitmap.width
        val h = bitmap.height
        val scale = (TargetWidth / w.toFloat()).coerceIn(1f, 2.5f)
        val tileHeight = (TileHeight / scale).toInt().coerceAtLeast(1)
        val overlap = (TileOverlap / scale).toInt().coerceAtLeast(1)
        val step = (tileHeight - overlap).coerceAtLeast(1)
        val blocks = ArrayList<OcrBlock>()
        var y = 0
        while (y < h) {
            val tileH = min(tileHeight, h - y)
            val last = y + tileHeight >= h
            val coreStart = if (y == 0) 0f else y + overlap / 2f
            val coreEnd = if (last) h.toFloat() else y + tileHeight - overlap / 2f
            val raw = Bitmap.createBitmap(bitmap, 0, y, w, tileH)
            val scaled = if (scale != 1f) {
                Bitmap.createScaledBitmap(
                    raw,
                    (w * scale).toInt().coerceAtLeast(1),
                    (tileH * scale).toInt().coerceAtLeast(1),
                    true,
                ).also { if (it !== raw) raw.recycle() }
            } else {
                raw
            }
            try {
                for (block in process(scaled)) {
                    val mapped = mapBlock(block, scale, y.toFloat())
                    val center = (mapped.top + mapped.bottom) / 2f
                    if (center in coreStart..coreEnd) blocks.add(mapped)
                }
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
            if (last) break
            y += step
        }
        return OcrResult(blocks = blocks, imageWidth = w, imageHeight = h)
    }

    private fun mapBlock(block: OcrBlock, scale: Float, offsetY: Float): OcrBlock = OcrBlock(
        text = block.text,
        left = block.left / scale,
        top = block.top / scale + offsetY,
        right = block.right / scale,
        bottom = block.bottom / scale + offsetY,
        confidence = block.confidence,
        symbols = block.symbols.map { symbol ->
            OcrSymbol(
                text = symbol.text,
                left = symbol.left / scale,
                top = symbol.top / scale + offsetY,
                right = symbol.right / scale,
                bottom = symbol.bottom / scale + offsetY,
            )
        },
    )

    /** Chinese is the base. The two other readers may independently fail to load. */
    private suspend fun process(bitmap: Bitmap): List<OcrBlock> = coroutineScope {
        val zh = async { processWith(zhRecognizer, bitmap) }
        val ja = async { optional { processWith(jaRecognizer, bitmap) } }
        val ko = async { optional { processWith(koRecognizer, bitmap) } }
        val rows = OcrRows.mergeLanguages(zh.await(), ja.await(), ko.await())
        // At most two small extra reads per tile. Give damaged titles priority.
        val fixes = rows.toMutableList()
        var budget = 2
        for ((index, line) in rows.withIndex()) {
            if (!OcrRows.needsRetry(line, rows)) continue
            fixes[index] = OcrRows.recoveredTitle(line, optional { retryRegion(bitmap, line) })
            if (--budget == 0) break
        }
        for ((index, line) in rows.withIndex()) {
            if (budget == 0) break
            val gap = OcrRows.missingCredit(line) ?: continue
            fixes[index] = OcrRows.recoveredCredit(line, optional { retryRegion(bitmap, gap) })
            budget--
        }
        fixes
    }

    private suspend fun retryRegion(bitmap: Bitmap, line: OcrBlock): List<OcrBlock> {
        val pad = ((line.bottom - line.top) * 0.18f).toInt().coerceAtLeast(2)
        val x = (line.left.toInt() - pad).coerceAtLeast(0)
        val y = (line.top.toInt() - pad).coerceAtLeast(0)
        val bracket = line.symbols.firstOrNull { it.text.startsWith('(') || it.text.startsWith('（') }
        val right = bracket?.left?.toInt() ?: (line.right.toInt() + pad)
        val w = min(bitmap.width, right) - x
        val h = min(bitmap.height, line.bottom.toInt() + pad) - y
        if (w <= 0 || h <= 0 || w.toLong() * h > 250_000L) return emptyList()
        val crop = Bitmap.createBitmap(bitmap, x, y, w, h)
        try {
            val enlarged = Bitmap.createScaledBitmap(crop, 2 * w, 2 * h, true)
            try {
                return processWith(zhRecognizer, enlarged)
            } finally {
                if (enlarged !== crop) enlarged.recycle()
            }
        } finally {
            if (crop !== bitmap) crop.recycle()
        }
    }

    private suspend fun optional(block: suspend () -> List<OcrBlock>): List<OcrBlock> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }

    private suspend fun processWith(recognizer: TextRecognizer, bitmap: Bitmap): List<OcrBlock> {
        val input = InputImage.fromBitmap(bitmap, 0)
        val result = suspendCancellableCoroutine { continuation ->
            recognizer.process(input)
                .addOnSuccessListener { text -> if (continuation.isActive) continuation.resume(text) }
                .addOnFailureListener { error ->
                    if (continuation.isActive) continuation.resumeWithException(error)
                }
                .addOnCanceledListener {
                    if (continuation.isActive) continuation.resumeWithException(CancellationException())
                }
        }
        val blocks = ArrayList<OcrBlock>()
        for (textBlock in result.textBlocks) {
            for (line in textBlock.lines) {
                val box = line.boundingBox ?: continue
                val text = line.text.trim()
                if (text.isEmpty()) continue
                val score = line.confidence.takeIf { it > 0f } ?: 1f
                blocks.add(
                    OcrBlock(
                        text = text,
                        left = box.left.toFloat(),
                        top = box.top.toFloat(),
                        right = box.right.toFloat(),
                        bottom = box.bottom.toFloat(),
                        confidence = score.coerceIn(0f, 1f),
                        symbols = line.toSymbols(),
                    ),
                )
            }
        }
        return blocks
    }

    private fun upscale(bitmap: Bitmap): Bitmap {
        val longEdge = maxOf(bitmap.width, bitmap.height)
        if (longEdge >= UpscaleTarget || longEdge <= 0) return bitmap
        val factor = (UpscaleTarget.toFloat() / longEdge).coerceAtMost(3.5f)
        val w = (bitmap.width * factor).toInt().coerceAtLeast(1)
        val h = (bitmap.height * factor).toInt().coerceAtLeast(1)
        return runCatching { Bitmap.createScaledBitmap(bitmap, w, h, true) }.getOrDefault(bitmap)
    }

    /** Per-character boxes used to drop cover-art text merged into a list row. */
    private fun Text.Line.toSymbols(): List<OcrSymbol> {
        val out = ArrayList<OcrSymbol>()
        for (element in elements) {
            val elementSymbols = element.symbols
            if (elementSymbols.isEmpty()) {
                val box = element.boundingBox ?: continue
                out.add(
                    OcrSymbol(
                        text = element.text,
                        left = box.left.toFloat(),
                        top = box.top.toFloat(),
                        right = box.right.toFloat(),
                        bottom = box.bottom.toFloat(),
                    ),
                )
            } else {
                for (symbol in elementSymbols) {
                    val box = symbol.boundingBox ?: continue
                    out.add(
                        OcrSymbol(
                            text = symbol.text,
                            left = box.left.toFloat(),
                            top = box.top.toFloat(),
                            right = box.right.toFloat(),
                            bottom = box.bottom.toFloat(),
                        ),
                    )
                }
            }
        }
        return out
    }

    override fun close() {
        zhRecognizer.close()
        jaRecognizer.close()
        koRecognizer.close()
    }

    private companion object {
        const val UpscaleTarget = 3200
        const val TallAspect = 2.2f
        const val TightTileHeight = 2600
        const val TargetWidth = 1200f
        const val TileHeight = 1900f
        const val TileOverlap = 300f
    }
}
