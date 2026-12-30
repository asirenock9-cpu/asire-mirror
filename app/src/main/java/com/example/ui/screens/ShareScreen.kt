package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.model.MirrorRole
import com.example.model.MirrorStatus
import com.example.model.MirrorUiState
import com.example.service.ScreenMirrorForegroundService
import com.example.ui.components.AsireTopBar
import com.example.ui.components.NavyAtmosphereBackground
import com.example.ui.components.StatusPill
import com.example.ui.components.StopActionButton
import com.example.ui.components.formatSixDigitCode
import com.example.ui.theme.DangerBorder
import com.example.ui.theme.DangerSurface
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.MutedSlate
import com.example.ui.theme.NavyBorder
import com.example.ui.theme.NavyCard
import com.example.ui.theme.NavyDeep
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SkyAccent
import com.example.ui.theme.SoftWhite
import com.example.ui.theme.StatusConnected

@Composable
fun ShareScreen(
    uiState: MirrorUiState,
    onStop: () -> Unit,
    onBack: () -> Unit,
    onResetError: () -> Unit,
) {
    val context = LocalContext.current
    var codeInput by rememberSaveable { mutableStateOf(uiState.code.filter { it.isDigit() }.take(6)) }
    var localError by remember { mutableStateOf<String?>(null) }
    var pendingCaptureCode by rememberSaveable { mutableStateOf("") }

    val mediaProjectionManager = remember(context) {
        context.getSystemService(MediaProjectionManager::class.java)
    }

    val captureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val codeToUse = pendingCaptureCode
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null && codeToUse.length == 6) {
            localError = null
            ScreenMirrorForegroundService.start(
                context = context,
                code = codeToUse,
                projectionData = data,
            )
        } else {
            localError = context.getString(R.string.permission_denied_capture)
        }
    }

    val launchCapturePrompt = {
        val clean = codeInput.filter { it.isDigit() }
        if (clean.length != 6) {
            localError = "Enter all 6 digits from the viewer phone."
        } else {
            val intent = mediaProjectionManager?.createScreenCaptureIntent()
            if (intent == null) {
                localError = "This device does not support screen capture."
            } else {
                pendingCaptureCode = clean
                localError = null
                onResetError()
                captureLauncher.launch(intent)
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        // Proceed with MediaProjection prompt whether notification permission is granted or denied
        launchCapturePrompt()
    }

    val onConnectTapped = {
        val clean = codeInput.filter { it.isDigit() }
        if (clean.length != 6) {
            localError = "Enter all 6 digits from the viewer phone."
        } else if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            launchCapturePrompt()
        }
    }

    val isSharerActive = uiState.role == MirrorRole.SHARER && (
        uiState.status == MirrorStatus.WAITING ||
            uiState.status == MirrorStatus.CONNECTING ||
            uiState.status == MirrorStatus.CONNECTED
        )

    val isSharerFinished = uiState.role == MirrorRole.SHARER && (
        uiState.status == MirrorStatus.DISCONNECTED ||
            uiState.status == MirrorStatus.FAILED
        )

    NavyAtmosphereBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .widthIn(max = 560.dp)
                .align(Alignment.TopCenter),
        ) {
            AsireTopBar(
                title = stringResource(R.string.share_my_screen),
                onBack = onBack,
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (!isSharerActive && !isSharerFinished) {
                    Spacer(Modifier.height(20.dp))

                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .background(SkyAccent.copy(alpha = 0.14f), RoundedCornerShape(22.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Cast,
                            contentDescription = null,
                            tint = SkyAccent,
                            modifier = Modifier.size(40.dp),
                        )
                    }

                    Spacer(Modifier.height(24.dp))

                    Text(
                        text = stringResource(R.string.enter_code_label),
                        style = MaterialTheme.typography.headlineMedium,
                        color = PureWhite,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Open ASIRE Mirror on the other phone, tap Watch Screen, and type its 6-digit code here.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = SoftWhite,
                        textAlign = TextAlign.Center,
                    )

                    Spacer(Modifier.height(32.dp))

                    SixDigitCodeInput(
                        code = codeInput,
                        onCodeChange = { next ->
                            codeInput = next.filter { it.isDigit() }.take(6)
                            localError = null
                        },
                    )

                    Spacer(Modifier.height(20.dp))

                    if (localError != null) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = DangerSurface,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, DangerBorder),
                        ) {
                            Text(
                                text = localError.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = PureWhite,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                    }

                    Spacer(Modifier.height(12.dp))

                    Button(
                        onClick = onConnectTapped,
                        enabled = codeInput.length == 6,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .testTag("connect_share_button"),
                        shape = RoundedCornerShape(20.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = PureWhite,
                            contentColor = NavyDeep,
                            disabledContainerColor = NavyCard,
                            disabledContentColor = MutedSlate,
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.connect),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    Text(
                        text = "Android will ask permission to share your screen. Choose Entire Screen to mirror everything live.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedSlate,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    Spacer(Modifier.height(24.dp))

                    StatusPill(status = uiState.status)

                    Spacer(Modifier.height(28.dp))

                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .background(
                                color = if (uiState.status == MirrorStatus.CONNECTED) {
                                    StatusConnected.copy(alpha = 0.16f)
                                } else {
                                    NavyCard
                                },
                                shape = RoundedCornerShape(28.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (uiState.status == MirrorStatus.CONNECTED) {
                                Icons.Filled.CastConnected
                            } else {
                                Icons.Filled.Cast
                            },
                            contentDescription = null,
                            tint = if (uiState.status == MirrorStatus.CONNECTED) StatusConnected else SkyAccent,
                            modifier = Modifier.size(48.dp),
                        )
                    }

                    Spacer(Modifier.height(24.dp))

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = NavyCard,
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.5.dp, NavyBorder),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "LINKING CODE",
                                style = MaterialTheme.typography.labelMedium,
                                color = MutedSlate,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = formatSixDigitCode(uiState.code.ifBlank { codeInput }),
                                style = MaterialTheme.typography.displayLarge.copy(fontSize = 40.sp),
                                color = PureWhite,
                            )
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    Text(
                        text = uiState.statusDetail.ifBlank { uiState.status.label },
                        style = MaterialTheme.typography.titleMedium,
                        color = PureWhite,
                        textAlign = TextAlign.Center,
                    )

                    if (uiState.status == MirrorStatus.CONNECTED) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "You can leave ASIRE Mirror and open other apps. Screen sharing keeps running with a notification.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = SoftWhite,
                            textAlign = TextAlign.Center,
                        )
                    }

                    Spacer(Modifier.height(36.dp))

                    if (isSharerActive) {
                        StopActionButton(onClick = onStop)
                    } else {
                        Button(
                            onClick = {
                                onResetError()
                                localError = null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(60.dp)
                                .testTag("share_try_again_button"),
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
                                text = stringResource(R.string.retry),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = onBack,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("share_back_home_button"),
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

@Composable
private fun SixDigitCodeInput(
    code: String,
    onCodeChange: (String) -> Unit,
) {
    BasicTextField(
        value = code,
        onValueChange = onCodeChange,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        singleLine = true,
        cursorBrush = SolidColor(SkyAccent),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("code_input_field"),
        decorationBox = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(6) { index ->
                    val char = code.getOrNull(index)?.toString().orEmpty()
                    val isFocused = index == code.length
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(74.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = if (char.isNotEmpty()) NavyCard else NavyDeep.copy(alpha = 0.75f),
                        border = BorderStroke(
                            width = if (isFocused) 2.dp else 1.5.dp,
                            color = when {
                                isFocused -> SkyAccent
                                char.isNotEmpty() -> PureWhite.copy(alpha = 0.7f)
                                else -> NavyBorder
                            },
                        ),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = char,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 32.sp,
                                fontWeight = FontWeight.Bold,
                                color = PureWhite,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                    if (index == 2) {
                        Spacer(Modifier.width(6.dp))
                    }
                }
            }
        },
    )
}
