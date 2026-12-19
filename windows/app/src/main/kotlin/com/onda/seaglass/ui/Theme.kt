package com.onda.seaglass.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.core.tr

/** The accent colours of Settings → Aspetto, as on the iPhone. Seaglass's style uses the one chosen. */
enum class Accent(val key: String, val color: Color) {
    PINK("pink", Color(0xFFEC3F8E)),
    BLUE("blue", Color(0xFF0A84FF)),
    PURPLE("purple", Color(0xFFAF52DE)),
    ORANGE("orange", Color(0xFFFF9500)),
    GREEN("green", Color(0xFF30D158)),
    RED("red", Color(0xFFFF453A)),
    TEAL("teal", Color(0xFF40C8E0));

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: PINK
    }
}

/**
 * The look of the window, as the iPhone and Mac app's "Stile dell'interfaccia": Seaglass (glass in the
 * theme's colour, the sidebar and the player bar floating on the page), Classico (flat and green, as
 * the common streaming apps: three panels on black) and Onda (Classico's layout in the sea's colours,
 * with waves behind the pages, rounded type and rounder shapes). Stored as the iPhone stores it.
 */
enum class Style(val key: String) {
    SEAGLASS("seaglass"), CLASSIC("classic"), ONDA("onda");

    /** Classico and Onda share the flat layout; Onda draws it its own way. */
    val isFlat: Boolean get() = this != SEAGLASS

    val title: String
        get() = when (this) {
            SEAGLASS -> tr("Seaglass")
            CLASSIC -> tr("Classico")
            ONDA -> tr("Onda")
        }

    /**
     * A cover's corner, as the iPhone's `coverRadius`: as asked in Seaglass, nearly square (6 at most)
     * in Classico, round in Onda (14 to 22).
     */
    fun cover(seaglass: Dp): Dp = when (this) {
        SEAGLASS -> seaglass
        CLASSIC -> minOf(seaglass, 6.dp)
        ONDA -> (seaglass * 1.4f).coerceIn(14.dp, 22.dp)
    }

    /** A corner of the flat layout's own shapes: as Classico draws it, more than twice as round in Onda. */
    fun flat(classic: Dp): Dp = if (this == ONDA) maxOf(classic * 2.5f, 12.dp) else classic

    /** Any other corner: [seaglass] in Seaglass, [flat] in Classico, the rounder of the two in Onda. */
    fun corner(flat: Dp, seaglass: Dp): Dp = when (this) {
        SEAGLASS -> seaglass
        CLASSIC -> flat
        ONDA -> maxOf(flat(flat), seaglass)
    }

    companion object {
        /**
         * Classico when nothing was chosen: the window has looked as the common streaming apps' since
         * Windows 1.2.0, so that look stays the one people know (Seaglass is the iPhone's first one).
         */
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: CLASSIC
    }
}

/** Onda's colours: aqua, blue and violet, its wave's gradient, and the ink of its dark page. */
object OndaColors {
    val aqua = Color(0xFF2EE6D6)
    val blue = Color(0xFF4F7CFF)
    val violet = Color(0xFFA35CFF)
    /** The deep blue of the dark page: the text on the aqua, the play button's symbol on the wave. */
    val ink = Color(0xFF060B18)
    val wave = listOf(aqua, blue, violet)
}

/** Classico's green, its fixed colour, as the iPhone's. */
val ClassicGreen = Color(0xFF1DB954)

/**
 * The window's colours. In the flat styles: the window behind the panels, the panels (the library,
 * the page, the panel on the right) and the bar under them. In Seaglass the window is the page's own
 * wash in the theme's colour and [sidebar] and [bar] are the see-through glass floating on it. Text
 * colours keep a contrast of at least 4.5:1 on the panels (WCAG AA), the tertiary one included.
 */
data class Palette(
    val style: Style,
    val dark: Boolean,
    val accent: Color,
    /** Readable on the accent (black, or Onda's ink, on light accents; white on dark ones). */
    val onAccent: Color,
    val window: Color,
    val sidebar: Color,
    val page: Color,
    val bar: Color,
    val card: Color,
    val cardHover: Color,
    /** Menus, the buttons on the panels. */
    val elevated: Color,
    val separator: Color,
    val text: Color,
    val secondary: Color,
    val tertiary: Color,
    /** The search field's fill. */
    val field: Color,
) {
    /** The panels' corners: 8 in Classico, 12 in Onda; Seaglass's floating glass is rounder. */
    val panelCorner: Dp get() = when (style) {
        Style.SEAGLASS -> 24.dp
        Style.CLASSIC -> 8.dp
        Style.ONDA -> 12.dp
    }
}

val LocalPalette = staticCompositionLocalOf { palette(Style.CLASSIC, true, Accent.PINK.color) }

/** WCAG's contrast ratio between two colours. */
fun contrast(a: Color, b: Color): Float {
    val la = a.luminance() + 0.05f
    val lb = b.luminance() + 0.05f
    return if (la > lb) la / lb else lb / la
}

fun palette(style: Style, dark: Boolean, chosen: Color): Palette {
    val wanted = when (style) {
        Style.SEAGLASS -> chosen
        Style.CLASSIC -> ClassicGreen
        Style.ONDA -> if (dark) OndaColors.aqua else Color(0xFF00A8A0)
    }
    // On the light theme a light accent (green, orange, teal, aqua…) is darkened until text in it
    // reads on white (4.5:1), so links and the playing song stay legible.
    var accent = wanted
    if (!dark) {
        var steps = 0
        while (contrast(accent, Color.White) < 4.5f && steps++ < 20) accent = Color(accent.red * 0.92f, accent.green * 0.92f, accent.blue * 0.92f)
    }
    val onLight = if (style == Style.ONDA) OndaColors.ink else Color.Black
    val onAccent = if (contrast(accent, Color.Black) > contrast(accent, Color.White)) onLight else Color.White
    return when (style) {
        Style.SEAGLASS -> if (dark) {
            Palette(
                style, dark = true, accent = accent, onAccent = onAccent,
                window = Color(0xFF0B0B10), sidebar = Color(0xB81C1C24), page = Color(0xFF0B0B10), bar = Color(0xCC1C1C24),
                card = Color(0x12FFFFFF), cardHover = Color(0x24FFFFFF), elevated = Color(0xFF2A2A34), separator = Color(0x17FFFFFF),
                text = Color.White, secondary = Color(0xFFA1A1AA), tertiary = Color(0xFF8E8E96), field = Color(0x1FFFFFFF),
            )
        } else {
            Palette(
                style, dark = false, accent = accent, onAccent = onAccent,
                window = Color(0xFFF2F2F7), sidebar = Color(0xC7FFFFFF), page = Color(0xFFF2F2F7), bar = Color(0xE0FFFFFF),
                card = Color(0xB3FFFFFF), cardHover = Color(0x14000000), elevated = Color(0xFFE5E5EA), separator = Color(0x1A000000),
                text = Color.Black, secondary = Color(0xFF6C6C70), tertiary = Color(0xFF6C6C70), field = Color(0x0F000000),
            )
        }
        Style.CLASSIC -> if (dark) {
            Palette(
                style, dark = true, accent = accent, onAccent = onAccent,
                window = Color(0xFF000000), sidebar = Color(0xFF121212), page = Color(0xFF121212), bar = Color(0xFF000000),
                card = Color(0xFF181818), cardHover = Color(0xFF2A2A2A), elevated = Color(0xFF1F1F1F), separator = Color(0x29FFFFFF),
                text = Color.White, secondary = Color(0xFFB3B3B3), tertiary = Color(0xFF9A9A9A), field = Color(0xFF1F1F1F),
            )
        } else {
            Palette(
                style, dark = false, accent = accent, onAccent = onAccent,
                window = Color(0xFFE6E6E6), sidebar = Color.White, page = Color.White, bar = Color(0xFFE6E6E6),
                card = Color(0xFFF5F5F5), cardHover = Color(0xFFEBEBEB), elevated = Color(0xFFEBEBEB), separator = Color(0x1A000000),
                text = Color.Black, secondary = Color(0xFF666666), tertiary = Color(0xFF6B6B6B), field = Color(0xFFEBEBEB),
            )
        }
        Style.ONDA -> if (dark) {
            Palette(
                style, dark = true, accent = accent, onAccent = onAccent,
                window = Color(0xFF040710), sidebar = Color(0xFF0A1021), page = Color(0xFF0A1021), bar = Color(0xFF040710),
                card = Color(0xFF121C34), cardHover = Color(0xFF19243F), elevated = Color(0xFF1F2B49), separator = Color(0x14FFFFFF),
                text = Color.White, secondary = Color(0xFF9AA6C0), tertiary = Color(0xFF8A96B0), field = Color(0xFF19243F),
            )
        } else {
            Palette(
                style, dark = false, accent = accent, onAccent = onAccent,
                window = Color(0xFFE3EAF2), sidebar = Color.White, page = Color.White, bar = Color(0xFFE3EAF2),
                card = Color(0xFFF3F7FB), cardHover = Color(0xFFE6EDF6), elevated = Color(0xFFE6EDF6), separator = Color(0x140A1022),
                text = Color(0xFF0A1022), secondary = Color(0xFF5B6780), tertiary = Color(0xFF5B6780), field = Color(0xFFE6EDF6),
            )
        }
    }
}

/** Nunito at every weight, from its one variable file: Onda's rounded type, as the iPhone's rounded system type. */
val RoundedFamily: FontFamily by lazy {
    FontFamily(
        listOf(400, 500, 600, 700, 800, 900).map { weight ->
            Font("fonts/nunito.ttf", FontWeight(weight), FontStyle.Normal, FontVariation.Settings(FontVariation.weight(weight)))
        },
    )
}

private fun Typography.rounded(): Typography {
    val family = RoundedFamily
    return Typography(
        displayLarge = displayLarge.copy(fontFamily = family), displayMedium = displayMedium.copy(fontFamily = family),
        displaySmall = displaySmall.copy(fontFamily = family), headlineLarge = headlineLarge.copy(fontFamily = family),
        headlineMedium = headlineMedium.copy(fontFamily = family), headlineSmall = headlineSmall.copy(fontFamily = family),
        titleLarge = titleLarge.copy(fontFamily = family), titleMedium = titleMedium.copy(fontFamily = family),
        titleSmall = titleSmall.copy(fontFamily = family), bodyLarge = bodyLarge.copy(fontFamily = family),
        bodyMedium = bodyMedium.copy(fontFamily = family), bodySmall = bodySmall.copy(fontFamily = family),
        labelLarge = labelLarge.copy(fontFamily = family), labelMedium = labelMedium.copy(fontFamily = family),
        labelSmall = labelSmall.copy(fontFamily = family),
    )
}

/** A title's weight: bold, and heavier in Onda, as its titles on the iPhone. */
val Palette.titleWeight: FontWeight get() = if (style == Style.ONDA) FontWeight.ExtraBold else FontWeight.Bold

@Composable
fun SeaglassTheme(content: @Composable () -> Unit) {
    val theme by Prefs.theme.state.collectAsState()
    val accentKey by Prefs.accent.state.collectAsState()
    val styleKey by Prefs.style.state.collectAsState()
    val dark = when (theme) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    StyledTheme(palette(Style.of(styleKey), dark, Accent.of(accentKey).color), content)
}

/** The theme for these colours: Material's colours from them, and Onda's rounded type. */
@Composable
fun StyledTheme(colors: Palette, content: @Composable () -> Unit) {
    // Seaglass's cards are see-through glass: menus and dialogs stay opaque on it.
    val surface = if (colors.style == Style.SEAGLASS) colors.elevated else colors.card
    val raised = if (colors.style == Style.SEAGLASS) colors.elevated else colors.cardHover
    val scheme = if (colors.dark) {
        darkColorScheme(
            primary = colors.accent, background = colors.page, surface = surface,
            onBackground = colors.text, onSurface = colors.text, surfaceVariant = colors.cardHover, onSurfaceVariant = colors.secondary,
            secondary = colors.accent, outline = colors.separator, surfaceContainer = colors.elevated, surfaceContainerHigh = raised, onPrimary = colors.onAccent,
        )
    } else {
        lightColorScheme(
            primary = colors.accent, background = colors.page, surface = surface,
            onBackground = colors.text, onSurface = colors.text, surfaceVariant = colors.cardHover, onSurfaceVariant = colors.secondary,
            secondary = colors.accent, outline = colors.separator, surfaceContainer = colors.elevated, surfaceContainerHigh = raised, onPrimary = colors.onAccent,
        )
    }
    val typography = if (colors.style == Style.ONDA) Typography().rounded() else Typography()
    CompositionLocalProvider(
        LocalPalette provides colors,
        // Arabic reads right to left, as in the iPhone app.
        LocalLayoutDirection provides if (L10n.isRightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr,
    ) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}

/** This colour darkened until white text on it reads (4.5:1): coloured tiles and headers. */
fun Color.forWhiteText(): Color {
    var color = this
    var steps = 0
    while (contrast(color, Color.White) < 4.5f && steps++ < 24) color = Color(color.red * 0.9f, color.green * 0.9f, color.blue * 0.9f, color.alpha)
    return color
}
