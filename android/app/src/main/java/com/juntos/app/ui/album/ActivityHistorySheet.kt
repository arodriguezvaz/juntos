package com.juntos.app.ui.album

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import coil.ImageLoader
import coil.compose.AsyncImage
import com.juntos.app.data.ActivityItemDto
import com.juntos.app.ui.theme.GlassTokens
import com.juntos.app.ui.theme.Terracotta
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class ActivityEntry(
    val item: ActivityItemDto,
    val count: Int = 1,
)

private fun parseActivityInstant(iso: String): Instant? =
    runCatching { OffsetDateTime.parse(iso).toInstant() }.getOrNull()
        ?: runCatching { Instant.parse(iso) }.getOrNull()

private fun groupActivity(items: List<ActivityItemDto>): List<ActivityEntry> {
    if (items.isEmpty()) return emptyList()
    val result = mutableListOf<ActivityEntry>()
    var i = 0
    while (i < items.size) {
        val first = items[i]
        if (first.type != "photo") {
            result.add(ActivityEntry(first, 1))
            i++
            continue
        }
        var count = 1
        var prevInstant = parseActivityInstant(first.createdAt)
        var j = i + 1
        while (j < items.size && prevInstant != null) {
            val next = items[j]
            if (next.type != "photo" || next.actor != first.actor) break
            val nextInstant = parseActivityInstant(next.createdAt) ?: break
            val diffMinutes = Duration.between(nextInstant, prevInstant).toMinutes()
            if (diffMinutes in 0..30) {
                count++
                prevInstant = nextInstant
                j++
            } else {
                break
            }
        }
        result.add(ActivityEntry(first, count))
        i = j
    }
    return result
}

@Composable
internal fun ActivityHistorySheet(
    visible: Boolean,
    hazeState: HazeState,
    items: List<ActivityItemDto>,
    serverUrl: String,
    imageLoader: ImageLoader,
    onDismiss: () -> Unit,
    onItemClick: (ActivityItemDto) -> Unit,
) {
    BackHandler(enabled = visible) {
        onDismiss()
    }

    val entries = remember(items) { groupActivity(items) }
    val density = LocalDensity.current
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    val maxSheetHeight = screenH * 0.78f

    val offsetY = remember { Animatable(0f) }
    val coroutineScope = rememberCoroutineScope()
    val dismissThresholdPx = with(density) { 120.dp.toPx() }
    val dismissVelocityPx = with(density) { 900.dp.toPx() }

    LaunchedEffect(visible) {
        if (visible) {
            offsetY.snapTo(0f)
        }
    }

    fun settleOrDismiss(velocityY: Float = 0f) {
        if (offsetY.value >= dismissThresholdPx || velocityY >= dismissVelocityPx) {
            onDismiss()
        } else {
            coroutineScope.launch {
                offsetY.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                )
            }
        }
    }

    val listState = rememberLazyListState()

    val sheetNestedScrollConnection = remember(dismissThresholdPx, dismissVelocityPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && offsetY.value > 0f && available.y < 0f) {
                    val newOffset = (offsetY.value + available.y).coerceAtLeast(0f)
                    val consumedY = newOffset - offsetY.value
                    coroutineScope.launch { offsetY.snapTo(newOffset) }
                    return Offset(0f, consumedY)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    val newOffset = (offsetY.value + available.y).coerceAtLeast(0f)
                    coroutineScope.launch { offsetY.snapTo(newOffset) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (offsetY.value > 0f) {
                    settleOrDismiss(available.y)
                    return available
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (offsetY.value > 0f) {
                    settleOrDismiss(available.y)
                }
                return Velocity.Zero
            }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(150)),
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
            val sheetColor = MaterialTheme.colorScheme.surfaceContainerLowest

            Column(
                modifier = Modifier
                    .animateEnterExit(
                        enter = slideInVertically(tween(240)) { it },
                        exit = slideOutVertically(tween(180)) { it },
                    )
                    .offset { IntOffset(0, offsetY.value.roundToInt()) }
                    .fillMaxWidth()
                    .heightIn(max = maxSheetHeight)
                    .clip(sheetShape)
                    .hazeEffect(state = hazeState) {
                        backgroundColor = sheetColor
                        blurRadius = GlassTokens.BlurSheet
                    }
                    .background(sheetColor.copy(alpha = GlassTokens.TintSheetAlpha))
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = GlassTokens.BorderAlpha),
                        shape = sheetShape,
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {}
                    .nestedScroll(sheetNestedScrollConnection)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .draggable(
                            orientation = Orientation.Vertical,
                            state = rememberDraggableState { delta ->
                                val newOffset = (offsetY.value + delta).coerceAtLeast(0f)
                                coroutineScope.launch { offsetY.snapTo(newOffset) }
                            },
                            onDragStopped = { velocity ->
                                settleOrDismiss(velocity)
                            },
                        ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(GlassTokens.SheetHandleWidth)
                                .height(GlassTokens.SheetHandleHeight)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)),
                        )
                    }

                    Text(
                        text = "Notificaciones",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                if (entries.isEmpty()) {
                    Text(
                        text = "Todavía no hay notificaciones",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                    ) {
                        items(entries, key = { it.item.id }) { entry ->
                            val item = entry.item
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onItemClick(item) }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box {
                                    AsyncImage(
                                        model = "${serverUrl.trimEnd('/')}${item.thumbUrl}",
                                        imageLoader = imageLoader,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant),
                                    )
                                    if (entry.count > 1) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(2.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(Terracotta)
                                                .padding(horizontal = 4.dp, vertical = 1.dp),
                                        ) {
                                            Text(
                                                text = "${entry.count}",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                color = Color.White,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = buildAnnotatedString {
                                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                                                append(item.actorName)
                                            }
                                            when (item.type) {
                                                "reaction" -> append(" ha reaccionado con ${item.emoji.orEmpty()}")
                                                "comment" -> append(" ha comentado: «${item.text.orEmpty()}»")
                                                else -> if (entry.count > 1) {
                                                    append(" ha subido ${entry.count} recuerdos")
                                                } else {
                                                    append(" ha subido un recuerdo")
                                                }
                                            }
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = formatRelativeTime(item.createdAt),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatRelativeTime(iso: String): String {
    val instant = runCatching { OffsetDateTime.parse(iso).toInstant() }.getOrNull()
        ?: runCatching { Instant.parse(iso) }.getOrNull()
        ?: return ""
    val minutes = Duration.between(instant, Instant.now()).toMinutes().coerceAtLeast(0)
    return when {
        minutes < 1 -> "ahora"
        minutes < 60 -> "hace $minutes min"
        minutes < 24 * 60 -> "hace ${minutes / 60} h"
        minutes < 48 * 60 -> "ayer"
        else -> DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("es-ES"))
            .format(instant.atZone(ZoneId.systemDefault()).toLocalDate())
    }
}
