package com.onda.seaglass.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

// The pieces each interface style draws in its own way: Seaglass's wash and glass, Onda's waves and
// pebbles. Everything here is still (drawn once, nothing animates on its own), so it costs nothing
// while it shows.

/**
 * Behind the whole window. Seaglass: the colours of the page's cover, or of the song playing, blurred across
 * the top (see [MusicBackdrop]); with neither, the theme's colour falling from the top and fading, as the
 * iPhone's and the Mac's `BrowseBackground`. The flat styles: the black (or
 * light grey) around their panels.
 */
@Composable
fun WindowBackground(modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    if (palette.style != Style.SEAGLASS) {
        Box(modifier.fillMaxSize().background(palette.window))
        return
    }
    Box(modifier.fillMaxSize().background(palette.window)) { MusicBackdrop { ThemeWash() } }
}

@Composable
private fun ThemeWash() {
    val palette = LocalPalette.current
    val accent by animateColorAsState(palette.accent, tween(450))
    val strength = if (palette.dark) 0.30f else 0.16f
    Box(
        Modifier.fillMaxSize().background(palette.window).background(
            Brush.verticalGradient(
                0f to accent.copy(alpha = strength),
                0.22f to accent.copy(alpha = strength * 0.55f),
                0.5f to accent.copy(alpha = strength * 0.2f),
                0.78f to accent.copy(alpha = strength * 0.06f),
                1f to Color.Transparent,
            ),
        ),
    )
}

/**
 * Seaglass's floating glass (the sidebar, the panel on the right, the player bar): see-through over
 * the wash, faintly in the theme's colour so it reads as glass, with a hairline rim, as the Mac's
 * sidebar in Liquid Glass.
 */
@Composable
fun Modifier.glass(shape: Shape): Modifier {
    val palette = LocalPalette.current
    return this
        .clip(shape)
        // Over a cover's colours it is clear and takes theirs; over the theme's wash, a touch of the theme.
        .background(palette.sidebar.copy(alpha = if (PageCover.glowing) 0.55f else palette.sidebar.alpha))
        .then(if (PageCover.glowing) Modifier else Modifier.background(palette.accent.copy(alpha = 0.12f)))
        .border(1.dp, (if (palette.dark) Color.White else Color.Black).copy(alpha = if (palette.dark) 0.10f else 0.06f), shape)
}

/**
 * A panel's own background: plain in Classico; in Onda its colour with three waves of the aqua, blue
 * and violet gradient falling from the top and fading out (as the iPhone's `OndaBackdrop`); nothing in
 * Seaglass, whose pages lie on the window's wash.
 */
@Composable
fun PanelBackground(modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    when (palette.style) {
        Style.SEAGLASS -> Unit
        Style.CLASSIC -> Box(modifier.fillMaxSize().background(palette.page))
        Style.ONDA -> OndaBackdrop(palette.page, modifier)
    }
}

/** Onda's page: [base] with its three waves at the top, fading out over 420 dp. */
@Composable
fun OndaBackdrop(base: Color, modifier: Modifier = Modifier) {
    val strength = if (LocalPalette.current.dark) 1f else 0.8f
    Box(modifier.fillMaxSize().background(base)) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(420.dp)
                // Its own layer, so the fade below takes the waves away and not the page.
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
        ) {
            val brush = Brush.linearGradient(OndaColors.wave, start = Offset.Zero, end = Offset(size.width, size.height))
            drawPath(ondaWave(size, depth = 0.40f, swell = 0.14f, phase = 0f), brush, alpha = 0.22f * strength)
            drawPath(ondaWave(size, depth = 0.56f, swell = 0.11f, phase = 0.35f), brush, alpha = 0.13f * strength)
            drawPath(ondaWave(size, depth = 0.74f, swell = 0.09f, phase = 0.7f), brush, alpha = 0.08f * strength)
            drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent)), blendMode = BlendMode.DstIn)
        }
    }
}

/**
 * The waves at the foot of Onda's full player: two in the cover's colour, one in the wave's gradient,
 * rising from the bottom edge, as the iPhone's `OndaPlayerWaves`.
 */
@Composable
fun OndaPlayerWaves(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(240.dp).graphicsLayer { rotationZ = 180f }) {
        val brush = Brush.linearGradient(OndaColors.wave, start = Offset.Zero, end = Offset(size.width, size.height))
        drawPath(ondaWave(size, depth = 0.45f, swell = 0.12f, phase = 0.1f), tint, alpha = 0.22f)
        drawPath(ondaWave(size, depth = 0.6f, swell = 0.1f, phase = 0.55f), brush, alpha = 0.14f)
        drawPath(ondaWave(size, depth = 0.75f, swell = 0.08f, phase = 0.85f), tint, alpha = 0.18f)
    }
}

/**
 * A wave hanging from the top edge: filled from the top down to a line that rises and falls once and a
 * half across the width. [depth] is where the line runs (a share of the height), [swell] how far it
 * rises and falls, [phase] where along its course it starts.
 */
fun ondaWave(size: Size, depth: Float, swell: Float, phase: Float): Path = Path().apply {
    moveTo(0f, 0f)
    lineTo(size.width, 0f)
    val steps = 48
    for (step in steps downTo 0) {
        val share = step.toFloat() / steps
        val angle = (share * 1.5f + phase) * 2f * PI.toFloat()
        lineTo(size.width * share, size.height * (depth + swell * sin(angle)))
    }
    close()
}

/** A line that waves (or lies flat with no [amplitude]): Onda's progress, the mark under its titles. */
fun DrawScope.squiggle(
    brush: Brush,
    amplitude: Float,
    wavelength: Float,
    width: Float = size.width,
    strokeWidth: Float,
    startX: Float = 0f,
) {
    if (width <= 0f) return
    val middle = size.height / 2
    val path = Path().apply {
        moveTo(startX, middle)
        var x = 0f
        while (x <= width) {
            lineTo(startX + x, middle + amplitude * sin(x / wavelength * 2f * PI.toFloat()))
            x += 1.5f
        }
    }
    drawPath(path, brush, style = Stroke(strokeWidth, cap = StrokeCap.Round))
}

/** Onda's titles' little wave of its colours. */
@Composable
fun OndaTitleWave(modifier: Modifier = Modifier) {
    Canvas(modifier.width(30.dp).height(6.dp)) {
        squiggle(Brush.horizontalGradient(OndaColors.wave), amplitude = 2.dp.toPx(), wavelength = 8.dp.toPx(), strokeWidth = 2.5.dp.toPx())
    }
}

/** A floating surface of Onda: the card colour with a soft shadow (no rim, no glass). */
@Composable
fun Modifier.ondaPebble(shape: Shape, elevation: Dp = 14.dp): Modifier {
    val palette = LocalPalette.current
    val shadow = Color.Black.copy(alpha = if (palette.dark) 0.45f else 0.12f)
    return this
        .shadow(elevation, shape, ambientColor = shadow, spotColor = shadow)
        .background(palette.card, shape)
}

/** A rounded rectangle with the style's corner for a flat shape drawn [classic] in Classico. */
@Composable
fun flatShape(classic: Dp) = RoundedCornerShape(LocalPalette.current.style.flat(classic))

/** The shape of a cover drawn with [seaglass] corners in Seaglass's style. */
@Composable
fun coverShape(seaglass: Dp) = RoundedCornerShape(LocalPalette.current.style.cover(seaglass))

/** [color] mixed with black: [share] of black (a cover's colour made dark enough for white text). */
fun mixBlack(color: Color, share: Float) = Color(color.red * (1 - share), color.green * (1 - share), color.blue * (1 - share), color.alpha)

/** [color] mixed with [other]: [share] of [other]. */
fun mix(color: Color, other: Color, share: Float) = Color(
    color.red + (other.red - color.red) * share,
    color.green + (other.green - color.green) * share,
    color.blue + (other.blue - color.blue) * share,
    color.alpha + (other.alpha - color.alpha) * share,
)

/** Clips [Modifier] to a shape [corner] round (a helper for the style's corners). */
fun Modifier.rounded(corner: Dp) = clip(RoundedCornerShape(corner))

/** A rounded rectangle for a card or tile: [flat] corners in Classico, [seaglass] in Seaglass, rounder in Onda. */
@Composable
fun styleShape(flat: Dp, seaglass: Dp) = RoundedCornerShape(LocalPalette.current.style.corner(flat, seaglass))
