package com.primadex.drawingandstory.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = AccentBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF16305C),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = AccentCyan,
    onSecondary = Color(0xFF04222B),
    secondaryContainer = Color(0xFF0D3A46),
    onSecondaryContainer = Color(0xFFCFFAFE),
    tertiary = AccentViolet,
    onTertiary = Color.White,
    background = DeepNavy,
    onBackground = TextPrimary,
    surface = PanelBackground,
    onSurface = TextPrimary,
    surfaceVariant = Charcoal,
    onSurfaceVariant = TextSecondary,
    outline = BorderColor,
    outlineVariant = BorderColor,
    error = ErrorRed,
    onError = Color(0xFF450A0A)
)

private val LightColorScheme = lightColorScheme(
    primary = AccentBlue,
    onPrimary = Color.White,
    secondary = AccentSkyBlue,
    tertiary = AccentEmerald,
    background = WarmWhite,
    onBackground = DeepNavy,
    surface = OffWhite,
    onSurface = DeepNavy,
    surfaceVariant = OffWhite,
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1)
)

@Composable
fun DrawingAndStoryTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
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
