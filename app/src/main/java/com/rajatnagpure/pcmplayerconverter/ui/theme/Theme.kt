package com.rajatnagpure.pcmplayerconverter.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

@Composable
fun PCMPlayerConverterTheme(
    neuThemeConfig: NeuThemeConfig = CyberpunkTheme,
    content: @Composable () -> Unit
) {
    val colorScheme = if (neuThemeConfig.isDark) {
        darkColorScheme(
            primary = neuThemeConfig.primary,
            secondary = neuThemeConfig.primary,
            tertiary = neuThemeConfig.primary,
            background = neuThemeConfig.background,
            surface = neuThemeConfig.background,
            onPrimary = Color.White,
            onSecondary = Color.White,
            onTertiary = Color.White,
            onBackground = neuThemeConfig.onSurface,
            onSurface = neuThemeConfig.onSurface,
        )
    } else {
        lightColorScheme(
            primary = neuThemeConfig.primary,
            secondary = neuThemeConfig.primary,
            tertiary = neuThemeConfig.primary,
            background = neuThemeConfig.background,
            surface = neuThemeConfig.background,
            onPrimary = Color.White,
            onSecondary = Color.White,
            onTertiary = Color.White,
            onBackground = neuThemeConfig.onSurface,
            onSurface = neuThemeConfig.onSurface,
        )
    }

    CompositionLocalProvider(LocalNeuTheme provides neuThemeConfig) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
