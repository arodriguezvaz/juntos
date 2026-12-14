package com.juntos.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.max
import kotlin.math.roundToInt

data class PreparedUpload(
    val file: File,
    val takenAtIso: String?,
    val lat: Double? = null,
    val lon: Double? = null,
    val isVideo: Boolean = false,
)

object ImageProcessor {
    private const val MAX_DIMENSION = 2000
    private const val JPEG_QUALITY = 85
    private const val MAX_VIDEO_DURATION_MS = 31_500L
    private const val MAX_VIDEO_BYTES = 30L * 1024 * 1024
    private val EXIF_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")

    fun prepareUploadFile(context: Context, uri: Uri): File = prepareUpload(context, uri).file

    /**
     * Lee la imagen desde [uri], extrae fecha original y coordenadas EXIF antes de limpiar
     * metadatos, corrige orientación EXIF, redimensiona a máx 2000px y guarda un JPEG limpio.
     */
    fun prepareUpload(context: Context, uri: Uri): PreparedUpload {
        var orientation = ExifInterface.ORIENTATION_NORMAL
        var takenAtIso: String? = null
        var lat: Double? = null
        var lon: Double? = null

        context.contentResolver.openInputStream(uri)?.use { input ->
            val exif = ExifInterface(input)
            orientation = exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
            takenAtIso = extractExifIso(exif)
            val latLong = exif.latLong
            if (latLong != null && latLong.size == 2) {
                lat = latLong[0]
                lon = latLong[1]
            }
        }

        if (takenAtIso == null) {
            takenAtIso = queryMediaStoreDateTaken(context, uri)
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, bounds)
        }

        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, MAX_DIMENSION)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, decodeOpts)
        } ?: error("No se pudo decodificar la imagen")

        val rotated = rotateIfNeeded(decoded, orientation)
        if (rotated !== decoded) decoded.recycle()

        val scaled = scaleDownIfNeeded(rotated, MAX_DIMENSION)
        if (scaled !== rotated) rotated.recycle()

        val outFile = File(context.cacheDir, "upload_${System.currentTimeMillis()}.jpg")
        FileOutputStream(outFile).use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        }
        scaled.recycle()
        return PreparedUpload(file = outFile, takenAtIso = takenAtIso, lat = lat, lon = lon, isVideo = false)
    }

    fun prepareVideoUpload(context: Context, uri: Uri): PreparedUpload {
        val retriever = MediaMetadataRetriever()
        var durationMs = 0L
        var locationStr: String? = null
        try {
            retriever.setDataSource(context, uri)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            locationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)
        } finally {
            runCatching { retriever.release() }
        }

        if (durationMs > MAX_VIDEO_DURATION_MS) {
            error("El vídeo supera el límite de 30 segundos")
        }

        val outFile = File(context.cacheDir, "upload_${System.currentTimeMillis()}.mp4")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(outFile).use { out ->
                input.copyTo(out)
            }
        } ?: error("No se pudo leer el vídeo")

        if (outFile.length() > MAX_VIDEO_BYTES) {
            outFile.delete()
            error("El vídeo supera el límite de 30 MB")
        }

        val takenAtIso = queryMediaStoreDateTaken(context, uri)
        val coords = parseIso6709Location(locationStr)
        return PreparedUpload(
            file = outFile,
            takenAtIso = takenAtIso,
            lat = coords?.first,
            lon = coords?.second,
            isVideo = true,
        )
    }

    private fun parseIso6709Location(raw: String?): Pair<Double, Double>? {
        if (raw.isNullOrBlank()) return null
        val match = Regex("""([+-]\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)""").find(raw.trim()) ?: return null
        val lat = match.groupValues[1].toDoubleOrNull() ?: return null
        val lon = match.groupValues[2].toDoubleOrNull() ?: return null
        return lat to lon
    }

    private fun extractExifIso(exif: ExifInterface): String? {
        val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
            ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
            ?: return null
        val localDt = runCatching { LocalDateTime.parse(raw.trim(), EXIF_DATE_FORMAT) }.getOrNull()
            ?: return null
        val offsetStr = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)
            ?: exif.getAttribute(ExifInterface.TAG_OFFSET_TIME)
        val instant = if (!offsetStr.isNullOrBlank()) {
            runCatching { localDt.toInstant(ZoneOffset.of(offsetStr.trim())) }.getOrNull()
        } else {
            null
        } ?: localDt.atZone(ZoneId.systemDefault()).toInstant()
        return instant.toString()
    }

    private fun queryMediaStoreDateTaken(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.Images.Media.DATE_TAKEN),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
                    if (idx >= 0) {
                        val millis = cursor.getLong(idx)
                        if (millis > 0L) Instant.ofEpochMilli(millis).toString() else null
                    } else null
                } else null
            }
        }.getOrNull()
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var inSampleSize = 1
        val largest = max(width, height)
        while (largest / inSampleSize > maxDim * 2) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    private fun rotateIfNeeded(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val largest = max(bitmap.width, bitmap.height)
        if (largest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / largest.toFloat()
        val targetW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }
}
