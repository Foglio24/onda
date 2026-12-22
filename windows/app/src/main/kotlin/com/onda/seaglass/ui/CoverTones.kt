package com.onda.seaglass.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.unit.IntSize
import com.onda.seaglass.core.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections

/** A cover's liveliest colour, and a small, soft and vivid copy of it for the backgrounds, as on the iPhone. */
@Immutable
class CoverTone(val tint: Color, val backdrop: ImageBitmap)

/** The tones worked out so far, so a page that opens again is coloured from its first frame. */
object CoverTones {
    private const val KEPT = 200
    private const val BACKDROP = 32
    private const val SMOOTH = 160
    private const val VIVID = 1.3f
    private const val HUES = 24

    private val tones: MutableMap<String, CoverTone> = Collections.synchronizedMap(object : LinkedHashMap<String, CoverTone>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CoverTone>?) = size > KEPT
    })

    /** The covers' addresses carry their size: a small one is enough here, and one address per cover. */
    private fun small(url: String): String = Regex("""=w\d+-h\d+""").find(url)?.let { url.replaceRange(it.range, "=w226-h226") } ?: url

    fun cached(url: String): CoverTone? = tones[small(url)]

    /** The tone of the cover at [url], or null when it can't be read. */
    suspend fun tone(url: String): CoverTone? {
        val address = small(url)
        tones[address]?.let { return it }
        val image = ImageLoader.load(address) ?: return null
        return withContext(Dispatchers.Default) {
            val pixels = reduced(image)
            CoverTone(Color(liveliest(pixels)), blurred(pixels))
        }.also { tones[address] = it }
    }

    /** [image] at 32 × 32 pixels, each the mean of a few of the ones it stands for. */
    private fun reduced(image: ImageBitmap): IntArray {
        val side = minOf(image.width, image.height)
        val left = (image.width - side) / 2
        val top = (image.height - side) / 2
        val source = IntArray(side * side)
        image.readPixels(source, startX = left, startY = top, width = side, height = side)
        return IntArray(BACKDROP * BACKDROP) { index ->
            val x = index % BACKDROP
            val y = index / BACKDROP
            var red = 0
            var green = 0
            var blue = 0
            for (dy in 0 until 4) for (dx in 0 until 4) {
                val pixel = source[((y * 4 + dy) * side / (BACKDROP * 4)) * side + (x * 4 + dx) * side / (BACKDROP * 4)]
                red += pixel shr 16 and 0xFF
                green += pixel shr 8 and 0xFF
                blue += pixel and 0xFF
            }
            (0xFF shl 24) or (red / 16 shl 16) or (green / 16 shl 8) or (blue / 16)
        }
    }

    /**
     * The colour that stands out in [pixels]: the mean of the hue with the most lively pixels. The mean of them
     * all would turn a cover of two colours grey; a cover without colour gives a grey of its own.
     */
    internal fun liveliest(pixels: IntArray): Int {
        val weight = DoubleArray(HUES)
        val sums = Array(HUES) { DoubleArray(3) }
        val hsb = FloatArray(3)
        for (pixel in pixels) {
            val red = pixel shr 16 and 0xFF
            val green = pixel shr 8 and 0xFF
            val blue = pixel and 0xFF
            java.awt.Color.RGBtoHSB(red, green, blue, hsb)
            // Nearly grey and nearly black pixels have a hue only in name.
            if (hsb[1] < 0.2f || hsb[2] < 0.15f) continue
            val lively = (hsb[1] * hsb[1] * hsb[2]).toDouble()
            val hue = (hsb[0] * HUES).toInt().coerceIn(0, HUES - 1)
            weight[hue] += lively
            sums[hue][0] += red * lively
            sums[hue][1] += green * lively
            sums[hue][2] += blue * lively
        }
        // A hue and its two neighbours together, so a colour on the border of two isn't halved.
        fun share(hue: Int) = weight[hue] + 0.5 * (weight[(hue + 1) % HUES] + weight[(hue + HUES - 1) % HUES])
        val best = (0 until HUES).maxBy(::share)
        if (weight[best] <= pixels.size * 0.004) {
            val grey = pixels.sumOf { (it shr 16 and 0xFF) + (it shr 8 and 0xFF) + (it and 0xFF) } / (3 * pixels.size)
            val level = grey.coerceIn(60, 150)
            return (0xFF shl 24) or (level shl 16) or (level shl 8) or level
        }
        val (red, green, blue) = sums[best].map { (it / weight[best]).toInt().coerceIn(0, 255) }
        return (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
    }

    /**
     * [pixels] blurred, a little more vivid, and enlarged smoothly once: drawn as wide as the window it is a
     * soft wash of the cover's colours, for the price of a picture. A live blur or a colour filter would cost
     * on every frame, and a lot on computers that draw without a graphics card.
     */
    private fun blurred(pixels: IntArray): ImageBitmap {
        val copy = pixels.copyOf()
        // Three passes of a box blur look like a Gaussian one.
        repeat(3) { boxBlur(copy, BACKDROP, 3) }
        for (at in copy.indices) copy[at] = vivid(copy[at])
        val bytes = ByteBuffer.allocate(copy.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        copy.forEach(bytes::putInt)
        val small = Bitmap().apply {
            allocN32Pixels(BACKDROP, BACKDROP)
            installPixels(bytes.array())
        }
        val smooth = ImageBitmap(SMOOTH, SMOOTH)
        Canvas(smooth).drawImageRect(
            small.asComposeImageBitmap(), srcSize = IntSize(BACKDROP, BACKDROP), dstSize = IntSize(SMOOTH, SMOOTH),
            paint = Paint().apply { filterQuality = FilterQuality.High },
        )
        return smooth
    }

    /** [pixel] with its colour farther from its grey. */
    private fun vivid(pixel: Int): Int {
        val red = pixel shr 16 and 0xFF
        val green = pixel shr 8 and 0xFF
        val blue = pixel and 0xFF
        val grey = 0.213f * red + 0.715f * green + 0.072f * blue
        fun part(value: Int) = (grey + (value - grey) * VIVID).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (part(red) shl 16) or (part(green) shl 8) or part(blue)
    }

    /** Blurs a square image of [side] pixels in place, over [radius] pixels each way; the edges repeat. */
    internal fun boxBlur(pixels: IntArray, side: Int, radius: Int) {
        val line = IntArray(side)
        val count = 2 * radius + 1
        for (vertical in listOf(false, true)) for (row in 0 until side) {
            for (at in 0 until side) line[at] = pixels[if (vertical) at * side + row else row * side + at]
            for (at in 0 until side) {
                var red = 0
                var green = 0
                var blue = 0
                for (step in -radius..radius) {
                    val pixel = line[(at + step).coerceIn(0, side - 1)]
                    red += pixel shr 16 and 0xFF
                    green += pixel shr 8 and 0xFF
                    blue += pixel and 0xFF
                }
                pixels[if (vertical) at * side + row else row * side + at] =
                    (0xFF shl 24) or (red / count shl 16) or (green / count shl 8) or (blue / count)
            }
        }
    }
}

/** The colours of the cover at [url]; null until they're known, or with "Colori dalla copertina" off (unless [always]). */
@Composable
fun rememberCoverTone(url: String?, always: Boolean = false): CoverTone? {
    val chosen by Prefs.coverColors.state.collectAsState()
    val on = chosen || always
    var tone by remember(url) { mutableStateOf(url?.let(CoverTones::cached)) }
    LaunchedEffect(url, on) {
        if (url != null && on && tone == null) tone = CoverTones.tone(url)
    }
    return tone.takeIf { on }
}

/**
 * The colour for the song playing and the links on a page of this cover: the cover's, light enough to read
 * on the dark page (dark enough on the light one).
 */
fun CoverTone.accent(dark: Boolean): Color {
    val towards = if (dark) Color.White else Color.Black
    val page = if (dark) Color(0xFF3A3A42) else Color.White
    var color = mix(tint, towards, if (dark) 0.55f else 0.35f)
    var steps = 0
    while (contrast(color, page) < 4.5f && steps++ < 12) color = mix(color, towards, 0.12f)
    return color
}
