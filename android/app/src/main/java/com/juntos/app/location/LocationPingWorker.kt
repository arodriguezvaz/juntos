package com.juntos.app.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.juntos.app.JuntosApplication
import kotlinx.coroutines.tasks.await
import java.time.Instant

class LocationPingWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    @SuppressLint("MissingPermission")
    override suspend fun doWork(): Result {
        val container = (applicationContext as JuntosApplication).container
        val settings = container.settingsStore.getCurrent()
        if (!settings.isConfigured || settings.locationPaused) {
            return Result.success()
        }

        val hasFine = ContextCompat.checkSelfPermission(
            applicationContext,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            applicationContext,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) {
            return Result.success()
        }

        val fusedClient = LocationServices.getFusedLocationProviderClient(applicationContext)
        val cts = CancellationTokenSource()
        val location = try {
            fusedClient.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token).await()
                ?: fusedClient.lastLocation.await()
        } catch (_: Exception) {
            null
        } ?: return Result.success()

        return try {
            val timestamp = Instant.ofEpochMilli(location.time).toString()
            container.repository.sendPing(
                lat = location.latitude,
                lon = location.longitude,
                accuracy = location.accuracy,
                timestampIso = timestamp,
            )
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
