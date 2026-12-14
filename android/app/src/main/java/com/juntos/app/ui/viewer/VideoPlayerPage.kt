package com.juntos.app.ui.viewer

import android.view.LayoutInflater
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.juntos.app.R
import com.juntos.app.ui.theme.Terracotta
import java.util.Locale
import okhttp3.OkHttpClient

internal class VideoPlaybackState {
    var player by mutableStateOf<ExoPlayer?>(null)
        private set

    var isPlaying by mutableStateOf(false)
    var isBuffering by mutableStateOf(true)
    var positionMs by mutableStateOf(0L)
    var durationMs by mutableStateOf(0L)
    var isMuted by mutableStateOf(false)

    fun attach(player: ExoPlayer, fallbackDurationMs: Long?) {
        this.player = player
        isPlaying = player.isPlaying
        isBuffering = player.playbackState == Player.STATE_IDLE ||
            player.playbackState == Player.STATE_BUFFERING
        positionMs = player.currentPosition.coerceAtLeast(0L)
        durationMs = player.duration.takeIf { it > 0 } ?: fallbackDurationMs ?: 0L
    }

    fun detach(player: ExoPlayer) {
        if (this.player !== player) return
        this.player = null
        isPlaying = false
        isBuffering = false
        positionMs = 0L
        durationMs = 0L
    }

    fun togglePlayPause() {
        val current = player ?: return
        if (current.isPlaying) {
            current.pause()
        } else {
            if (current.playbackState == Player.STATE_ENDED) {
                current.seekTo(0L)
            }
            current.play()
        }
    }

    fun seekTo(positionMs: Long) {
        player?.seekTo(positionMs.coerceAtLeast(0L))
    }

    fun toggleMute() {
        isMuted = !isMuted
    }
}

@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun VideoPlayerPage(
    videoUrl: String,
    fallbackDurationMs: Long?,
    okHttpClient: OkHttpClient,
    isCurrentPage: Boolean,
    videoState: VideoPlaybackState,
    onToggleChrome: () -> Unit,
) {
    val context = LocalContext.current

    val exoPlayer = remember(videoUrl) {
        val dataSourceFactory = OkHttpDataSource.Factory(okHttpClient)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    /* handleAudioFocus = */ true,
                )
                setHandleAudioBecomingNoisy(true)
                setMediaItem(MediaItem.fromUri(videoUrl))
                repeatMode = Player.REPEAT_MODE_ONE
                prepare()
            }
    }

    LaunchedEffect(isCurrentPage, exoPlayer) {
        if (isCurrentPage) {
            videoState.attach(exoPlayer, fallbackDurationMs)
            exoPlayer.playWhenReady = true
        } else {
            exoPlayer.pause()
            videoState.detach(exoPlayer)
        }
    }

    // Al salir de la app (Home, pantalla apagada) el vídeo debe dejar de
    // sonar en segundo plano. ON_STOP evita pausar por diálogos o el
    // selector de compartir.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(videoState.isMuted, exoPlayer) {
        exoPlayer.volume = if (videoState.isMuted) 0f else 1f
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                if (videoState.player === exoPlayer) {
                    videoState.isPlaying = playing
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (videoState.player === exoPlayer) {
                    videoState.isBuffering = playbackState == Player.STATE_IDLE ||
                        playbackState == Player.STATE_BUFFERING
                    val duration = exoPlayer.duration
                    if (duration > 0) {
                        videoState.durationMs = duration
                    }
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            videoState.detach(exoPlayer)
            exoPlayer.release()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                (LayoutInflater.from(ctx)
                    .inflate(R.layout.player_view_texture, null) as PlayerView).apply {
                    player = exoPlayer
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                }
            },
            update = { view ->
                view.player = exoPlayer
                view.useController = false
                view.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Capa transparente para que los gestos lleguen a Compose y no se
        // los quede el PlayerView.
        Box(
            modifier = Modifier
                .matchParentSize()
                .pointerInput(videoUrl) {
                    detectTapGestures(
                        onTap = { onToggleChrome() },
                        onDoubleTap = { videoState.togglePlayPause() },
                    )
                },
        )

        if (isCurrentPage) {
            AnimatedVisibility(
                visible = videoState.isBuffering,
                modifier = Modifier.align(Alignment.Center),
                enter = fadeIn(tween(120)),
                exit = fadeOut(tween(120)),
            ) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(38.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoControlBar(
    videoState: VideoPlaybackState,
    fallbackDurationMs: Long?,
) {
    val durationMs = videoState.durationMs.takeIf { it > 0 } ?: fallbackDurationMs ?: 0L
    var isDragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(0f) }

    val positionMs = if (isDragging) dragPosition.toLong() else videoState.positionMs
    val sliderPosition = if (durationMs > 0) {
        positionMs.coerceIn(0L, durationMs).toFloat()
    } else {
        0f
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        IconButton(
            onClick = { videoState.togglePlayPause() },
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                imageVector = if (videoState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (videoState.isPlaying) "Pausar" else "Reproducir",
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }

        Text(
            text = formatPlayerTime(positionMs),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.85f),
        )

        Slider(
            value = sliderPosition,
            onValueChange = {
                isDragging = true
                dragPosition = it
            },
            onValueChangeFinished = {
                videoState.seekTo(dragPosition.toLong())
                isDragging = false
            },
            valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = Terracotta,
                activeTrackColor = Terracotta,
                inactiveTrackColor = Color.White.copy(alpha = 0.28f),
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
            modifier = Modifier.weight(1f),
        )

        Text(
            text = formatPlayerTime(durationMs),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.85f),
        )

        IconButton(
            onClick = { videoState.toggleMute() },
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                imageVector = if (videoState.isMuted) {
                    Icons.AutoMirrored.Filled.VolumeOff
                } else {
                    Icons.AutoMirrored.Filled.VolumeUp
                },
                contentDescription = if (videoState.isMuted) "Activar sonido" else "Silenciar",
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

private fun formatPlayerTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1000).coerceAtLeast(0L)
    return "%d:%02d".format(Locale.US, totalSeconds / 60, totalSeconds % 60)
}
