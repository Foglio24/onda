package com.onda.seaglass.playback

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.onda.seaglass.model.resizedArtwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A cover's liveliest colour, and a tiny blurred copy of it for the backgrounds. */
@Immutable
class CoverTone(val url: String, val tint: Color, val backdrop: ImageBitmap)

/** The tones worked out so far, so a page that opens again is coloured from its first frame. Main thread. */
object CoverTones {
    /** The covers' size for this: small, and the one the lists already have. */
    private const val PIXELS = 226
    private const val KEPT = 200
    private const val BACKDROP = 32

    private val tones = object : LinkedHashMap<String, CoverTone>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CoverTone>?) = size > KEPT
    }

    fun cached(url: String): CoverTone? = resizedArtwork(url, PIXELS)?.let { tones[it] }

    /** The tone of the cover at [url], or null when it can't be read. */
    suspend fun tone(context: Context, url: String): CoverTone? {
        val small = resizedArtwork(url, PIXELS) ?: return null
        tones[small]?.let { return it }
        val tone = try {
            val request = ImageRequest.Builder(context).data(small).allowHardware(false).size(96).build()
            val image = SingletonImageLoader.get(context).execute(request).image ?: return null
            withContext(Dispatchers.Default) {
                val bitmap = image.toBitmap()
                val palette = Palette.from(bitmap).generate()
                val swatch = palette.vibrantSwatch ?: palette.lightVibrantSwatch ?: palette.dominantSwatch ?: palette.mutedSwatch
                CoverTone(small, swatch?.rgb?.let { Color(it) } ?: DEFAULT, blurred(bitmap).asImageBitmap())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return null
        }
        tones[small] = tone
        return tone
    }

    /** A cover without a colour of its own (all black, all white). */
    private val DEFAULT = Color(0xFF5A5A62)

    /**
     * [source] at 32 × 32 pixels, blurred: drawn as wide as the screen it is a soft wash of the cover's
     * colours, on every Android version (the system's blur is only there from Android 12) and for free.
     */
    private fun blurred(source: Bitmap): Bitmap {
        val small = Bitmap.createScaledBitmap(source, BACKDROP, BACKDROP, true)
        val pixels = IntArray(BACKDROP * BACKDROP)
        small.getPixels(pixels, 0, BACKDROP, 0, 0, BACKDROP, BACKDROP)
        // Three passes of a box blur look like a Gaussian one.
        repeat(3) { boxBlur(pixels, BACKDROP, 3) }
        return Bitmap.createBitmap(pixels, BACKDROP, BACKDROP, Bitmap.Config.ARGB_8888)
    }

    /** Blurs a square image of [side] pixels in place, over [radius] pixels each way; the edges repeat. */
    internal fun boxBlur(pixels: IntArray, side: Int, radius: Int) {
        val line = IntArray(side)
        for (vertical in listOf(false, true)) {
            for (row in 0 until side) {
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
                    val count = 2 * radius + 1
                    val mean = (0xFF shl 24) or (red / count shl 16) or (green / count shl 8) or (blue / count)
                    pixels[if (vertical) at * side + row else row * side + at] = mean
                }
            }
        }
    }
}
