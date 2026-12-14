package com.juntos.app.data

import android.content.Context
import coil.ImageLoader
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {
    val settingsStore = SettingsStore(context)
    private val containerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var cachedSettings: UserSettings? = null

    init {
        containerScope.launch {
            settingsStore.settingsFlow.collect { latest ->
                cachedSettings = latest
            }
        }
    }

    private fun currentSettingsFast(): UserSettings {
        return cachedSettings ?: runBlocking { settingsStore.getCurrent() }.also {
            cachedSettings = it
        }
    }

    private val json = Json {
        ignoreUnknownKeys = true
    }

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val current = currentSettingsFast()
            val original = chain.request()
            val reqBuilder = original.newBuilder()

            if (current.authToken.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer ${current.authToken}")
            }

            val base = current.serverUrl.toHttpUrlOrNull()
            if (base != null && original.url.host == "juntos.placeholder") {
                val newUrl = original.url.newBuilder()
                    .scheme(base.scheme)
                    .host(base.host)
                    .port(base.port)
                    .build()
                reqBuilder.url(newUrl)
            }

            chain.proceed(reqBuilder.build())
        }
        .build()

    private val retrofit: Retrofit = Retrofit.Builder()
        .baseUrl("https://juntos.placeholder/")
        .client(okHttpClient)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()

    val api: JuntosApi = retrofit.create(JuntosApi::class.java)
    private val albumCache = AlbumCache(context.applicationContext, json)
    val repository = JuntosRepository(context.applicationContext, api, settingsStore, albumCache)

    val imageLoader: ImageLoader = ImageLoader.Builder(context.applicationContext)
        .okHttpClient(okHttpClient)
        .respectCacheHeaders(false)
        .components {
            add(VideoFrameDecoder.Factory())
        }
        .memoryCache {
            MemoryCache.Builder(context.applicationContext)
                .maxSizePercent(0.25)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(context.applicationContext.filesDir.resolve("image_cache"))
                .maxSizeBytes(250L * 1024 * 1024)
                .build()
        }
        .build()
}
