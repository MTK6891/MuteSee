package com.mutesee.core.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** Loads picked images at a bounded size and stores screenshots for preview. */
object ImagePrep {
    const val MaxEdge = 2400

    // Long scrolling screenshots (playlists shared as one tall image) must stay readable:
    // shrinking a 920x9000 image to a 2400px long edge leaves 245px of width and OCR cannot
    // read it any more. Tall images are kept near their original resolution within a memory
    // budget and recognised in tiles later.
    private const val TallAspect = 2.0f
    private const val MaxTallEdge = 11000
    private const val MaxTallWidth = 1440
    private const val MaxTallPixels = 12_000_000L

    fun decode(context: Context, uri: Uri, maxEdge: Int = MaxEdge): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            return decodeWithDecoder(source, maxEdge)
        }
        return decodeLegacy(context, uri, maxEdge)
    }

    fun decodeFile(file: File, maxEdge: Int = MaxEdge): Bitmap? {
        if (!file.exists()) return null
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                decodeWithDecoder(ImageDecoder.createSource(file), maxEdge)
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
                }
                val decoded = BitmapFactory.decodeFile(file.absolutePath, options) ?: return null
                val rotated = rotateLegacy(decoded, ExifInterface(file.absolutePath))
                fit(rotated, maxEdge)
            }
        }.getOrNull()
    }

    private fun decodeWithDecoder(source: ImageDecoder.Source, maxEdge: Int): Bitmap =
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val target = targetSize(info.size.width, info.size.height, maxEdge)
            if (target != null) {
                decoder.setTargetSize(target.first, target.second)
            }
        }

    /**
     * Target bitmap size for a source of [width] × [height], or null when no scaling is
     * needed. Normal screenshots are capped on their long edge; tall scrolling screenshots
     * keep their width and are only bounded by [MaxTallEdge] / [MaxTallWidth] / memory.
     */
    internal fun targetSize(width: Int, height: Int, maxEdge: Int): Pair<Int, Int>? {
        if (width <= 0 || height <= 0) return null
        val longEdge = max(width, height)
        if (height > width * TallAspect && height > maxEdge) {
            var scale = 1f
            if (height > MaxTallEdge) scale = MaxTallEdge.toFloat() / height
            if (width * scale > MaxTallWidth) {
                scale = minOf(scale, MaxTallWidth.toFloat() / width)
            }
            val pixels = width.toDouble() * height.toDouble() * scale * scale
            if (pixels > MaxTallPixels) {
                scale *= kotlin.math.sqrt(MaxTallPixels / pixels).toFloat()
            }
            if (scale >= 0.999f) return null
            return Pair(
                (width * scale).roundToInt().coerceAtLeast(1),
                (height * scale).roundToInt().coerceAtLeast(1),
            )
        }
        if (longEdge <= maxEdge) return null
        val scale = maxEdge.toFloat() / longEdge
        return Pair(
            (width * scale).roundToInt().coerceAtLeast(1),
            (height * scale).roundToInt().coerceAtLeast(1),
        )
    }

    /** Saves [bitmap] as JPEG into [file]; returns the file when written. */
    fun saveJpeg(bitmap: Bitmap, file: File, quality: Int = 88): File? = runCatching {
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out) }
        file
    }.getOrNull()

    private fun decodeLegacy(context: Context, uri: Uri, maxEdge: Int): Bitmap {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
        }
        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: error("Image could not be decoded")
        val orientation = runCatching {
            resolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }
        }.getOrNull() ?: 1
        return fit(rotate(decoded, orientation), maxEdge)
    }

    private fun rotateLegacy(bitmap: Bitmap, exif: ExifInterface): Bitmap {
        val orientation = runCatching {
            exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
        }.getOrDefault(1)
        return rotate(bitmap, orientation)
    }

    private fun rotate(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated != bitmap) bitmap.recycle()
        return rotated
    }

    private fun fit(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val (w, h) = targetSize(bitmap.width, bitmap.height, maxEdge) ?: return bitmap
        if (w == bitmap.width && h == bitmap.height) return bitmap
        val scaled = Bitmap.createScaledBitmap(bitmap, w, h, true)
        if (scaled != bitmap) bitmap.recycle()
        return scaled
    }

    private fun sampleSize(width: Int, height: Int, maxEdge: Int): Int {
        if (width <= 0 || height <= 0) return 1
        val limit = if (height > width * TallAspect && height > maxEdge) MaxTallEdge else maxEdge
        var sample = 1
        var longEdge = max(width, height)
        while (longEdge / 2 > limit) {
            sample *= 2
            longEdge /= 2
        }
        return sample
    }
}
