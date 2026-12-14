package com.juntos.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.juntos.app.ui.theme.GlassTokens
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect

/**
 * Píldora de cristal con texto. Se usa, por ejemplo, para la fecha visible del
 * mosaico; admite un click opcional para cambiar el zoom.
 */
@Composable
fun GlassPill(
    text: String,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    tone: GlassTone = GlassTone.Surface,
) {
    val backgroundColor = if (tone == GlassTone.Dark) Color.Black else MaterialTheme.colorScheme.surface
    val contentColor = if (tone == GlassTone.Dark) Color.White else MaterialTheme.colorScheme.onSurface

    Box(
        modifier = modifier
            .shadow(6.dp, CircleShape)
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
            .border(
                width = 1.dp,
                color = contentColor.copy(alpha = GlassTokens.BorderAlpha),
                shape = CircleShape,
            )
            .then(
                if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
            ),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            modifier = Modifier.padding(
                horizontal = GlassTokens.PillPaddingH,
                vertical = GlassTokens.PillPaddingV,
            ),
        )
    }
}
