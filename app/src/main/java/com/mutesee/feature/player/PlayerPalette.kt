package com.mutesee.feature.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.zeroui.kit.theme.LocalIsDark
import com.zeroui.kit.theme.ZeroTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Colors of the full-screen player, derived from the current cover (like ArchiveTune's V11 theme). */
data class PlayerPalette(
    val fieldTop: Color,
    val fieldBottom: Color,
    val ambient: Color,
    val accent: Color,
    val onAccent: Color,
    val onField: Color,
)

/** Extracts one vibrant accent color from a cover image, cached per URL. */
object CoverColors {
    private val cache = LinkedHashMap<String, Int>()

    /** Cached accent color, or null when [url] has not been sampled yet. */
    fun cached(url: String): Int? {
        if (url.isBlank()) return null
        synchronized(cache) { return cache[url] }
    }

    /** Power-of-two sample size so the longest decoded edge stays around [target] px. */
    internal fun accentSampleSize(width: Int, height: Int, target: Int = 48): Int {
        val longest = maxOf(width, height)
        if (longest <= 0) return 1
        var sample = 1
        while (longest / (sample * 2) >= target) sample = sample shl 1
        return sample
    }

    fun accentOf(url: String): Int? {
        synchronized(cache) { cache[url]?.let { return it } }
        val color = runCatching {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4_000
                readTimeout = 4_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36")
            }
            try {
                // Sample once at decode time instead of decoding the full cover and then
                // shrinking it. Accent extraction only needs a coarse colour distribution,
                // so a ~48px decode keeps the result while bounding peak bitmap memory.
                // Read the compressed bytes once (a few hundred KB) so bounds and sample
                // decode can share them without a second network round trip.
                connection.inputStream.use { input ->
                    val bytes = input.readBytes()
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    val sample = accentSampleSize(bounds.outWidth, bounds.outHeight)
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }) ?: return null
                    val result = dominantColor(bitmap)
                    bitmap.recycle()
                    result
                }
            } finally {
                connection.disconnect()
            }
        }.getOrNull() ?: return null
        synchronized(cache) {
            if (cache.size > 64) cache.clear()
            cache[url] = color
        }
        return color
    }

    private fun dominantColor(bitmap: Bitmap): Int? {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val buckets = Array(12) { DoubleArray(4) } // weight, r, g, b
        val hsv = FloatArray(3)
        for (pixel in pixels) {
            val alpha = (pixel ushr 24) and 0xFF
            if (alpha < 128) continue
            android.graphics.Color.colorToHSV(pixel, hsv)
            val saturation = hsv[1]
            val value = hsv[2]
            if (value < 0.10f) continue
            val weight = (0.15f + saturation) * (0.25f + value)
            val bucket = ((hsv[0] / 30f).toInt()).coerceIn(0, 11)
            buckets[bucket][0] += weight
            buckets[bucket][1] += weight * ((pixel shr 16) and 0xFF)
            buckets[bucket][2] += weight * ((pixel shr 8) and 0xFF)
            buckets[bucket][3] += weight * (pixel and 0xFF)
        }
        val best = buckets.maxByOrNull { it[0] } ?: return null
        if (best[0] <= 0.0) return null
        val r = (best[1] / best[0]).toInt().coerceIn(0, 255)
        val g = (best[2] / best[0]).toInt().coerceIn(0, 255)
        val b = (best[3] / best[0]).toInt().coerceIn(0, 255)
        android.graphics.Color.colorToHSV(android.graphics.Color.rgb(r, g, b), hsv)
        // Keep the seed colorful enough to drive a palette.
        val boosted = floatArrayOf(hsv[0], hsv[1].coerceIn(0.45f, 0.85f), hsv[2].coerceIn(0.35f, 0.85f))
        return android.graphics.Color.HSVToColor(boosted)
    }
}

/** Builds a full player palette from a seed color, adapted to light or dark mode. */
fun paletteFromSeed(seed: Int, dark: Boolean): PlayerPalette {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(seed, hsv)
    val hue = hsv[0]
    fun color(hueOffset: Float, saturation: Float, value: Float): Color {
        val h = ((hue + hueOffset) % 360f + 360f) % 360f
        return Color(android.graphics.Color.HSVToColor(floatArrayOf(h, saturation, value)))
    }
    return if (dark) {
        PlayerPalette(
            fieldTop = color(0f, 0.42f, 0.19f),
            fieldBottom = color(16f, 0.38f, 0.07f),
            ambient = color(0f, 0.55f, 0.48f),
            accent = color(0f, 0.50f, 0.92f),
            onAccent = color(0f, 0.65f, 0.14f),
            onField = Color(0xFFF6F6FA),
        )
    } else {
        PlayerPalette(
            fieldTop = color(0f, 0.28f, 0.97f),
            fieldBottom = color(16f, 0.40f, 0.86f),
            ambient = color(0f, 0.45f, 0.82f),
            accent = color(0f, 0.62f, 0.44f),
            onAccent = Color.White,
            onField = color(0f, 0.42f, 0.11f),
        )
    }
}

/** Palette used while the cover color is loading or unavailable. */
@Composable
fun defaultPlayerPalette(dark: Boolean): PlayerPalette {
    val colors = ZeroTheme.colors
    return if (dark) {
        PlayerPalette(
            fieldTop = colors.page,
            fieldBottom = colors.page,
            ambient = colors.accent.copy(alpha = 0.35f),
            accent = colors.accent,
            onAccent = colors.onAccent,
            onField = colors.content,
        )
    } else {
        PlayerPalette(
            fieldTop = Color(0xFFF7F8FC),
            fieldBottom = Color(0xFFE8ECF5),
            ambient = colors.accent.copy(alpha = 0.20f),
            accent = colors.accent,
            onAccent = colors.onAccent,
            onField = Color(0xFF16181D),
        )
    }
}

/** Cover-driven palette for [pic]; colors cross-fade smoothly when the song or cover changes. */
@Composable
fun rememberPlayerPalette(pic: String): PlayerPalette {
    val dark = LocalIsDark.current
    val fallback = defaultPlayerPalette(dark)
    val cachedSeed = CoverColors.cached(pic)
    val seedState by produceState(
        initialValue = PaletteSeed(cachedSeed, loading = pic.isNotBlank() && cachedSeed == null),
        pic,
    ) {
        val cached = CoverColors.cached(pic)
        if (cached != null) {
            value = PaletteSeed(cached, loading = false)
            return@produceState
        }
        if (pic.isBlank()) {
            value = PaletteSeed(null, loading = false)
            return@produceState
        }
        value = PaletteSeed(null, loading = true)
        val found = withContext(Dispatchers.IO) { CoverColors.accentOf(pic) }
        value = PaletteSeed(found, loading = false)
    }
    val resolved = remember(seedState.seed, dark) {
        seedState.seed?.let { paletteFromSeed(it, dark) }
    }
    var lastResolved by remember { mutableStateOf<PlayerPalette?>(null) }
    SideEffect { if (resolved != null) lastResolved = resolved }
    val target = resolved ?: if (seedState.loading) (lastResolved ?: fallback) else fallback
    val spec = tween<Color>(durationMillis = 650, easing = FastOutSlowInEasing)
    val fieldTop by animateColorAsState(target.fieldTop, spec, label = "playerFieldTop")
    val fieldBottom by animateColorAsState(target.fieldBottom, spec, label = "playerFieldBottom")
    val ambient by animateColorAsState(target.ambient, spec, label = "playerAmbient")
    val accent by animateColorAsState(target.accent, spec, label = "playerAccent")
    val onAccent by animateColorAsState(target.onAccent, spec, label = "playerOnAccent")
    val onField by animateColorAsState(target.onField, spec, label = "playerOnField")
    return PlayerPalette(
        fieldTop = fieldTop,
        fieldBottom = fieldBottom,
        ambient = ambient,
        accent = accent,
        onAccent = onAccent,
        onField = onField,
    )
}

private data class PaletteSeed(val seed: Int?, val loading: Boolean)
