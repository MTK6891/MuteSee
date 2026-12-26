package com.mutesee.feature.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mutesee.core.vector
import com.mutesee.core.source.SongItem
import com.zeroui.kit.components.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Music1

/**
 * Square song artwork: a platform-tinted gradient with a music note stays visible while the
 * cover loads (or when the platform has no usable cover), and the remote cover fades in on top.
 */
@Composable
fun SongCover(
    song: SongItem,
    size: Dp,
    corner: Dp,
    modifier: Modifier = Modifier,
    iconSize: Dp = size * 0.38f,
) {
    SongCover(song.source, song.pic, size, corner, modifier, iconSize)
}

/** A list thumbnail needs only two strings. Keep the row's playback payload out of composition. */
@Composable
internal fun SongCover(
    source: String,
    pic: String,
    size: Dp,
    corner: Dp,
    modifier: Modifier = Modifier,
    iconSize: Dp = size * 0.38f,
) = CoverImage(source, pic, modifier.size(size), corner, iconSize)

/** Same artwork as [SongCover], filling whatever bounds [modifier] gives it (hero covers). */
@Composable
fun SongCoverFill(
    song: SongItem,
    modifier: Modifier = Modifier,
    corner: Dp = 0.dp,
    iconSize: Dp = 56.dp,
) {
    CoverImage(song.source, song.pic, modifier, corner, iconSize)
}

@Composable
private fun CoverImage(source: String, pic: String, modifier: Modifier, corner: Dp, iconSize: Dp) {
    val gradient = remember(source) { Brush.linearGradient(sourceGradient(source)) }
    val shape = remember(corner) { RoundedCornerShape(corner) }
    Box(
        modifier = modifier
            .clip(shape)
            .background(gradient),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = MiuixIcons.Symbol.Music1.vector(),
            contentDescription = null,
            modifier = Modifier.size(iconSize),
            tint = Color.White.copy(alpha = 0.92f),
        )
        if (pic.isNotBlank()) {
            AsyncImage(
                model = pic,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

private fun sourceGradient(source: String): List<Color> = when (source) {
    "kw" -> listOf(Color(0xFFFFA36C), Color(0xFFFF6A3D))
    "kg" -> listOf(Color(0xFF63B3FF), Color(0xFF2F7BFF))
    "wy" -> listOf(Color(0xFFFF7A7A), Color(0xFFE23B4E))
    "tx" -> listOf(Color(0xFF3BD6A4), Color(0xFF139C74))
    "qs" -> listOf(Color(0xFF3DDCD0), Color(0xFF0EA5A0))
    "mg" -> listOf(Color(0xFFAE93FF), Color(0xFF7C5CFC))
    "bili" -> listOf(Color(0xFFFF9AC5), Color(0xFFFF5C9E))
    else -> listOf(Color(0xFFA3ADBA), Color(0xFF6B7280))
}
