package com.juntos.app.ui.album

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.juntos.app.ui.components.GlassIconButton
import com.juntos.app.ui.components.GlassPill
import com.juntos.app.ui.components.glassTopBar
import com.juntos.app.ui.theme.GlassTokens
import com.juntos.app.ui.theme.Terracotta
import dev.chrisbanes.haze.HazeState

@Composable
internal fun TranslucentTopBar(
    hazeState: HazeState,
    dateLabel: String?,
    onDatePillClick: (() -> Unit)?,
    hasUnread: Boolean,
    onBellClick: () -> Unit,
    onSettingsClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .glassTopBar(hazeState)
            .statusBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 24.dp),
    ) {
        Text(
            text = "Juntos",
            style = MaterialTheme.typography.displayLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.align(Alignment.CenterStart),
        )

        if (dateLabel != null) {
            GlassPill(
                text = dateLabel,
                hazeState = hazeState,
                onClick = onDatePillClick,
                modifier = Modifier.align(Alignment.Center),
            )
        }

        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            horizontalArrangement = Arrangement.spacedBy(GlassTokens.TopIconGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                GlassIconButton(
                    hazeState = hazeState,
                    onClick = onBellClick,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Notifications,
                        contentDescription = "Notificaciones",
                        modifier = Modifier.size(GlassTokens.TopIconSize),
                    )
                }
                if (hasUnread) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(Terracotta),
                    )
                }
            }

            GlassIconButton(
                hazeState = hazeState,
                onClick = onSettingsClick,
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Ajustes",
                    modifier = Modifier.size(GlassTokens.TopIconSize),
                )
            }
        }
    }
}

@Composable
internal fun SelectionTopBar(
    hazeState: HazeState,
    selectedCount: Int,
    isSharing: Boolean,
    canDelete: Boolean,
    onCancel: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .glassTopBar(
                hazeState = hazeState,
                startAlpha = 0.78f,
                middleAlpha = 0.42f,
            )
            .statusBarsPadding()
            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(onClick = onCancel) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Cancelar selección",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = if (selectedCount == 1) "1 seleccionada" else "$selectedCount seleccionadas",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(enabled = !isSharing, onClick = onShare) {
                if (isSharing) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.onSurface,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Compartir seleccionadas",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            if (canDelete) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Borrar seleccionadas",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
