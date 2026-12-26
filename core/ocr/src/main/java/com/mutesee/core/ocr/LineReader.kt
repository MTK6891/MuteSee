package com.mutesee.core.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.roundToInt

/** Local CTC recognition on one fitted line at a time, bounded even for scrolling screenshots. */
internal class LineReader(model: ByteArray, dictionary: List<String>) : Closeable {
    private val labels = listOf("") + dictionary + " "
    private val env = OrtEnvironment.getEnvironment()
    private val session = OrtSession.SessionOptions().use {
        it.setSessionLogLevel(ai.onnxruntime.OrtLoggingLevel.ORT_LOGGING_LEVEL_ERROR)
        it.setIntraOpNumThreads(2)
        it.setInterOpNumThreads(1)
        it.setCPUArenaAllocator(false)
        it.addConfigEntry("session.intra_op.allow_spinning","0")
        env.createSession(model, it)
    }
    private val input = session.inputNames.single()
    private val outputName = session.outputNames.single()
    // PlaylistOcrEngine serializes reads. Keep scratch storage local to the session so
    // expiration releases it, even after importing a long screenshot.
    private var pixels = IntArray(0)
    private var data = FloatArray(0)
    private var inputBuffer = floats(0)
    private var outputBuffer = floats(0)
    private val scores = FloatArray(labels.size)
    private fun floats(count: Int): FloatBuffer =
        ByteBuffer.allocateDirect(count * Float.SIZE_BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer()
    data class Result(val text: String, val confidence: Float)
    override fun close() = session.close()

    fun read(src: PixelSource, box: Ink, pad: Float = .14f, invert: Boolean = true, stretch: Float = 1f): Result {
        val extra = (box.height * pad).roundToInt()
        val x = (box.left - extra).coerceAtLeast(0)
        val y = (box.top - extra).coerceAtLeast(0)
        val w = minOf(src.width, box.right + extra) - x
        val h = minOf(src.height, box.bottom + extra) - y
        val pixelCount = w * h
        if (pixels.size < pixelCount) pixels = IntArray(pixelCount)
        val pixels = this.pixels
        src.get(x, y, w, h, pixels)
        val width = ((48f * w / h).roundToInt().coerceIn(16,960) + 7) / 8 * 8
        val plane = 48 * width
        val samples = plane * 3
        if (data.size < samples) {
            data = FloatArray(samples)
            inputBuffer = floats(samples)
        }
        val data = this.data
        val sign = if (invert && box.lightText) -1f else 1f
        for (j in 0 until 48) {
            val sy = ((j + .5f) * h / 48f - .5f).coerceIn(0f,h-1f)
            val top = sy.toInt() * w
            val bottom = minOf(top+w, pixelCount-w)
            val v = sy - sy.toInt()
            for (i in 0 until width) {
                val sx = ((i + .5f) * w / width - .5f).coerceIn(0f,w-1f)
                val left = sx.toInt()
                val right = minOf(left+1, w-1)
                val u = sx - left
                for (c in 0..2) {
                    val shift = c * 8
                    val a = (pixels[top + left] ushr shift and 255) * (1-u) + (pixels[top + right] ushr shift and 255) * u
                    val b = (pixels[bottom + left] ushr shift and 255) * (1-u) + (pixels[bottom + right] ushr shift and 255) * u
                    val signal = sign * ((a*(1-v)+b*v)/127.5f - 1f)
                    data[c*plane + j*width + i] = ((signal - .90f)*stretch + .90f).coerceIn(-1f,1f)
                }
            }
        }
        // The bundled PP-OCRv5 model has width stride 8 and input width is aligned above.
        // Bind its output directly: getFloatBuffer() otherwise copies all 18,385
        // probabilities at every time step into a new buffer for every single line.
        val steps = width / 8
        val values = steps * labels.size
        if (outputBuffer.capacity() < values) {
            val capacity = maxOf(values, outputBuffer.capacity() * 2).coerceAtMost(120 * labels.size)
            outputBuffer = floats(capacity)
        }
        inputBuffer.clear()
        inputBuffer.put(data, 0, samples)
        inputBuffer.flip()
        outputBuffer.clear()
        outputBuffer.limit(values)
        OnnxTensor.createTensor(env, inputBuffer, longArrayOf(1, 3, 48, width.toLong())).use { tensor ->
            val shape = longArrayOf(1, steps.toLong(), labels.size.toLong())
            OnnxTensor.createTensor(env, outputBuffer, shape).use { output ->
                session.run(mapOf(input to tensor), mapOf(outputName to output)).use {
                    outputBuffer.rewind()
                    return decode(outputBuffer, steps)
                }
            }
        }
    }

    private fun decode(buffer: FloatBuffer, steps: Int): Result {
        val decoded = StringBuilder()
        var previous = 0
        var confidence = 0f
        var length = 0
        val row = scores
        repeat(steps) {
            buffer.get(row)
            var best = 0
            var score = row[0]
            for (k in 1 until row.size) {
                val current = row[k]
                if (current > score) { score = current; best = k }
            }
            if (best != 0 && best != previous) {
                decoded.append(labels[best])
                confidence += score
                length++
            }
            previous = best
        }
        return Result(decoded.toString().trim(), confidence / length.coerceAtLeast(1))
    }
}
