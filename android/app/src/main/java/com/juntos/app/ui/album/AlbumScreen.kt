package com.juntos.app.ui.album

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.videoFramePercent
import com.juntos.app.data.PhotoDto
import com.juntos.app.ui.common.sharePhotos
import com.juntos.app.ui.components.GlassFab
import com.juntos.app.ui.theme.GlassTokens
import com.juntos.app.ui.viewer.PhotoViewerDialog
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumScreen(
    viewModel: AlbumViewModel,
    imageLoader: ImageLoader,
    okHttpClient: OkHttpClient,
    pendingEncounterId: Long?,
    onClearPendingEncounter: () -> Unit,
    sharedImageUris: List<Uri> = emptyList(),
    onConsumeSharedImages: () -> Unit = {},
    openActivity: Boolean = false,
    onConsumeOpenActivity: () -> Unit = {},
    onOpenSettings: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var showSourceSheet by remember { mutableStateOf(false) }
    var targetEncounterId by remember { mutableStateOf<Long?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var selectedImageUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var captionInput by remember { mutableStateOf("") }
    var viewerPhotoId by remember { mutableStateOf<Long?>(null) }
    var viewerOpenComments by remember { mutableStateOf(false) }
    var showActivity by remember { mutableStateOf(false) }
    var selectedPhotoIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var isSharingSelection by remember { mutableStateOf(false) }
    var showDeleteSelectedDialog by remember { mutableStateOf(false) }

    var zoomLevel by remember { mutableStateOf(MosaicZoomLevel.THREE_COLUMNS) }
    var visiblePhoto by remember { mutableStateOf<PhotoDto?>(null) }
    val hazeState = remember { HazeState() }

    val allPhotos = remember(state.encounters) {
        state.encounters.flatMap { it.photos }.sortedByDescending { it.createdAt }
    }

    BackHandler(enabled = selectedPhotoIds.isNotEmpty()) {
        selectedPhotoIds = emptySet()
    }

    LaunchedEffect(openActivity) {
        if (openActivity) {
            showActivity = true
            viewModel.refreshActivity()
            viewModel.markActivitySeen()
            onConsumeOpenActivity()
        }
    }

    val selectedPhotos = remember(allPhotos, selectedPhotoIds) {
        allPhotos.filter { it.id in selectedPhotoIds }
    }
    val deletableSelectedIds = remember(selectedPhotos) {
        selectedPhotos.filter { it.isMine }.map { it.id }
    }

    LaunchedEffect(allPhotos) {
        if (visiblePhoto == null && allPhotos.isNotEmpty()) {
            visiblePhoto = allPhotos.first()
        } else if (allPhotos.isEmpty()) {
            visiblePhoto = null
        }
    }

    LaunchedEffect(pendingEncounterId) {
        if (pendingEncounterId != null) {
            targetEncounterId = pendingEncounterId
            showSourceSheet = true
            onClearPendingEncounter()
        }
    }

    LaunchedEffect(sharedImageUris) {
        if (sharedImageUris.isNotEmpty()) {
            targetEncounterId = null
            selectedImageUris = sharedImageUris
            onConsumeSharedImages()
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        if (success && pendingCameraUri != null) {
            selectedImageUris = listOf(pendingCameraUri!!)
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50),
    ) { uris ->
        if (uris.isNotEmpty()) {
            selectedImageUris = uris
        }
    }

    LaunchedEffect(state.error) {
        val err = state.error
        if (!err.isNullOrBlank()) {
            snackbarHostState.showSnackbar(err)
        }
    }

    LaunchedEffect(state.uploadNotice) {
        val notice = state.uploadNotice
        if (!notice.isNullOrBlank()) {
            snackbarHostState.showSnackbar(notice)
            viewModel.clearUploadNotice()
        }
    }

    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val gridContentPadding = PaddingValues(
        top = statusBarTop + 76.dp,
        bottom = navBarBottom + 96.dp,
    )

    val datePillLabel = remember(visiblePhoto, zoomLevel) {
        formatMosaicDateLabel(visiblePhoto?.createdAt, zoomLevel)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        PullToRefreshBox(
            isRefreshing = state.isLoading,
            onRefresh = { viewModel.refresh() },
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(state = hazeState),
        ) {
            if (allPhotos.isEmpty() && !state.isLoading) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = state.error ?: "Aún no hay recuerdos",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Pulsa el botón de cámara para subir vuestra primera foto.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.error != null) {
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(onClick = { viewModel.refresh() }) {
                            Text("Reintentar")
                        }
                    }
                }
            } else {
                MosaicPhotoGrid(
                    photos = allPhotos,
                    zoomLevel = zoomLevel,
                    onZoomLevelChange = { zoomLevel = it },
                    serverUrl = state.serverUrl,
                    imageLoader = imageLoader,
                    selectedPhotoIds = selectedPhotoIds,
                    hazeState = hazeState,
                    contentPadding = gridContentPadding,
                    onPhotoClick = { photo ->
                        if (selectedPhotoIds.isNotEmpty()) {
                            selectedPhotoIds = if (photo.id in selectedPhotoIds) {
                                selectedPhotoIds - photo.id
                            } else {
                                selectedPhotoIds + photo.id
                            }
                        } else {
                            viewerPhotoId = photo.id
                        }
                    },
                    onUpdateSelection = { selectedPhotoIds = it },
                    onVisiblePhotoChanged = { photo ->
                        if (photo != null) {
                            visiblePhoto = photo
                        }
                    },
                )
            }
        }

        // Barra superior translúcida (visible sin selección activa tanto en 3 como en 5 columnas)
        AnimatedVisibility(
            visible = selectedPhotoIds.isEmpty(),
            enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { -it / 2 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(140)) { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            TranslucentTopBar(
                hazeState = hazeState,
                dateLabel = datePillLabel,
                onDatePillClick = if (zoomLevel == MosaicZoomLevel.FIVE_COLUMNS) {
                    { zoomLevel = MosaicZoomLevel.THREE_COLUMNS }
                } else {
                    null
                },
                hasUnread = state.hasUnreadActivity,
                onBellClick = {
                    showActivity = true
                    viewModel.refreshActivity()
                    viewModel.markActivitySeen()
                },
                onSettingsClick = onOpenSettings,
            )
        }

        // Barra de selección múltiple translúcida
        AnimatedVisibility(
            visible = selectedPhotoIds.isNotEmpty(),
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(120)),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            SelectionTopBar(
                hazeState = hazeState,
                selectedCount = selectedPhotoIds.size,
                isSharing = isSharingSelection,
                canDelete = deletableSelectedIds.isNotEmpty(),
                onCancel = { selectedPhotoIds = emptySet() },
                onShare = {
                    scope.launch {
                        isSharingSelection = true
                        sharePhotos(context, okHttpClient, state.serverUrl, selectedPhotos)
                        isSharingSelection = false
                        selectedPhotoIds = emptySet()
                    }
                },
                onDelete = { showDeleteSelectedDialog = true },
            )
        }

        // Botón circular flotante terracota con blur para añadir recuerdo (siempre visible mientras no haya selección)
        AnimatedVisibility(
            visible = selectedPhotoIds.isEmpty() && !showSourceSheet,
            enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 2 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(140)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 16.dp, bottom = 16.dp),
        ) {
            GlassFab(
                onClick = {
                    targetEncounterId = null
                    showSourceSheet = true
                },
                hazeState = hazeState,
            ) {
                Icon(
                    imageVector = Icons.Default.AddAPhoto,
                    contentDescription = "Añadir recuerdo",
                    modifier = Modifier.size(GlassTokens.FabIconSize),
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 88.dp),
        )

        AnimatedVisibility(
            visible = state.upload.total > 0 &&
                state.upload.processed < state.upload.total,
            enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 2 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(140)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 92.dp, bottom = 26.dp),
        ) {
            UploadProgressPill(
                progress = state.upload,
                hazeState = hazeState,
            )
        }
        AddMemorySheet(
            visible = showSourceSheet,
            hazeState = hazeState,
            onDismiss = { showSourceSheet = false },
            onCameraClick = {
                showSourceSheet = false
                val uri = createTempCameraUri(context)
                pendingCameraUri = uri
                runCatching { cameraLauncher.launch(uri) }.onFailure {
                    scope.launch { snackbarHostState.showSnackbar("No hay cámara disponible") }
                }
            },
            onGalleryClick = {
                showSourceSheet = false
                galleryLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                )
            },
        )
    }

    if (selectedImageUris.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = {
                selectedImageUris = emptyList()
                captionInput = ""
            },
            title = {
                Text(
                    if (selectedImageUris.size == 1) "Nuevo recuerdo"
                    else "Subir ${selectedImageUris.size} recuerdos",
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (selectedImageUris.size == 1) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(selectedImageUris.first())
                                .videoFramePercent(0.1)
                                .build(),
                            imageLoader = imageLoader,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .clip(RoundedCornerShape(12.dp)),
                        )
                    } else {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            items(selectedImageUris) { uri ->
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(uri)
                                        .videoFramePercent(0.1)
                                        .build(),
                                    imageLoader = imageLoader,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(130.dp)
                                        .clip(RoundedCornerShape(12.dp)),
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = captionInput,
                        onValueChange = { captionInput = it },
                        label = { Text("Nota corta (opcional)") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val uris = selectedImageUris
                        val cap = captionInput
                        selectedImageUris = emptyList()
                        captionInput = ""
                        viewModel.uploadPhotos(uris, targetEncounterId, cap)
                        targetEncounterId = null
                    },
                ) {
                    Text(if (selectedImageUris.size == 1) "Subir" else "Subir (${selectedImageUris.size})")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        selectedImageUris = emptyList()
                        captionInput = ""
                    },
                ) {
                    Text("Cancelar")
                }
            },
        )
    }

    if (showDeleteSelectedDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteSelectedDialog = false },
            title = { Text("¿Borrar ${deletableSelectedIds.size} fotos?") },
            text = { Text("Se eliminarán tus fotos seleccionadas del álbum compartido.") },
            confirmButton = {
                Button(
                    onClick = {
                        val ids = deletableSelectedIds
                        showDeleteSelectedDialog = false
                        selectedPhotoIds = emptySet()
                        viewModel.deletePhotos(ids)
                    },
                ) {
                    Text("Borrar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteSelectedDialog = false }) {
                    Text("Cancelar")
                }
            },
        )
    }

    if (viewerPhotoId != null) {
        val idx = allPhotos.indexOfFirst { it.id == viewerPhotoId }
        LaunchedEffect(viewerPhotoId, allPhotos.size) {
            if (idx < 0) viewerPhotoId = null
        }
        if (idx >= 0) {
            PhotoViewerDialog(
                photos = allPhotos,
                initialIndex = idx,
                serverUrl = state.serverUrl,
                imageLoader = imageLoader,
                okHttpClient = okHttpClient,
                onDismiss = {
                    viewerPhotoId = null
                    viewerOpenComments = false
                },
                onDeletePhoto = { id -> viewModel.deletePhoto(id) },
                onUpdateCaption = { id, caption -> viewModel.updateCaption(id, caption) },
                onToggleReaction = { photoId, emoji -> viewModel.toggleReaction(photoId, emoji) },
                onAddComment = { photoId, text -> viewModel.addComment(photoId, text) },
                onDeleteComment = { photoId, commentId -> viewModel.deleteComment(photoId, commentId) },
                initialShowComments = viewerOpenComments,
            )
        }
    }

    ActivityHistorySheet(
        visible = showActivity,
        hazeState = hazeState,
        items = state.activity,
        serverUrl = state.serverUrl,
        imageLoader = imageLoader,
        onDismiss = { showActivity = false },
        onItemClick = { item ->
            showActivity = false
            if (allPhotos.any { it.id == item.photoId }) {
                viewerOpenComments = (item.type == "comment")
                viewerPhotoId = item.photoId
            } else {
                scope.launch {
                    snackbarHostState.showSnackbar("Este recuerdo ya no existe")
                }
            }
        },
    )
}

private fun formatMosaicDateLabel(
    createdAt: String?,
    zoomLevel: MosaicZoomLevel,
): String? {
    if (createdAt.isNullOrBlank()) return null
    val date = parsePhotoDate(createdAt) ?: return null
    val locale = Locale.forLanguageTag("es-ES")
    val raw = when (zoomLevel) {
        MosaicZoomLevel.THREE_COLUMNS -> {
            date.format(DateTimeFormatter.ofPattern("EEE, d MMM", locale)).replace(".", "")
        }
        MosaicZoomLevel.FIVE_COLUMNS -> {
            date.format(DateTimeFormatter.ofPattern("MMMM", locale))
        }
    }
    return raw.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
}

private fun parsePhotoDate(createdAt: String): LocalDate? {
    val zone = ZoneId.systemDefault()
    return runCatching { Instant.parse(createdAt).atZone(zone).toLocalDate() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(createdAt).toLocalDate() }.getOrNull()
        ?: runCatching { LocalDate.parse(createdAt.take(10)) }.getOrNull()
}

private fun createTempCameraUri(context: Context): Uri {
    val file = File(context.cacheDir, "cam_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}
