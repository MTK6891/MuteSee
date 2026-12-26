package com.mutesee.core.ocr

import android.graphics.Bitmap

/** On-device text recognition. */
interface OcrEngine {
    suspend fun recognize(bitmap: Bitmap): OcrResult

    fun close() = Unit
}
