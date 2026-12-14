package com.juntos.app.ui.album

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.juntos.app.data.PhotoDto
import com.juntos.app.ui.theme.GlassTokens
import com.juntos.app.ui.theme.Terracotta
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class MosaicZoomLevel {
    THREE_COLUMNS,
    FIVE_COLUMNS,
}

sealed interface MosaicBlock {
    val key: String
    val photos: List<PhotoDto>

    data class HeroLeft3(override val key: String, override val photos: List<PhotoDto>) : MosaicBlock
    data class HeroRight3(override val key: String, override val photos: List<PhotoDto>) : MosaicBlock
    data class Row3(override val key: String, override val photos: List<PhotoDto>) : MosaicBlock

    data class HeroLeft5(override val key: String, override val photos: List<PhotoDto>) : MosaicBlock
    data class HeroRight5(override val key: String, override val photos: List<PhotoDto>) : MosaicBlock
    data class Row5(override val key: String, override val photos: List<PhotoDto>) : MosaicBlock
}

fun buildMosaicBlocks(
    photos: List<PhotoDto>,
    zoomLevel: MosaicZoomLevel,
): List<MosaicBlock> {
    if (photos.isEmpty()) return emptyList()
    val blocks = mutableListOf<MosaicBlock>()
    var i = 0
    var step = 0

    when (zoomLevel) {
        MosaicZoomLevel.THREE_COLUMNS -> {
            while (i < photos.size) {
                val remaining = photos.size - i
                when (step % 4) {
                    0 -> if (remaining >= 3) {
                        val slice = photos.subList(i, i + 3)
                        blocks.add(MosaicBlock.HeroLeft3("hl3_${slice[0].id}_$i", slice))
                        i += 3
                    } else {
                        val slice = photos.subList(i, photos.size)
                        blocks.add(MosaicBlock.Row3("r3_${slice[0].id}_$i", slice))
                        i = photos.size
                    }
                    1, 2 -> {
                        val end = minOf(i + 3, photos.size)
                        val slice = photos.subList(i, end)
                        blocks.add(MosaicBlock.Row3("r3_${slice[0].id}_$i", slice))
                        i = end
                    }
                    else -> if (remaining >= 3) {
                        val slice = photos.subList(i, i + 3)
                        blocks.add(MosaicBlock.HeroRight3("hr3_${slice[0].id}_$i", slice))
                        i += 3
                    } else {
                        val slice = photos.subList(i, photos.size)
                        blocks.add(MosaicBlock.Row3("r3_${slice[0].id}_$i", slice))
                        i = photos.size
                    }
                }
                step++
            }
        }

        MosaicZoomLevel.FIVE_COLUMNS -> {
            while (i < photos.size) {
                val remaining = photos.size - i
                when (step % 4) {
                    0, 2 -> {
                        val end = minOf(i + 5, photos.size)
                        val slice = photos.subList(i, end)
                        blocks.add(MosaicBlock.Row5("r5_${slice[0].id}_$i", slice))
                        i = end
                    }
                    1 -> if (remaining >= 7) {
                        val slice = photos.subList(i, i + 7)
                        blocks.add(MosaicBlock.HeroLeft5("hl5_${slice[0].id}_$i", slice))
                        i += 7
                    } else {
                        val end = minOf(i + 5, photos.size)
                        val slice = photos.subList(i, end)
                        blocks.add(MosaicBlock.Row5("r5_${slice[0].id}_$i", slice))
                        i = end
                    }
                    else -> if (remaining >= 7) {
                        val slice = photos.subList(i, i + 7)
                        blocks.add(MosaicBlock.HeroRight5("hr5_${slice[0].id}_$i", slice))
                        i += 7
                    } else {
                        val end = minOf(i + 5, photos.size)
                        val slice = photos.subList(i, end)
                        blocks.add(MosaicBlock.Row5("r5_${slice[0].id}_$i", slice))
                        i = end
                    }
                }
                step++
            }
        }
    }

    return blocks
}

@Composable
fun MosaicPhotoGrid(
    photos: List<PhotoDto>,
    zoomLevel: MosaicZoomLevel,
    onZoomLevelChange: (MosaicZoomLevel) -> Unit,
    serverUrl: String,
    imageLoader: ImageLoader,
    selectedPhotoIds: Set<Long>,
    hazeState: HazeState,
    contentPadding: PaddingValues,
    onPhotoClick: (PhotoDto) -> Unit,
    onUpdateSelection: (Set<Long>) -> Unit,
    onVisiblePhotoChanged: (PhotoDto?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val pinchScaleAnim = remember { Animatable(1f) }
    var anchorPhotoId by remember { mutableStateOf<Long?>(null) }
    val currentZoomLevel by rememberUpdatedState(zoomLevel)
    val currentOnZoomLevelChange by rememberUpdatedState(onZoomLevelChange)
    val currentPhotos by rememberUpdatedState(photos)
    val currentSelectedIds by rememberUpdatedState(selectedPhotoIds)
    val currentOnUpdateSelection by rememberUpdatedState(onUpdateSelection)

    val tileBounds = remember { HashMap<Long, Rect>() }
    var gridRootOffset by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(photos, zoomLevel) {
        tileBounds.clear()
    }

    LaunchedEffect(zoomLevel) {
        pinchScaleAnim.animateTo(1f, animationSpec = tween(180))
    }

    fun findPhotoIndexAt(localOffset: Offset): Int? {
        val rootPoint = localOffset + gridRootOffset
        val hitId = tileBounds.entries.firstOrNull { (_, rect) -> rect.contains(rootPoint) }?.key
            ?: return null
        val idx = currentPhotos.indexOfFirst { it.id == hitId }
        return if (idx >= 0) idx else null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                gridRootOffset = coords.positionInRoot()
            }
            .pointerInput(Unit) {
                var dragStartIndex: Int? = null
                var baseSelection: Set<Long> = emptySet()
                detectDragGesturesAfterLongPress(
                    onDragStart = { offset ->
                        val startIdx = findPhotoIndexAt(offset)
                        if (startIdx != null) {
                            dragStartIndex = startIdx
                            baseSelection = currentSelectedIds
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            currentOnUpdateSelection(baseSelection + currentPhotos[startIdx].id)
                        }
                    },
                    onDrag = { change, _ ->
                        val startIdx = dragStartIndex ?: return@detectDragGesturesAfterLongPress
                        val curIdx = findPhotoIndexAt(change.position) ?: return@detectDragGesturesAfterLongPress
                        change.consume()
                        val range = minOf(startIdx, curIdx)..maxOf(startIdx, curIdx)
                        val rangeIds = range.map { currentPhotos[it].id }
                        currentOnUpdateSelection(baseSelection + rangeIds)
                    },
                    onDragEnd = {
                        dragStartIndex = null
                        baseSelection = emptySet()
                    },
                    onDragCancel = {
                        dragStartIndex = null
                        baseSelection = emptySet()
                    },
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var scale = 1f
                    var triggered = false
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2 && !triggered) {
                            val zoomChange = event.calculateZoom()
                            if (zoomChange != 1f) {
                                scale = (scale * zoomChange).coerceIn(0.70f, 1.35f)
                                scope.launch {
                                    pinchScaleAnim.snapTo(scale.coerceIn(0.86f, 1.14f))
                                }
                                event.changes.forEach { change ->
                                    if (change.positionChanged()) change.consume()
                                }
                                if (currentZoomLevel == MosaicZoomLevel.THREE_COLUMNS && scale < 0.80f) {
                                    triggered = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    currentOnZoomLevelChange(MosaicZoomLevel.FIVE_COLUMNS)
                                } else if (currentZoomLevel == MosaicZoomLevel.FIVE_COLUMNS && scale > 1.25f) {
                                    triggered = true
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    currentOnZoomLevelChange(MosaicZoomLevel.THREE_COLUMNS)
                                }
                            }
                        }
                    } while (event.changes.any { it.pressed })

                    scope.launch {
                        pinchScaleAnim.animateTo(1f, animationSpec = tween(180))
                    }
                }
            }
            .graphicsLayer {
                scaleX = pinchScaleAnim.value
                scaleY = pinchScaleAnim.value
            },
    ) {
        AnimatedContent(
            targetState = zoomLevel,
            transitionSpec = {
                if (targetState == MosaicZoomLevel.FIVE_COLUMNS) {
                    (fadeIn(tween(220)) + scaleIn(initialScale = 1.08f, animationSpec = tween(220)))
                        .togetherWith(
                            fadeOut(tween(180)) + scaleOut(targetScale = 0.92f, animationSpec = tween(180)),
                        )
                } else {
                    (fadeIn(tween(220)) + scaleIn(initialScale = 0.92f, animationSpec = tween(220)))
                        .togetherWith(
                            fadeOut(tween(180)) + scaleOut(targetScale = 1.08f, animationSpec = tween(180)),
                        )
                }
            },
            label = "MosaicZoomTransition",
        ) { level ->
            val blocks = remember(photos, level) { buildMosaicBlocks(photos, level) }
            val listState = rememberLazyListState()

            LaunchedEffect(level, blocks) {
                val targetId = anchorPhotoId
                if (targetId != null && blocks.isNotEmpty()) {
                    val targetIdx = blocks.indexOfFirst { block ->
                        block.photos.any { it.id == targetId }
                    }
                    if (targetIdx >= 0) {
                        listState.scrollToItem(targetIdx)
                    }
                }
            }

            LaunchedEffect(listState, blocks) {
                snapshotFlow { listState.firstVisibleItemIndex }
                    .collect { idx ->
                        val firstPhoto = blocks.getOrNull(idx)?.photos?.firstOrNull()
                        if (firstPhoto != null) {
                            anchorPhotoId = firstPhoto.id
                        }
                        onVisiblePhotoChanged(firstPhoto)
                    }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val tileSize3 = (maxWidth - 4.dp) / 3
                val heroHeight3 = tileSize3 * 2 + 2.dp
                val tileSize5 = (maxWidth - 8.dp) / 5
                val heroHeight5 = tileSize5 * 2 + 2.dp

                val density = LocalDensity.current
                val gapPx = with(density) { 2.dp.toPx() }
                val tileSize3Px = with(density) { tileSize3.toPx() }
                val heroHeight3Px = with(density) { heroHeight3.toPx() }
                val tileSize5Px = with(density) { tileSize5.toPx() }
                val heroHeight5Px = with(density) { heroHeight5.toPx() }
                val contentTopPx = with(density) { contentPadding.calculateTopPadding().toPx() }
                val contentBottomPx = with(density) { contentPadding.calculateBottomPadding().toPx() }
                val viewportHeightPx = with(density) { maxHeight.toPx() }

                val blockOffsetsPx = remember(blocks, tileSize3Px, heroHeight3Px, tileSize5Px, heroHeight5Px, gapPx) {
                    FloatArray(blocks.size + 1).also { offsets ->
                        var acc = 0f
                        for (i in blocks.indices) {
                            offsets[i] = acc
                            val h = when (blocks[i]) {
                                is MosaicBlock.Row3 -> tileSize3Px
                                is MosaicBlock.HeroLeft3, is MosaicBlock.HeroRight3 -> heroHeight3Px
                                is MosaicBlock.Row5 -> tileSize5Px
                                is MosaicBlock.HeroLeft5, is MosaicBlock.HeroRight5 -> heroHeight5Px
                            }
                            acc += h + if (i < blocks.lastIndex) gapPx else 0f
                        }
                        offsets[blocks.size] = acc
                    }
                }
                val totalContentPx = contentTopPx + blockOffsetsPx[blocks.size] + contentBottomPx
                val maxScrollPx = (totalContentPx - viewportHeightPx).coerceAtLeast(0f)
                val canFastScroll = blocks.isNotEmpty() && maxScrollPx >= viewportHeightPx * 0.5f

                val thumbSizePx = with(density) { GlassTokens.FastScrollThumbSize.toPx() }
                val topTrackPx = with(density) { (contentPadding.calculateTopPadding() + 12.dp).toPx() }
                val bottomTrackPx = with(density) {
                    (maxHeight - contentPadding.calculateBottomPadding() - 12.dp).toPx() - thumbSizePx
                }
                val trackRangePx = (bottomTrackPx - topTrackPx).coerceAtLeast(1f)

                var isDraggingThumb by remember { mutableStateOf(false) }
                var showThumb by remember { mutableStateOf(false) }
                var dragOffsetY by remember { mutableFloatStateOf(topTrackPx) }

                LaunchedEffect(listState.isScrollInProgress, isDraggingThumb) {
                    val active = listState.isScrollInProgress || isDraggingThumb
                    if (active) {
                        showThumb = true
                    } else {
                        delay(1500)
                        showThumb = false
                    }
                }

                LazyColumn(
                    state = listState,
                    contentPadding = contentPadding,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(blocks, key = { it.key }) { block ->
                        MosaicBlockItem(
                            block = block,
                            heroHeight3 = heroHeight3,
                            heroHeight5 = heroHeight5,
                            serverUrl = serverUrl,
                            imageLoader = imageLoader,
                            selectedPhotoIds = selectedPhotoIds,
                            onPhotoClick = onPhotoClick,
                            onTileBoundsChanged = { photoId, rect -> tileBounds[photoId] = rect },
                        )
                    }
                }

                if (canFastScroll) {
                    val firstIdx = listState.firstVisibleItemIndex.coerceIn(0, blocks.lastIndex)
                    val scrollPx = blockOffsetsPx[firstIdx] + listState.firstVisibleItemScrollOffset
                    val scrollFraction = if (maxScrollPx > 0f) {
                        (scrollPx / maxScrollPx).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val thumbOffsetY = if (isDraggingThumb) {
                        dragOffsetY.coerceIn(topTrackPx, topTrackPx + trackRangePx)
                    } else {
                        topTrackPx + scrollFraction * trackRangePx
                    }

                    AnimatedVisibility(
                        visible = showThumb,
                        enter = fadeIn(tween(150)),
                        exit = fadeOut(tween(300)),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(end = 8.dp)
                            .offset { IntOffset(0, thumbOffsetY.roundToInt()) },
                    ) {
                        val surfaceColor = MaterialTheme.colorScheme.surface
                        Box(
                            modifier = Modifier
                                .size(GlassTokens.FastScrollThumbSize)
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
                                .pointerInput(blocks.size, maxScrollPx, topTrackPx, trackRangePx) {
                                    detectVerticalDragGestures(
                                        onDragStart = {
                                            isDraggingThumb = true
                                            dragOffsetY = topTrackPx + scrollFraction * trackRangePx
                                        },
                                        onVerticalDrag = { change, dragAmount ->
                                            change.consume()
                                            dragOffsetY = (dragOffsetY + dragAmount)
                                                .coerceIn(topTrackPx, topTrackPx + trackRangePx)
                                            val frac = ((dragOffsetY - topTrackPx) / trackRangePx)
                                                .coerceIn(0f, 1f)
                                            val targetScrollPx = frac * maxScrollPx
                                            var targetIdx = 0
                                            for (i in blocks.indices) {
                                                if (blockOffsetsPx[i] <= targetScrollPx) {
                                                    targetIdx = i
                                                } else {
                                                    break
                                                }
                                            }
                                            val itemOffsetPx = (targetScrollPx - blockOffsetsPx[targetIdx])
                                                .roundToInt()
                                                .coerceAtLeast(0)
                                            scope.launch {
                                                listState.scrollToItem(targetIdx, itemOffsetPx)
                                            }
                                        },
                                        onDragEnd = { isDraggingThumb = false },
                                        onDragCancel = { isDraggingThumb = false },
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.UnfoldMore,
                                contentDescription = "Desplazamiento rápido",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MosaicBlockItem(
    block: MosaicBlock,
    heroHeight3: Dp,
    heroHeight5: Dp,
    serverUrl: String,
    imageLoader: ImageLoader,
    selectedPhotoIds: Set<Long>,
    onPhotoClick: (PhotoDto) -> Unit,
    onTileBoundsChanged: (Long, Rect) -> Unit,
) {
    val gap = 2.dp
    when (block) {
        is MosaicBlock.Row3 -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy(gap),
                modifier = Modifier.fillMaxWidth(),
            ) {
                for (col in 0 until 3) {
                    val photo = block.photos.getOrNull(col)
                    if (photo != null) {
                        MosaicPhotoTile(
                            photo = photo,
                            serverUrl = serverUrl,
                            imageLoader = imageLoader,
                            targetSizePx = 380,
                            isSelected = photo.id in selectedPhotoIds,
                            onClick = { onPhotoClick(photo) },
                            onBoundsChanged = { onTileBoundsChanged(photo.id, it) },
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f),
                        )
                    } else {
                        Spacer(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f),
                        )
                    }
                }
            }
        }

        is MosaicBlock.HeroLeft3 -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy(gap),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heroHeight3),
            ) {
                MosaicPhotoTile(
                    photo = block.photos[0],
                    serverUrl = serverUrl,
                    imageLoader = imageLoader,
                    targetSizePx = 600,
                    isSelected = block.photos[0].id in selectedPhotoIds,
                    onClick = { onPhotoClick(block.photos[0]) },
                    onBoundsChanged = { onTileBoundsChanged(block.photos[0].id, it) },
                    modifier = Modifier
                        .weight(2f)
                        .fillMaxHeight(),
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(gap),
                    modifier = Modifier.weight(1f),
                ) {
                    MosaicPhotoTile(
                        photo = block.photos[1],
                        serverUrl = serverUrl,
                        imageLoader = imageLoader,
                        targetSizePx = 380,
                        isSelected = block.photos[1].id in selectedPhotoIds,
                        onClick = { onPhotoClick(block.photos[1]) },
                        onBoundsChanged = { onTileBoundsChanged(block.photos[1].id, it) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f),
                    )
                    MosaicPhotoTile(
                        photo = block.photos[2],
                        serverUrl = serverUrl,
                        imageLoader = imageLoader,
                        targetSizePx = 380,
                        isSelected = block.photos[2].id in selectedPhotoIds,
                        onClick = { onPhotoClick(block.photos[2]) },
                        onBoundsChanged = { onTileBoundsChanged(block.photos[2].id, it) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f),
                    )
                }
            }
        }

        is MosaicBlock.HeroRight3 -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy(gap),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heroHeight3),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(gap),
                    modifier = Modifier.weight(1f),
                ) {
                    MosaicPhotoTile(
                        photo = block.photos[0],
                        serverUrl = serverUrl,
                        imageLoader = imageLoader,
                        targetSizePx = 380,
                        isSelected = block.photos[0].id in selectedPhotoIds,
                        onClick = { onPhotoClick(block.photos[0]) },
                        onBoundsChanged = { onTileBoundsChanged(block.photos[0].id, it) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f),
                    )
                    MosaicPhotoTile(
                        photo = block.photos[1],
                        serverUrl = serverUrl,
                        imageLoader = imageLoader,
                        targetSizePx = 380,
                        isSelected = block.photos[1].id in selectedPhotoIds,
                        onClick = { onPhotoClick(block.photos[1]) },
                        onBoundsChanged = { onTileBoundsChanged(block.photos[1].id, it) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f),
                    )
                }
                MosaicPhotoTile(
                    photo = block.photos[2],
                    serverUrl = serverUrl,
                    imageLoader = imageLoader,
                    targetSizePx = 600,
                    isSelected = block.photos[2].id in selectedPhotoIds,
                    onClick = { onPhotoClick(block.photos[2]) },
                    onBoundsChanged = { onTileBoundsChanged(block.photos[2].id, it) },
                    modifier = Modifier
                        .weight(2f)
                        .fillMaxHeight(),
                )
            }
        }

        is MosaicBlock.Row5 -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy(gap),
                modifier = Modifier.fillMaxWidth(),
            ) {
                for (col in 0 until 5) {
                    val photo = block.photos.getOrNull(col)
                    if (photo != null) {
                        MosaicPhotoTile(
                            photo = photo,
                            serverUrl = serverUrl,
                            imageLoader = imageLoader,
                            targetSizePx = 220,
                            isSelected = photo.id in selectedPhotoIds,
                            onClick = { onPhotoClick(photo) },
                            onBoundsChanged = { onTileBoundsChanged(photo.id, it) },
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f),
                        )
                    } else {
                        Spacer(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f),
                        )
                    }
                }
            }
        }

        is MosaicBlock.HeroLeft5 -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy(gap),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heroHeight5),
            ) {
                MosaicPhotoTile(
                    photo = block.photos[0],
                    serverUrl = serverUrl,
                    imageLoader = imageLoader,
                    targetSizePx = 440,
                    isSelected = block.photos[0].id in selectedPhotoIds,
                    onClick = { onPhotoClick(block.photos[0]) },
                    onBoundsChanged = { onTileBoundsChanged(block.photos[0].id, it) },
                    modifier = Modifier
                        .weight(2f)
                        .fillMaxHeight(),
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(gap),
                    modifier = Modifier.weight(3f),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        for (idx in 1..3) {
                            val photo = block.photos[idx]
                            MosaicPhotoTile(
                                photo = photo,
                                serverUrl = serverUrl,
                                imageLoader = imageLoader,
                                targetSizePx = 220,
                                isSelected = photo.id in selectedPhotoIds,
                                onClick = { onPhotoClick(photo) },
                                onBoundsChanged = { onTileBoundsChanged(photo.id, it) },
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f),
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        for (idx in 4..6) {
                            val photo = block.photos[idx]
                            MosaicPhotoTile(
                                photo = photo,
                                serverUrl = serverUrl,
                                imageLoader = imageLoader,
                                targetSizePx = 220,
                                isSelected = photo.id in selectedPhotoIds,
                                onClick = { onPhotoClick(photo) },
                                onBoundsChanged = { onTileBoundsChanged(photo.id, it) },
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f),
                            )
                        }
                    }
                }
            }
        }

        is MosaicBlock.HeroRight5 -> {
            Row(
                horizontalArrangement = Arrangement.spacedBy(gap),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heroHeight5),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(gap),
                    modifier = Modifier.weight(3f),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        for (idx in 0..2) {
                            val photo = block.photos[idx]
                            MosaicPhotoTile(
                                photo = photo,
                                serverUrl = serverUrl,
                                imageLoader = imageLoader,
                                targetSizePx = 220,
                                isSelected = photo.id in selectedPhotoIds,
                                onClick = { onPhotoClick(photo) },
                                onBoundsChanged = { onTileBoundsChanged(photo.id, it) },
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f),
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        for (idx in 3..5) {
                            val photo = block.photos[idx]
                            MosaicPhotoTile(
                                photo = photo,
                                serverUrl = serverUrl,
                                imageLoader = imageLoader,
                                targetSizePx = 220,
                                isSelected = photo.id in selectedPhotoIds,
                                onClick = { onPhotoClick(photo) },
                                onBoundsChanged = { onTileBoundsChanged(photo.id, it) },
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f),
                            )
                        }
                    }
                }
                MosaicPhotoTile(
                    photo = block.photos[6],
                    serverUrl = serverUrl,
                    imageLoader = imageLoader,
                    targetSizePx = 440,
                    isSelected = block.photos[6].id in selectedPhotoIds,
                    onClick = { onPhotoClick(block.photos[6]) },
                    onBoundsChanged = { onTileBoundsChanged(block.photos[6].id, it) },
                    modifier = Modifier
                        .weight(2f)
                        .fillMaxHeight(),
                )
            }
        }
    }
}

@Composable
private fun MosaicPhotoTile(
    photo: PhotoDto,
    serverUrl: String,
    imageLoader: ImageLoader,
    targetSizePx: Int,
    isSelected: Boolean,
    onClick: () -> Unit,
    onBoundsChanged: (Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val request = remember(photo.thumbUrl, serverUrl, targetSizePx) {
        ImageRequest.Builder(context)
            .data("$serverUrl${photo.thumbUrl}")
            .size(targetSizePx)
            .crossfade(false)
            .build()
    }
    val blurBitmap = remember(photo.blurData) {
        photo.blurData?.let { b64 ->
            runCatching {
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }
    Box(
        modifier = modifier
            .onGloballyPositioned { coords ->
                onBoundsChanged(coords.boundsInRoot())
            }
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(
                if (isSelected) {
                    Modifier.border(3.dp, Terracotta)
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick),
    ) {
        if (blurBitmap != null) {
            Image(
                bitmap = blurBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        AsyncImage(
            model = request,
            imageLoader = imageLoader,
            contentDescription = photo.caption,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        if (photo.isVideo && !isSelected) {
            val totalSec = ((photo.durationMs ?: 0L) / 1000L).coerceAtLeast(0L)
            val mins = totalSec / 60L
            val secs = totalSec % 60L
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.58f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = String.format(java.util.Locale.US, "%d:%02d", mins, secs),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Vídeo",
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        if (photo.isVideo && !isSelected) {
            val totalSec = ((photo.durationMs ?: 0L) / 1000L).coerceAtLeast(0L)
            val mins = totalSec / 60L
            val secs = totalSec % 60L
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.58f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = String.format(java.util.Locale.US, "%d:%02d", mins, secs),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Vídeo",
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
        if (isSelected) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Seleccionada",
                    tint = Terracotta,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
