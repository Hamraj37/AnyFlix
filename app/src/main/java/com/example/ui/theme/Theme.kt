package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = CinematicRed,
    onPrimary = Color.White,
    secondary = ObsidianCard,
    onSecondary = TextPrimary,
    background = ObsidianDark,
    onBackground = TextPrimary,
    surface = ObsidianCard,
    onSurface = TextPrimary,
    tertiary = AccentAmber,
    surfaceVariant = Color(0xFF1F2235),
    onSurfaceVariant = TextSecondary
)

private val LightColorScheme = lightColorScheme(
    primary = CinematicRed,
    onPrimary = Color.White,
    secondary = ObsidianCard,
    onSecondary = TextPrimary,
    background = ObsidianDark,
    onBackground = TextPrimary,
    surface = ObsidianCard,
    onSurface = TextPrimary,
    tertiary = AccentAmber,
    surfaceVariant = Color(0xFF1F2235),
    onSurfaceVariant = TextSecondary
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true, // Enable dynamic (Monet) colors by default on Android 12+
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
