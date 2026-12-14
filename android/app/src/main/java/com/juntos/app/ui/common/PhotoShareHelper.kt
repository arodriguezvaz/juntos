package com.juntos.app.ui.common

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.juntos.app.data.PhotoDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

private data class SharePayload(
    val uri: Uri,
    val mimeType: String,
)

suspend fun sharePhotos(
    context: Context,
    okHttpClient: OkHttpClient,
    serverUrl: String,
    photos: List<PhotoDto>,
) {
    if (photos.isEmpty()) return

    val shared = withContext(Dispatchers.IO) {
        photos.mapNotNull { photo ->
            runCatching {
                val request = Request.Builder().url("$serverUrl${photo.fullUrl}").build()
                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val body = response.body ?: return@use null
                    val extension = if (photo.isVideo) "mp4" else "jpg"
                    val mimeType = if (photo.isVideo) "video/mp4" else "image/jpeg"
                    val outFile = File(context.cacheDir, "share_juntos_${photo.id}.$extension")
                    body.byteStream().use { input ->
                        outFile.outputStream().use { output -> input.copyTo(output) }
                    }
                    SharePayload(
                        uri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            outFile,
                        ),
                        mimeType = mimeType,
                    )
                }
            }.getOrNull()
        }
    }

    if (shared.isEmpty()) return

    val mimeTypes = shared.map { it.mimeType }.distinct()
    val intent = if (shared.size == 1) {
        Intent(Intent.ACTION_SEND).apply {
            type = shared.first().mimeType
            putExtra(Intent.EXTRA_STREAM, shared.first().uri)
        }
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = if (mimeTypes.size == 1) mimeTypes.first() else "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(shared.map { it.uri }))
            putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes.toTypedArray())
        }
    }.apply {
        clipData = ClipData.newRawUri("Juntos", shared.first().uri).apply {
            shared.drop(1).forEach { addItem(ClipData.Item(it.uri)) }
        }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    context.startActivity(
        Intent.createChooser(intent, "Compartir recuerdos").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        },
    )
}
