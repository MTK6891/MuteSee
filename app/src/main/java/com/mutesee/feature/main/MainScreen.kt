package com.mutesee.feature.main

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.mutesee.R
import com.mutesee.ZeroApp
import com.kyant.shapes.Capsule
import com.mutesee.feature.common.appGlassSurface
import com.mutesee.feature.downloads.DownloadsScreen
import com.mutesee.feature.history.HistoryScreen
import com.mutesee.feature.home.rememberPageBackground
import com.mutesee.feature.settings.observe
import com.mutesee.feature.player.MiniPlayerCapsule
import com.mutesee.feature.player.PlayerExpandOverlay
import com.mutesee.feature.player.PlayerPullState
import com.mutesee.feature.player.barGlassTint
import com.mutesee.feature.recognize.CaptureOutcome
import com.mutesee.feature.recognize.RecognizeNotice
import com.mutesee.feature.recognize.RecognizeScreen
import com.mutesee.feature.recognize.ScreenCaptureBus
import com.mutesee.feature.recognize.rememberRecognizeController
import com.mutesee.feature.search.SearchController
import com.mutesee.feature.search.SearchScreen
import com.mutesee.feature.settings.BackgroundScope
import com.mutesee.feature.settings.LocalAppController
import com.mutesee.feature.settings.LocalAppearanceExtras
import com.mutesee.feature.settings.SettingsTabScreen
import com.mutesee.navigation.AppRoute
import com.mutesee.core.source.SongItem
import com.mutesee.core.source.imports.LinkParsing
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.LocalCardSliceSurface
import com.zeroui.kit.components.NavBarItem
import com.zeroui.kit.components.Text
import com.zeroui.kit.glass.BlurBackdrop
import com.zeroui.kit.glass.HyperNavigationBar
import com.zeroui.kit.glass.LiquidBackdrop
import com.zeroui.kit.glass.LiquidBottomTab
import com.zeroui.kit.glass.LiquidBottomTabs
import com.zeroui.kit.glass.ScrollActivity
import com.zeroui.kit.glass.LocalLiquidIntensity
import com.zeroui.kit.glass.LocalPageBackground
import com.zeroui.kit.glass.liquidGlass
import com.zeroui.kit.glass.blurSource
import com.zeroui.kit.glass.liquidSource
import com.zeroui.kit.glass.rememberBlurBackdrop
import com.zeroui.kit.glass.rememberLiquidBackdrop
import com.zeroui.kit.motion.LocalReducedMotion
import com.zeroui.kit.theme.GlassMode
import com.zeroui.kit.theme.LocalGlassMode
import com.zeroui.kit.theme.LocalIsDark
import com.zeroui.kit.theme.ZeroTheme
import top.yukonga.miuix.kmp.basic.Surface
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Bottom room reserved so page content is never hidden behind the floating capsule. */
private val NavBottomPadding = 136.dp
private val MiniPlayerRoom = 68.dp
private val MiniBarGap = 8.dp
private val BarHeightWithLabels = 66.dp
private val BarHeightIconsOnly = 56.dp
private val BarMaxWidthWithLabels = 328.dp
private val BarMaxWidthIconsOnly = 280.dp
private val BarSideGapWithLabels = 32.dp
private val BarSideGapIconsOnly = 64.dp
private val BarBottomGap = 28.dp
private val BarTopGap = 12.dp
private val CompactBarHeight = 60.dp
private val CompactBottomPadding = BarBottomGap + CompactBarHeight + 12.dp

/** The five-tab home screen (识歌 / 下载 / 搜索 / 历史 / 设置) with a floating liquid-glass capsule. */
@Composable
fun MainScreen(
    isActive: Boolean,
    onNavigate: (AppRoute) -> Unit,
    sharedImage: Uri? = null,
    onSharedConsumed: () -> Unit = {},
    sharedText: String? = null,
    onSharedTextConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val controller = LocalAppController.current
    val showLabels = controller.observe { it.bottomBarLabels }
    var tabName by rememberSaveable { mutableStateOf(MainTab.Recognize.name) }
    val miniBounds = remember { mutableStateOf(Rect.Zero) }
    // Halcyon-style compact dock: scrolling down collapses the two-row dock into one row
    // (round tab button + playback capsule + search button); scrolling up expands it again.
    var dockCompact by rememberSaveable { mutableStateOf(false) }
    val pull = remember { PlayerPullState() }
    val tab = MainTab.valueOf(tabName)
    val tabs = MainTab.entries
    val tabStates = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    val container = (context.applicationContext as ZeroApp).container
    val engine = remember(container) { container.sourceEngine }
    val searchController = remember(engine, scope) {
        SearchController(scope) { keyword, onProgress ->
            engine.searchAll(keyword, onProgress = onProgress)
        }
    }
    val player = remember(container) { container.playerController }
    val recognizeController = rememberRecognizeController()
    // Android 13+ needs a runtime permission before the media notification can show up.
    val notificationsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { }
    val onPlay: (List<SongItem>, Int, String?) -> Unit = { songs, index, quality ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        player.playQueue(songs, index, quality)
    }
    // Stable lambdas: LiquidBottomTabs keys remembered state on selectedTabIndex, so a fresh
    // lambda on every recomposition would freeze the sliding highlight on the first tab.
    val currentTab = rememberUpdatedState(tab)
    val selectedIndex = remember { { currentTab.value.ordinal } }

    BackHandler(enabled = isActive) {
        when {
            player.expanded && player.current != null -> player.collapse()
            tab != MainTab.Recognize -> tabName = MainTab.Recognize.name
            else -> (context as? Activity)?.finish()
        }
    }

    // The dock follows the global 高级材质 (Advanced material) setting: solid when off, Miuix
    // blur when frosted, Liquid Glass when liquid and HyperOS 4 glass when hyper.
    val glassMode = LocalGlassMode.current
    val backdrop = rememberLiquidBackdrop()
    val blurBackdrop = rememberBlurBackdrop()
    val extras = LocalAppearanceExtras.current
    val pageBackground = if (extras.bgScope == BackgroundScope.All || tab == MainTab.Recognize) {
        rememberPageBackground()
    } else null
    val reducedMotion = LocalReducedMotion.current

    // Scrolling the page down collapses the dock; scrolling up brings the full dock back.
    // Search already hides nothing of its own and stays expanded.
    val compactAllowed by rememberUpdatedState(
        player.current != null && !player.expanded,
    )
    val dockScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.x != 0f || available.y != 0f) ScrollActivity.note()
                if (!compactAllowed || source != NestedScrollSource.UserInput) return Offset.Zero
                when {
                    available.y < -12f -> dockCompact = true
                    available.y > 16f -> dockCompact = false
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (consumed.x != 0f || consumed.y != 0f) ScrollActivity.note()
                return Offset.Zero
            }
        }
    }
    // Only a tab change brings the full dock back; opening and closing the player keeps
    // whatever state the dock was in (scroll up is what expands a compact dock).
    LaunchedEffect(tab) {
        dockCompact = false
    }
    // An image shared from another app opens the recognise tab and starts OCR at once.
    LaunchedEffect(sharedImage) {
        val uri = sharedImage ?: return@LaunchedEffect
        tabName = MainTab.Recognize.name
        recognizeController.recognizeUri(uri)
        onSharedConsumed()
    }
    // Shared text carrying a supported playlist/song link opens the import dialog instead of OCR.
    LaunchedEffect(sharedText) {
        val text = sharedText ?: return@LaunchedEffect
        tabName = MainTab.Recognize.name
        if (LinkParsing.looksSupported(text)) {
            recognizeController.openImportDialog(initialText = text, autoStart = true)
        } else {
            recognizeController.recognizeText(text)
        }
        onSharedTextConsumed()
    }
    // Floating capture sends its screenshots back here, even if another tab was showing.
    LaunchedEffect(Unit) {
        ScreenCaptureBus.outcome.collectLatest { outcome ->
            when (outcome) {
                is CaptureOutcome.Success -> {
                    ScreenCaptureBus.publish(null)
                    tabName = MainTab.Recognize.name
                    if (outcome.paths.isNotEmpty()) {
                        recognizeController.recognizeFiles(outcome.paths)
                    }
                }
                CaptureOutcome.Failed -> {
                    ScreenCaptureBus.publish(null)
                    tabName = MainTab.Recognize.name
                    recognizeController.showNotice(RecognizeNotice.CaptureFailed)
                }
                null -> Unit
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .nestedScroll(dockScrollConnection),
    ) {
        val targetWidth = if (showLabels) {
            minOf(maxWidth - BarSideGapWithLabels, BarMaxWidthWithLabels)
        } else {
            minOf(maxWidth - BarSideGapIconsOnly, BarMaxWidthIconsOnly)
        }
        val targetHeight = if (showLabels) BarHeightWithLabels else BarHeightIconsOnly
        val barSpec = if (reducedMotion) {
            spring<Dp>(dampingRatio = 1f, stiffness = 10_000f)
        } else {
            spring<Dp>(dampingRatio = 0.78f, stiffness = 380f)
        }
        val barWidth by animateDpAsState(targetWidth, barSpec, label = "bottomBarWidth")
        val barHeight by animateDpAsState(targetHeight, barSpec, label = "bottomBarHeight")
        val playerOpen = player.expanded && player.current != null
        val hasSong = player.current != null && !playerOpen
        val hasTrack = player.current != null
        // Stay compact while the player is open too, so closing it returns to the compact dock.
        val compactTarget = hasTrack && dockCompact
        val compactAnimation = animateFloatAsState(
            targetValue = if (compactTarget) 1f else 0f,
            animationSpec = if (reducedMotion) {
                tween(0)
            } else {
                spring(dampingRatio = 0.88f, stiffness = 520f)
            },
            label = "dockCompactProgress",
        )
        // Only the two visibility boundaries affect composition. Intermediate frames belong to the layers.
        val drawExpanded by remember(compactAnimation) { derivedStateOf { compactAnimation.value < 0.995f } }
        val drawCompact by remember(compactAnimation) { derivedStateOf { compactAnimation.value > 0.005f } }
        val showTopSlot = hasSong
        val targetBottomPadding = when {
            compactTarget -> CompactBottomPadding
            showTopSlot -> NavBottomPadding + MiniPlayerRoom
            else -> NavBottomPadding
        }
        val screenBottomPadding = targetBottomPadding
        val animatedPadding = animateDpAsState(
            targetValue = targetBottomPadding,
            animationSpec = tween(if (reducedMotion) 0 else 220),
            label = "screenBottomPadding",
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ZeroTheme.colors.page)
                // Keep the scrolling content above the system navigation bar (its buttons
                // stay readable); the floating capsule sits inside that area as well.
                .navigationBarsPadding()
                .liquidSource(backdrop)
                .blurSource(blurBackdrop)
                // Record the list once. Both normal rendering and the dock's sampling
                // pass can reference the same live display list during a scroll.
                .then(
                    if (backdrop != null || blurBackdrop != null) Modifier.graphicsLayer() else Modifier,
                ),
        ) {
            // Each tab's ZeroPageFrame already paints this image in its Scaffold.
            CompositionLocalProvider(
                LocalPageBackground provides pageBackground,
                LocalDockAnimation provides remember(targetBottomPadding, animatedPadding) {
                    DockAnimation(targetBottomPadding, animatedPadding)
                },
            ) {
                AnimatedContent(
                    targetState = tab,
                    modifier = Modifier.fillMaxSize(),
                    contentKey = { it },
                    transitionSpec = {
                        if (reducedMotion) {
                            fadeIn(tween(120)) togetherWith fadeOut(tween(100))
                        } else {
                            // Pages follow the tab order: the new one enters from the side it
                            // lives on while the old one fades back, so the switch reads as
                            // one continuous move instead of a hard cut.
                            val direction = if (targetState.ordinal >= initialState.ordinal) 1f else -1f
                            val enter = fadeIn(tween(220, delayMillis = 30)) +
                                slideInHorizontally(
                                    tween(300, easing = FastOutSlowInEasing),
                                ) { width -> (direction * width / 18f).toInt() }
                            val exit = fadeOut(tween(150)) +
                                slideOutHorizontally(
                                    tween(220, easing = FastOutSlowInEasing),
                                ) { width -> (-direction * width / 28f).toInt() }
                            (enter togetherWith exit).using(SizeTransform(clip = false))
                        }
                    },
                    label = "mainTabs",
                ) { pageTab ->
                    tabStates.SaveableStateProvider(pageTab.name) {
                        // Search, downloads, history and settings use the Card Slice translucent
                        // surface (like the recognise page) instead of one blur per card.
                        CompositionLocalProvider(
                            LocalCardSliceSurface provides (pageTab != MainTab.Recognize),
                        ) {
                            when (pageTab) {
                                MainTab.Recognize -> RecognizeScreen(
                                    controller = recognizeController,
                                    bottomPadding = screenBottomPadding,
                                )
                                MainTab.Downloads -> DownloadsScreen(bottomPadding = screenBottomPadding)
                                MainTab.Search -> SearchScreen(
                                    controller = searchController,
                                    onPlay = onPlay,
                                    bottomPadding = screenBottomPadding,
                                )
                                MainTab.History -> HistoryScreen(
                                    bottomPadding = screenBottomPadding,
                                    onPlay = onPlay,
                                )
                                MainTab.Settings -> SettingsTabScreen(
                                    bottomPadding = screenBottomPadding,
                                    onNavigate = onNavigate,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Kept composed under the expanding player so the capsule and dock can fade and
        // sink away smoothly (progress is read in the draw phase, no per-frame recompose).
        Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                val t = (pull.expandProgress.coerceIn(0f, 1f) / 0.55f).coerceIn(0f, 1f)
                val exit = t * t * (3f - 2f * t)
                alpha = 1f - exit
                val s = 1f - 0.06f * exit
                scaleX = s
                scaleY = s
                translationY = 14.dp.toPx() * exit
                transformOrigin = TransformOrigin(0.5f, 1f)
            },
            ) {
                // Expanded dock: playback capsule right above the five-tab bar, same width,
                // height and frosted glass. Fades and sinks away while the compact row takes over.
                if (drawExpanded) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .width(barWidth)
                            .navigationBarsPadding()
                            .padding(top = BarTopGap, bottom = BarBottomGap)
                            .graphicsLayer {
                                val p = compactAnimation.value
                                alpha = (1f - p * 1.35f).coerceIn(0f, 1f)
                                val s = 1f - 0.18f * p
                                scaleX = s
                                scaleY = s
                                transformOrigin = TransformOrigin(0.5f, 1f)
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AnimatedVisibility(
                            visible = showTopSlot,
                            enter = if (reducedMotion) {
                                fadeIn(tween(0))
                            } else {
                                fadeIn(tween(200)) + slideInVertically(tween(280)) { height -> height / 2 }
                            },
                            exit = if (reducedMotion) {
                                fadeOut(tween(0))
                            } else {
                                fadeOut(tween(140)) + slideOutVertically(tween(200)) { height -> height / 2 }
                            },
                        ) {
                            if (hasTrack) {
                                MiniPlayerCapsule(
                                    player = player,
                                    backdrop = backdrop,
                                    blur = blurBackdrop,
                                    pull = if (!compactTarget) pull else null,
                                    onBoundsChanged = { if (!compactTarget) miniBounds.value = it },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(barHeight),
                                )
                            }
                        }
                        if (showTopSlot) {
                            Spacer(Modifier.height(MiniBarGap))
                        }
                        if (backdrop != null && glassMode == GlassMode.Liquid) {
                            LiquidBottomTabs(
                                selectedTabIndex = selectedIndex,
                                onTabSelected = { index -> tabName = tabs[index].name },
                                backdrop = backdrop,
                                tabsCount = tabs.size,
                                modifier = Modifier.fillMaxWidth(),
                                barHeight = barHeight,
                                intensity = LocalLiquidIntensity.current,
                            ) {
                                tabs.forEach { entry ->
                                    TabItem(
                                        entry = entry,
                                        selected = entry == tab,
                                        showLabel = showLabels,
                                        reducedMotion = reducedMotion,
                                        onClick = { tabName = entry.name },
                                    )
                                }
                            }
                        } else if (glassMode == GlassMode.Hyper && blurBackdrop != null) {
                            // HyperOS 4: reuse Miuix's glass navigation bar (its own glass pill,
                            // pressed indicator, spring indicator and press-drag selection).
                            val navItems = tabs.map { entry ->
                                NavBarItem(
                                    label = stringResource(entry.labelRes),
                                    icon = mainTabIcon(entry),
                                )
                            }
                            HyperNavigationBar(
                                items = navItems,
                                selectedIndex = tab.ordinal,
                                onSelect = { index -> tabName = tabs[index].name },
                                backdrop = blurBackdrop,
                                showLabels = showLabels,
                                height = barHeight,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            val indicatorColor = if (LocalIsDark.current) {
                                Color.White.copy(alpha = 0.12f)
                            } else {
                                Color.Black.copy(alpha = 0.06f)
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(barHeight)
                                    .then(
                                        Modifier.appGlassSurface(
                                            shape = Capsule(),
                                            cornerRadius = barHeight / 2,
                                            liquid = backdrop,
                                            blur = blurBackdrop,
                                            tint = barGlassTint(),
                                        ),
                                    ),
                            ) {
                                BoxWithConstraints(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 4.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    val slotWidth = maxWidth / tabs.size
                                    val indicatorIndex = remember { Animatable(tab.ordinal.toFloat()) }
                                    var draggingIndicator by remember { mutableStateOf(false) }
                                    val currentTabOrdinal by rememberUpdatedState(tab.ordinal)
                                    val indicatorSpec = if (reducedMotion) {
                                        tween(0)
                                    } else {
                                        spring<Float>(dampingRatio = 0.78f, stiffness = 380f)
                                    }
                                    val indicatorScope = rememberCoroutineScope()
                                    LaunchedEffect(tab.ordinal) {
                                        if (!draggingIndicator) {
                                            indicatorIndex.animateTo(tab.ordinal.toFloat(), indicatorSpec)
                                        }
                                    }
                                    val pressScale by animateFloatAsState(
                                        targetValue = if (draggingIndicator) 1.22f else 1f,
                                        animationSpec = if (reducedMotion) {
                                            tween(0)
                                        } else {
                                            spring<Float>(dampingRatio = 0.65f, stiffness = 500f)
                                        },
                                        label = "tabIndicatorPress",
                                    )
                                    // Spring overshoot can briefly pass the first/last tab; clamp so
                                    // the offset never becomes a negative padding.
                                    val settledIndex =
                                        indicatorIndex.value.coerceIn(0f, (tabs.size - 1).toFloat())
                                    val indicatorOffset = slotWidth * settledIndex
                                    Box(
                                        modifier = Modifier
                                            .padding(start = indicatorOffset)
                                            .width(slotWidth)
                                            .height(barHeight - 8.dp)
                                            .graphicsLayer {
                                                scaleX = pressScale
                                                scaleY = pressScale
                                            }
                                            .clip(Capsule())
                                            .background(indicatorColor),
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        tabs.forEach { entry ->
                                            TabItem(
                                                entry = entry,
                                                selected = entry == tab,
                                                showLabel = showLabels,
                                                reducedMotion = reducedMotion,
                                                onClick = { tabName = entry.name },
                                            )
                                        }
                                    }
                                    // Transparent drag handle over the current highlight: press and drag
                                    // it across tabs, release snaps to the nearest slot (Liquid style).
                                    Box(
                                        modifier = Modifier
                                            .padding(start = indicatorOffset)
                                            .width(slotWidth)
                                            .height(barHeight - 8.dp)
                                            .pointerInput(tabs.size, slotWidth) {
                                                val slotPx = slotWidth.toPx()
                                                awaitEachGesture {
                                                    val down = awaitFirstDown(requireUnconsumed = false)
                                                    draggingIndicator = true
                                                val downGlobalX = down.position.x +
                                                    indicatorIndex.value.coerceIn(
                                                        0f,
                                                        (tabs.size - 1).toFloat(),
                                                    ) * slotPx
                                                    var lastGlobalX = downGlobalX
                                                    var dragged = false
                                                    while (true) {
                                                        val event = awaitPointerEvent()
                                                        val change = event.changes
                                                            .firstOrNull { it.id == down.id } ?: break
                                                        if (!change.pressed) break
                                                        // The handle itself moves with the highlight, so add
                                                        // its origin back to get a stable finger delta.
                                                        val globalX = change.position.x +
                                                            indicatorIndex.value.coerceIn(
                                                                0f,
                                                                (tabs.size - 1).toFloat(),
                                                            ) * slotPx
                                                        val dx = globalX - lastGlobalX
                                                        lastGlobalX = globalX
                                                        if (!dragged &&
                                                            abs(globalX - downGlobalX) >
                                                            viewConfiguration.touchSlop
                                                        ) {
                                                            dragged = true
                                                        }
                                                        if (dragged) {
                                                            change.consume()
                                                            val next = (indicatorIndex.value + dx / slotPx)
                                                                .coerceIn(0f, (tabs.size - 1).toFloat())
                                                            indicatorScope.launch {
                                                                indicatorIndex.snapTo(next)
                                                            }
                                                        }
                                                    }
                                                    draggingIndicator = false
                                                    val target = if (dragged) {
                                                        indicatorIndex.value.roundToInt()
                                                            .coerceIn(0, tabs.size - 1)
                                                    } else {
                                                        currentTabOrdinal
                                                    }
                                                    if (target != currentTabOrdinal) {
                                                        tabName = tabs[target].name
                                                    }
                                                    indicatorScope.launch {
                                                        indicatorIndex.animateTo(
                                                            target.toFloat(),
                                                            indicatorSpec,
                                                        )
                                                    }
                                                }
                                            },
                                    )
                                }
                            }
                        }
                    }
                }
                // Compact dock: round tab button + playback capsule + round search button,
                // all on the same frosted glass and one row high.
                if (drawCompact) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(start = 16.dp, end = 16.dp, bottom = BarBottomGap)
                            .height(CompactBarHeight)
                            .graphicsLayer {
                                val p = compactAnimation.value
                                alpha = p.coerceIn(0f, 1f)
                                val s = 0.86f + 0.14f * p
                                scaleX = s
                                scaleY = s
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DockRoundButton(
                            icon = mainTabIcon(tab),
                            contentDescription = stringResource(tab.labelRes),
                            size = CompactBarHeight,
                            backdrop = backdrop,
                            blur = blurBackdrop,
                            onClick = { dockCompact = false },
                        )
                        MiniPlayerCapsule(
                            player = player,
                            backdrop = backdrop,
                            blur = blurBackdrop,
                            pull = if (compactTarget) pull else null,
                            onBoundsChanged = { if (compactTarget) miniBounds.value = it },
                            modifier = Modifier
                                .weight(1f)
                                .height(CompactBarHeight),
                        )
                        if (tab != MainTab.Search) {
                            DockRoundButton(
                                icon = mainTabIcon(MainTab.Search),
                                contentDescription = stringResource(R.string.tab_search),
                                size = CompactBarHeight,
                                backdrop = backdrop,
                                blur = blurBackdrop,
                                onClick = {
                                    tabName = MainTab.Search.name
                                    dockCompact = false
                                },
                            )
                        }
                    }
                }
            }

        // The player stretches up out of the playback capsule's bounds into a rounded card
        // that grows to full screen, and folds back into the capsule on collapse.
        DockPlayerOverlay(player, miniBounds, pull)
    }
}

@Composable
private fun DockPlayerOverlay(
    player: com.mutesee.feature.player.PlayerController,
    bounds: androidx.compose.runtime.State<Rect>,
    pull: PlayerPullState,
) {
    PlayerExpandOverlay(player = player, origin = bounds.value, modifier = Modifier.fillMaxSize(), pull = pull)
}

@Composable
private fun RowScope.TabItem(
    entry: MainTab,
    selected: Boolean,
    showLabel: Boolean,
    reducedMotion: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (selected) ZeroTheme.colors.accent else ZeroTheme.colors.contentMuted
    LiquidBottomTab(onClick = onClick) {
        if (entry == MainTab.Search) {
            // Center search keeps the five-tab layout but wears the blue circular button look.
            val circleSize by animateDpAsState(
                targetValue = if (selected) 40.dp else 36.dp,
                animationSpec = if (reducedMotion) {
                    tween(0)
                } else {
                    spring<Dp>(dampingRatio = 0.78f, stiffness = 380f)
                },
                label = "searchButtonSize",
            )
            Box(
                modifier = Modifier
                    .size(circleSize)
                    .clip(CircleShape)
                    .background(ZeroTheme.colors.accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = mainTabIcon(entry),
                    contentDescription = stringResource(entry.labelRes),
                    modifier = Modifier.size(if (selected) 22.dp else 20.dp),
                    tint = ZeroTheme.colors.onAccent,
                )
            }
        } else {
            Icon(
                imageVector = mainTabIcon(entry),
                contentDescription = stringResource(entry.labelRes),
                modifier = Modifier.size(24.dp),
                tint = tint,
            )
        }
        // The centre search button is icon-only even when text labels are enabled.
        val showThisLabel = showLabel && entry != MainTab.Search
        AnimatedVisibility(
            visible = showThisLabel,
            enter = fadeIn(tween(if (reducedMotion) 0 else 180, delayMillis = if (reducedMotion) 0 else 70)) +
                expandVertically(tween(if (reducedMotion) 0 else 180)),
            exit = fadeOut(tween(if (reducedMotion) 0 else 100)) +
                shrinkVertically(tween(if (reducedMotion) 0 else 140)),
        ) {
            AutoFitLabel(text = stringResource(entry.labelRes), color = tint)
        }
    }
}

/** Round frosted-glass button used on both sides of the compact playback dock. */
@Composable
private fun DockRoundButton(
    icon: ImageVector,
    contentDescription: String,
    size: Dp,
    backdrop: LiquidBackdrop?,
    blur: BlurBackdrop?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = CircleShape
    val glass = Modifier.appGlassSurface(
        shape = shape,
        cornerRadius = size / 2,
        liquid = backdrop,
        blur = blur,
        tint = barGlassTint(),
    )
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .then(glass),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(24.dp),
            tint = ZeroTheme.colors.content,
        )
    }
}

/**
 * Tab label that shrinks its font just enough to stay inside one tab slot, so long labels in
 * some languages ("Recognize", "Распознать") never spill over the neighbouring tab.
 */
@Composable
private fun AutoFitLabel(text: String, color: Color, modifier: Modifier = Modifier) {
    val style = ZeroTheme.typography.caption
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val maxLabelPx = with(density) { (maxWidth - 6.dp).toPx() }.coerceAtLeast(0f)
        val fontSize = remember(text, maxLabelPx, style) {
            val base = if (style.fontSize.isSpecified) style.fontSize else 12.sp
            if (maxLabelPx <= 0f) {
                base
            } else {
                val measured = measurer.measure(
                    text = AnnotatedString(text),
                    style = style.copy(fontSize = base),
                    maxLines = 1,
                    softWrap = false,
                ).size.width.toFloat()
                if (measured <= maxLabelPx || measured <= 0f) {
                    base
                } else {
                    maxOf(base.value * maxLabelPx / measured, 8f).sp
                }
            }
        }
        Text(
            text = text,
            style = style,
            fontSize = fontSize,
            color = color,
            maxLines = 1,
            softWrap = false,
        )
    }
}
