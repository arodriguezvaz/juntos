package com.juntos.app.ui.album

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.juntos.app.ui.components.ActionTile
import com.juntos.app.ui.components.GlassSheet
import dev.chrisbanes.haze.HazeState

@Composable
internal fun AddMemorySheet(
    visible: Boolean,
    hazeState: HazeState,
    onDismiss: () -> Unit,
    onCameraClick: () -> Unit,
    onGalleryClick: () -> Unit,
) {
    GlassSheet(
        visible = visible,
        onDismiss = onDismiss,
        hazeState = hazeState,
        title = "Añadir recuerdo",
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
    ) {
        ActionTile(
            icon = Icons.Default.AddAPhoto,
            label = "Hacer foto con cámara",
            onClick = onCameraClick,
            emphasized = true,
        )
        ActionTile(
            icon = Icons.Default.PhotoLibrary,
            label = "Elegir de la galería",
            onClick = onGalleryClick,
        )
        Spacer(modifier = Modifier.height(6.dp))
    }
}
