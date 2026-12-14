package com.juntos.app.location

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.juntos.app.data.UserSettings
import java.util.concurrent.TimeUnit

object LocationScheduler {
    private const val WORK_NAME = "juntos_location_ping"

    fun sync(context: Context, settings: UserSettings) {
        val wm = WorkManager.getInstance(context)
        if (!settings.isConfigured || settings.locationPaused) {
            wm.cancelUniqueWork(WORK_NAME)
            return
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<LocationPingWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()

        wm.enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }
}
