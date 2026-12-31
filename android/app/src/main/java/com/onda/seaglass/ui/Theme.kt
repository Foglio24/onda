package com.onda.seaglass.ui

import android.app.Activity
import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.data.AppearanceMode
import com.onda.seaglass.data.InterfaceStyle
import com.onda.seaglass.data.Prefs

/**
 * The colours of a look in its dark or light mode, as the iPhone's `FlatPalette` (and the system
 * colours Seaglass's own style uses there).
 */
@Immutable
data class Palette(
    val background: Color,
    /** Cards and grouped rows on the page. */
    val surface: Color,
    /** Something raised on a card: a selected row, a flat button. */
    val elevated: Color,
    /** The flat styles' filter pills. */
    val pill: Color,
    val text: Color,
    val secondary: Color,
    val separator: Color,
    /** The look's primary action color. */
    val accent: Color,
    /** The search field. */
    val field: Color,
    /** The text on the accent (the selected pill). */
    val onAccent: Color,
    val dark: Boolean,
)

object Palettes {
    fun seaglass(dark: Boolean, accent: Color) = if (dark) {
        Palette(
            background = Color(0xFF0B0B10), surface = Color(0xD11C1C1E), elevated = Color(0xFF2A2A34),
            pill = Color(0xFF2A2A34), text = Color.White, secondary = Color(0xFFA1A1AA),
            separator = Color.White.copy(alpha = 0.08f), accent = accent, field = Color.White.copy(alpha = 0.1f),
            onAccent = Color.White, dark = true,
        )
    } else {
        Palette(
            background = Color(0xFFF2F2F7), surface = Color(0xE6FFFFFF), elevated = Color(0xFFE5E5EA),
            pill = Color(0xFFE5E5EA), text = Color.Black, secondary = Color(0xFF6C6C70),
            separator = Color.Black.copy(alpha = 0.1f), accent = accent, field = Color.Black.copy(alpha = 0.06f),
            onAccent = Color.White, dark = false,
        )
    }

    /** Classico: black (or white) pages, cards a little lighter (or darker), grey secondary text, green. */
    fun classic(dark: Boolean) = if (dark) {
        Palette(
            background = Color.Black, surface = gray(0.12f), elevated = gray(0.18f), pill = gray(0.20f),
            text = Color.White, secondary = gray(0.70f), separator = Color.White.copy(alpha = 0.12f),
            accent = ClassicGreen, field = Color.White, onAccent = Color.Black, dark = true,
        )
    } else {
        Palette(
            background = Color.White, surface = gray(0.96f), elevated = gray(0.92f), pill = gray(0.90f),
            text = Color.Black, secondary = gray(0.40f), separator = Color.Black.copy(alpha = 0.10f),
            accent = ClassicGreen, field = gray(0.92f), onAccent = Color.Black, dark = false,
        )
    }

    private fun gray(white: Float) = Color(white, white, white)
}

val ClassicGreen = Color(0.114f, 0.725f, 0.329f)

val LocalPalette = staticCompositionLocalOf { Palettes.seaglass(true, Color(1f, 0.31f, 0.6f)) }
val LocalStyle = staticCompositionLocalOf { InterfaceStyle.SEAGLASS }
val LocalAccent = staticCompositionLocalOf { Color(1f, 0.31f, 0.6f) }

/** The page's colour. */
val Background: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.background
/** The page's secondary text. */
val Secondary: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.secondary
/** The page's primary text. */
val Ink: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.text

/** Dialogs and sheets: the page's card colour, opaque. */
val DialogColor: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.surface.copy(alpha = 1f)
/** What deletes: a red that reads on the page. */
val Destructive: Color @Composable @ReadOnlyComposable get() = when {
    LocalStyle.current == InterfaceStyle.ONDA -> MaterialTheme.colorScheme.error
    LocalPalette.current.dark -> Color(0xFFFF6B6B)
    else -> Color(0xFFE5332A)
}
/** A faint wash of the text's colour: an unselected track, a quiet fill. */
val Faint: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.text.copy(alpha = 0.08f)

/** A cover's corner in the style: as given in Seaglass, at most 6 in Classico, tonal Material corners (14 to 22). */
@Composable
@ReadOnlyComposable
fun coverCorner(seaglass: Dp): Dp = when (LocalStyle.current) {
    InterfaceStyle.SEAGLASS -> seaglass
    InterfaceStyle.CLASSIC -> minOf(seaglass, 6.dp)
    InterfaceStyle.ONDA -> (seaglass * 1.4f).coerceIn(14.dp, 22.dp)
}

/** Any other corner: [seaglass] in Seaglass's style, [flat] in Classico, and in Material You the rounder of the two (at least twice the flat one). */
@Composable
@ReadOnlyComposable
fun styleCorner(flat: Dp, seaglass: Dp): Dp = when (LocalStyle.current) {
    InterfaceStyle.SEAGLASS -> seaglass
    InterfaceStyle.CLASSIC -> flat
    InterfaceStyle.ONDA -> maxOf((flat * 2.5f).coerceAtLeast(12.dp), seaglass)
}

/** Whether the app is dark now: the mode chosen, or the device's. */
@Composable
fun appIsDark(): Boolean {
    val mode by Prefs.appearanceMode.flow.collectAsStateWithLifecycle()
    val system = isSystemInDarkTheme()
    return when (mode) {
        AppearanceMode.AUTOMATIC -> system
        AppearanceMode.LIGHT -> false
        AppearanceMode.DARK -> true
    }
}

/** The look chosen (style, light or dark, theme colour) for everything below. */
@Composable
fun SeaglassTheme(content: @Composable () -> Unit) {
    val accent by Prefs.accent.collectAsStateWithLifecycle()
    val style by Prefs.interfaceStyle.flow.collectAsStateWithLifecycle()
    val dark = appIsDark()
    if (style == InterfaceStyle.ONDA) {
        val scheme = materialYouColors(dark)
        StyledTheme(style, scheme.musicPalette(dark), scheme, content)
    } else {
        val palette = remember(style, dark, accent) {
            if (style == InterfaceStyle.CLASSIC) Palettes.classic(dark) else Palettes.seaglass(dark, accent.color)
        }
        StyledTheme(style, palette, content = content)
    }
}

/** Applies either the existing app appearance or the complete platform Material color scheme. */
@Composable
fun StyledTheme(
    style: InterfaceStyle,
    palette: Palette,
    materialColors: ColorScheme? = null,
    content: @Composable () -> Unit,
) {
    val scheme = materialColors ?: if (palette.dark) {
        darkColorScheme(
            primary = palette.accent, onPrimary = palette.onAccent, secondary = palette.accent,
            background = palette.background, surface = palette.surface.copy(alpha = 1f),
            surfaceContainer = palette.elevated, surfaceContainerHigh = palette.elevated,
            surfaceContainerHighest = palette.pill, surfaceContainerLow = palette.surface.copy(alpha = 1f),
            onSurface = palette.text, onSurfaceVariant = palette.secondary,
            outline = palette.text.copy(alpha = 0.2f), outlineVariant = palette.separator,
        )
    } else {
        lightColorScheme(
            primary = palette.accent, onPrimary = palette.onAccent, secondary = palette.accent,
            background = palette.background, surface = palette.surface.copy(alpha = 1f),
            surfaceContainer = palette.elevated, surfaceContainerHigh = palette.elevated,
            surfaceContainerHighest = palette.pill, surfaceContainerLow = palette.surface.copy(alpha = 1f),
            onSurface = palette.text, onSurfaceVariant = palette.secondary,
            outline = palette.text.copy(alpha = 0.2f), outlineVariant = palette.separator,
        )
    }
    val base = Typography()
    val typography = if (materialColors != null) base else base.copy(
        displaySmall = base.displaySmall.copy(fontWeight = FontWeight.Bold, fontSize = 34.sp, letterSpacing = (-0.5).sp),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold, fontSize = 22.sp),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
    // The glass follows the configuration: it must be the look's (light glass on a dark page turned
    // the buttons milky).
    val configuration = LocalConfiguration.current
    val themed = remember(configuration, palette.dark) {
        Configuration(configuration).apply {
            val night = if (palette.dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        }
    }
    CompositionLocalProvider(LocalConfiguration provides themed) {
        MaterialTheme(colorScheme = scheme, typography = typography) {
            // Text is the page's unless it says otherwise (there's no Surface to set it).
            CompositionLocalProvider(
                LocalPalette provides palette,
                LocalStyle provides style,
                LocalAccent provides palette.accent,
                LocalContentColor provides palette.text,
                content = content,
            )
        }
    }
}

/** The status bar's icons dark on a light page, light on a dark one. */
@Composable
fun SystemBarsFor(dark: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}

/** A section title, in the theme's type and text colour. */
val SectionTitle: TextStyle
    @Composable @ReadOnlyComposable get() = LocalTextStyle.current.merge(TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold))
