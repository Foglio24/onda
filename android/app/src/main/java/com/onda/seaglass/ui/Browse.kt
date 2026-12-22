package com.onda.seaglass.ui

import androidx.compose.animation.Crossfade
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.playback.PlayerController
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.core.L10n
import com.onda.seaglass.data.InterfaceStyle
import com.onda.seaglass.model.Track

/** The iPhone's system colours in dark mode, for the coloured icons of lists and tiles. */
object SystemColors {
    val pink = Color(0xFFFF375F)
    val red = Color(0xFFFF453A)
    val orange = Color(0xFFFF9F0A)
    val yellow = Color(0xFFFFD60A)
    val green = Color(0xFF30D158)
    val mint = Color(0xFF66D4CF)
    val teal = Color(0xFF40CBE0)
    val blue = Color(0xFF0A84FF)
    val indigo = Color(0xFF5E5CE6)
    val purple = Color(0xFFBF5AF2)
    val gray = Color(0xFF8E8E93)
}

/** A colour's gradient as SwiftUI draws `color.gradient`: a little lighter at the top. */
fun Color.gradient(): Brush = Brush.verticalGradient(listOf(lerp(this, Color.White, 0.18f), this))

private fun lerp(a: Color, b: Color, t: Float) = Color(
    a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, a.alpha,
)

/**
 * The browsing pages' background in Seaglass's style, in the colours of the music, as on the iPhone: the
 * cover of the song playing, blurred across the top of the screen and fading into the page. With nothing
 * playing (or "Colori dalla copertina" off), the theme's colour washed down from the top.
 */
@Composable
fun BrowseBackground(modifier: Modifier = Modifier) {
    val dynamic by Prefs.artworkColors.collectAsStateWithLifecycle()
    val playing by PlayerController.artworkTone.collectAsStateWithLifecycle()
    Crossfade(playing.takeIf { dynamic }, modifier.fillMaxSize(), tween(800), label = "backdrop") { tone ->
        if (tone != null) CoverGlowBackdrop(tone.backdrop) else ThemeWash()
    }
}

@Composable
private fun ThemeWash() {
    val accent by animateColorAsState(LocalAccent.current, tween(450), label = "wash")
    val strength = if (LocalPalette.current.dark) 0.42f else 0.22f
    Box(
        Modifier
            .fillMaxSize()
            .background(Background)
            .background(
                Brush.verticalGradient(
                    0f to accent.copy(alpha = strength),
                    0.22f to accent.copy(alpha = strength * 0.55f),
                    0.5f to accent.copy(alpha = strength * 0.2f),
                    0.78f to accent.copy(alpha = strength * 0.06f),
                    1f to accent.copy(alpha = 0f),
                ),
            ),
    )
}

/** A tinted card for browsing content (the Home's greeting, its panels), as the iPhone's BrowsePanel. */
@Composable
fun Modifier.browsePanel(featured: Boolean = false): Modifier {
    val accent = LocalAccent.current
    val shape = RoundedCornerShape(if (featured) 28.dp else 22.dp)
    return this
        .clip(shape)
        .background(LocalPalette.current.surface)
        .background(Brush.linearGradient(listOf(accent.copy(alpha = if (featured) 0.2f else 0.09f), Color.Transparent)))
        .border(1.dp, Ink.copy(alpha = if (LocalPalette.current.dark) 0.12f else 0.06f), shape)
        .padding(if (featured) 22.dp else 16.dp)
}

/**
 * What a card or tile does under a finger, as on the iPhone: it sinks a little and comes back with a
 * spring. Use with the same [interaction] as its click.
 */
@Composable
fun Modifier.pressScale(interaction: MutableInteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    // Only Seaglass's style sinks; the flat ones only dim, as on the iPhone.
    val sinks = !LocalStyle.current.isFlat
    val scale by animateFloatAsState(if (pressed && sinks) 0.965f else 1f, spring(dampingRatio = 0.72f, stiffness = 600f), label = "press")
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
        alpha = if (pressed) 0.88f else 1f
    }
}

/** A click that sinks the element a little, as the iPhone's browse buttons; held, [onLongClick] if there is one. */
@Composable
fun Modifier.pressable(onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    return pressScale(interaction).combinedClickable(interaction, indication = null, onLongClick = onLongClick, onClick = onClick)
}

/** A section title of the browsing pages. */
@Composable
fun BrowseHeading(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier.padding(horizontal = 16.dp), fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** A square of colour with a white symbol: tiles that aren't covers (favourites, downloads). */
@Composable
fun SymbolArtwork(icon: ImageVector, tint: Color, modifier: Modifier = Modifier, large: Boolean = false) {
    // On a cover rather than a small tile: a bigger symbol, a deeper gradient.
    val fill = if (large) Brush.linearGradient(listOf(mixBlack(tint, 0.12f), mix(tint, Color.White, 0.38f))) else tint.gradient()
    Box(modifier.background(fill), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(if (large) 46.dp else 22.dp))
    }
}

/** A playlist's cover: four of its songs' covers, or the first, or a note on purple and pink. */
@Composable
fun PlaylistArtwork(tracks: List<Track>, modifier: Modifier = Modifier, corner: Dp = 12.dp) {
    val covers = tracks.take(4)
    val shape = RoundedCornerShape(corner)
    Box(
        modifier
            .clip(shape)
            .background(Brush.linearGradient(listOf(SystemColors.purple, SystemColors.pink))),
        contentAlignment = Alignment.Center,
    ) {
        when {
            covers.size == 4 -> Column(Modifier.fillMaxSize()) {
                for (row in 0..1) {
                    Row(Modifier.weight(1f)) {
                        for (column in 0..1) {
                            Artwork(covers[row * 2 + column].mediumArtwork, Modifier.weight(1f).fillMaxSize(), RoundedCornerShape(0.dp))
                        }
                    }
                }
            }
            covers.isNotEmpty() -> Artwork(covers.first().mediumArtwork, Modifier.fillMaxSize(), RoundedCornerShape(0.dp))
            else -> Icon(Icons.Rounded.MusicNote, null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(28.dp))
        }
    }
}

/**
 * A group of rows on a card, with a title above and a note below: the iPhone's inset grouped list
 * sections (Library, Settings).
 */
@Composable
fun ListSection(header: String? = null, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        if (header != null) {
            Text(
                header.uppercase(L10n.locale), fontSize = 13.sp, color = Secondary, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp, bottom = 6.dp, top = 8.dp),
            )
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(LocalPalette.current.surface),
            content = content,
        )
        if (footer != null) {
            Text(footer, fontSize = 13.sp, color = Secondary, lineHeight = 17.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp))
        }
    }
}

@Composable
fun ListDivider(inset: Dp = 70.dp) = HorizontalDivider(Modifier.padding(start = inset), color = LocalPalette.current.separator)

/**
 * A row of the library's sections: a coloured square with a white symbol, the title and, on the
 * right, a count (or anything else) and a chevron.
 */
@Composable
fun ShortcutRow(
    title: String,
    icon: ImageVector,
    tint: Color,
    detail: String? = null,
    chevron: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolArtwork(icon, tint, Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)))
        Spacer(Modifier.width(14.dp))
        Text(title, Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (detail != null) Text(detail, color = Secondary, fontSize = 17.sp, maxLines = 1)
        if (chevron) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Secondary.copy(alpha = 0.6f))
    }
}

/**
 * A row of the settings' list, as the iPhone's SettingsRow: a symbol on a pale square of its colour,
 * the topic and, on the right, its current value.
 */
@Composable
fun SettingsRow(title: String, icon: ImageVector, tint: Color, value: String? = null, onClick: () -> Unit) {
    val style = LocalStyle.current
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            // Onda: the symbol in white on a round drop of the row's colour, leaning to violet.
            style == InterfaceStyle.ONDA -> Box(
                Modifier.size(30.dp).clip(CircleShape).background(Brush.linearGradient(listOf(tint, lerp(tint, OndaColors.violet, 0.35f)))),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(17.dp)) }
            // Classico: the symbol in the theme's green on a grey square.
            style.isFlat -> Box(
                Modifier.size(30.dp).clip(RoundedCornerShape(7.dp)).background(palette.elevated),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = palette.accent, modifier = Modifier.size(18.dp)) }
            else -> Box(
                Modifier.size(30.dp).clip(RoundedCornerShape(7.dp)).background(tint.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = Ink, modifier = Modifier.size(18.dp)) }
        }
        Text(title, Modifier.weight(1f), fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (value != null) Text(value, color = Secondary, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Secondary.copy(alpha = 0.6f))
    }
}
