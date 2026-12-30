package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.NavyAtmosphereBackground
import com.example.ui.theme.MutedSlate
import com.example.ui.theme.NavyBorder
import com.example.ui.theme.NavyCard
import com.example.ui.theme.NavyCardElevated
import com.example.ui.theme.NavyDeep
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SkyAccent
import com.example.ui.theme.SoftWhite
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusWaiting

@Composable
fun HomeScreen(
    turnConfigured: Boolean,
    onShareScreen: () -> Unit,
    onWatchScreen: () -> Unit,
    onOpenSetupGuide: () -> Unit,
) {
    NavyAtmosphereBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .widthIn(max = 560.dp)
                .align(Alignment.TopCenter),
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    painter = painterResource(R.drawable.asire_mirror_icon_clean),
                    contentDescription = stringResource(R.string.cd_app_logo),
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp)),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    color = PureWhite,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onOpenSetupGuide,
                    modifier = Modifier.testTag("setup_guide_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = stringResource(R.string.cd_setup_guide),
                        tint = SoftWhite,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            Spacer(Modifier.height(36.dp))

            Text(
                text = "Mirror phones\nanywhere",
                style = MaterialTheme.typography.headlineLarge,
                color = PureWhite,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.tagline),
                style = MaterialTheme.typography.bodyLarge,
                color = SoftWhite,
            )

            Spacer(Modifier.height(36.dp))

            // Primary big button 1: Share My Screen
            BigHomeActionCard(
                title = stringResource(R.string.share_my_screen),
                subtitle = stringResource(R.string.share_subtitle),
                icon = Icons.Filled.Cast,
                containerColor = PureWhite,
                contentColor = NavyDeep,
                subtitleColor = NavyCardElevated,
                iconContainerColor = NavyDeep.copy(alpha = 0.08f),
                border = null,
                onClick = onShareScreen,
                testTag = "share_screen_button",
            )

            Spacer(Modifier.height(20.dp))

            // Primary big button 2: Watch Screen
            BigHomeActionCard(
                title = stringResource(R.string.watch_screen),
                subtitle = stringResource(R.string.watch_subtitle),
                icon = Icons.Filled.Smartphone,
                containerColor = NavyCard,
                contentColor = PureWhite,
                subtitleColor = SoftWhite,
                iconContainerColor = SkyAccent.copy(alpha = 0.16f),
                iconTint = SkyAccent,
                border = BorderStroke(1.5.dp, NavyBorder),
                onClick = onWatchScreen,
                testTag = "watch_screen_button",
            )

            Spacer(Modifier.weight(1f))

            // Subtle connection readiness pill
            Surface(
                onClick = onOpenSetupGuide,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("turn_status_chip"),
                color = NavyCard.copy(alpha = 0.7f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, NavyBorder.copy(alpha = 0.6f)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(
                                if (turnConfigured) StatusConnected else StatusWaiting,
                                CircleShape,
                            )
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = if (turnConfigured) {
                            "TURN: Configured • Ready for mobile networks"
                        } else {
                            "TURN: Not configured • Tap Setup Guide"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = SoftWhite,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = stringResource(R.string.watch_only_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MutedSlate,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 8.dp),
            )
        }
    }
}

@Composable
private fun BigHomeActionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
    subtitleColor: Color,
    iconContainerColor: Color,
    iconTint: Color = contentColor,
    border: BorderStroke?,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(142.dp)
            .testTag(testTag),
        shape = RoundedCornerShape(28.dp),
        color = containerColor,
        border = border,
        tonalElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .background(iconContainerColor, RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(34.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = subtitleColor,
                )
            }
        }
    }
}
