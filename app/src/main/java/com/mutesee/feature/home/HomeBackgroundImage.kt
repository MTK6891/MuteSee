package com.mutesee.feature.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.mutesee.data.HomeBackground
import com.mutesee.feature.settings.LocalAppController
import com.mutesee.feature.settings.observe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import com.zeroui.kit.theme.CardMaterial
import com.zeroui.kit.theme.GlassMode
import com.zeroui.kit.theme.LocalGlassMode
import top.yukonga.miuix.kmp.theme.MiuixTheme

// Main stays composed under both preview pages. Publish one state, read only by those consumers.
internal val LocalHomeBackground = staticCompositionLocalOf<State<ImageBitmap?>?> { null }
private val backgroundDecoder = Dispatchers.IO.limitedParallelism(1)

/**
 * Decoded background and derived seed prepared before the first frame, so a cold start
 * opens directly in the user's theme instead of showing the default colours first.
 */
internal object BackgroundPreload {
    private val lock = Any()
    private var bitmapKey: Pair<String, Int>? = null
    private var cachedBitmap: ImageBitmap? = null
    private var seedName: String? = null
    private var cachedSeed = 0

    fun bitmap(name: String, blur: Int): ImageBitmap? = synchronized(lock) {
        if (name.isNotEmpty() && bitmapKey == (name to blur)) cachedBitmap else null
    }

    fun seed(name: String): Int? = synchronized(lock) {
        if (name.isNotEmpty() && seedName == name) cachedSeed else null
    }

    fun putBitmap(name: String, blur: Int, bitmap: ImageBitmap?) {
        synchronized(lock) {
            bitmapKey = name to blur
            cachedBitmap = bitmap
        }
    }

    fun putSeed(name: String, seed: Int) {
        synchronized(lock) {
            seedName = name
            cachedSeed = seed
        }
    }
}

@Composable
internal fun rememberSharedBackground(name: String, blur: Int): State<ImageBitmap?> {
    val context = LocalContext.current.applicationContext
    val state = remember(name, blur) { mutableStateOf(BackgroundPreload.bitmap(name, blur)) }
    LaunchedEffect(name, blur) {
        val ready = BackgroundPreload.bitmap(name, blur)
        if (ready != null) {
            state.value = ready
            return@LaunchedEffect
        }
        val loaded = if (name.isEmpty()) null else withContext(backgroundDecoder) {
            try {
                HomeBackground.file(context, name)?.let { HomeBackground.decodeDisplay(it, blur) }?.asImageBitmap()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Unreadable or corrupt history entry. Fall back to the ordinary page color.
                null
            }
        }
        BackgroundPreload.putBitmap(name, blur, loaded)
        state.value = loaded
    }
    return state
}

@Composable
fun rememberHomeBackground(): ImageBitmap? = LocalHomeBackground.current?.value

@Composable
internal fun HomeBackgroundImage(
    bitmap: ImageBitmap?,
    dimPercent: Int,
    modifier: Modifier = Modifier,
    veil: Color = MiuixTheme.colorScheme.surface,
) {
    Crossfade(targetState = bitmap, modifier = modifier, animationSpec = tween(300), label = "homeBg") { image ->
        if (image != null) {
            Box(Modifier.fillMaxSize()) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                if (dimPercent > 0) {
                    Box(Modifier.fillMaxSize().background(veil.copy(alpha = dimPercent / 100f)))
                }
            }
        }
    }
}

/** Page background assembled from the current settings; null when there is none. */
@Composable
fun rememberPageBackground(): com.zeroui.kit.glass.PageBackground? {
    val bitmap = rememberHomeBackground() ?: return null
    val dim = LocalAppController.current.observe { it.homeBackgroundDim }
    // Cards over the background follow the same 高级材质 choice as floating bars, so there
    // is no separate card-material setting to keep in sync.
    val cards = when (LocalGlassMode.current) {
        GlassMode.Off -> CardMaterial.Solid
        GlassMode.Liquid -> CardMaterial.Liquid
        GlassMode.Hyper -> CardMaterial.Hyper
    }
    return androidx.compose.runtime.remember(bitmap, dim, cards) {
        com.zeroui.kit.glass.PageBackground(bitmap, dim, cards)
    }
}
