package com.juntos.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.juntos.app.ui.theme.GlassTokens
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect

/**
 * Hoja inferior de cristal con scrim, asa, título y soporte de botón atrás.
 * El contenido se pasa como columna, así cada pantalla decide qué mostrar.
 */
@Composable
fun GlassSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    hazeState: HazeState,
    title: String,
    modifier: Modifier = Modifier,
    tone: GlassTone = GlassTone.Surface,
    imePadding: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = 22.dp, vertical = 14.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(enabled = visible) { onDismiss() }

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(tween(220)) { it } + fadeIn(tween(180)),
        exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(150)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.4f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            val sheetShape = RoundedCornerShape(
                topStart = GlassTokens.SheetCornerRadius,
                topEnd = GlassTokens.SheetCornerRadius,
            )
            val sheetBackground = if (tone == GlassTone.Dark) {
                Color.Black
            } else {
                MaterialTheme.colorScheme.surface
            }
            val contentColor = if (tone == GlassTone.Dark) {
                Color.White
            } else {
                MaterialTheme.colorScheme.onSurface
            }

            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .clip(sheetShape)
                    .hazeEffect(state = hazeState) {
                        backgroundColor = sheetBackground
                        blurRadius = GlassTokens.BlurSheet
                    }
                    .background(
                        sheetBackground.copy(
                            alpha = if (tone == GlassTone.Dark) {
                                GlassTokens.TintDarkSheetAlpha
                            } else {
                                GlassTokens.TintSheetAlpha
                            },
                        ),
                    )
                    .border(
                        width = 1.dp,
                        color = contentColor.copy(alpha = GlassTokens.BorderAlpha),
                        shape = sheetShape,
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {}
                    .navigationBarsPadding()
                    .then(if (imePadding) Modifier.imePadding() else Modifier)
                    .padding(contentPadding),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(GlassTokens.SheetHandleWidth)
                        .height(GlassTokens.SheetHandleHeight)
                        .clip(CircleShape)
                        .background(
                            contentColor.copy(
                                alpha = if (tone == GlassTone.Dark) 0.35f else 0.30f,
                            ),
                        ),
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = contentColor,
                )
                content()
            }
        }
    }
}
