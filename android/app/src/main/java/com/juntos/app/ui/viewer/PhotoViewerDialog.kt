package com.juntos.app.ui.viewer

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.juntos.app.data.CommentDto
import com.juntos.app.data.PhotoDto
import com.juntos.app.ui.common.sharePhotos
import com.juntos.app.ui.components.GlassIconButton
import com.juntos.app.ui.components.GlassPill
import com.juntos.app.ui.components.GlassSheet
import com.juntos.app.ui.components.GlassTone
import com.juntos.app.ui.theme.CaptionEditorialStyle
import com.juntos.app.ui.theme.GlassTokens
import com.juntos.app.ui.theme.Terracotta
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun PhotoViewerDialog(
    photos: List<PhotoDto>,
    initialIndex: Int,
    serverUrl: String,
    imageLoader: ImageLoader,
    okHttpClient: OkHttpClient,
    onDismiss: () -> Unit,
    onDeletePhoto: (Long) -> Unit,
    onUpdateCaption: (Long, String) -> Unit,
    onToggleReaction: (Long, String) -> Unit,
    onAddComment: (Long, String) -> Unit,
    onDeleteComment: (Long, Long) -> Unit,
    initialShowComments: Boolean = false,
) {
    if (photos.isEmpty()) return

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val safeInitial = initialIndex.coerceIn(0, photos.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitial, pageCount = { photos.size })
    val currentPhoto = photos[pagerState.currentPage]

    var showChrome by remember { mutableStateOf(true) }
    var photoToDelete by remember { mutableStateOf<PhotoDto?>(null) }
    var isSharing by remember { mutableStateOf(false) }
    var showCommentsSheet by remember { mutableStateOf(initialShowComments) }
    var showCaptionEditor by remember { mutableStateOf(false) }
    var captionDraft by remember { mutableStateOf("") }
    var commentInput by remember(currentPhoto.id) { mutableStateOf("") }
    var commentToDelete by remember { mutableStateOf<CommentDto?>(null) }
    var currentZoomed by remember { mutableStateOf(false) }
    val quickEmojis = remember { listOf("❤️", "😍", "🥂", "✨", "🥺") }
    val viewerHazeState = remember { HazeState() }
    val videoState = remember { VideoPlaybackState() }

    LaunchedEffect(videoState.player) {
        val player = videoState.player ?: return@LaunchedEffect
        while (videoState.player === player) {
            videoState.positionMs = runCatching { player.currentPosition }
                .getOrDefault(0L)
                .coerceAtLeast(0L)
            val duration = runCatching { player.duration }.getOrDefault(0L)
            if (duration > 0) {
                videoState.durationMs = duration
            }
            delay(250)
        }
    }

    LaunchedEffect(pagerState.currentPage, photos) {
        val neighbors = listOf(pagerState.currentPage - 1, pagerState.currentPage + 1)
        neighbors.filter { it in photos.indices }.forEach { idx ->
            imageLoader.enqueue(
                ImageRequest.Builder(context)
                    .data("$serverUrl${photos[idx].fullUrl}")
                    .build(),
            )
        }
    }

    BackHandler {
        onDismiss()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !currentZoomed,
                modifier = Modifier
                    .fillMaxSize()
                    .hazeSource(state = viewerHazeState),
            ) { page ->
                val photo = photos[page]
                if (photo.isVideo) {
                    if (page == pagerState.currentPage) {
                        currentZoomed = false
                    }
                    VideoPlayerPage(
                        videoUrl = "$serverUrl${photo.fullUrl}",
                        fallbackDurationMs = photo.durationMs,
                        okHttpClient = okHttpClient,
                        isCurrentPage = page == pagerState.currentPage,
                        videoState = videoState,
                        onToggleChrome = { showChrome = !showChrome },
                    )
                } else {
                    val scaleAnim = remember(photo.id) { Animatable(1f) }
                val offsetAnim = remember(photo.id) { Animatable(Offset.Zero, Offset.VectorConverter) }

                LaunchedEffect(pagerState.currentPage, scaleAnim.value) {
                    if (page == pagerState.currentPage) {
                        currentZoomed = scaleAnim.value > 1.02f
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(photo.id) {
                            detectTapGestures(
                                onTap = { showChrome = !showChrome },
                                onDoubleTap = {
                                    scope.launch {
                                        if (scaleAnim.value > 1.05f) {
                                            launch { scaleAnim.animateTo(1f, tween(240)) }
                                            launch { offsetAnim.animateTo(Offset.Zero, tween(240)) }
                                        } else {
                                            scaleAnim.animateTo(2.4f, tween(240))
                                        }
                                    }
                                },
                            )
                        }
                        .pointerInput(photo.id) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val event = awaitPointerEvent()
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount >= 2) {
                                        val zoom = event.calculateZoom()
                                        val pan = event.calculatePan()
                                        val newScale = (scaleAnim.value * zoom).coerceIn(1f, 4f)
                                        val newOffset = if (newScale > 1f) {
                                            val maxOffsetX = (size.width * (newScale - 1f)) / 2f
                                            val maxOffsetY = (size.height * (newScale - 1f)) / 2f
                                            Offset(
                                                x = (offsetAnim.value.x + pan.x).coerceIn(-maxOffsetX, maxOffsetX),
                                                y = (offsetAnim.value.y + pan.y).coerceIn(-maxOffsetY, maxOffsetY),
                                            )
                                        } else {
                                            Offset.Zero
                                        }
                                        scope.launch {
                                            scaleAnim.snapTo(newScale)
                                            offsetAnim.snapTo(newOffset)
                                        }
                                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                                    } else if (pressedCount == 1 && scaleAnim.value > 1.02f) {
                                        val pan = event.calculatePan()
                                        if (pan != Offset.Zero) {
                                            val maxOffsetX = (size.width * (scaleAnim.value - 1f)) / 2f
                                            val maxOffsetY = (size.height * (scaleAnim.value - 1f)) / 2f
                                            val newOffset = Offset(
                                                x = (offsetAnim.value.x + pan.x).coerceIn(-maxOffsetX, maxOffsetX),
                                                y = (offsetAnim.value.y + pan.y).coerceIn(-maxOffsetY, maxOffsetY),
                                            )
                                            scope.launch { offsetAnim.snapTo(newOffset) }
                                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val fullRequest = remember(photo.fullUrl, serverUrl) {
                        ImageRequest.Builder(context)
                            .data("$serverUrl${photo.fullUrl}")
                            .crossfade(120)
                            .build()
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scaleAnim.value,
                                scaleY = scaleAnim.value,
                                translationX = offsetAnim.value.x,
                                translationY = offsetAnim.value.y,
                            ),
                    ) {
                        AsyncImage(
                            model = "$serverUrl${photo.thumbUrl}",
                            imageLoader = imageLoader,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                        AsyncImage(
                            model = fullRequest,
                            imageLoader = imageLoader,
                            contentDescription = photo.caption,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                }
            }

            // Barra superior translúcida (oculta en modo inmersivo)
            AnimatedVisibility(
                visible = showChrome,
                enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { -it / 2 },
                exit = fadeOut(tween(140)) + slideOutVertically(tween(140)) { -it / 2 },
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent),
                            ),
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        GlassIconButton(
                            hazeState = viewerHazeState,
                            size = GlassTokens.ViewerIconButtonSize,
                            tone = GlassTone.Dark,
                            onClick = onDismiss,
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.White)
                        }
                        val formattedDate = remember(currentPhoto.createdAt) {
                            formatViewerDateTime(currentPhoto.createdAt)
                        }
                        if (formattedDate != null) {
                            GlassPill(
                                text = formattedDate,
                                hazeState = viewerHazeState,
                                tone = GlassTone.Dark,
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (currentPhoto.isMine && !currentPhoto.caption.isNullOrBlank()) {
                            GlassIconButton(
                                hazeState = viewerHazeState,
                                size = GlassTokens.ViewerIconButtonSize,
                                tone = GlassTone.Dark,
                                onClick = {
                                    captionDraft = currentPhoto.caption.orEmpty()
                                    showCaptionEditor = true
                                },
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "Editar pie de foto", tint = Color.White)
                            }
                        }
                        GlassIconButton(
                            hazeState = viewerHazeState,
                            size = GlassTokens.ViewerIconButtonSize,
                            tone = GlassTone.Dark,
                            enabled = !isSharing,
                            onClick = {
                                scope.launch {
                                    isSharing = true
                                    sharePhotos(context, okHttpClient, serverUrl, listOf(currentPhoto))
                                    isSharing = false
                                }
                            },
                        ) {
                            if (isSharing) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp),
                                )
                            } else {
                                Icon(Icons.Default.Share, contentDescription = "Compartir recuerdo", tint = Color.White)
                            }
                        }
                        if (currentPhoto.isMine) {
                            GlassIconButton(
                                hazeState = viewerHazeState,
                                size = GlassTokens.ViewerIconButtonSize,
                                tone = GlassTone.Dark,
                                onClick = { photoToDelete = currentPhoto },
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Borrar foto", tint = Color.White)
                            }
                        }
                    }
                }
            }

            // Panel inferior translúcido con autor, nota, reacciones y comentarios
            AnimatedVisibility(
                visible = showChrome,
                enter = fadeIn(tween(180)) + slideInVertically(tween(180)) { it / 2 },
                exit = fadeOut(tween(140)) + slideOutVertically(tween(140)) { it / 2 },
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f)),
                            ),
                        )
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = currentPhoto.authorName,
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                        )
                        if (!currentPhoto.caption.isNullOrBlank()) {
                            Text(
                                text = currentPhoto.caption,
                                style = CaptionEditorialStyle,
                                color = Color.White,
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val reactionMap = currentPhoto.reactions.associateBy { it.emoji }
                        quickEmojis.forEach { emoji ->
                            val reaction = reactionMap[emoji]
                            val isMine = reaction?.mine == true
                            val count = reaction?.count ?: 0
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .hazeEffect(state = viewerHazeState) {
                                        backgroundColor = Color.Black
                                        blurRadius = GlassTokens.BlurControl
                                    }
                                    .background(
                                        if (isMine) Terracotta.copy(alpha = 0.45f)
                                        else Color.Black.copy(alpha = GlassTokens.TintDarkControlAlpha),
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (isMine) Terracotta.copy(alpha = 0.85f)
                                        else Color.White.copy(alpha = GlassTokens.BorderAlpha),
                                        shape = CircleShape,
                                    )
                                    .clickable { onToggleReaction(currentPhoto.id, emoji) },
                            ) {
                                Text(
                                    text = if (count > 0) "$emoji $count" else emoji,
                                    fontSize = 18.sp,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .hazeEffect(state = viewerHazeState) {
                                    backgroundColor = Color.Black
                                    blurRadius = GlassTokens.BlurControl
                                }
                                .background(Color.Black.copy(alpha = GlassTokens.TintDarkControlAlpha))
                                .border(1.dp, Color.White.copy(alpha = GlassTokens.BorderAlpha), CircleShape)
                                .clickable { showCommentsSheet = true },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ChatBubbleOutline,
                                    contentDescription = "Comentarios",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = if (currentPhoto.comments.isEmpty()) "Comentar"
                                    else "${currentPhoto.comments.size} comentarios",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White,
                                )
                            }
                        }
                    }

                    if (currentPhoto.isVideo) {
                        VideoControlBar(
                            videoState = videoState,
                            fallbackDurationMs = currentPhoto.durationMs,
                        )
                    }
                }
            }
            GlassSheet(
                visible = showCommentsSheet,
                onDismiss = { showCommentsSheet = false },
                hazeState = viewerHazeState,
                title = "Comentarios",
                tone = GlassTone.Dark,
                imePadding = true,
            ) {
                if (currentPhoto.comments.isEmpty()) {
                    Text(
                        text = "Aún no hay comentarios. Escribe el primero.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White.copy(alpha = 0.78f),
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                    ) {
                        items(currentPhoto.comments, key = { it.id }) { comment ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .border(
                                        width = 1.dp,
                                        color = Color.White.copy(alpha = GlassTokens.BorderAlpha),
                                        shape = RoundedCornerShape(16.dp),
                                    )
                                    .combinedClickable(
                                        onClick = {},
                                        onLongClick = {
                                            if (comment.isMine && comment.id > 0) {
                                                commentToDelete = comment
                                            }
                                        },
                                    ),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Text(
                                        text = comment.authorName,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = Terracotta,
                                    )
                                    Text(
                                        text = comment.text,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = Color.White,
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = commentInput,
                        onValueChange = { if (it.length <= 300) commentInput = it },
                        placeholder = {
                            Text(
                                "Escribe una nota...",
                                color = Color.White.copy(alpha = 0.65f),
                            )
                        },
                        singleLine = true,
                        shape = CircleShape,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            cursorColor = Terracotta,
                            focusedBorderColor = Color.White.copy(alpha = 0.55f),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                            focusedContainerColor = Color.White.copy(alpha = 0.08f),
                            unfocusedContainerColor = Color.White.copy(alpha = 0.06f),
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            if (commentInput.isNotBlank()) {
                                onAddComment(currentPhoto.id, commentInput)
                                commentInput = ""
                            }
                        },
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(Terracotta),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Enviar comentario",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
    }

    if (commentToDelete != null) {
        val comment = commentToDelete!!
        AlertDialog(
            onDismissRequest = { commentToDelete = null },
            title = { Text("¿Borrar comentario?") },
            text = { Text("«${comment.text}»") },
            confirmButton = {
                Button(
                    onClick = {
                        commentToDelete = null
                        onDeleteComment(currentPhoto.id, comment.id)
                    },
                ) {
                    Text("Borrar")
                }
            },
            dismissButton = {
                TextButton(onClick = { commentToDelete = null }) {
                    Text("Cancelar")
                }
            },
        )
    }

    GlassSheet(
        visible = showCaptionEditor,
        onDismiss = { showCaptionEditor = false },
        hazeState = viewerHazeState,
        title = "Editar pie de foto",
        tone = GlassTone.Dark,
        imePadding = true,
    ) {
        OutlinedTextField(
            value = captionDraft,
            onValueChange = { if (it.length <= 300) captionDraft = it },
            placeholder = {
                Text("Escribe un pie de foto...", color = Color.White.copy(alpha = 0.5f))
            },
            maxLines = 4,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Color.White.copy(alpha = 0.7f),
                unfocusedBorderColor = Color.White.copy(alpha = 0.3f),
                cursorColor = Color.White,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = { showCaptionEditor = false }) {
                Text("Cancelar", color = Color.White.copy(alpha = 0.8f))
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = {
                    onUpdateCaption(currentPhoto.id, captionDraft.trim())
                    showCaptionEditor = false
                },
            ) {
                Text("Guardar")
            }
        }
    }

    if (photoToDelete != null) {
        AlertDialog(
            onDismissRequest = { photoToDelete = null },
            title = { Text("¿Borrar esta foto?") },
            text = { Text("Se eliminará del álbum compartido para los dos.") },
            confirmButton = {
                Button(
                    onClick = {
                        val id = photoToDelete!!.id
                        photoToDelete = null
                        onDismiss()
                        onDeletePhoto(id)
                    },
                ) {
                    Text("Borrar")
                }
            },
            dismissButton = {
                TextButton(onClick = { photoToDelete = null }) {
                    Text("Cancelar")
                }
            },
        )
    }
}

private fun formatViewerDateTime(createdAt: String?): String? {
    if (createdAt.isNullOrBlank()) return null
    val zone = ZoneId.systemDefault()
    val zdt = runCatching { Instant.parse(createdAt).atZone(zone) }.getOrNull()
        ?: runCatching { LocalDateTime.parse(createdAt).atZone(zone) }.getOrNull()
        ?: return null
    val locale = Locale.forLanguageTag("es-ES")
    return zdt.format(DateTimeFormatter.ofPattern("d MMM · HH:mm", locale)).replace(".", "")
}
