package com.juntos.app

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.juntos.app.proximity.ProximityController
import com.juntos.app.ui.JuntosApp
import com.juntos.app.ui.theme.JuntosTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val deepLinkEncounterId = MutableStateFlow<Long?>(null)
    private val sharedImageUris = MutableStateFlow<List<Uri>>(emptyList())
    private val openActivityFlow = MutableStateFlow(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        val container = (application as JuntosApplication).container
        setContent {
            val pendingEncounterId by deepLinkEncounterId.collectAsState()
            val pendingSharedUris by sharedImageUris.collectAsState()
            val pendingOpenActivity by openActivityFlow.collectAsState()
            val settings by container.settingsStore.settingsFlow.collectAsState(initial = null)
            val isDark = settings?.darkMode ?: isSystemInDarkTheme()

            LaunchedEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                )
            }

            JuntosTheme(darkTheme = isDark) {
                JuntosApp(
                    container = container,
                    deepLinkEncounterId = pendingEncounterId,
                    onConsumeDeepLinkEncounter = { deepLinkEncounterId.value = null },
                    sharedImageUris = pendingSharedUris,
                    onConsumeSharedImages = { sharedImageUris.value = emptyList() },
                    openActivity = pendingOpenActivity,
                    onConsumeOpenActivity = { openActivityFlow.value = false },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val container = (application as JuntosApplication).container
        lifecycleScope.launch {
            val settings = container.settingsStore.getCurrent()
            ProximityController.startIfEligible(this@MainActivity, settings)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        // FCM entrega data extras como String cuando la app estaba en segundo plano/cerrada
        val strId = intent?.getStringExtra(EXTRA_ENCOUNTER_ID)?.toLongOrNull()
        val longId = intent?.getLongExtra(EXTRA_ENCOUNTER_ID, -1L) ?: -1L
        val id = strId ?: longId
        if (id > 0L) {
            deepLinkEncounterId.value = id
            intent?.removeExtra(EXTRA_ENCOUNTER_ID)
        }
        if (intent?.getBooleanExtra(EXTRA_OPEN_ACTIVITY, false) == true) {
            openActivityFlow.value = true
            intent.removeExtra(EXTRA_OPEN_ACTIVITY)
        }

        when (intent?.action) {
            Intent.ACTION_SEND -> {
                val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                if (uri != null) {
                    sharedImageUris.value = listOf(uri)
                    intent.removeExtra(Intent.EXTRA_STREAM)
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                if (!uris.isNullOrEmpty()) {
                    sharedImageUris.value = uris
                    intent.removeExtra(Intent.EXTRA_STREAM)
                }
            }
        }
    }

    companion object {
        const val EXTRA_ENCOUNTER_ID = "encounter_id"
        const val EXTRA_OPEN_ACTIVITY = "open_activity"
    }
}
