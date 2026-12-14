package com.juntos.app.data

import android.content.Context
import android.net.Uri
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody

class JuntosRepository(
    private val context: Context,
    private val api: JuntosApi,
    private val settingsStore: SettingsStore,
    private val albumCache: AlbumCache,
) {
    suspend fun fetchServerInfo(serverUrl: String): ServerInfoResponse {
        val normalizedUrl = normalizeServerUrl(serverUrl)
        val info = api.getServerInfo("$normalizedUrl/info")
        if (info.app != "juntos") {
            throw IllegalStateException("El servidor no corresponde a una instancia de Juntos")
        }
        return info
    }

    suspend fun testAndSaveConnection(serverUrl: String, token: String): MeResponse {
        val prev = settingsStore.getCurrent()
        return try {
            settingsStore.saveConnection(serverUrl, token)
            val me = api.getMe()
            me.bleServiceUuid?.takeIf { it.isNotBlank() }?.let { settingsStore.saveBleServiceUuid(it) }
            me
        } catch (e: Exception) {
            settingsStore.saveConnection(prev.serverUrl, prev.authToken)
            throw e
        }
    }

    suspend fun loginWithPassword(serverUrl: String, name: String, password: String): LoginResponse {
        val prev = settingsStore.getCurrent()
        return try {
            settingsStore.saveConnection(serverUrl, "")
            val res = api.login(LoginRequest(name = name, password = password))
            settingsStore.saveConnection(serverUrl, res.token)
            res.bleServiceUuid?.takeIf { it.isNotBlank() }?.let { settingsStore.saveBleServiceUuid(it) }
            res
        } catch (e: Exception) {
            settingsStore.saveConnection(prev.serverUrl, prev.authToken)
            throw e
        }
    }

    suspend fun getMe(): MeResponse {
        val me = api.getMe()
        me.bleServiceUuid?.takeIf { it.isNotBlank() }?.let { settingsStore.saveBleServiceUuid(it) }
        return me
    }

    suspend fun logout() {
        settingsStore.clearSession()
        albumCache.write(emptyList())
    }

    suspend fun getCachedAlbum(): List<EncounterDto> = albumCache.read()

    suspend fun getAlbum(): List<EncounterDto> {
        val encounters = api.getAlbum().encounters
        albumCache.write(encounters)
        return encounters
    }

    suspend fun createManualEncounter(): Long = api.createManualEncounter().encounterId

    suspend fun uploadPhoto(uri: Uri, encounterId: Long?, caption: String?): PhotoDto =
        withContext(Dispatchers.IO) {
            val sourceHash = computeSha256(uri)
            val mimeType = context.contentResolver.getType(uri) ?: ""
            val isVideo = mimeType.startsWith("video/")
            val prepared = if (isVideo) {
                ImageProcessor.prepareVideoUpload(context, uri)
            } else {
                ImageProcessor.prepareUpload(context, uri)
            }
            try {
                val partMime = if (prepared.isVideo) "video/mp4" else "image/jpeg"
                val filePart = MultipartBody.Part.createFormData(
                    name = "file",
                    filename = prepared.file.name,
                    body = prepared.file.asRequestBody(partMime.toMediaType()),
                )
                val encBody = encounterId?.toString()?.toRequestBody("text/plain".toMediaType())
                val capBody = caption?.takeIf { it.isNotBlank() }?.toRequestBody("text/plain".toMediaType())
                val takenBody = prepared.takenAtIso?.toRequestBody("text/plain".toMediaType())
                val latBody = prepared.lat?.toString()?.toRequestBody("text/plain".toMediaType())
                val lonBody = prepared.lon?.toString()?.toRequestBody("text/plain".toMediaType())
                val hashBody = sourceHash?.toRequestBody("text/plain".toMediaType())
                api.uploadPhoto(filePart, encBody, capBody, takenBody, latBody, lonBody, hashBody)
            } finally {
                prepared.file.delete()
            }
        }

    private fun computeSha256(uri: Uri): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        context.contentResolver.openInputStream(uri)?.use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        } ?: return@runCatching null
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    suspend fun updateCaption(photoId: Long, caption: String?): CaptionResponse =
        api.updateCaption(photoId, CaptionRequest(caption))

    suspend fun getActivity(limit: Int = 50): List<ActivityItemDto> =
        api.getActivity(limit)

    suspend fun deletePhoto(photoId: Long) {
        api.deletePhoto(photoId)
    }

    suspend fun sendPing(lat: Double, lon: Double, accuracy: Float, timestampIso: String) {
        api.sendPing(PingRequest(lat = lat, lon = lon, accuracy = accuracy, timestamp = timestampIso))
    }

    suspend fun sendProximityPing(rssi: Int) {
        api.sendProximityPing(ProximityPingRequest(rssi = rssi))
    }

    suspend fun registerDeviceToken(fcmToken: String) {
        api.registerDeviceToken(DeviceTokenRequest(fcmToken = fcmToken))
    }

    suspend fun toggleReaction(photoId: Long, emoji: String) {
        api.toggleReaction(photoId, ReactionRequest(emoji = emoji))
    }

    suspend fun addComment(photoId: Long, text: String) {
        api.addComment(photoId, CommentRequest(text = text))
    }

    suspend fun deleteComment(commentId: Long) {
        api.deleteComment(commentId)
    }

    private fun normalizeServerUrl(serverUrl: String): String {
        val raw = serverUrl.trim().trimEnd('/')
        return if (raw.isNotEmpty() && !raw.startsWith("http://") && !raw.startsWith("https://")) {
            "https://$raw"
        } else {
            raw
        }
    }
}
