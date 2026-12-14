package com.juntos.app.push

import com.google.firebase.messaging.FirebaseMessaging
import com.juntos.app.data.JuntosRepository
import kotlinx.coroutines.tasks.await

object FcmRegistrar {
    suspend fun syncTokenIfAvailable(repository: JuntosRepository) {
        runCatching {
            val token = FirebaseMessaging.getInstance().token.await()
            if (token.isNotBlank()) {
                repository.registerDeviceToken(token)
            }
        }
    }
}
