package com.mutesee.feature.common

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.zeroui.kit.components.Icon
import com.zeroui.kit.components.Text
import com.zeroui.kit.theme.ZeroTheme

/**
 * Shared empty state for tab pages: a tinted circular icon, one plain-language title and a
 * one-line explanation. Built from existing :kit Icon/Text components; no dedicated empty-state
 * component exists in the kit yet.
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    scrollable: Boolean = true,
) {
    val iconBox = if (compact) 64.dp else 88.dp
    val iconSize = if (compact) 30.dp else 40.dp
    val scrollState = rememberScrollState()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (scrollable) Modifier.verticalScroll(scrollState) else Modifier)
            .padding(horizontal = 32.dp, vertical = if (compact) 8.dp else 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(iconBox)
                .clip(CircleShape)
                .background(ZeroTheme.colors.accentContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = ZeroTheme.colors.onAccentContainer,
            )
        }
        Spacer(Modifier.height(if (compact) 12.dp else 18.dp))
        Text(
            text = title,
            style = ZeroTheme.typography.title,
            color = ZeroTheme.colors.content,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(if (compact) 6.dp else 8.dp))
        Text(
            text = description,
            style = ZeroTheme.typography.body,
            color = ZeroTheme.colors.contentMuted,
            textAlign = TextAlign.Center,
        )
    }
}
