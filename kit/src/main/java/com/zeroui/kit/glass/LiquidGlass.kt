package com.zeroui.kit.glass

import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.zeroui.kit.theme.GlassMode
import com.zeroui.kit.theme.LocalGlassMode
import com.zeroui.kit.theme.isMaterial

/** True on Android 13 and above. */
@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
fun isLiquidGlassSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** Liquid Glass refraction/lens strength multiplier. */
val LocalLiquidIntensity = compositionLocalOf { 1f }

/** Background blur strength multiplier of glass surfaces (1 = default). */
val LocalBlurIntensity = compositionLocalOf { 1f }

/** Blur strength percentage that matches the designed 1x blur radius. */
const val DefaultBlurIntensity = 45

/**
 * Maps the saved blur strength percentage (0..200) to a blur multiplier.
 * 0 is crisp, the documented default 45 is the original 1x radius, and 200 doubles it.
 */
fun blurIntensityFactor(percent: Int): Float {
    val p = percent.coerceIn(0, 200)
    return if (p <= DefaultBlurIntensity) {
        p / DefaultBlurIntensity.toFloat()
    } else {
        1f + (p - DefaultBlurIntensity) / (200 - DefaultBlurIntensity).toFloat()
    }
}

/**
 * Transparency of tinted glass surfaces in percent: 0 paints a nearly solid plate,
 * 100 lets the most of the page colour or wallpaper behind show through.
 */
val LocalGlassTransparency = compositionLocalOf { 60 }

private const val GlassSolidAlpha = 0.92f
private const val GlassClearAlpha = 0.26f

/** Tint alpha of a glass surface for a transparency percentage (0..100). */
fun glassSurfaceAlpha(transparencyPercent: Int): Float {
    val t = transparencyPercent.coerceIn(0, 100) / 100f
    return GlassSolidAlpha + (GlassClearAlpha - GlassSolidAlpha) * t
}

/** True when Liquid Glass is selected, supported and the Miuix style is active. */
@Composable
fun isLiquidEnabled(): Boolean =
    LocalGlassMode.current == GlassMode.Liquid && isLiquidGlassSupported() && !isMaterial()

/**
 * Returns a refraction source; null when Liquid Glass is unavailable.
 * With [always] false the source also requires Liquid Glass to be selected in the theme.
 */
@Composable
fun rememberLiquidBackdrop(always: Boolean = false): LiquidBackdrop? {
    val usable = if (always) isLiquidGlassSupported() else isLiquidEnabled()
    if (!usable) return null
    val layer = rememberLayerBackdrop()
    return remember(layer) { LiquidBackdrop(layer) }
}

/** Records this layer into [backdrop]; returns the receiver when it is null. */
fun Modifier.liquidSource(backdrop: LiquidBackdrop?): Modifier =
    if (backdrop == null) this else layerBackdrop(backdrop.layer)

/**
 * Draws a refracting glass surface over [backdrop]; returns the receiver when it is null.
 *
 * @param shape Corner-based shape used by the lens effect.
 * @param tint Color drawn on the glass surface.
 * @param blurRadius Blur of the sampled content.
 * @param refractionHeight Width of the refracting edge.
 * @param refractionAmount Displacement of the refracting edge.
 * @param intensity Multiplier of refraction (edge lensing).
 * @param blurIntensity Multiplier of the backdrop blur.
 */
fun Modifier.liquidGlass(
    backdrop: LiquidBackdrop?,
    shape: () -> Shape,
    tint: Color = Color.Unspecified,
    blurRadius: Dp = 8.dp,
    refractionHeight: Dp = 16.dp,
    refractionAmount: Dp = 24.dp,
    intensity: Float = 1f,
    blurIntensity: Float = 1f,
): Modifier = liquidGlassOver(
    backdrop = backdrop?.layer,
    shape = shape,
    tint = tint,
    blurRadius = blurRadius,
    refractionHeight = refractionHeight,
    refractionAmount = refractionAmount,
    intensity = intensity,
    blurIntensity = blurIntensity,
)

/** [liquidGlass] over any backdrop, with the highlight and shadow exposed. */
internal fun Modifier.liquidGlassOver(
    backdrop: Backdrop?,
    shape: () -> Shape,
    tint: Color = Color.Unspecified,
    blurRadius: Dp = 8.dp,
    refractionHeight: Dp = 16.dp,
    refractionAmount: Dp = 24.dp,
    intensity: Float = 1f,
    blurIntensity: Float = 1f,
    highlight: Highlight? = Highlight.Default,
    shadow: Shadow? = Shadow.Default,
): Modifier {
    if (backdrop == null) return this
    return drawBackdrop(
        backdrop = backdrop,
        shape = shape,
        effects = {
            vibrancy()
            blur(blurRadius.toPx() * blurIntensity)
            // The edge lens re-samples the backdrop many times per pixel; in motion its
            // displacement is invisible, so it rests only while a scroll is in flight.
            if (ScrollActivity.active == 0) {
                lens(refractionHeight.toPx() * intensity, refractionAmount.toPx() * intensity)
            }
        },
        highlight = highlight?.let { { it } },
        shadow = shadow?.let { { it } },
        onDrawSurface = if (tint.isSpecified) {
            { drawRect(tint) }
        } else {
            null
        },
    )
}
