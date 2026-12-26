package com.mutesee.feature.main

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

internal class DockAnimation(val target: Dp, val current: State<Dp>)
internal val LocalDockAnimation = compositionLocalOf<DockAnimation?> { null }

/** Let LazyColumn/Modifier.padding observe the animated inset during measure, not composition. */
@Composable
internal fun dockPadding(top: Dp = 0.dp, bottom: Dp): PaddingValues {
    val dock = LocalDockAnimation.current ?: return PaddingValues(top = top, bottom = bottom)
    return remember(top, bottom, dock) {
        val fixed = bottom - dock.target
        object : PaddingValues {
            override fun calculateLeftPadding(layoutDirection: LayoutDirection) = 0.dp
            override fun calculateRightPadding(layoutDirection: LayoutDirection) = 0.dp
            override fun calculateTopPadding() = top
            override fun calculateBottomPadding() = (fixed + dock.current.value).coerceAtLeast(0.dp)
        }
    }
}
