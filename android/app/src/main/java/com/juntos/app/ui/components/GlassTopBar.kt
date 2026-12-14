package com.juntos.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.juntos.app.ui.theme.GlassTokens
import dev.chrisbanes.haze.HazeProgressive
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect

/**
 * Fondo de cristal para barras superiores: blur progresivo + degradado suave
 * hacia transparente. El layout y los insets los decide cada barra.
 */
@Composable
fun Modifier.glassTopBar(
    hazeState: HazeState,
    startAlpha: Float = 0.72f,
    middleAlpha: Float = 0.35f,
): Modifier {
    val surfaceColor = MaterialTheme.colorScheme.surface

    return this
        .hazeEffect(state = hazeState) {
            backgroundColor = surfaceColor
            blurRadius = GlassTokens.BlurBar
            progressive = HazeProgressive.verticalGradient(
                startIntensity = 1f,
                endIntensity = 0f,
            )
        }
        .background(
            Brush.verticalGradient(
                colors = listOf(
                    surfaceColor.copy(alpha = startAlpha),
                    surfaceColor.copy(alpha = middleAlpha),
                    Color.Transparent,
                ),
            ),
        )
}
