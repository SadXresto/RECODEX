package com.recodex.studio.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

private val RecodexColors = darkColorScheme(
    primary = ElectricBlue,
    onPrimary = Color.White,
    primaryContainer = ElectricBlueSoft,
    onPrimaryContainer = Color(0xFFD6E4FF),
    secondary = Cyan,
    onSecondary = Color(0xFF04222A),
    secondaryContainer = CyanSoft,
    onSecondaryContainer = Color(0xFFC7F7FF),
    tertiary = Cyan,
    onTertiary = Color(0xFF04222A),
    background = Graphite,
    onBackground = TextPrimary,
    surface = Navy,
    onSurface = TextPrimary,
    surfaceVariant = NavyElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainer = NavyCard,
    surfaceContainerHigh = NavyElevated,
    surfaceContainerHighest = Color(0xFF1D304D),
    surfaceContainerLow = GraphiteVariant,
    surfaceContainerLowest = Graphite,
    outline = OutlineNavy,
    outlineVariant = Color(0xFF1C2A3F),
    error = ErrorRed,
    onError = Color(0xFF2D0A0A),
    errorContainer = Color(0xFF4A1515),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = TextPrimary,
    inverseOnSurface = Navy,
)

/** Code text style helper: JetBrains Mono, tuned for dense source and hex views. */
val CodeTextStyle = TextStyle(
    fontFamily = JetBrainsMono,
    fontSize = 12.5.sp,
    lineHeight = 19.sp,
    color = TextPrimary,
)

@Composable
fun RecodexTheme(content: @Composable () -> Unit) {
    // RECODEX uses its dark studio theme at all times.
    @Suppress("UNUSED_VARIABLE") val dark = isSystemInDarkTheme()
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = Color.Transparent.toArgb()
            window.navigationBarColor = Color.Transparent.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = false
        }
    }
    MaterialTheme(
        colorScheme = RecodexColors,
        typography = RecodexTypography,
        content = content,
    )
}
