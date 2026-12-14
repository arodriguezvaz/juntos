package com.juntos.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import com.juntos.app.ui.theme.GlassTokens
import com.juntos.app.ui.theme.Terracotta
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect

/**
 * Botón flotante circular terracota con blur.
 */
@Composable
fun GlassFab(
    onClick: () -> Unit,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .size(GlassTokens.FabSize)
            .shadow(10.dp, CircleShape)
            .clip(CircleShape)
            .hazeEffect(state = hazeState) {
                backgroundColor = Terracotta
                blurRadius = GlassTokens.BlurControl
            }
            .background(Terracotta.copy(alpha = 0.78f))
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = GlassTokens.BorderAlpha),
                shape = CircleShape,
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            content()
        }
    }
}
