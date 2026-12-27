package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppThemeMode

private val SonoraDarkColorScheme = darkColorScheme(
    primary = AcidLime,
    onPrimary = AcidLimeOnPrimary,
    primaryContainer = AcidLimeContainer,
    onPrimaryContainer = AcidLimeOnContainer,
    secondary = LavenderAccent,
    onSecondary = LavenderOnSecondary,
    secondaryContainer = LavenderContainer,
    onSecondaryContainer = LavenderOnContainer,
    tertiary = WarmCream,
    onTertiary = WarmCreamInk,
    tertiaryContainer = WarmCreamContainer,
    onTertiaryContainer = WarmCreamOnContainer,
    background = ObsidianBackground,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = ObsidianSurfaceHighest,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianSurfaceLowest,
    surfaceContainerLow = ObsidianSurfaceLow,
    surfaceContainer = ObsidianSurface,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    surfaceContainerHighest = ObsidianSurfaceHighest,
    outline = OutlineSubtle,
    outlineVariant = TextMuted,
    inverseSurface = WarmCream,
    inverseOnSurface = WarmCreamInk,
    inversePrimary = AcidLimeOnPrimary,
    error = CoralError,
    onError = CoralOnError,
    errorContainer = CoralErrorContainer,
    onErrorContainer = CoralOnErrorContainer
)

private val SonoraLightColorScheme = lightColorScheme(
    primary = LightOlivePrimary,
    onPrimary = Color.White,
    primaryContainer = LightLimeContainer,
    onPrimaryContainer = LightLimeOnContainer,
    secondary = LightVioletSecondary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE2FF),
    onSecondaryContainer = Color(0xFF281249),
    tertiary = WarmCreamInk,
    onTertiary = WarmCream,
    background = LightCreamBackground,
    onBackground = WarmCreamInk,
    surface = LightCreamSurface,
    onSurface = WarmCreamInk,
    surfaceVariant = LightCreamSurfaceHigh,
    onSurfaceVariant = WarmCreamSubtle,
    surfaceContainerLowest = LightCreamSurfaceLow,
    surfaceContainerLow = LightCreamSurface,
    surfaceContainer = LightCreamSurfaceHigh,
    surfaceContainerHigh = LightCreamSurfaceHighest,
    surfaceContainerHighest = Color(0xFFC9C5BA),
    outline = Color(0xFFBEB9AD),
    outlineVariant = Color(0xFFDAD7CE),
    inverseSurface = ObsidianSurface,
    inverseOnSurface = TextPrimary,
    error = LightError,
    onError = Color.White,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer
)

private val SonoraShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun SonoraTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        isDark -> SonoraDarkColorScheme
        else -> SonoraLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = SonoraTypography,
        shapes = SonoraShapes,
        content = content
    )
}
