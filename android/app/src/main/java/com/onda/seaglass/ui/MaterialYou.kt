package com.onda.seaglass.ui

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

/** Material You uses Android's wallpaper colors when available. Older devices use the eucalyptus palette. */
@Composable
internal fun materialYouColors(dark: Boolean): ColorScheme {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration, dark) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val scheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            val pairs = listOf(
                scheme.onSurface to scheme.surface, scheme.onSurfaceVariant to scheme.surfaceContainerHigh,
                scheme.onSurfaceVariant to scheme.surfaceContainerLow,
                (if (dark) Color.White else Color.Black) to scheme.surfaceContainerLow,
                scheme.onPrimary to scheme.primary, scheme.onPrimaryContainer to scheme.primaryContainer,
                scheme.onSecondaryContainer to scheme.secondaryContainer,
                scheme.onTertiaryContainer to scheme.tertiaryContainer,
            )
            val minimum = pairs.minOf { (foreground, background) ->
                val luminances = listOf(foreground.luminance(), background.luminance())
                (luminances.max() + 0.05f) / (luminances.min() + 0.05f)
            }
            check(minimum >= 4.5) { "Insufficient Material You text contrast: $minimum" }
            android.util.Log.i("MaterialContrast", "dynamic mode=${if (dark) "dark" else "light"} minContrast=$minimum")
            scheme
        } else {
            materialYouFallback(dark)
        }
    }
}

internal fun materialYouFallback(dark: Boolean): ColorScheme = if (dark) {
    darkColorScheme(
        primary = Color(0xFF9DD0BA), onPrimary = Color(0xFF073829),
        primaryContainer = Color(0xFF23513F), onPrimaryContainer = Color(0xFFBCEFD8),
        secondary = Color(0xFFB3CCBE), onSecondary = Color(0xFF21352C),
        secondaryContainer = Color(0xFF364D42), onSecondaryContainer = Color(0xFFD2E8DA),
        tertiary = Color(0xFFA8CBDF), onTertiary = Color(0xFF0F3547),
        tertiaryContainer = Color(0xFF284D60), onTertiaryContainer = Color(0xFFC4E8FB),
        background = Color(0xFF101613), onBackground = Color(0xFFDFE8E0),
        surface = Color(0xFF101613), onSurface = Color(0xFFDFE8E0),
        surfaceVariant = Color(0xFF404944), onSurfaceVariant = Color(0xFFC0C9C2),
        surfaceContainerLowest = Color(0xFF0A110D), surfaceContainerLow = Color(0xFF18201B),
        surfaceContainer = Color(0xFF1D251F), surfaceContainerHigh = Color(0xFF27302A),
        surfaceContainerHighest = Color(0xFF323B34), surfaceBright = Color(0xFF354038),
        surfaceDim = Color(0xFF101613), surfaceTint = Color(0xFF9DD0BA),
        outline = Color(0xFF8A958D), outlineVariant = Color(0xFF404944),
        inverseSurface = Color(0xFFDFE8E0), inverseOnSurface = Color(0xFF29322B), inversePrimary = Color(0xFF396A58),
    )
} else {
    lightColorScheme(
        primary = Color(0xFF396A58), onPrimary = Color.White,
        primaryContainer = Color(0xFFBCEFD8), onPrimaryContainer = Color(0xFF0B372A),
        secondary = Color(0xFF506459), onSecondary = Color.White,
        secondaryContainer = Color(0xFFD2E8DA), onSecondaryContainer = Color(0xFF12251C),
        tertiary = Color(0xFF416578), onTertiary = Color.White,
        tertiaryContainer = Color(0xFFC4E8FB), onTertiaryContainer = Color(0xFF082F41),
        background = Color(0xFFF5FBF6), onBackground = Color(0xFF171D1A),
        surface = Color(0xFFF5FBF6), onSurface = Color(0xFF171D1A),
        surfaceVariant = Color(0xFFDCE6DE), onSurfaceVariant = Color(0xFF404944),
        surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFEFF5EF),
        surfaceContainer = Color(0xFFE9F0E9), surfaceContainerHigh = Color(0xFFE4EAE4),
        surfaceContainerHighest = Color(0xFFDEE5DE), surfaceBright = Color(0xFFF5FBF6),
        surfaceDim = Color(0xFFD6DED8), surfaceTint = Color(0xFF396A58),
        outline = Color(0xFF707B72), outlineVariant = Color(0xFFC0C9C2),
        inverseSurface = Color(0xFF29322B), inverseOnSurface = Color(0xFFEFF5EF), inversePrimary = Color(0xFF9DD0BA),
    )
}

/** Keep custom music components in the same color roles as the Material 3 components. */
internal fun ColorScheme.musicPalette(dark: Boolean) = Palette(
    background = surface, surface = surfaceContainerLow, elevated = surfaceContainerHigh,
    pill = surfaceContainerHigh, text = onSurface, secondary = onSurfaceVariant, separator = outlineVariant,
    accent = primary, field = surfaceContainerHighest, onAccent = onPrimary, dark = dark,
)
