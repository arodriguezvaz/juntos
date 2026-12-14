package com.juntos.app.ui.album

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.juntos.app.ui.theme.GlassTokens
import com.juntos.app.ui.theme.Terracotta
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect

@Composable
internal fun UploadProgressPill(
    progress: UploadProgress,
    hazeState: HazeState,
) {
    val surfaceColor = MaterialTheme.colorScheme.surface
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .hazeEffect(state = hazeState) {
                backgroundColor = surfaceColor
                blurRadius = GlassTokens.BlurControl
            }
            .background(surfaceColor.copy(alpha = GlassTokens.TintControlAlpha))
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = GlassTokens.BorderAlpha),
                shape = CircleShape,
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            color = Terracotta,
            strokeWidth = 2.dp,
        )
        Text(
            text = "Subiendo ${progress.processed} de ${progress.total}…",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
