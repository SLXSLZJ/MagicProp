package com.magicprop.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val LightColorScheme = lightColorScheme(
    primary = MorningPrimary,
    onPrimary = MorningOnPrimary,
    primaryContainer = MorningPrimaryContainer,
    onPrimaryContainer = MorningOnPrimaryContainer,
    secondary = MorningSecondary,
    onSecondary = MorningOnSecondary,
    secondaryContainer = MorningSecondaryContainer,
    onSecondaryContainer = MorningOnSecondaryContainer,
    tertiary = MorningTertiary,
    onTertiary = MorningOnTertiary,
    tertiaryContainer = MorningTertiaryContainer,
    onTertiaryContainer = MorningOnTertiaryContainer,
    error = MorningError,
    onError = MorningOnError,
    errorContainer = MorningErrorContainer,
    onErrorContainer = MorningOnErrorContainer,
    background = MorningBackground,
    onBackground = MorningOnBackground,
    surface = MorningSurface,
    onSurface = MorningOnSurface,
    surfaceVariant = MorningSurfaceVariant,
    onSurfaceVariant = MorningOnSurfaceVariant,
    outline = MorningOutline,
    outlineVariant = MorningOutlineVariant,
    surfaceContainer = MorningSurfaceContainer,
)

private val DarkColorScheme = darkColorScheme(
    primary = QuietPrimary,
    onPrimary = QuietOnPrimary,
    primaryContainer = QuietPrimaryContainer,
    onPrimaryContainer = QuietOnPrimaryContainer,
    secondary = QuietSecondary,
    onSecondary = QuietOnSecondary,
    secondaryContainer = QuietSecondaryContainer,
    onSecondaryContainer = QuietOnSecondaryContainer,
    tertiary = QuietTertiary,
    onTertiary = QuietOnTertiary,
    tertiaryContainer = QuietTertiaryContainer,
    onTertiaryContainer = QuietOnTertiaryContainer,
    error = QuietError,
    onError = QuietOnError,
    errorContainer = QuietErrorContainer,
    onErrorContainer = QuietOnErrorContainer,
    background = QuietBackground,
    onBackground = QuietOnBackground,
    surface = QuietSurface,
    onSurface = QuietOnSurface,
    surfaceVariant = QuietSurfaceVariant,
    onSurfaceVariant = QuietOnSurfaceVariant,
    outline = QuietOutline,
    outlineVariant = QuietOutlineVariant,
    surfaceContainer = QuietSurfaceContainer,
)

enum class ThemeMode { SYSTEM, LIGHT, DARK }

@Composable
fun MagicPropTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = colorScheme.background.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
