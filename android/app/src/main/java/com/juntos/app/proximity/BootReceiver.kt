package com.juntos.app.proximity

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.juntos.app.JuntosApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val pendingResult = goAsync()
        val app = context.applicationContext as? JuntosApplication
        if (app == null) {
            pendingResult.finish()
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = app.container.settingsStore.getCurrent()
                ProximityController.startIfEligible(context, settings)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
