package com.juntos.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.juntos.app.ui.theme.GlassTokens
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect

/**
 * Botón circular de cristal con blur. Centraliza el estilo que antes se repetía
 * en la barra superior del álbum y en el visor de fotos.
 */
@Composable
fun GlassIconButton(
    hazeState: HazeState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = GlassTokens.TopIconButtonSize,
    tone: GlassTone = GlassTone.Surface,
    content: @Composable () -> Unit,
) {
    val backgroundColor = if (tone == GlassTone.Dark) Color.Black else MaterialTheme.colorScheme.surface
    val contentColor = if (tone == GlassTone.Dark) Color.White else MaterialTheme.colorScheme.onSurface

    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .hazeEffect(state = hazeState) {
                this.backgroundColor = backgroundColor
                blurRadius = GlassTokens.BlurControl
            }
            .background(
                backgroundColor.copy(
                    alpha = if (tone == GlassTone.Dark) {
                        GlassTokens.TintDarkControlAlpha
                    } else {
                        GlassTokens.TintControlAlpha
                    },
                ),
            )
            .border(1.dp, contentColor.copy(alpha = GlassTokens.BorderAlpha), CircleShape),
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            content()
        }
    }
}
