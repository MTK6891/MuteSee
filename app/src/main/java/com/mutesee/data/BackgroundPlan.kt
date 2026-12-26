package com.mutesee.data

import kotlin.math.roundToInt

internal data class BackgroundPlan(val sample: Int, val width: Int, val height: Int, val radius: Int)

internal fun backgroundPlan(width: Int, height: Int, blur: Int): BackgroundPlan {
    require(width > 0 && height > 0)
    val (factor, fraction) = when (blur) {
        1 -> 4 to 0.012f
        2 -> 6 to 0.03f
        3 -> 8 to 0.06f
        else -> 1 to 0f
    }
    // BitmapFactory rounds down to a power of two. Level 2 still needs a 4 -> 6 resize.
    val sample = Integer.highestOneBit(minOf(factor, maxOf(width, height)))
    val radius = if (factor == 1) 0 else (width * fraction / factor).roundToInt().coerceAtLeast(1)
    return BackgroundPlan(sample, (width / factor).coerceAtLeast(1), (height / factor).coerceAtLeast(1), radius)
}
