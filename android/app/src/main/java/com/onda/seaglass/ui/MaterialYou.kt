package com.onda.seaglass.ui

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

/** Material You uses Android's wallpaper colors when available. Older devices use the Material baseline palette. */
@Composable
internal fun materialYouColors(dark: Boolean): ColorScheme {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration, dark) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            if (dark) darkColorScheme() else lightColorScheme()
        }
    }
}

/** Keep custom music components in the same color roles as the Material 3 components. */
internal fun ColorScheme.musicPalette(dark: Boolean) = Palette(
    background = surface, surface = surfaceContainerLow, elevated = surfaceContainerHigh,
    pill = surfaceContainerHigh, text = onSurface, secondary = onSurfaceVariant, separator = outlineVariant,
    accent = primary, field = surfaceContainerHighest, onAccent = onPrimary, dark = dark,
)
