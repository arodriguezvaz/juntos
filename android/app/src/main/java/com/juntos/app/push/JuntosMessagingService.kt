package com.juntos.app.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.juntos.app.JuntosApplication
import com.juntos.app.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class JuntosMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val container = (applicationContext as JuntosApplication).container
        CoroutineScope(Dispatchers.IO).launch {
            if (container.settingsStore.getCurrent().isConfigured) {
                runCatching { container.repository.registerDeviceToken(token) }
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val type = message.data["type"]
        val encounterId = if (type == "reunion") message.data["encounter_id"]?.toLongOrNull() else null
        val kind = message.data["kind"]
        val notificationId = when (type) {
            "activity" -> when (kind) {
                "photo" -> 2001
                "comment" -> 2002
                "reaction" -> 2003
                else -> 2000
            }
            else -> encounterId?.toInt() ?: 1001
        }
        val title = message.notification?.title ?: "Juntos"
        val body = message.notification?.body
            ?: "Parece que lleváis un rato juntos. ¿Inmortalizamos el momento?"

        if (type == "activity") {
            ActivityEvents.refresh.tryEmit(Unit)
        }

        showReunionNotification(title, body, encounterId, notificationId, openActivity = (type == "activity"))
    }

    private fun showReunionNotification(
        title: String,
        body: String,
        encounterId: Long?,
        notificationId: Int,
        openActivity: Boolean = false,
    ) {
        ensureChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (encounterId != null) {
                putExtra(MainActivity.EXTRA_ENCOUNTER_ID, encounterId)
            }
            if (openActivity) {
                putExtra(MainActivity.EXTRA_OPEN_ACTIVITY, true)
            }
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        NotificationManagerCompat.from(this).notify(notificationId, notification)
    }

    private fun ensureChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Reencuentros",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Avisos cuando lleváis un rato juntos"
            }
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "juntos_reunions"
    }
}
