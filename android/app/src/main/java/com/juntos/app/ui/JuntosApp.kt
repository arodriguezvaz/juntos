package com.juntos.app.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.juntos.app.data.AppContainer
import com.juntos.app.data.UserSettings
import com.juntos.app.ui.album.AlbumScreen
import com.juntos.app.ui.album.AlbumViewModel
import com.juntos.app.ui.settings.SettingsScreen
import com.juntos.app.ui.settings.SettingsViewModel
import com.juntos.app.ui.setup.SetupScreen

@Composable
fun JuntosApp(
    container: AppContainer,
    deepLinkEncounterId: Long? = null,
    onConsumeDeepLinkEncounter: () -> Unit = {},
    sharedImageUris: List<Uri> = emptyList(),
    onConsumeSharedImages: () -> Unit = {},
    openActivity: Boolean = false,
    onConsumeOpenActivity: () -> Unit = {},
) {
    val settings by container.settingsStore.settingsFlow.collectAsState(initial = null)
    val currentSettings: UserSettings = settings ?: return

    val navController = rememberNavController()
    var pendingEncounterId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(deepLinkEncounterId) {
        if (deepLinkEncounterId != null) {
            pendingEncounterId = deepLinkEncounterId
            onConsumeDeepLinkEncounter()
        }
    }

    val startDestination = if (currentSettings.isConfigured) "album" else "setup"

    NavHost(navController = navController, startDestination = startDestination) {
        composable("setup") {
            SetupScreen(
                repository = container.repository,
                onConnected = {
                    navController.navigate("album") {
                        popUpTo("setup") { inclusive = true }
                    }
                },
                initialServerUrl = currentSettings.serverUrl,
            )
        }
        composable("album") {
            val vm: AlbumViewModel = viewModel(
                factory = AlbumViewModel.Factory(container.repository, container.settingsStore),
            )
            AlbumScreen(
                viewModel = vm,
                imageLoader = container.imageLoader,
                okHttpClient = container.okHttpClient,
                pendingEncounterId = pendingEncounterId,
                onClearPendingEncounter = { pendingEncounterId = null },
                sharedImageUris = sharedImageUris,
                onConsumeSharedImages = onConsumeSharedImages,
                openActivity = openActivity,
                onConsumeOpenActivity = onConsumeOpenActivity,
                onOpenSettings = { navController.navigate("settings") },
            )
        }
        composable("settings") {
            val vm: SettingsViewModel = viewModel(
                factory = SettingsViewModel.Factory(container.repository, container.settingsStore),
            )
            SettingsScreen(
                viewModel = vm,
                onBack = { navController.popBackStack() },
                onManualEncounterCreated = { encounterId ->
                    pendingEncounterId = encounterId
                    navController.popBackStack()
                },
                onLoggedOut = {
                    navController.navigate("setup") {
                        popUpTo(0) { inclusive = true }
                    }
                },
            )
        }
    }
}
