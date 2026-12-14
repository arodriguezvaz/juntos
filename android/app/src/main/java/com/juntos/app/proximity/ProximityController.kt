package com.juntos.app.proximity

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.juntos.app.data.UserSettings

object ProximityController {

    /**
     * Arranca el Foreground Service BLE solo si está configurado, no pausado,
     * hay hardware BLE y permisos requeridos concedidos.
     * Arranca aunque Bluetooth esté apagado y espera a STATE_ON.
     * Llamar únicamente desde contextos legales (Activity visible o BootReceiver).
     */
    fun startIfEligible(context: Context, settings: UserSettings) {
        if (!settings.isConfigured ||
            settings.locationPaused ||
            !BleConfig.hasBleHardware(context) ||
            !BleConfig.hasRequiredBleServicePermissions(context)
        ) {
            stop(context)
            return
        }

        val intent = Intent(context, BleProximityService::class.java)
        runCatching {
            ContextCompat.startForegroundService(context, intent)
        }
    }

    fun stop(context: Context) {
        runCatching {
            context.stopService(Intent(context, BleProximityService::class.java))
        }
    }
}
