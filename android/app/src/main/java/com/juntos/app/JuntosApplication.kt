package com.juntos.app

import android.app.Application
import com.juntos.app.data.AppContainer
import com.juntos.app.location.LocationScheduler
import com.juntos.app.proximity.ProximityController
import com.juntos.app.push.FcmRegistrar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class JuntosApplication : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        appScope.launch {
            container.settingsStore.settingsFlow.collect { settings ->
                LocationScheduler.sync(this@JuntosApplication, settings)
                if (!settings.isConfigured || settings.locationPaused) {
                    ProximityController.stop(this@JuntosApplication)
                }
                if (settings.isConfigured) {
                    FcmRegistrar.syncTokenIfAvailable(container.repository)
                }
            }
        }
    }
}
