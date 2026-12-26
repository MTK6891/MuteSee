package com.zeroui.kit.motion

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Swaps between mutually exclusive page states (idle / loading / empty / list) using the
 * standard [AnimatedContent]. The outgoing state recedes slightly while the incoming one
 * settles in; the motion is kept small so it reads as a soft focus change rather than a pop.
 */
@Composable
fun <T> StateSwap(
    state: T,
    modifier: Modifier = Modifier,
    contentKey: (T) -> Any? = { it },
    label: String = "stateSwap",
    content: @Composable (T) -> Unit,
) {
    val reduced = LocalReducedMotion.current
    AnimatedContent(
        targetState = state,
        modifier = modifier,
        contentKey = contentKey,
        transitionSpec = {
            if (reduced) {
                fadeIn(tween(0)) togetherWith fadeOut(tween(0))
            } else {
                (fadeIn(tween(220, delayMillis = 40, easing = FastOutSlowInEasing)) +
                    scaleIn(tween(300, easing = FastOutSlowInEasing), initialScale = 0.985f))
                    .togetherWith(
                        fadeOut(tween(140, easing = FastOutSlowInEasing)) +
                            scaleOut(tween(200, easing = FastOutSlowInEasing), targetScale = 0.99f),
                    )
                    .using(SizeTransform(clip = false))
            }
        },
        label = label,
    ) { value -> content(value) }
}
