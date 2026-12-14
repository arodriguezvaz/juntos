package com.juntos.app.ui.album

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.juntos.app.data.ActivityItemDto
import com.juntos.app.data.CommentDto
import com.juntos.app.data.EncounterDto
import com.juntos.app.data.JuntosRepository
import com.juntos.app.data.PhotoDto
import com.juntos.app.data.ReactionDto
import com.juntos.app.data.SettingsStore
import com.juntos.app.push.ActivityEvents
import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class UploadProgress(
    val total: Int = 0,
    val completed: Int = 0,
    val failed: Int = 0,
    val duplicates: Int = 0,
) {
    val processed: Int get() = completed + failed + duplicates
}

data class AlbumUiState(
    val encounters: List<EncounterDto> = emptyList(),
    val isLoading: Boolean = false,
    val upload: UploadProgress = UploadProgress(),
    val uploadNotice: String? = null,
    val serverUrl: String = "",
    val locationPaused: Boolean = false,
    val error: String? = null,
    val activity: List<ActivityItemDto> = emptyList(),
    val activityLastSeen: String? = null,
) {
    val hasUnreadActivity: Boolean
        get() {
            if (activity.isEmpty()) return false
            val seenIso = activityLastSeen ?: return true
            val seenInstant = runCatching { OffsetDateTime.parse(seenIso).toInstant() }.getOrNull()
                ?: return true
            return activity.any { item ->
                val itemInstant = runCatching { OffsetDateTime.parse(item.createdAt).toInstant() }.getOrNull()
                itemInstant != null && itemInstant.isAfter(seenInstant)
            }
        }
}

class AlbumViewModel(
    private val repository: JuntosRepository,
    private val settingsStore: SettingsStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AlbumUiState())
    val uiState: StateFlow<AlbumUiState> = _uiState.asStateFlow()

    private val uploadProcessMutex = Mutex()
    private val uploadStateLock = Any()

    private data class UploadBatch(
        val uris: List<Uri>,
        val encounterId: Long?,
        val caption: String?,
    )

    init {
        viewModelScope.launch {
            settingsStore.settingsFlow.collect { s ->
                _uiState.update {
                    it.copy(serverUrl = s.serverUrl, locationPaused = s.locationPaused)
                }
            }
        }
        viewModelScope.launch {
            val cached = repository.getCachedAlbum()
            if (cached.isNotEmpty() && _uiState.value.encounters.isEmpty()) {
                _uiState.update { it.copy(encounters = cached) }
            }
        }
        viewModelScope.launch {
            settingsStore.activityLastSeenFlow.collect { seen ->
                _uiState.update { it.copy(activityLastSeen = seen) }
            }
        }
        viewModelScope.launch {
            ActivityEvents.refresh.collect {
                refresh()
            }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val items = repository.getAlbum()
                _uiState.update { it.copy(encounters = items, isLoading = false) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isLoading = false, error = e.message ?: "Error al cargar el álbum")
                }
            }
            refreshActivity()
        }
    }

    fun refreshActivity() {
        viewModelScope.launch {
            runCatching { repository.getActivity(limit = 100) }
                .onSuccess { items ->
                    _uiState.update { it.copy(activity = items) }
                }
        }
    }

    fun markActivitySeen() {
        val newest = _uiState.value.activity.firstOrNull()?.createdAt ?: Instant.now().toString()
        viewModelScope.launch {
            settingsStore.setActivityLastSeen(newest)
        }
    }

    fun uploadPhotos(uris: List<Uri>, encounterId: Long?, caption: String?) {
        if (uris.isEmpty()) return

        synchronized(uploadStateLock) {
            _uiState.update {
                it.copy(
                    upload = it.upload.copy(total = it.upload.total + uris.size),
                    uploadNotice = null,
                    error = null,
                )
            }
        }

        // Cada tanda espera a que termine la anterior; el contador ya incluye
        // las tandas encoladas para que la píldora no parpadee.
        viewModelScope.launch {
            uploadProcessMutex.withLock {
                processUploadBatch(UploadBatch(uris, encounterId, caption))
            }
        }
    }

    fun clearUploadNotice() {
        _uiState.update { it.copy(uploadNotice = null) }
    }

    private suspend fun processUploadBatch(batch: UploadBatch) {
        var targetEncounterId = batch.encounterId
        var captionPending = batch.caption

        batch.uris.forEach { uri ->
            try {
                val photo = repository.uploadPhoto(
                    uri = uri,
                    encounterId = targetEncounterId,
                    caption = captionPending,
                )
                captionPending = null
                if (targetEncounterId == null) {
                    targetEncounterId = photo.encounterId
                }

                val currentEncounters = _uiState.value.encounters
                val encounterId = photo.encounterId
                val encounterKnown = encounterId != null &&
                    currentEncounters.any { it.id == encounterId }
                val encounters = if (encounterKnown) {
                    mergeUploadedPhoto(currentEncounters, photo)
                } else {
                    // Primer recuerdo de un encuentro nuevo: traemos el título
                    // y la fecha reales una sola vez.
                    try {
                        repository.getAlbum()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        currentEncounters
                    }
                }

                synchronized(uploadStateLock) {
                    if (photo.duplicate) {
                        _uiState.update {
                            it.copy(
                                upload = it.upload.copy(duplicates = it.upload.duplicates + 1),
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                encounters = encounters,
                                upload = it.upload.copy(completed = it.upload.completed + 1),
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Un archivo que falla no cancela el resto de la tanda.
                synchronized(uploadStateLock) {
                    _uiState.update {
                        it.copy(upload = it.upload.copy(failed = it.upload.failed + 1))
                    }
                }
            }
        }

        if (finishUploadsIfDrained()) {
            try {
                val items = repository.getAlbum()
                _uiState.update { it.copy(encounters = items) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // El refresco final es best-effort; las fotos ya están en el servidor.
            }
        }
    }

    private fun mergeUploadedPhoto(
        encounters: List<EncounterDto>,
        photo: PhotoDto,
    ): List<EncounterDto> {
        val encounterId = photo.encounterId ?: return encounters
        var found = false
        val updated = encounters.map { encounter ->
            if (encounter.id != encounterId) {
                encounter
            } else {
                found = true
                encounter.copy(
                    photos = (encounter.photos.filterNot { it.id == photo.id } + photo)
                        .sortedByDescending { it.createdAt },
                )
            }
        }
        return if (found) updated else encounters
    }

    private fun finishUploadsIfDrained(): Boolean {
        var drained = false
        synchronized(uploadStateLock) {
            val upload = _uiState.value.upload
            if (upload.total > 0 && upload.total == upload.processed) {
                val failed = upload.failed
                val duplicates = upload.duplicates
                val completed = upload.completed
                val total = upload.total
                val notice = when {
                    failed > 0 -> "No se pudieron subir $failed de $total"
                    duplicates > 0 && completed > 0 ->
                        "$completed ${if (completed == 1) "recuerdo subido" else "recuerdos subidos"} · $duplicates ya estaban en el álbum"
                    duplicates > 0 ->
                        if (duplicates == 1) "Ese recuerdo ya estaba en el álbum"
                        else "$duplicates recuerdos ya estaban en el álbum"
                    else -> null
                }
                _uiState.update {
                    it.copy(
                        upload = UploadProgress(),
                        uploadNotice = notice,
                    )
                }
                drained = true
            }
        }
        return drained
    }

    fun updateCaption(photoId: Long, caption: String) {
        viewModelScope.launch {
            try {
                val res = repository.updateCaption(photoId, caption)
                _uiState.update { state ->
                    state.copy(
                        encounters = state.encounters.map { enc ->
                            enc.copy(
                                photos = enc.photos.map { photo ->
                                    if (photo.id == photoId) photo.copy(caption = res.caption) else photo
                                },
                            )
                        },
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message ?: "No se pudo actualizar el pie de foto") }
            }
        }
    }

    fun deletePhoto(photoId: Long) {
        deletePhotos(listOf(photoId))
    }

    fun deletePhotos(photoIds: List<Long>) {
        if (photoIds.isEmpty()) return
        viewModelScope.launch {
            try {
                photoIds.forEach { id ->
                    repository.deletePhoto(id)
                }
                refresh()
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(error = e.message ?: "No se pudieron borrar las fotos")
                }
            }
        }
    }

    fun toggleReaction(photoId: Long, emoji: String) {
        // Actualización optimista inmediata
        _uiState.update { state ->
            state.copy(
                encounters = state.encounters.map { enc ->
                    enc.copy(
                        photos = enc.photos.map { photo ->
                            if (photo.id != photoId) photo
                            else {
                                val existing = photo.reactions.find { it.emoji == emoji }
                                val updatedReactions = when {
                                    existing == null -> photo.reactions + ReactionDto(emoji, 1, true)
                                    existing.mine && existing.count <= 1 -> photo.reactions.filterNot { it.emoji == emoji }
                                    existing.mine -> photo.reactions.map {
                                        if (it.emoji == emoji) it.copy(count = it.count - 1, mine = false) else it
                                    }
                                    else -> photo.reactions.map {
                                        if (it.emoji == emoji) it.copy(count = it.count + 1, mine = true) else it
                                    }
                                }
                                photo.copy(reactions = updatedReactions)
                            }
                        },
                    )
                },
            )
        }
        viewModelScope.launch {
            runCatching {
                repository.toggleReaction(photoId, emoji)
                repository.getAlbum()
            }.onSuccess { items ->
                _uiState.update { it.copy(encounters = items) }
            }.onFailure { e ->
                _uiState.update { it.copy(error = e.message ?: "No se pudo actualizar la reacción") }
            }
        }
    }

    fun addComment(photoId: Long, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        // Actualización optimista inmediata
        _uiState.update { state ->
            state.copy(
                encounters = state.encounters.map { enc ->
                    enc.copy(
                        photos = enc.photos.map { photo ->
                            if (photo.id != photoId) photo
                            else {
                                val optimistic = CommentDto(
                                    id = -System.currentTimeMillis(),
                                    author = "me",
                                    authorName = "Tú",
                                    text = clean,
                                    isMine = true,
                                    createdAt = "",
                                )
                                photo.copy(comments = photo.comments + optimistic)
                            }
                        },
                    )
                },
            )
        }
        viewModelScope.launch {
            runCatching {
                repository.addComment(photoId, clean)
                repository.getAlbum()
            }.onSuccess { items ->
                _uiState.update { it.copy(encounters = items) }
            }.onFailure { e ->
                _uiState.update { it.copy(error = e.message ?: "No se pudo enviar el comentario") }
            }
        }
    }

    fun deleteComment(photoId: Long, commentId: Long) {
        _uiState.update { state ->
            state.copy(
                encounters = state.encounters.map { enc ->
                    enc.copy(
                        photos = enc.photos.map { photo ->
                            if (photo.id != photoId) photo
                            else photo.copy(comments = photo.comments.filterNot { it.id == commentId })
                        },
                    )
                },
            )
        }
        viewModelScope.launch {
            runCatching {
                repository.deleteComment(commentId)
                repository.getAlbum()
            }.onSuccess { items ->
                _uiState.update { it.copy(encounters = items) }
            }
        }
    }

    class Factory(
        private val repository: JuntosRepository,
        private val settingsStore: SettingsStore,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AlbumViewModel(repository, settingsStore) as T
        }
    }
}
