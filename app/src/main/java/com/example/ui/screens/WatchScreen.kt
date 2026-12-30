package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.model.MirrorStatus
import com.example.model.MirrorUiState
import com.example.service.MirrorSessionController
import com.example.ui.components.AsireTopBar
import com.example.ui.components.NavyAtmosphereBackground
import com.example.ui.components.StatusPill
import com.example.ui.components.StopActionButton
import com.example.ui.components.formatSixDigitCode
import com.example.ui.theme.MutedSlate
import com.example.ui.theme.NavyBorder
import com.example.ui.theme.NavyCard
import com.example.ui.theme.NavyDeep
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SkyAccent
import com.example.ui.theme.SoftWhite
import org.webrtc.SurfaceViewRenderer

@Composable
fun WatchScreen(
    uiState: MirrorUiState,
    onNewCode: () -> Unit,
    onStop: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val webRtcManager = remember(context) { MirrorSessionController.getWebRtcManager(context) }

    val showFullScreenVideo = uiState.hasRemoteFrame &&
        (uiState.status == MirrorStatus.CONNECTED || uiState.status == MirrorStatus.CONNECTING)

    var showOverlayControls by remember { mutableStateOf(true) }

    // Retain a single SurfaceViewRenderer while watching so frames never flicker on overlay toggle
    val surfaceRenderer = remember(context) {
        SurfaceViewRenderer(context).apply {
            webRtcManager.initSurfaceRenderer(this) {
                MirrorSessionController.markFirstFrameRendered()
            }
        }
    }

    DisposableEffect(surfaceRenderer) {
        MirrorSessionController.attachViewerRenderer(context, surfaceRenderer)
        onDispose {
            MirrorSessionController.detachViewerRenderer(surfaceRenderer)
            try {
                surfaceRenderer.release()
            } catch (_: Exception) {
            }
        }
    }

    if (showFullScreenVideo) {
        // FULL-SCREEN LIVE VIDEO VIEWER (correct aspect ratio via SCALE_ASPECT_FIT)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { showOverlayControls = !showOverlayControls },
                )
                .testTag("viewer_video_container"),
        ) {
            AndroidView(
                factory = { surfaceRenderer },
                modifier = Modifier.fillMaxSize(),
            )

            AnimatedVisibility(
                visible = showOverlayControls,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Top translucent status bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .background(Color(0x99071526))
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        StatusPill(status = uiState.status)
                        Surface(
                            color = NavyDeep.copy(alpha = 0.8f),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, NavyBorder),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Visibility,
                                    contentDescription = null,
                                    tint = SkyAccent,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "WATCH ONLY",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SoftWhite,
                                )
                            }
                        }
                    }

                    // Bottom Stop bar
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .background(Color(0xAA071526))
                            .navigationBarsPadding()
                            .padding(horizontal = 24.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (uiState.status == MirrorStatus.CONNECTING && uiState.statusDetail.isNotBlank()) {
                            Text(
                                text = uiState.statusDetail,
                                style = MaterialTheme.typography.bodyMedium,
                                color = PureWhite,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(10.dp))
                        }
                        StopActionButton(
                            onClick = onStop,
                            modifier = Modifier.widthIn(max = 420.dp),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Tap video to hide controls",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedSlate,
                        )
                    }
                }
            }
        }
    } else {
        // WAITING / CONNECTING / DISCONNECTED / FAILED VIEW
        NavyAtmosphereBackground {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .widthIn(max = 560.dp)
                    .align(Alignment.TopCenter),
            ) {
                AsireTopBar(
                    title = stringResource(R.string.watch_screen),
                    onBack = onBack,
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Spacer(Modifier.height(12.dp))
                        StatusPill(status = uiState.status)
                        Spacer(Modifier.height(28.dp))

                        if (uiState.status == MirrorStatus.WAITING || uiState.status == MirrorStatus.CONNECTING) {
                            Text(
                                text = stringResource(R.string.your_linking_code),
                                style = MaterialTheme.typography.titleLarge,
                                color = SoftWhite,
                            )
                            Spacer(Modifier.height(14.dp))

                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("viewer_code_card"),
                                shape = RoundedCornerShape(28.dp),
                                color = NavyCard,
                                border = BorderStroke(2.dp, SkyAccent.copy(alpha = 0.7f)),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 32.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    if (uiState.isBusy || uiState.code.isBlank()) {
                                        CircularProgressIndicator(
                                            color = SkyAccent,
                                            strokeWidth = 3.dp,
                                            modifier = Modifier.size(44.dp),
                                        )
                                    } else {
                                        Text(
                                            text = formatSixDigitCode(uiState.code),
                                            style = MaterialTheme.typography.displayLarge.copy(
                                                fontSize = 48.sp,
                                                letterSpacing = 6.sp,
                                            ),
                                            color = PureWhite,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.testTag("viewer_linking_code"),
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(18.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        val code = uiState.code
                                        if (code.length == 6) {
                                            val cm = context.getSystemService(ClipboardManager::class.java)
                                            cm?.setPrimaryClip(ClipData.newPlainText("ASIRE Mirror Code", code))
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.code_copied),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    },
                                    enabled = uiState.code.length == 6,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(52.dp)
                                        .testTag("copy_code_button"),
                                    shape = RoundedCornerShape(16.dp),
                                    border = BorderStroke(1.dp, NavyBorder),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PureWhite),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = stringResource(R.string.cd_copy_code),
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.copy_code))
                                }

                                OutlinedButton(
                                    onClick = onNewCode,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(52.dp)
                                        .testTag("new_code_button"),
                                    shape = RoundedCornerShape(16.dp),
                                    border = BorderStroke(1.dp, NavyBorder),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PureWhite),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.new_code))
                                }
                            }

                            Spacer(Modifier.height(26.dp))

                            Text(
                                text = uiState.statusDetail.ifBlank { uiState.status.label },
                                style = MaterialTheme.typography.titleMedium,
                                color = PureWhite,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.share_code_hint),
                                style = MaterialTheme.typography.bodyLarge,
                                color = SoftWhite,
                                textAlign = TextAlign.Center,
                            )
                        } else {
                            // Disconnected or Failed state
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(24.dp),
                                color = NavyCard,
                                border = BorderStroke(1.dp, NavyBorder),
                            ) {
                                Column(
                                    modifier = Modifier.padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        text = uiState.status.label,
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = PureWhite,
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = uiState.statusDetail.ifBlank { "Session ended." },
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = SoftWhite,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }

                    // Bottom controls
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (uiState.status == MirrorStatus.WAITING || uiState.status == MirrorStatus.CONNECTING) {
                            StopActionButton(onClick = onStop)
                        } else {
                            Button(
                                onClick = onNewCode,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(60.dp)
                                    .testTag("watch_new_code_primary"),
                                shape = RoundedCornerShape(20.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = PureWhite,
                                    contentColor = NavyDeep,
                                ),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.new_code),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            OutlinedButton(
                                onClick = onBack,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                                    .testTag("watch_back_home_button"),
                                shape = RoundedCornerShape(18.dp),
                                border = BorderStroke(1.dp, NavyBorder),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = PureWhite),
                            ) {
                                Text(
                                    text = stringResource(R.string.back_home),
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
