package com.mutesee.feature.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp as lerpDp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.kyant.shapes.Capsule
import com.mutesee.R
import com.mutesee.core.vector
import com.mutesee.feature.common.SongCover
import com.mutesee.feature.common.appGlassSurface
import com.mutesee.feature.common.SongCoverFill
import com.mutesee.feature.search.levelFallbackName
import com.mutesee.feature.search.levelLabelRes
import com.mutesee.feature.search.sourceShortNameRes
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.config.SourceConfig
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.IconButton
import com.zeroui.kit.components.LoadingIndicator
import com.zeroui.kit.components.Text
import com.zeroui.kit.glass.BlurBackdrop
import com.zeroui.kit.glass.HyperGlassIconButton
import com.zeroui.kit.glass.LiquidBackdrop
import com.zeroui.kit.glass.LocalGlassTransparency
import com.zeroui.kit.glass.glassSurfaceAlpha
import com.zeroui.kit.glass.blurSource
import com.zeroui.kit.glass.liquidGlass
import com.zeroui.kit.glass.liquidSource
import com.zeroui.kit.glass.rememberBlurBackdrop
import com.zeroui.kit.glass.rememberLiquidBackdrop
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.theme.GlassMode
import com.zeroui.kit.theme.LocalGlassMode
import com.zeroui.kit.theme.LocalIsDark
import com.zeroui.kit.theme.ZeroTheme
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.JumpNext
import top.yukonga.miuix.kmp.icon.symbol.JumpPrevious
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Pause
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.Playlist
import top.yukonga.miuix.kmp.icon.symbol.Refresh

/**
 * Shared state of the pull-up gesture on the playback capsule: while the finger is down
 * [progress] runs from 0 to 1 and drives the expanding card directly; null means nobody is
 * pulling and the card animates on its own.
 */
@Stable
class PlayerPullState {
    var progress by mutableStateOf<Float?>(null)

    /** 0 = capsule and dock, 1 = full-screen player; kept in sync by the expand overlay. */
    var expandProgress by mutableFloatStateOf(0f)
}

/**
 * Playback capsule shown right above the bottom bar while a song is playing. It matches the
 * bar's width, height and frosted glass, expands the player on tap or on an upward pull, and
 * changes song on a horizontal swipe in the Halcyon style: the glass pill itself stays put,
 * its content slides with a damped follow while a chevron + "Previous/Next" + target song
 * title hint fades in at the opposite edge, and the title slides over once the song changes.
 */
@Composable
fun MiniPlayerCapsule(
    player: PlayerController,
    modifier: Modifier = Modifier,
    backdrop: LiquidBackdrop? = null,
    blur: BlurBackdrop? = null,
    pull: PlayerPullState? = null,
    onBoundsChanged: (Rect) -> Unit = {},
) {
    val song = player.current ?: return
    val status = player.status
    val reducedMotion = LocalReducedMotion.current
    val haptics = LocalHapticFeedback.current
    val hapticsAtPull = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val shape = Capsule()
    // Follows 高级材质: solid when off, Miuix blur when frosted, Liquid Glass when liquid and
    // HyperOS 4 glass when hyper.
    val glassModifier = Modifier.appGlassSurface(
        shape = shape,
        cornerRadius = 30.dp,
        liquid = backdrop,
        blur = blur,
        tint = barGlassTint(),
    )
    val springBack = spring<Float>(dampingRatio = 0.78f, stiffness = 380f)

    // Swipe-to-skip state: travelPx is how far the inner content has slid, hintStrength runs
    // 0..1 towards the threshold and drives both the edge hint and the content fade.
    var travelPx by remember { mutableFloatStateOf(0f) }
    var hintStrength by remember { mutableFloatStateOf(0f) }
    var settleJob by remember { mutableStateOf<Job?>(null) }
    var transitionDirection by remember { mutableIntStateOf(1) }
    var passedThreshold by remember { mutableStateOf(false) }
    // Title shown in the edge hint while the pill springs back after a committed swipe:
    // frozen to the song we just jumped to, otherwise it would flash the following song.
    var frozenHintTitle by remember { mutableStateOf<TextLayoutResult?>(null) }
    val swipeThresholdPx = with(density) { 48.dp.toPx() }
    val maxTravelPx = with(density) { 96.dp.toPx() }

    val contentColor = ZeroTheme.colors.content
    val accentColor = ZeroTheme.colors.accent
    val hintStyle = remember(contentColor) {
        TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = contentColor)
    }
    val hintTitleStyle = remember(accentColor) {
        TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = accentColor)
    }
    val measurer = rememberTextMeasurer()
    val maxHintTitleWidth = with(density) { 88.dp.roundToPx() }
    val previousLabel = stringResource(R.string.player_previous)
    val nextLabel = stringResource(R.string.player_next)
    val previousTitle = player.queue.getOrNull(player.queueIndex - 1)?.name
    val nextTitle = player.queue.getOrNull(player.queueIndex + 1)?.name
    val previousLabelLayout = remember(previousLabel, hintStyle) {
        measurer.measure(previousLabel, hintStyle)
    }
    val nextLabelLayout = remember(nextLabel, hintStyle) {
        measurer.measure(nextLabel, hintStyle)
    }
    val previousTitleLayout: TextLayoutResult? = remember(previousTitle, hintTitleStyle, maxHintTitleWidth) {
        previousTitle?.takeIf { it.isNotBlank() }?.let {
            measurer.measure(
                text = it,
                style = hintTitleStyle,
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
                constraints = Constraints(maxWidth = maxHintTitleWidth),
            )
        }
    }
    val nextTitleLayout: TextLayoutResult? = remember(nextTitle, hintTitleStyle, maxHintTitleWidth) {
        nextTitle?.takeIf { it.isNotBlank() }?.let {
            measurer.measure(
                text = it,
                style = hintTitleStyle,
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
                constraints = Constraints(maxWidth = maxHintTitleWidth),
            )
        }
    }

    fun settle() {
        settleJob?.cancel()
        settleJob = scope.launch {
            if (reducedMotion) {
                travelPx = 0f
                hintStrength = 0f
            } else {
                animate(
                    initialValue = travelPx,
                    targetValue = 0f,
                    animationSpec = springBack,
                ) { value, _ ->
                    travelPx = value
                    hintStrength *= 0.86f
                }
                travelPx = 0f
                hintStrength = 0f
            }
            frozenHintTitle = null
        }
    }

    Box(
        modifier = modifier
            .onGloballyPositioned { onBoundsChanged(it.boundsInRoot()) }
            .pointerInput(song.source, song.rid) {
                var dragAmount = 0f
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragAmount = 0f
                        passedThreshold = false
                        frozenHintTitle = null
                        settleJob?.cancel()
                    },
                    onHorizontalDrag = { change, amount ->
                        dragAmount += amount
                        change.consume()
                        settleJob?.cancel()
                        val blocked = (dragAmount < 0f && !player.hasNext) ||
                            (dragAmount > 0f && !player.hasPrevious)
                        val damped = maxTravelPx * (1f - exp(-abs(dragAmount) / maxTravelPx))
                        if (blocked) {
                            // No song that way: only a short rubber-band pull and no hint.
                            travelPx = sign(dragAmount) * damped * 0.18f
                            hintStrength = 0f
                        } else {
                            travelPx = sign(dragAmount) * damped
                            hintStrength = (abs(dragAmount) / swipeThresholdPx).coerceIn(0f, 1f)
                            val nowPassed = abs(dragAmount) >= swipeThresholdPx
                            if (nowPassed != passedThreshold) {
                                passedThreshold = nowPassed
                                if (nowPassed) {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            }
                        }
                    },
                    onDragEnd = {
                        val commit = capsuleSwipeDirection(
                            dragPx = dragAmount,
                            thresholdPx = swipeThresholdPx,
                            hasNext = player.hasNext,
                            hasPrevious = player.hasPrevious,
                        )
                        if (commit != 0) {
                            transitionDirection = commit
                            frozenHintTitle = if (commit > 0) nextTitleLayout else previousTitleLayout
                            if (commit > 0) player.skipNext() else player.skipPrevious()
                        }
                        settle()
                        dragAmount = 0f
                    },
                    onDragCancel = {
                        settle()
                        dragAmount = 0f
                    },
                )
            }
            .pointerInput(song.source, song.rid, pull) {
                if (pull == null) return@pointerInput
                val pullDensity = this
                val deadZone = with(pullDensity) { 24.dp.toPx() }
                val travel = with(pullDensity) { 260.dp.toPx() }
                var distance = 0f
                var lastProgress = 0f
                val tracker = VelocityTracker()
                fun report(dragDistance: Float) {
                    lastProgress = ((dragDistance - deadZone) / (travel - deadZone).coerceAtLeast(1f))
                        .coerceIn(0f, 1f)
                    pull.progress = lastProgress
                }
                detectVerticalDragGestures(
                    onDragStart = {
                        distance = 0f
                        lastProgress = 0f
                        tracker.resetTracking()
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        // Only upward movement (negative dragAmount) grows the card.
                        distance = (distance - dragAmount * 0.85f).coerceIn(0f, travel)
                        report(distance)
                    },
                    onDragEnd = {
                        val velocity = tracker.calculateVelocity().y
                        val open = shouldExpandFromPull(lastProgress, velocity)
                        pull.progress = null
                        if (open) {
                            if (lastProgress >= 0.25f) {
                                hapticsAtPull.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            player.expand()
                        }
                    },
                    onDragCancel = {
                        pull.progress = null
                    },
                )
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = player::expand,
            )
            .then(glassModifier)
            .drawWithCache {
                val chevron = 4.5.dp.toPx()
                val chevronGap = 5.dp.toPx()
                val edgePadding = 14.dp.toPx()
                onDrawWithContent {
                    drawContent()
                    val travel = travelPx
                    val strength = hintStrength
                    if (strength <= 0.02f || travel == 0f) return@onDrawWithContent
                    val towardsPrevious = travel > 0f
                    val label = if (towardsPrevious) previousLabelLayout else nextLabelLayout
                    val titleLayout = frozenHintTitle
                        ?: if (towardsPrevious) previousTitleLayout else nextTitleLayout
                    val eased = (strength * strength * (3f - 2f * strength)).coerceIn(0f, 1f)
                    val textAlpha = 0.95f * eased
                    val midY = size.height / 2f
                    val direction = if (towardsPrevious) -1f else 1f
                    val chevronX = if (towardsPrevious) {
                        edgePadding + chevron
                    } else {
                        size.width - edgePadding - chevron
                    }
                    listOf(-chevron, chevron).forEach { dy ->
                        drawLine(
                            color = contentColor.copy(alpha = textAlpha),
                            start = Offset(chevronX - direction * chevron, midY + dy),
                            end = Offset(chevronX, midY),
                            strokeWidth = 1.6.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                    val lineGap = 1.5.dp.toPx()
                    if (titleLayout != null) {
                        val totalHeight = label.size.height + titleLayout.size.height + lineGap
                        val startY = midY - totalHeight / 2f
                        if (towardsPrevious) {
                            val textX = chevronX + chevronGap + chevron
                            drawText(
                                textLayoutResult = label,
                                color = contentColor.copy(alpha = textAlpha),
                                topLeft = Offset(textX, startY),
                            )
                            drawText(
                                textLayoutResult = titleLayout,
                                color = accentColor.copy(alpha = textAlpha),
                                topLeft = Offset(textX, startY + label.size.height + lineGap),
                            )
                        } else {
                            val textRight = chevronX - chevronGap - chevron
                            drawText(
                                textLayoutResult = label,
                                color = contentColor.copy(alpha = textAlpha),
                                topLeft = Offset(textRight - label.size.width, startY),
                            )
                            drawText(
                                textLayoutResult = titleLayout,
                                color = accentColor.copy(alpha = textAlpha),
                                topLeft = Offset(textRight - titleLayout.size.width, startY + label.size.height + lineGap),
                            )
                        }
                    } else {
                        val textX = if (towardsPrevious) {
                            chevronX + chevronGap + chevron
                        } else {
                            chevronX - chevronGap - chevron - label.size.width
                        }
                        drawText(
                            textLayoutResult = label,
                            color = contentColor.copy(alpha = textAlpha),
                            topLeft = Offset(textX, midY - label.size.height / 2f),
                        )
                    }
                }
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .graphicsLayer {
                        translationX = travelPx
                        alpha = 1f - hintStrength * 0.55f
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The artwork crossfades with the title instead of popping to the next cover
                // while the text slides past it.
                AnimatedContent(
                    targetState = song,
                    transitionSpec = {
                        if (reducedMotion) {
                            fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        } else {
                            (fadeIn(tween(200, easing = FastOutSlowInEasing)) +
                                scaleIn(
                                    tween(240, easing = FastOutSlowInEasing),
                                    initialScale = 0.86f,
                                ))
                                .togetherWith(fadeOut(tween(140, easing = FastOutSlowInEasing)))
                        }
                    },
                    contentAlignment = Alignment.Center,
                    label = "capsuleCover",
                ) { shown ->
                    SongCover(song = shown, size = 40.dp, corner = 12.dp)
                }
                Spacer(Modifier.width(10.dp))
                AnimatedContent(
                    targetState = song,
                    transitionSpec = { capsuleTextTransition(transitionDirection) },
                    label = "capsuleSongText",
                    modifier = Modifier.weight(1f),
                ) { shown ->
                    val shownPlatform = sourceShortNameRes(shown.source)?.let { stringResource(it) }
                        ?: SourceConfig.source(shown.source)?.name
                        ?: shown.source
                    val shownSubtitle = listOf(shown.artist, shownPlatform)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = shown.name,
                            style = ZeroTheme.typography.body,
                            color = ZeroTheme.colors.content,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = shownSubtitle,
                            style = ZeroTheme.typography.caption,
                            color = ZeroTheme.colors.contentMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            val capsuleGlyph = when {
                status is PlaybackStatus.Resolving || status is PlaybackStatus.Buffering -> 0
                status is PlaybackStatus.Playing -> 1
                status is PlaybackStatus.Error -> 2
                else -> 3
            }
            Box(
                modifier = Modifier
                    .graphicsLayer { alpha = 1f - hintStrength }
                    .size(42.dp),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = capsuleGlyph,
                    transitionSpec = {
                        if (reducedMotion) {
                            fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                        } else {
                            (fadeIn(tween(150, delayMillis = 20, easing = FastOutSlowInEasing)) +
                                scaleIn(
                                    animationSpec = spring(dampingRatio = 0.66f, stiffness = 520f),
                                    initialScale = 0.78f,
                                ))
                                .togetherWith(fadeOut(tween(100, easing = FastOutSlowInEasing)))
                        }
                    },
                    contentAlignment = Alignment.Center,
                    label = "capsulePlayGlyph",
                ) { mode ->
                    if (mode == 0) {
                        LoadingIndicator(
                            modifier = Modifier.size(20.dp),
                            color = ZeroTheme.colors.accent,
                            size = 20.dp,
                            strokeWidth = 2.5.dp,
                        )
                    } else {
                        IconButton(
                            onClick = player::togglePlayPause,
                            minWidth = 42.dp,
                            minHeight = 42.dp,
                        ) {
                            Icon(
                                imageVector = when (mode) {
                                    1 -> MiuixIcons.Symbol.Pause.vector()
                                    2 -> MiuixIcons.Symbol.Refresh.vector()
                                    else -> MiuixIcons.Symbol.Play.vector()
                                },
                                contentDescription = stringResource(
                                    if (mode == 1) R.string.player_pause else R.string.player_play,
                                ),
                                modifier = Modifier.size(22.dp),
                                tint = ZeroTheme.colors.accent,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Text swap used when the capsule moves to another song: slides 1/3 width and fades. */
private fun androidx.compose.animation.AnimatedContentTransitionScope<SongItem>.capsuleTextTransition(
    direction: Int,
): androidx.compose.animation.ContentTransform {
    val enter = slideInHorizontally(
        animationSpec = tween(450, easing = FastOutSlowInEasing),
        initialOffsetX = { width -> direction * width / 3 },
    ) + fadeIn(animationSpec = tween(450, easing = FastOutSlowInEasing), initialAlpha = 0.15f)
    val exit = slideOutHorizontally(
        animationSpec = tween(300, easing = FastOutLinearInEasing),
        targetOffsetX = { width -> -direction * width / 3 },
    ) + fadeOut(animationSpec = tween(300, easing = FastOutLinearInEasing), targetAlpha = 0f)
    return (enter togetherWith exit).using(SizeTransform(clip = false))
}

/**
 * Tint of the glass shared by the bottom bar, the playback capsule and the round dock buttons.
 * It takes the active palette's card colour (warm when the theme is warm) so it never turns
 * into a fixed blue-black plate, and its alpha follows the glass transparency setting.
 */
@Composable
internal fun barGlassTint(): Color =
    ZeroTheme.colors.card.copy(alpha = glassSurfaceAlpha(LocalGlassTransparency.current))

/**
 * Expands the player as a rounded card that stretches up out of the playback capsule's bounds
 * to full screen (and folds back into the capsule on collapse). While the user pulls the
 * capsule up the card follows the finger directly; otherwise it plays the spring-free tween.
 */
@Composable
fun PlayerExpandOverlay(
    player: PlayerController,
    origin: Rect,
    modifier: Modifier = Modifier,
    pull: PlayerPullState? = null,
) {
    val expanded = player.expanded && player.current != null
    val song = player.current
    var rendered by remember { mutableStateOf(expanded) }
    var artBounds by remember { mutableStateOf(Rect.Zero) }
    val progress = remember { Animatable(if (expanded) 1f else 0f) }
    val reducedMotion = LocalReducedMotion.current
    val pullProgress = pull?.progress
    LaunchedEffect(expanded, pullProgress) {
        if (pullProgress != null) {
            rendered = true
            progress.snapTo(pullProgress)
        } else if (expanded) {
            rendered = true
            if (reducedMotion) {
                progress.snapTo(1f)
            } else {
                progress.animateTo(
                    1f,
                    tween(
                        durationMillis = 560,
                        easing = CubicBezierEasing(0.32f, 0f, 0.16f, 1f),
                    ),
                )
                progress.snapTo(1f)
            }
        } else if (rendered) {
            if (reducedMotion) {
                progress.snapTo(0f)
            } else {
                progress.animateTo(
                    0f,
                    tween(durationMillis = 340, easing = FastOutSlowInEasing),
                )
                progress.snapTo(0f)
            }
            rendered = false
        }
    }
    LaunchedEffect(pull) {
        if (pull == null) return@LaunchedEffect
        snapshotFlow { progress.value }.collect { value ->
            pull.expandProgress = value.coerceIn(0f, 1f)
        }
    }
    if (!rendered || song == null) return
    val palette = rememberPlayerPalette(song.pic)
    val status = player.status
    val p = progress.value
    val q = p.coerceIn(0f, 1f)
    val density = LocalDensity.current
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(rendered) {
                if (rendered) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent()
                    }
                }
            },
    ) {
        val fullW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val fullH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val fallbackWidth = with(density) { 300.dp.toPx() }
        val fallbackHeight = with(density) { 56.dp.toPx() }
        val start = if (origin.width > 8f && origin.height > 8f) {
            origin
        } else {
            Rect(
                left = (fullW - fallbackWidth) / 2f,
                top = fullH - with(density) { 96.dp.toPx() },
                right = (fullW + fallbackWidth) / 2f,
                bottom = fullH - with(density) { 96.dp.toPx() } + fallbackHeight,
            )
        }
        // Card geometry eases out of the capsule into the full screen; the corners stay
        // pill-shaped while growing and settle flat only near the end.
        val geometry = smoothStep(0f, 1f, q)
        val left = lerp(start.left, 0f, geometry)
        val top = lerp(start.top, 0f, geometry)
        val right = lerp(start.right, fullW, geometry)
        val bottom = lerp(start.bottom, fullH, geometry)
        val startRadius = min(start.height / 2f, with(density) { 28.dp.toPx() })
        val settle = smoothStep(0.58f, 0.98f, q)
        val radius = lerp(startRadius, 0f, settle)
        val coverCorner = lerpDp(12.dp, 0.dp, settle)
        // Chrome (title, lyrics, controls) fades and rises into place shortly after the card
        // starts opening, instead of popping in all at once.
        val chromeRaw = smoothStep(0.52f, 0.98f, q)
        val chromeAlpha = chromeRaw
        val fullyExpanded = p >= 0.999f
        // The card surface starts as the dock's glass tint and melts into the cover palette,
        // so the colour does not snap from neutral glass to a saturated field.
        val surfaceMix = smoothStep(0.10f, 1f, q)
        val baseSurface = barGlassTint().copy(alpha = 1f)
        val cardTop = lerpColor(baseSurface, palette.fieldTop, surfaceMix)
        val cardBottom = lerpColor(baseSurface, palette.fieldBottom, surfaceMix)
        val scrimAlpha = 0.18f * smoothStep(0f, 0.85f, q)

        // Where the small capsule cover starts.
        val startCoverSize = (start.height - with(density) { 16.dp.toPx() })
            .coerceIn(with(density) { 24.dp.toPx() }, with(density) { 40.dp.toPx() })
        val startCoverLeft = start.left + with(density) { 8.dp.toPx() }
        val startCoverTop = start.top + (start.height - startCoverSize) / 2f
        // The hero artwork at the top of the player is the landing slot.
        val target = if (artBounds.width > 1f && artBounds.height > 1f) {
            artBounds
        } else {
            val heroHeight = min(fullW, fullH * 0.40f)
            Rect(0f, 0f, fullW, heroHeight)
        }
        // The cover centres itself early and then keeps growing into the hero slot.
        val centreT = smoothStep(0f, 0.58f, q)
        val coverYT = smoothStep(0f, 0.94f, q)
        val startCx = startCoverLeft + startCoverSize / 2f
        val startCy = startCoverTop + startCoverSize / 2f
        val coverCx = lerp(startCx, (target.left + target.right) / 2f, centreT)
        val coverCy = lerp(startCy, (target.top + target.bottom) / 2f, coverYT)
        val coverW = lerp(startCoverSize, target.width, geometry)
        val coverH = lerp(startCoverSize, target.height, geometry)
        val coverLeft = coverCx - coverW / 2f
        val coverTop = coverCy - coverH / 2f

        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    if (!fullyExpanded && scrimAlpha > 0.001f) {
                        drawRect(Color.Black.copy(alpha = scrimAlpha))
                    }
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        if (fullyExpanded) {
                            drawContent()
                        } else {
                            val outline = Path().apply {
                                addRoundRect(
                                    RoundRect(
                                        rect = Rect(left, top, right, bottom),
                                        cornerRadius = CornerRadius(radius, radius),
                                    ),
                                )
                            }
                            clipPath(outline) { this@drawWithContent.drawContent() }
                        }
                    },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(cardTop, cardBottom))),
                )
                // The real player is laid out in full-screen coordinates the whole time (only its
                // chrome fades in with the card), suspended inside the growing card outline. Its
                // artwork stays hot behind the travelling cover, so there is no loading flash when
                // the cover lands in the hero slot.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            alpha = chromeAlpha
                            val lift = (1f - chromeRaw) * 12.dp.toPx()
                            translationY = lift
                            val s = 0.985f + 0.015f * chromeRaw
                            scaleX = s
                            scaleY = s
                        },
                ) {
                    PlayerScreen(
                        player = player,
                        showCollapse = fullyExpanded,
                        artworkSlot = {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = if (fullyExpanded) 1f else 0f },
                            ) {
                                HeroArtwork(
                                    song = song,
                                    palette = palette,
                                    isPlaying = status is PlaybackStatus.Playing,
                                    canNext = player.hasNext,
                                    canPrev = player.hasPrevious,
                                    reducedMotion = reducedMotion,
                                    onToggle = player::togglePlayPause,
                                    onNext = player::skipNext,
                                    onPrevious = player::skipPrevious,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        },
                        onArtworkBounds = { artBounds = it },
                    )
                }
                if (!fullyExpanded) {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(coverLeft.roundToInt(), coverTop.roundToInt()) }
                            .size(
                                with(density) { coverW.toDp() },
                                with(density) { coverH.toDp() },
                            ),
                    ) {
                        SongCoverFill(
                            song = song,
                            modifier = Modifier.fillMaxSize(),
                            corner = coverCorner,
                            iconSize = with(density) { min(coverW, coverH).toDp() } * 0.3f,
                        )
                    }
                }
            }
            // The travelling cover passes over the hero slot, so the collapse control sits above
            // it as a solid twin while the card is still morphing and hands off to the glass
            // button once the player is fully expanded.
            val collapseTwinAlpha = smoothStep(0.86f, 0.97f, q)
            if (!fullyExpanded && collapseTwinAlpha > 0.001f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(start = 14.dp, top = 8.dp)
                        .size(42.dp)
                        .graphicsLayer { alpha = collapseTwinAlpha }
                        .clip(CircleShape)
                        .background(barGlassTint().copy(alpha = 1f))
                        .border(
                            1.dp,
                            ZeroTheme.colors.outline.copy(alpha = 0.12f),
                            CircleShape,
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = player::collapse,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(modifier = Modifier.size(24.dp)) {
                        ChevronDownIcon(
                            tint = ZeroTheme.colors.content,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

private fun smoothStep(edge0: Float, edge1: Float, value: Float): Float {
    if (edge1 <= edge0) return if (value >= edge1) 1f else 0f
    val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Extra space below the transport row; shrinks the lyrics window and lifts P8–P12. */
private val PlayerBottomLift = 30.dp

/**
 * Full-screen player in the spirit of Salt Player / Halcyon: the cover fills the top of the
 * screen and melts into a cover-tinted field, the title and artist sit left-aligned under it,
 * the lyrics scroll underneath, and a thin seek bar with the time on both sides leads into a
 * five-button transport row (repeat, previous, play, next, queue) with the quality badge in
 * the middle of the time row.
 */
@Composable
fun PlayerScreen(
    player: PlayerController,
    artworkSlot: (@Composable () -> Unit)? = null,
    onArtworkBounds: (Rect) -> Unit = {},
    showCollapse: Boolean = true,
) {
    val song = player.current ?: return
    val status = player.status
    val dark = LocalIsDark.current
    val palette = rememberPlayerPalette(song.pic)
    val reducedMotion = LocalReducedMotion.current
    val levels = remember(song.source) { selectableLevels(song.source) }
    val duration = maxOf(
        player.durationMs,
        song.durationSeconds?.times(1000)?.toLong()?.takeIf { it > 0 } ?: 0L,
    )
    val platform = sourceShortNameRes(song.source)?.let { stringResource(it) }
        ?: SourceConfig.source(song.source)?.name
        ?: song.source
    val artist = song.artist.ifBlank { stringResource(R.string.unknown_artist) }
    val subtitle = listOf(artist, song.album.orEmpty(), platform)
        .filter { it.isNotBlank() }
        .joinToString(" · ")
    val levelLabel = player.level?.let { level ->
        levelLabelRes(level)?.let { stringResource(it) } ?: levelFallbackName(level)
    }
    val collapseLabel = stringResource(R.string.player_collapse)
    val showStatus = status is PlaybackStatus.Resolving ||
        status is PlaybackStatus.Buffering ||
        status is PlaybackStatus.Error
    var showQuality by remember(song.source, song.rid) { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    val seekEnabled = duration > 0 && status !is PlaybackStatus.Resolving && status !is PlaybackStatus.Error

    val glassMode = LocalGlassMode.current
    val playerBackdrop = rememberLiquidBackdrop()
    val playerBlur = rememberBlurBackdrop()
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(palette.fieldTop, palette.fieldBottom))),
    ) {
        val artHeight = minOf(maxWidth, maxHeight * 0.40f)
        // The field and the hero artwork are recorded into a backdrop layer so the round
        // collapse button can be drawn as liquid glass over them (same glass as the dock).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .liquidSource(playerBackdrop)
                .blurSource(playerBlur),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(palette.fieldTop, palette.fieldBottom))),
            )
            // Hero artwork: full-bleed under the status bar, fading into the field below.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(artHeight),
            ) {
                // The artwork itself fades out through an alpha mask (DstIn) instead of
                // sitting under a solid card-coloured scrim, so its bottom melts to fully
                // transparent and lets the cover-tinted field show straight through.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0f to Color.Black,
                                    0.52f to Color.Black,
                                    0.78f to Color.Black.copy(alpha = 0.46f),
                                    1f to Color.Transparent,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                        .onGloballyPositioned { onArtworkBounds(it.boundsInRoot()) },
                ) {
                    if (artworkSlot != null) {
                        artworkSlot()
                    } else {
                        HeroArtwork(
                            song = song,
                            palette = palette,
                            isPlaying = status is PlaybackStatus.Playing,
                            canNext = player.hasNext,
                            canPrev = player.hasPrevious,
                            reducedMotion = reducedMotion,
                            onToggle = player::togglePlayPause,
                            onNext = player::skipNext,
                            onPrevious = player::skipPrevious,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(artHeight),
            ) {
                if (showCollapse) {
                    CollapseGlassButton(
                        backdrop = playerBackdrop,
                        blur = playerBlur,
                        label = collapseLabel,
                        onClick = player::collapse,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .statusBarsPadding()
                            .padding(start = 14.dp, top = 8.dp),
                    )
                }
            }
            // Title block: song, artist/album/platform on the left, queue position on the right.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = song.name,
                        style = ZeroTheme.typography.title.copy(
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = palette.onField,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = subtitle,
                        style = ZeroTheme.typography.body,
                        color = palette.onField.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (player.queue.size > 1 && player.queueIndex >= 0) {
                    Text(
                        text = stringResource(
                            R.string.player_queue_index,
                            player.queueIndex + 1,
                            player.queue.size,
                        ),
                        modifier = Modifier.padding(start = 12.dp, bottom = 2.dp),
                        style = ZeroTheme.typography.caption.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.onField.copy(alpha = 0.58f),
                        maxLines = 1,
                    )
                }
            }
            if (showStatus) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .height(24.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    when (status) {
                        is PlaybackStatus.Resolving -> StatusLine(
                            text = stringResource(R.string.player_resolving),
                            color = palette.onField.copy(alpha = 0.78f),
                            spinner = palette.accent,
                        )
                        is PlaybackStatus.Buffering -> StatusLine(
                            text = stringResource(R.string.player_buffering),
                            color = palette.onField.copy(alpha = 0.78f),
                            spinner = palette.accent,
                        )
                        is PlaybackStatus.Error -> Text(
                            text = errorText(status.reason),
                            style = ZeroTheme.typography.caption,
                            color = if (dark) Color(0xFFFFB4AB) else Color(0xFFB3261E),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        else -> Unit
                    }
                }
            } else {
                Spacer(Modifier.height(4.dp))
            }
            PlayerLyricsSection(
                player = player,
                palette = palette,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .lyricsEdgeFade(),
            )
            PlayerProgressSection(
                player = player,
                palette = palette,
                duration = duration,
                seekEnabled = seekEnabled,
                waveActive = status is PlaybackStatus.Playing && !reducedMotion,
                levelLabel = levelLabel,
                onShowQuality = { showQuality = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .height(76.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                SideControl(
                    contentDescription = stringResource(R.string.player_repeat),
                    active = player.repeatAll,
                    palette = palette,
                    onClick = player::toggleRepeatAll,
                ) {
                    RepeatIcon(
                        tint = if (player.repeatAll) palette.accent else palette.onField.copy(alpha = 0.8f),
                        modifier = Modifier.size(22.dp),
                    )
                }
                // Miuix draws JumpNext pointing left and JumpPrevious pointing right, so the
                // vectors are swapped here to match their meaning.
                StepButton(
                    icon = MiuixIcons.Symbol.JumpNext.vector(),
                    contentDescription = stringResource(R.string.player_previous),
                    enabled = player.hasPrevious,
                    palette = palette,
                    onClick = player::skipPrevious,
                )
                PlayButton(
                    status = status,
                    palette = palette,
                    onToggle = {
                        if (status is PlaybackStatus.Error) player.retry() else player.togglePlayPause()
                    },
                )
                StepButton(
                    icon = MiuixIcons.Symbol.JumpPrevious.vector(),
                    contentDescription = stringResource(R.string.player_next),
                    enabled = player.hasNext,
                    palette = palette,
                    onClick = player::skipNext,
                )
                SideControl(
                    contentDescription = stringResource(R.string.player_queue),
                    active = showQueue,
                    palette = palette,
                    onClick = { showQueue = true },
                ) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Playlist.vector(),
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                        tint = if (showQueue) palette.accent else palette.onField.copy(alpha = 0.8f),
                    )
                }
            }
            // Leaves breathing room above the gesture bar so the transport sits higher
            // and the lyrics window stays compact.
            Spacer(Modifier.height(6.dp + PlayerBottomLift))
        }
        if (showQuality) {
            QualityPickerOverlay(
                options = levels,
                selected = player.level,
                onPick = { option ->
                    player.selectLevel(option)
                    showQuality = false
                },
                onDismiss = { showQuality = false },
            )
        }
        if (showQueue) {
            QueueSheet(
                player = player,
                palette = palette,
                onDismiss = { showQueue = false },
            )
        }
    }
}

/**
 * Large hero cover at the top of the player. Swiping it changes song (left = next, right =
 * previous); tapping toggles playback like the main button.
 */
@Composable
private fun HeroArtwork(
    song: SongItem,
    palette: PlayerPalette,
    isPlaying: Boolean,
    canNext: Boolean,
    canPrev: Boolean,
    reducedMotion: Boolean,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val drag = remember(song.source, song.rid) { Animatable(0f) }
    Box(
        modifier = modifier
            .graphicsLayer {
                translationX = drag.value
                val width = size.width.coerceAtLeast(1f)
                val fraction = (drag.value / width).coerceIn(-1f, 1f)
                rotationZ = if (reducedMotion) 0f else fraction * 3f
                alpha = 1f - abs(fraction) * 0.35f
            }
            .pointerInput(song.source, song.rid, canNext, canPrev) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        val limit = this.size.width * 1.1f
                        scope.launch {
                            drag.snapTo((drag.value + amount).coerceIn(-limit, limit))
                        }
                    },
                    onDragEnd = {
                        val width = this.size.width.coerceAtLeast(1)
                        val offset = drag.value
                        val threshold = width * 0.26f
                        val goNext = offset < -threshold && canNext
                        val goPrev = offset > threshold && canPrev
                        scope.launch {
                            when {
                                goNext -> {
                                    drag.animateTo(-width * 1.15f, tween(160))
                                    drag.snapTo(0f)
                                    onNext()
                                }
                                goPrev -> {
                                    drag.animateTo(width * 1.15f, tween(160))
                                    drag.snapTo(0f)
                                    onPrevious()
                                }
                                else -> drag.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(dampingRatio = 0.75f, stiffness = 420f),
                                )
                            }
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            drag.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(dampingRatio = 0.75f, stiffness = 420f),
                            )
                        }
                    },
                )
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggle,
            ),
    ) {
        SongCoverFill(
            song = song,
            modifier = Modifier.fillMaxSize(),
            corner = 0.dp,
            iconSize = 72.dp,
        )
    }
}

@Composable
private fun SideControl(
    contentDescription: String,
    active: Boolean,
    palette: PlayerPalette,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (active) palette.onField.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(modifier = Modifier.semantics { this.contentDescription = contentDescription }) {
            icon()
        }
    }
}

/**
 * Round collapse button over the hero artwork. In HyperOS 4 material it reuses the same
 * GlassIconButton the glass top bar draws its back button with; Liquid Glass, Miuix blur
 * and the plain translucent disc follow the global 高级材质 setting.
 */
@Composable
private fun CollapseGlassButton(
    backdrop: LiquidBackdrop?,
    blur: BlurBackdrop?,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val mode = LocalGlassMode.current
    if (mode == GlassMode.Hyper && blur != null) {
        HyperGlassIconButton(
            onClick = onClick,
            backdrop = blur,
            modifier = modifier,
            size = 42.dp,
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .semantics { contentDescription = label },
            ) {
                ChevronDownIcon(
                    tint = ZeroTheme.colors.content,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        return
    }
    val shape = CircleShape
    val darkDisc = Color.Black.copy(alpha = 0.26f)
    val glass = Modifier.appGlassSurface(
        shape = shape,
        cornerRadius = 21.dp,
        liquid = backdrop,
        blur = blur,
        tint = barGlassTint(),
        solid = darkDisc,
    )
    val onGlass = mode == GlassMode.Liquid && backdrop != null
    Box(
        modifier = modifier
            .size(42.dp)
            .clip(shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .then(glass),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .semantics { contentDescription = label },
        ) {
            ChevronDownIcon(
                tint = if (onGlass) ZeroTheme.colors.content else Color.White,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Thin downward chevron: folds the player back into its playback capsule. */
@Composable
private fun ChevronDownIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.22f, h * 0.36f)
            lineTo(w * 0.5f, h * 0.64f)
            lineTo(w * 0.78f, h * 0.36f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(
                width = w * 0.1f,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )
    }
}

/** Two chasing arrows forming a loop: repeat-all toggle (Miuix has no loop glyph). */
@Composable
private fun RepeatIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val unit = size.minDimension / 24f
        val top = Path().apply {
            moveTo(7f * unit, 7f * unit)
            lineTo(17f * unit, 7f * unit)
            lineTo(17f * unit, 10f * unit)
            lineTo(21f * unit, 6f * unit)
            lineTo(17f * unit, 2f * unit)
            lineTo(17f * unit, 5f * unit)
            lineTo(5f * unit, 5f * unit)
            lineTo(5f * unit, 11f * unit)
            lineTo(7f * unit, 11f * unit)
            close()
        }
        val bottom = Path().apply {
            moveTo(17f * unit, 17f * unit)
            lineTo(7f * unit, 17f * unit)
            lineTo(7f * unit, 14f * unit)
            lineTo(3f * unit, 18f * unit)
            lineTo(7f * unit, 22f * unit)
            lineTo(7f * unit, 19f * unit)
            lineTo(19f * unit, 19f * unit)
            lineTo(19f * unit, 13f * unit)
            lineTo(17f * unit, 13f * unit)
            close()
        }
        drawPath(top, tint)
        drawPath(bottom, tint)
    }
}

@Composable
private fun StepButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    palette: PlayerPalette,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !LocalReducedMotion.current) 0.88f else 1f,
        animationSpec = tween(110),
        label = "stepPress",
    )
    Box(
        modifier = Modifier
            .size(52.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(30.dp),
            tint = palette.onField.copy(alpha = if (enabled) 1f else 0.38f),
        )
    }
}

@Composable
private fun PlayButton(
    status: PlaybackStatus,
    palette: PlayerPalette,
    onToggle: () -> Unit,
) {
    val reducedMotion = LocalReducedMotion.current
    val busy = status is PlaybackStatus.Resolving || status is PlaybackStatus.Buffering
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.93f else 1f, label = "playPress")
    // 0 = busy, 1 = playing, 2 = error, 3 = idle: the glyph cross-fades and settles on a light
    // spring instead of snapping when playback changes state.
    val glyph = when {
        busy -> 0
        status is PlaybackStatus.Playing -> 1
        status is PlaybackStatus.Error -> 2
        else -> 3
    }
    Box(
        modifier = Modifier
            .size(68.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(palette.onField.copy(alpha = 0.16f))
            .border(1.dp, palette.onField.copy(alpha = 0.18f), CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onToggle,
            ),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = glyph,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                } else {
                    (fadeIn(tween(170, delayMillis = 25, easing = FastOutSlowInEasing)) +
                        scaleIn(
                            animationSpec = spring(dampingRatio = 0.66f, stiffness = 520f),
                            initialScale = 0.78f,
                        ))
                        .togetherWith(fadeOut(tween(110, easing = FastOutSlowInEasing)))
                }
            },
            contentAlignment = Alignment.Center,
            label = "playButtonGlyph",
        ) { mode ->
            when (mode) {
                0 -> LoadingIndicator(
                    modifier = Modifier.size(26.dp),
                    color = palette.onField,
                    size = 26.dp,
                    strokeWidth = 2.5.dp,
                )
                else -> Icon(
                    imageVector = when (mode) {
                        1 -> MiuixIcons.Symbol.Pause.vector()
                        2 -> MiuixIcons.Symbol.Refresh.vector()
                        else -> MiuixIcons.Symbol.Play.vector()
                    },
                    contentDescription = stringResource(
                        if (mode == 1) R.string.player_pause else R.string.player_play,
                    ),
                    modifier = Modifier.size(30.dp),
                    tint = palette.onField,
                )
            }
        }
    }
}

/**
 * Seek bar with a gentle travelling wave on the played part while music is playing.
 * Tap to jump, drag to scrub.
 */
@Composable
private fun WaveSeekBar(
    fraction: Float,
    enabled: Boolean,
    waveActive: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    thumbColor: Color,
    onSeek: (Float) -> Unit,
    onSeekFinished: () -> Unit,
    onTap: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var widthPx by remember { mutableIntStateOf(1) }
    var dragging by remember { mutableStateOf(false) }
    // The endless phase animation only exists while music is actually playing, and its
    // value is read in the draw phase so frames redraw the canvas without recomposition.
    val phaseAnim = if (waveActive) {
        val transition = rememberInfiniteTransition(label = "waveSeek")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing)),
            label = "wavePhase",
        )
    } else {
        null
    }
    val value = fraction.coerceIn(0f, 1f)

    Canvas(
        modifier = modifier
            .height(34.dp)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    onTap((offset.x / widthPx).coerceIn(0f, 1f))
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        onSeek((offset.x / widthPx).coerceIn(0f, 1f))
                    },
                    onHorizontalDrag = { change, _ ->
                        onSeek((change.position.x / widthPx).coerceIn(0f, 1f))
                    },
                    onDragEnd = {
                        dragging = false
                        onSeekFinished()
                    },
                    onDragCancel = {
                        dragging = false
                        onSeekFinished()
                    },
                )
            },
    ) {
        val phase = phaseAnim?.value ?: 0f
        val cy = size.height / 2f
        val stroke = 4.dp.toPx()
        val pad = stroke / 2f + 1.dp.toPx()
        val left = pad
        val right = size.width - pad
        val trackWidth = (right - left).coerceAtLeast(1f)
        val activeRight = left + trackWidth * value

        drawRoundRect(
            color = inactiveColor,
            topLeft = Offset(left, cy - stroke / 2f),
            size = Size(trackWidth, stroke),
            cornerRadius = CornerRadius(stroke / 2f),
        )
        if (activeRight > left + 1f) {
            if (phase != 0f) {
                val amp = 1.2.dp.toPx()
                val wavelength = 26.dp.toPx()
                val path = Path()
                val length = activeRight - left
                val steps = maxOf(2, (length / 3.dp.toPx()).toInt())
                for (i in 0..steps) {
                    val x = left + length * i / steps
                    val ramp = ((x - left) / (14.dp.toPx())).coerceAtMost(1f)
                    val y = cy + sin((x - left) / wavelength * 2f * PI + phase).toFloat() * amp * ramp
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = activeColor,
                    style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            } else {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(left, cy - stroke / 2f),
                    size = Size(activeRight - left, stroke),
                    cornerRadius = CornerRadius(stroke / 2f),
                )
            }
        }
        val radius = (if (dragging) 7.dp else 5.dp).toPx()
        drawCircle(color = thumbColor, radius = radius, center = Offset(activeRight, cy))
        drawCircle(
            color = Color.White.copy(alpha = 0.75f),
            radius = radius * 0.38f,
            center = Offset(activeRight, cy),
        )
    }
}

@Composable
private fun QualityPickerOverlay(
    options: List<String>,
    selected: String?,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = ZeroTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .fillMaxWidth(0.82f)
                .clip(RoundedCornerShape(28.dp))
                .background(colors.card)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(vertical = 14.dp),
        ) {
            Text(
                text = stringResource(R.string.player_quality_title),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                style = ZeroTheme.typography.title.copy(fontWeight = FontWeight.Bold),
                color = colors.content,
            )
            options.forEach { option ->
                val label = levelLabelRes(option)?.let { stringResource(it) } ?: levelFallbackName(option)
                val isSelected = option == selected
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(option) }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        modifier = Modifier.weight(1f),
                        style = ZeroTheme.typography.body.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (isSelected) colors.accent else colors.content,
                    )
                    if (isSelected) {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Ok.vector(),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = colors.accent,
                        )
                    }
                }
            }
        }
    }
}

/** Bottom sheet with the current play queue; tapping a row jumps straight to that song. */
@Composable
private fun QueueSheet(
    player: PlayerController,
    palette: PlayerPalette,
    onDismiss: () -> Unit,
) {
    val colors = ZeroTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.62f)
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(colors.card)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.player_queue_title),
                    modifier = Modifier.weight(1f),
                    style = ZeroTheme.typography.title.copy(fontWeight = FontWeight.Bold),
                    color = colors.content,
                )
                if (player.queue.isNotEmpty() && player.queueIndex >= 0) {
                    Text(
                        text = stringResource(
                            R.string.player_queue_index,
                            player.queueIndex + 1,
                            player.queue.size,
                        ),
                        style = ZeroTheme.typography.caption.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.contentMuted,
                    )
                }
            }
            LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                itemsIndexed(player.queue) { index, item ->
                    val playing = index == player.queueIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                player.playQueue(player.queue, index)
                                onDismiss()
                            }
                            .padding(horizontal = 18.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SongCover(song = item, size = 44.dp, corner = 12.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.name,
                                style = ZeroTheme.typography.body.copy(
                                    fontWeight = if (playing) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                color = if (playing) palette.accent else colors.content,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = item.artist.ifBlank { stringResource(R.string.unknown_artist) },
                                style = ZeroTheme.typography.caption,
                                color = colors.contentMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (playing) {
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                imageVector = MiuixIcons.Symbol.Play.vector(),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = palette.accent,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusLine(text: String, color: Color, spinner: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        LoadingIndicator(
            modifier = Modifier.size(14.dp),
            color = spinner,
            size = 14.dp,
            strokeWidth = 2.dp,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            style = ZeroTheme.typography.caption,
            color = color,
        )
    }
}

/** Keeps position ticks inside the controls block so the rest of the player does not recompose. */
@Composable
private fun PlayerProgressSection(
    player: PlayerController,
    palette: PlayerPalette,
    duration: Long,
    seekEnabled: Boolean,
    waveActive: Boolean,
    levelLabel: String?,
    onShowQuality: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val song = player.current
    var dragMs by remember(song?.source, song?.rid) { mutableStateOf<Long?>(null) }
    val shownPosition = dragMs ?: player.positionMs
    Column(modifier = modifier) {
        WaveSeekBar(
            fraction = if (duration > 0) (shownPosition.toFloat() / duration).coerceIn(0f, 1f) else 0f,
            enabled = seekEnabled,
            waveActive = waveActive,
            activeColor = palette.onField,
            inactiveColor = palette.onField.copy(alpha = 0.22f),
            thumbColor = palette.onField,
            onSeek = { fraction -> if (duration > 0) dragMs = (fraction * duration).toLong() },
            onSeekFinished = {
                dragMs?.let { ms -> player.seekTo(ms) }
                dragMs = null
            },
            onTap = { fraction -> if (duration > 0) player.seekTo((fraction * duration).toLong()) },
            modifier = Modifier.fillMaxWidth(),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp),
        ) {
            Text(
                text = formatTime(shownPosition),
                modifier = Modifier.align(Alignment.CenterStart),
                style = ZeroTheme.typography.caption.copy(fontWeight = FontWeight.SemiBold),
                color = if (dragMs != null) palette.accent else palette.onField.copy(alpha = 0.72f),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(Capsule())
                    .background(palette.onField.copy(alpha = 0.12f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onShowQuality,
                    )
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text(
                    text = levelLabel ?: stringResource(R.string.player_quality),
                    style = ZeroTheme.typography.caption.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.onField.copy(alpha = 0.9f),
                    maxLines = 1,
                )
            }
            Text(
                text = formatTime(duration),
                modifier = Modifier.align(Alignment.CenterEnd),
                style = ZeroTheme.typography.caption.copy(fontWeight = FontWeight.SemiBold),
                color = palette.onField.copy(alpha = 0.72f),
            )
        }
    }
}

/**
 * Reads the playback position inside a derived state so the lyrics panel only recomposes
 * when the highlighted line actually changes.
 */
@Composable
private fun PlayerLyricsSection(
    player: PlayerController,
    palette: PlayerPalette,
    modifier: Modifier = Modifier,
) {
    LyricsPanel(
        state = player.lyricsState,
        position = { player.positionMs },
        palette = palette,
        onSeek = player::seekTo,
        onRetry = player::reloadLyrics,
        modifier = modifier,
    )
}

/** Fades the top and bottom edges of the lyrics window into transparent. */
private fun Modifier.lyricsEdgeFade(): Modifier =
    graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        .drawWithContent {
            drawContent()
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.18f to Color.Black,
                    0.82f to Color.Black,
                    1f to Color.Transparent,
                ),
                blendMode = BlendMode.DstIn,
            )
        }

/**
 * Left-aligned lyrics scrolling under the title: the line being sung stays centered and bold,
 * neighbouring lines are dimmed, tapping a line jumps to that moment.
 */
@Composable
private fun LyricsPanel(
    state: LyricsState,
    position: () -> Long,
    palette: PlayerPalette,
    onSeek: (Long) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val linePadding = 12.dp
    when (state) {
        LyricsState.Idle, LyricsState.Loading -> {
            Box(modifier = modifier, contentAlignment = Alignment.CenterStart) {
                Box(Modifier.padding(horizontal = linePadding)) {
                    StatusLine(
                        text = stringResource(R.string.lyrics_loading),
                        color = palette.onField.copy(alpha = 0.75f),
                        spinner = palette.accent,
                    )
                }
            }
        }
        LyricsState.Missing -> {
            Box(modifier = modifier, contentAlignment = Alignment.CenterStart) {
                Column(Modifier.padding(horizontal = linePadding)) {
                    Text(
                        text = stringResource(R.string.lyrics_empty),
                        style = ZeroTheme.typography.body,
                        color = palette.onField.copy(alpha = 0.72f),
                    )
                    Spacer(Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .clip(Capsule())
                            .background(palette.onField.copy(alpha = 0.14f))
                            .clickable(onClick = onRetry)
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.lyrics_retry),
                            style = ZeroTheme.typography.caption.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.onField,
                        )
                    }
                }
            }
        }
        is LyricsState.Ready -> {
            val lyrics = state.lyrics
            if (!lyrics.timed) {
                LazyColumn(
                    modifier = modifier,
                    horizontalAlignment = Alignment.Start,
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(lyrics.lines) { _, line ->
                        Text(
                            text = line.text,
                            style = ZeroTheme.typography.body,
                            color = palette.onField.copy(alpha = 0.85f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = linePadding),
                        )
                    }
                }
            } else {
                val currentIndex by remember(lyrics) {
                    derivedStateOf { lyricsIndexAt(lyrics.lines, position()) }
                }
                val listState = rememberLazyListState()
                LaunchedEffect(currentIndex) {
                    if (currentIndex >= 0 && listState.layoutInfo.totalItemsCount == 0) {
                        // First frame: jump straight to the active line instead of animating from the top.
                        listState.scrollToItem(currentIndex)
                    } else if (currentIndex >= 0) {
                        listState.animateScrollToItem(currentIndex)
                    }
                }
                BoxWithConstraints(modifier = modifier) {
                    val centerPad = (maxHeight / 2 - 34.dp).coerceAtLeast(16.dp)
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.Start,
                        contentPadding = PaddingValues(vertical = centerPad),
                    ) {
                        itemsIndexed(lyrics.lines) { index, line ->
                            val isCurrent = index == currentIndex
                            val near = currentIndex >= 0 && abs(index - currentIndex) <= 1
                            Text(
                                text = line.text,
                                style = if (isCurrent) {
                                    ZeroTheme.typography.title.copy(fontWeight = FontWeight.Bold)
                                } else {
                                    ZeroTheme.typography.body
                                },
                                color = palette.onField.copy(
                                    alpha = when {
                                        isCurrent -> 1f
                                        near -> 0.58f
                                        else -> 0.32f
                                    },
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                    ) { onSeek(line.timeMs) }
                                    .padding(horizontal = linePadding, vertical = 9.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun errorText(reason: PlaybackErrorReason): String = stringResource(
    when (reason) {
        PlaybackErrorReason.Timeout -> R.string.player_error_timeout
        PlaybackErrorReason.Network -> R.string.player_error_network
        PlaybackErrorReason.Decrypt -> R.string.player_error_decrypt
        PlaybackErrorReason.Unavailable -> R.string.player_error_unavailable
        PlaybackErrorReason.Unknown -> R.string.player_error_unknown
    },
)
