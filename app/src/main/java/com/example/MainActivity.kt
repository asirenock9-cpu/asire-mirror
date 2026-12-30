package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.AppScreen
import com.example.model.MirrorRole
import com.example.model.MirrorStatus
import com.example.service.MirrorSessionController
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.SetupGuideScreen
import com.example.ui.screens.ShareScreen
import com.example.ui.screens.WatchScreen
import com.example.ui.theme.AsireMirrorTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        MirrorSessionController.ensureInitialized(applicationContext)

        setContent {
            AsireMirrorTheme {
                AsireMirrorContent()
            }
        }
    }
}

@Composable
private fun AsireMirrorContent() {
    val context = LocalContext.current
    val uiState by MirrorSessionController.uiState.collectAsStateWithLifecycle()
    var screen by remember { mutableStateOf(AppScreen.HOME) }

    val databaseId = remember(context) {
        try {
            context.getString(R.string.firestore_database_id)
        } catch (_: Exception) {
            ""
        }
    }

    // If user returns from the ongoing sharing notification, jump straight back to ShareScreen
    LaunchedEffect(uiState.role, uiState.status) {
        val activeSharing = uiState.role == MirrorRole.SHARER && (
            uiState.status == MirrorStatus.CONNECTING || uiState.status == MirrorStatus.CONNECTED
            )
        if (activeSharing && screen == AppScreen.HOME) {
            screen = AppScreen.SHARE
        }
    }

    when (screen) {
        AppScreen.HOME -> {
            HomeScreen(
                turnConfigured = uiState.turnConfigured,
                onShareScreen = {
                    if (uiState.role != MirrorRole.SHARER ||
                        uiState.status == MirrorStatus.DISCONNECTED ||
                        uiState.status == MirrorStatus.FAILED
                    ) {
                        MirrorSessionController.resetToIdle()
                    }
                    screen = AppScreen.SHARE
                },
                onWatchScreen = {
                    screen = AppScreen.WATCH
                    MirrorSessionController.startWatching(context)
                },
                onOpenSetupGuide = { screen = AppScreen.SETUP_GUIDE },
            )
        }

        AppScreen.SHARE -> {
            val handleBack: () -> Unit = {
                if (uiState.role == MirrorRole.SHARER &&
                    (uiState.status == MirrorStatus.CONNECTED || uiState.status == MirrorStatus.CONNECTING)
                ) {
                    MirrorSessionController.stopSession("Stopped by sharer")
                }
                MirrorSessionController.resetToIdle()
                screen = AppScreen.HOME
            }
            BackHandler(onBack = handleBack)
            ShareScreen(
                uiState = uiState,
                onStop = {
                    MirrorSessionController.stopSession("Stopped by sharer")
                },
                onBack = handleBack,
                onResetError = {
                    MirrorSessionController.resetToIdle()
                },
            )
        }

        AppScreen.WATCH -> {
            val handleBack: () -> Unit = {
                MirrorSessionController.stopSession("Stopped by viewer")
                MirrorSessionController.resetToIdle()
                screen = AppScreen.HOME
            }
            BackHandler(onBack = handleBack)
            WatchScreen(
                uiState = uiState,
                onNewCode = {
                    MirrorSessionController.stopSession("Generated new code")
                    MirrorSessionController.startWatching(context)
                },
                onStop = {
                    MirrorSessionController.stopSession("Stopped by viewer")
                },
                onBack = handleBack,
            )
        }

        AppScreen.SETUP_GUIDE -> {
            BackHandler { screen = AppScreen.HOME }
            SetupGuideScreen(
                turnConfigured = uiState.turnConfigured,
                databaseId = databaseId,
                onBack = { screen = AppScreen.HOME },
            )
        }
    }
}
