package com.onda.seaglass

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import com.onda.seaglass.core.L10n
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.NowPlayingWidget
import com.onda.seaglass.playback.PlaybackService
import com.onda.seaglass.playback.PlayerController
import com.onda.seaglass.playback.QuickPlay
import com.onda.seaglass.playback.WidgetAction
import com.onda.seaglass.playback.WidgetReceiver
import com.onda.seaglass.playback.Widgets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The Home screen's widgets: what they say, what their buttons send, and that every face can be drawn by the
 * launcher at its size (with SEAGLASS_RENDERS=<folder>, also as pictures to look at).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "it-w400dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetsCheck {
    private val context = RuntimeEnvironment.getApplication()
    private val density = context.resources.displayMetrics.density

    private fun drawn(views: RemoteViews, width: Int, height: Int, name: String): View {
        val view = views.apply(context, FrameLayout(context))
        val (w, h) = (width * density).toInt() to (height * density).toInt()
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
        val picture = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(picture))
        System.getenv("SEAGLASS_RENDERS")?.let { folder ->
            File(folder).mkdirs()
            File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return view
    }

    private fun View.text(id: Int) = findViewById<TextView>(id).text.toString()

    /** Every text, picture and button of [view] is whole: inside what holds it, which would cut it. */
    private fun assertFits(view: View, name: String) {
        if (view !is ViewGroup) return
        for (child in (0 until view.childCount).map(view::getChildAt).filter { it.visibility == View.VISIBLE }) {
            val what = "$name: " + if (child.id == View.NO_ID) child.javaClass.simpleName else context.resources.getResourceEntryName(child.id)
            assertTrue("$what is cut", child.left >= 0 && child.top >= 0 && child.right <= view.width && child.bottom <= view.height)
            if (child is TextView) assertTrue("$what has no room", child.width > 0 && child.height >= child.lineHeight)
            assertFits(child, name)
        }
    }

    private val cover: Bitmap by lazy {
        val source = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, 400f, 300f, Color.rgb(255, 120, 60), Color.rgb(90, 40, 200), Shader.TileMode.CLAMP) }
        Canvas(source).drawRect(0f, 0f, 400f, 300f, paint)
        Widgets.rounded(source)
    }

    private val face get() = Widgets.Face("Un titolo piuttosto lungo che va a capo", "Artista d'esempio", playing = true, cover, androidx.compose.ui.graphics.Color(0xFFE0603C))

    private class Size(val layout: Int, val lines: Int, val width: Int, val height: Int, val name: String, val narrow: Boolean = false)

    private val faces = listOf(
        Size(R.layout.widget_playing_small, 2, 160, 160, "small"),
        Size(R.layout.widget_playing_bar, 1, 340, 72, "bar"),
        Size(R.layout.widget_playing_wide, 2, 340, 160, "wide"),
        // The smallest each is chosen for (see Widgets.playing).
        Size(R.layout.widget_playing_small, 1, 130, 118, "small-least"),
        Size(R.layout.widget_playing_small, 2, 130, 142, "small-two-least"),
        Size(R.layout.widget_playing_bar, 1, 180, 56, "bar-narrow", narrow = true),
        Size(R.layout.widget_playing_bar, 1, 236, 56, "bar-least"),
        Size(R.layout.widget_playing_wide, 1, 302, 134, "wide-least"),
        Size(R.layout.widget_playing_wide, 2, 302, 146, "wide-two-least"),
    )

    @Test
    fun theSongPlaying() {
        for (size in faces) {
            val name = size.name
            val view = drawn(Widgets.playing(context, face, size.layout, size.lines, size.narrow), size.width, size.height, "playing-$name")
            assertEquals(face.title, view.text(R.id.widget_title))
            assertEquals("Artista d'esempio", view.text(R.id.widget_artist))
            assertTrue(name, view.findViewById<View>(R.id.widget_play).hasOnClickListeners())
            assertFits(view, name)
        }
    }

    @Test
    fun nothingPlaying() {
        for (size in faces) {
            val name = size.name
            val view = drawn(Widgets.playing(context, Widgets.Face(null, "", playing = false), size.layout, size.lines, size.narrow), size.width, size.height, "nothing-$name")
            assertEquals("Niente in riproduzione", view.text(R.id.widget_title))
            assertEquals("Apri Seaglass", view.text(R.id.widget_artist))
            assertFits(view, name)
        }
    }

    @Test
    fun quickPlay() {
        for ((layout, size, name) in listOf(
            Triple(R.layout.widget_quick, 160 to 160, "tall"), Triple(R.layout.widget_quick_bar, 340 to 72, "bar"),
            Triple(R.layout.widget_quick, 130 to 112, "tall-least"), Triple(R.layout.widget_quick_bar, 245 to 56, "bar-least"),
        )) {
            val view = drawn(Widgets.quick(context, layout), size.first, size.second, "quick-$name")
            assertEquals("Preferiti", view.text(R.id.widget_favourites_text))
            for (id in listOf(R.id.widget_favourites, R.id.widget_playlist, R.id.widget_radio)) assertTrue(view.findViewById<View>(id).hasOnClickListeners())
            assertFits(view, name)
        }
    }

    @Test
    fun aButtonTellsTheReceiverWhatToDo() {
        // No player here: only what is sent matters.
        shadowOf(context).declareComponentUnbindable(ComponentName(context, PlaybackService::class.java))
        PlayerController.init(context)
        val view = drawn(Widgets.playing(context, face, R.layout.widget_playing_wide), 340, 160, "buttons")
        for ((id, action) in listOf(R.id.widget_play to WidgetAction.TOGGLE, R.id.widget_next to WidgetAction.NEXT, R.id.widget_previous to WidgetAction.PREVIOUS)) {
            shadowOf(context).clearBroadcastIntents()
            view.findViewById<View>(id).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val sent = shadowOf(context).broadcastIntents.single()
            assertEquals(ComponentName(context, WidgetReceiver::class.java), sent.component)
            assertEquals(action.name, sent.action)
        }
        view.performClick()
        assertEquals(MainActivity::class.java.name, shadowOf(context).nextStartedActivity.component?.className)
    }

    @Test
    fun onScreenItFollowsTheMusic() {
        val manager = AppWidgetManager.getInstance(context)
        val id = shadowOf(manager).createWidget(NowPlayingWidget::class.java, R.layout.widget_playing_wide)
        fun title(): String {
            shadowOf(Looper.getMainLooper()).idle()
            return shadowOf(manager).getViewFor(id).text(R.id.widget_title)
        }
        assertEquals("Niente in riproduzione", title())
        Widgets.show(context, Track("v1", "Primo", listOf("Artista")), playing = true)
        assertEquals("Primo", title())
        // The service closes: the last song stays, to take up again.
        Widgets.show(context, null, playing = false)
        assertEquals("Primo", title())
        Widgets.show(context, Track("v2", "Secondo", listOf("Artista")), playing = true)
        assertEquals("Secondo", title())
    }

    @Test
    fun theirNamesAreTheAppsOwnWords() {
        val folders = mapOf(
            "en" to "values", "fr" to "values-fr", "es" to "values-es", "de" to "values-de", "pt" to "values-pt", "zh-Hans" to "values-zh-rCN",
            "ja" to "values-ja", "ru" to "values-ru", "tr" to "values-tr", "ar" to "values-ar",
        )
        fun strings(folder: String) = Regex("""<string name="([^"]+)">(.*)</string>""").findAll(File("src/main/res/$folder/strings.xml").readText())
            .associate { it.groupValues[1] to it.groupValues[2].replace("\\'", "'").replace("&amp;", "&") }
        val italian = strings("values-it")
        assertEquals(12, italian.size)
        for ((language, folder) in folders) {
            val table = L10n.parse(File("../../Seaglass/Resources/$language.lproj/Localizable.strings").readText())
            val names = strings(folder)
            assertEquals(folder, italian.keys, names.keys)
            for ((name, text) in italian) table[text]?.let { assertEquals("$folder: $name", it, names[name]) }
        }
    }

    @Test
    fun whatTheButtonsPlay() {
        val songs = (1..40).map { Track("v$it", "Brano $it", listOf("Artista")) }
        assertEquals("one of the last ones, not the one playing", "v2", QuickPlay.radioSeed(songs, emptyList(), "v1") { 0 }?.videoId)
        assertEquals("v25", QuickPlay.radioSeed(songs, emptyList(), null) { it - 1 }?.videoId)
        assertEquals("nothing listened to: a favourite", "v3", QuickPlay.radioSeed(emptyList(), listOf(songs[2]), null) { 0 }?.videoId)
        assertNull(QuickPlay.radioSeed(emptyList(), emptyList(), null) { 0 })
        assertNotNull(PlayerController)
    }
}
