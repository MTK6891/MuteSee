package com.mutesee.feature.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zeroui.kit.glass.BlurBackdrop
import com.zeroui.kit.glass.LiquidBackdrop
import com.zeroui.kit.glass.LocalBlurIntensity
import com.zeroui.kit.glass.LocalLiquidIntensity
import com.zeroui.kit.glass.hyperGlass
import com.zeroui.kit.glass.liquidGlass
import com.zeroui.kit.theme.GlassMode
import com.zeroui.kit.theme.LocalGlassMode
import com.zeroui.kit.theme.ZeroTheme

/**
 * Floating-surface material that follows the global 高级材质 (Advanced material) setting:
 * solid when off, Liquid Glass when liquid and HyperOS 4 glass when hyper. [liquid] and
 * [blur] are the backdrop slots of the current screen and are only non-null for the modes
 * that can sample them.
 */
@Composable
fun Modifier.appGlassSurface(
    shape: Shape,
    cornerRadius: Dp,
    liquid: LiquidBackdrop?,
    blur: BlurBackdrop?,
    tint: Color,
    solid: Color = ZeroTheme.colors.card,
): Modifier {
    val mode = LocalGlassMode.current
    val liquidIntensity = LocalLiquidIntensity.current
    val blurIntensity = LocalBlurIntensity.current
    val edge = ZeroTheme.colors.outline.copy(alpha = 0.12f)
    return when (mode) {
        GlassMode.Hyper -> if (blur != null) {
            hyperGlass(blur, cornerRadius)
        } else {
            clip(shape).background(solid).border(1.dp, edge, shape)
        }
        GlassMode.Liquid -> if (liquid != null) {
            clip(shape)
                .liquidGlass(
                    backdrop = liquid,
                    shape = { shape },
                    tint = tint,
                    blurRadius = 20.dp,
                    refractionHeight = 8.dp,
                    refractionAmount = 8.dp,
                    intensity = liquidIntensity,
                    blurIntensity = blurIntensity,
                )
                .border(1.dp, edge, shape)
        } else {
            clip(shape).background(solid).border(1.dp, edge, shape)
        }
        GlassMode.Off -> clip(shape).background(solid).border(1.dp, edge, shape)
    }
}
