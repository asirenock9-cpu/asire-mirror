package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.AsireTopBar
import com.example.ui.components.NavyAtmosphereBackground
import com.example.ui.theme.NavyBorder
import com.example.ui.theme.NavyCard
import com.example.ui.theme.NavyDeep
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SkyAccent
import com.example.ui.theme.SoftWhite
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusWaiting

@Composable
fun SetupGuideScreen(
    turnConfigured: Boolean,
    databaseId: String,
    onBack: () -> Unit,
) {
    NavyAtmosphereBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .widthIn(max = 600.dp)
                .align(Alignment.TopCenter),
        ) {
            AsireTopBar(
                title = stringResource(R.string.setup_guide),
                onBack = onBack,
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                GuideStatusCard(
                    title = "Firebase Firestore Signaling",
                    isReady = databaseId.isNotBlank(),
                    description = if (databaseId.isNotBlank()) {
                        "Connected to database:\n$databaseId"
                    } else {
                        "Missing firebase_applet_config.xml. Follow the Firebase steps in build notes."
                    },
                )

                GuideStatusCard(
                    title = if (turnConfigured) "TURN: Configured" else "TURN: Not configured",
                    isReady = turnConfigured,
                    description = if (turnConfigured) {
                        "TURN url, username, and credential are set in TurnConfig.kt and active for WebRTC."
                    } else {
                        "No real TURN credentials found in TurnConfig.kt. Public Google STUN is active for Wi-Fi, while 4G/5G mobile networks may need TURN."
                    },
                )

                GuideStatusCard(
                    title = "Anonymous Auth (Enable in Console)",
                    isReady = false,
                    description = "To link phones with no login screen, open Firebase Console (project gen-lang-client-0524170962) → Authentication → Sign-in method → enable Anonymous. This AI Studio backend does not auto-provision Anonymous Auth.",
                )

                GuideStepCard(
                    stepTitle = "1. Get real TURN credentials",
                    body = "Create an account on Metered.ca (Open Relay), Twilio, or Cloudflare Calls and copy your real TURN url, username, and credential.",
                )

                GuideStepCard(
                    stepTitle = "2. Paste them into TurnConfig.kt",
                    body = "Open:\napp/src/main/java/com/example/webrtc/TurnConfig.kt\n\nFill in TURN_URLS, TURN_USERNAME, and TURN_CREDENTIAL with your real values.",
                )

                GuideStepCard(
                    stepTitle = "3. Rebuild on both phones",
                    body = "Install the same updated ASIRE Mirror APK on both Android phones. Tap Watch Screen on one phone, and enter its 6-digit code in Share My Screen on the other.",
                )

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = NavyCard,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, NavyBorder),
                ) {
                    Text(
                        text = "Tip: If Android asks to capture the whole screen vs a single app, choose Entire Screen to mirror everything live.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = SoftWhite,
                        modifier = Modifier.padding(18.dp),
                    )
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun GuideStatusCard(
    title: String,
    isReady: Boolean,
    description: String,
) {
    val accent = if (isReady) StatusConnected else StatusWaiting
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavyCard,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.5.dp, accent.copy(alpha = 0.55f)),
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = if (isReady) Icons.Filled.CheckCircle else Icons.Filled.Info,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(26.dp),
            )
            Spacer(Modifier.width(14.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = PureWhite,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SoftWhite,
                )
            }
        }
    }
}

@Composable
private fun GuideStepCard(
    stepTitle: String,
    body: String,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = NavyDeep.copy(alpha = 0.7f),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, NavyBorder),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = stepTitle,
                style = MaterialTheme.typography.titleMedium,
                color = SkyAccent,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = SoftWhite,
            )
        }
    }
}
