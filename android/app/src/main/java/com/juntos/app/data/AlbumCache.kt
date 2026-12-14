package com.juntos.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class AlbumCache(
    context: Context,
    private val json: Json,
) {
    private val cacheFile = File(context.filesDir, "album_cache.json")

    suspend fun read(): List<EncounterDto> = withContext(Dispatchers.IO) {
        if (!cacheFile.exists()) return@withContext emptyList()
        runCatching {
            json.decodeFromString<AlbumResponse>(cacheFile.readText()).encounters
        }.getOrDefault(emptyList())
    }

    suspend fun write(encounters: List<EncounterDto>) = withContext(Dispatchers.IO) {
        runCatching {
            cacheFile.writeText(json.encodeToString(AlbumResponse(encounters)))
        }
    }
}
