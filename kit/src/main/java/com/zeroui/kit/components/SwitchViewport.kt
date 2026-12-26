package com.zeroui.kit.components

/** Preload a third of a screen ahead, release half a screen behind to avoid churn. */
internal fun keepSwitchActive(top: Float, height: Int, viewport: Int, wasActive: Boolean): Boolean {
    if (viewport <= 0 || height <= 0 || !top.isFinite()) return true
    val margin = viewport / if (wasActive) 2f else 3f
    return top + height >= -margin && top <= viewport + margin
}
