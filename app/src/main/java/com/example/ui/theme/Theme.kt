package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val AsireColorScheme = darkColorScheme(
    primary = PureWhite,
    onPrimary = NavyDeep,
    primaryContainer = NavyCardElevated,
    onPrimaryContainer = PureWhite,
    secondary = SkyAccent,
    onSecondary = NavyDeep,
    secondaryContainer = NavyCard,
    onSecondaryContainer = SoftWhite,
    tertiary = StatusConnected,
    onTertiary = NavyDeep,
    background = NavyDeep,
    onBackground = PureWhite,
    surface = NavySurface,
    onSurface = PureWhite,
    surfaceVariant = NavyCard,
    onSurfaceVariant = SoftWhite,
    outline = NavyBorder,
    outlineVariant = NavyCardElevated,
    error = StatusFailed,
    onError = NavyDeep,
    errorContainer = DangerSurface,
    onErrorContainer = PureWhite,
)

private val AsireShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
)

@Composable
fun AsireMirrorTheme(
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
    }

    MaterialTheme(
        colorScheme = AsireColorScheme,
        typography = AsireTypography,
        shapes = AsireShapes,
        content = content,
    )
}
