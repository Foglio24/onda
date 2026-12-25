package com.onda.seaglass.playback

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import com.onda.seaglass.MainActivity
import com.onda.seaglass.R
import com.onda.seaglass.core.L10n
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Prefs
import com.onda.seaglass.model.Track
import com.onda.seaglass.model.resizedArtwork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.max

/** What a widget's button does. */
enum class WidgetAction(val startsMusic: Boolean) {
    TOGGLE(false), PREVIOUS(false), NEXT(false), FAVOURITES(true), PLAYLIST(true), RADIO(true);

    suspend fun run() {
        val nothing = PlayerController.state.value.current == null
        when (this) {
            TOGGLE -> QuickPlay.toggle()
            // With nothing in the queue there is no song beside: what was playing last comes back.
            PREVIOUS -> if (nothing) QuickPlay.toggle() else PlayerController.previous()
            NEXT -> if (nothing) QuickPlay.toggle() else PlayerController.next()
            FAVOURITES -> QuickPlay.favourites()
            PLAYLIST -> QuickPlay.playlist()
            RADIO -> QuickPlay.radio()
        }
    }
}

/**
 * The widgets of the Home screen, as the iPhone's: "In riproduzione" (the song playing, its cover and its
 * controls) and "Avvio rapido" (the favourites, the last playlist and a radio at one touch). They are redrawn
 * only when what they show changes, by whoever changes it: nothing wakes the phone up for them. Main thread.
 */
object Widgets {
    /** What "In riproduzione" shows. */
    data class Face(val title: String?, val artist: String, val playing: Boolean, val cover: Bitmap? = null, val tint: Color? = null)

    private data class Shown(val track: Track?, val playing: Boolean)

    /** A cover's pixels: sharp at the widgets' largest, and well under what Android lets a widget hold. */
    private const val COVER = 312
    /** The corners of the cover's picture, of the side. */
    private const val COVER_CORNER = 0.115f

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var shown: Shown? = null
    private var drawing: Job? = null
    /** The last cover drawn, for the changes that come with the same song. */
    private var cover: Triple<String, Bitmap, Color?>? = null

    /** What plays now, from the service; without a [track] (the service is closing) the last one stays. */
    fun show(context: Context, track: Track?, playing: Boolean) {
        val next = Shown(track ?: shown?.track, playing)
        if (next == shown) return
        shown = next
        drawPlaying(context.applicationContext)
    }

    /** Both widgets again: the theme's colour or the language may have changed. */
    fun refresh(context: Context) {
        drawPlaying(context.applicationContext)
        drawQuick(context.applicationContext)
    }

    private fun ids(context: Context, widget: Class<*>): IntArray =
        AppWidgetManager.getInstance(context)?.getAppWidgetIds(ComponentName(context, widget)) ?: IntArray(0)

    internal fun drawQuick(context: Context) {
        val ids = ids(context, QuickPlayWidget::class.java)
        if (ids.isEmpty()) return
        val manager = AppWidgetManager.getInstance(context)
        ids.forEach { manager.updateAppWidget(it, quick(context, manager.getAppWidgetOptions(it))) }
    }

    internal fun drawPlaying(context: Context): Job? {
        val ids = ids(context, NowPlayingWidget::class.java)
        if (ids.isEmpty()) return null
        // The launcher woke the app up: what was playing when it was last open.
        val now = shown ?: Shown(PlayerController.resumePoint()?.track, playing = false).also { shown = it }
        drawing?.cancel()
        return scope.launch {
            val track = now.track
            val url = track?.largeArtwork
            val known = cover?.takeIf { it.first == url }
            val face = Face(track?.title, track?.artist.orEmpty(), now.playing, known?.second, known?.third)
            put(context, ids, face)
            if (url == null || known != null) return@launch
            val picture = picture(context, url) ?: return@launch
            val tint = CoverTones.tone(context, url)?.tint
            cover = Triple(url, picture, tint)
            put(context, ids, face.copy(cover = picture, tint = tint))
        }.also { drawing = it }
    }

    private fun put(context: Context, ids: IntArray, face: Face) {
        val manager = AppWidgetManager.getInstance(context)
        ids.forEach { manager.updateAppWidget(it, playing(context, face, manager.getAppWidgetOptions(it))) }
    }

    // MARK: Drawing

    /** The layouts by the size they are for: Android 12 and later choose by themselves among them, earlier versions are told. */
    private fun sized(options: Bundle?, layouts: List<Pair<SizeF, () -> RemoteViews>>): RemoteViews {
        if (Build.VERSION.SDK_INT >= 31) return RemoteViews(layouts.associate { (size, views) -> size to views() })
        val width = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)?.takeIf { it > 0 }?.toFloat() ?: 250f
        val height = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)?.takeIf { it > 0 }?.toFloat() ?: 110f
        return (layouts.lastOrNull { (size, _) -> size.width <= width && size.height <= height } ?: layouts.first()).second()
    }

    fun playing(context: Context, face: Face, options: Bundle? = null): RemoteViews = sized(
        options,
        listOf(
            SizeF(110f, 40f) to { playing(context, face, R.layout.widget_playing_bar, narrow = true) },
            SizeF(236f, 40f) to { playing(context, face, R.layout.widget_playing_bar) },
            SizeF(110f, 118f) to { playing(context, face, R.layout.widget_playing_small) },
            SizeF(110f, 142f) to { playing(context, face, R.layout.widget_playing_small, titleLines = 2) },
            SizeF(302f, 134f) to { playing(context, face, R.layout.widget_playing_wide) },
            SizeF(302f, 146f) to { playing(context, face, R.layout.widget_playing_wide, titleLines = 2) },
        ),
    )

    fun playing(context: Context, face: Face, layout: Int, titleLines: Int = 1, narrow: Boolean = false): RemoteViews = RemoteViews(context.packageName, layout).apply {
        L10n.load(context)
        val tint = background(face.tint)
        val nothing = face.title.isNullOrEmpty()
        setTextViewText(R.id.widget_title, if (nothing) tr("Niente in riproduzione") else face.title)
        setInt(R.id.widget_title, "setMaxLines", titleLines)
        setTextViewText(R.id.widget_artist, if (nothing) tr("Apri Seaglass") else face.artist)
        setViewVisibility(R.id.widget_artist, if (nothing || face.artist.isNotEmpty()) View.VISIBLE else View.GONE)
        // Where there isn't room for both, the title rather than the cover.
        setViewVisibility(R.id.widget_cover, if (narrow) View.GONE else View.VISIBLE)
        if (face.cover != null) setImageViewBitmap(R.id.widget_cover, face.cover) else setImageViewResource(R.id.widget_cover, R.drawable.widget_cover)
        setImageViewResource(R.id.widget_play, if (face.playing) R.drawable.ic_widget_pause else R.drawable.ic_car_play)
        // The symbol in the face's colour on its white disc, dark enough to be seen there.
        setInt(R.id.widget_play, "setColorFilter", lerp(tint, Color.Black, 0.35f).toArgb())
        setContentDescription(R.id.widget_play, tr("Riproduci o metti in pausa"))
        button(context, R.id.widget_play, WidgetAction.TOGGLE)
        if (layout != R.layout.widget_playing_small) {
            setContentDescription(R.id.widget_next, tr("Brano successivo"))
            button(context, R.id.widget_next, WidgetAction.NEXT)
        }
        if (layout == R.layout.widget_playing_wide) {
            setContentDescription(R.id.widget_previous, tr("Brano precedente"))
            button(context, R.id.widget_previous, WidgetAction.PREVIOUS)
        }
        opensPlayer(context)
    }

    fun quick(context: Context, options: Bundle? = null): RemoteViews = sized(
        options,
        listOf(
            SizeF(110f, 40f) to { quick(context, R.layout.widget_quick_bar) },
            SizeF(110f, 112f) to { quick(context, R.layout.widget_quick) },
        ),
    )

    fun quick(context: Context, layout: Int): RemoteViews = RemoteViews(context.packageName, layout).apply {
        L10n.load(context)
        background(null)
        setTextViewText(R.id.widget_favourites_text, tr("Preferiti"))
        setTextViewText(R.id.widget_playlist_text, tr("Ultima playlist"))
        setTextViewText(R.id.widget_radio_text, tr("Radio"))
        button(context, R.id.widget_favourites, WidgetAction.FAVOURITES)
        button(context, R.id.widget_playlist, WidgetAction.PLAYLIST)
        button(context, R.id.widget_radio, WidgetAction.RADIO)
        opensPlayer(context)
    }

    /** The face in the cover's colour, or the theme's. */
    private fun RemoteViews.background(tint: Color?): Color {
        val color = tint ?: Prefs.accent.value.color
        setInt(R.id.widget_tint, "setColorFilter", lerp(color, Color.Black, 0.18f).toArgb())
        return color
    }

    private fun RemoteViews.button(context: Context, id: Int, action: WidgetAction) {
        val intent = Intent(context, WidgetReceiver::class.java).setAction(action.name).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        setOnClickPendingIntent(
            id, PendingIntent.getBroadcast(context, action.ordinal, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
    }

    private fun RemoteViews.opensPlayer(context: Context) {
        val intent = Intent(context, MainActivity::class.java).putExtra(MainActivity.OPEN_PLAYER, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        setOnClickPendingIntent(
            android.R.id.background, PendingIntent.getActivity(context, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
    }

    /** The cover at [url], square and with round corners. */
    private suspend fun picture(context: Context, url: String): Bitmap? = runCatching {
        val request = ImageRequest.Builder(context).data(resizedArtwork(url, COVER) ?: url).allowHardware(false).size(COVER).build()
        SingletonImageLoader.get(context).execute(request).image?.toBitmap()?.let(::rounded)
    }.getOrNull()

    internal fun rounded(source: Bitmap): Bitmap {
        val side = COVER.toFloat()
        val scale = max(side / source.width, side / source.height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        paint.shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(
                Matrix().apply {
                    setScale(scale, scale)
                    postTranslate((side - source.width * scale) / 2, (side - source.height * scale) / 2)
                },
            )
        }
        return Bitmap.createBitmap(COVER, COVER, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawRoundRect(0f, 0f, side, side, side * COVER_CORNER, side * COVER_CORNER, paint)
        }
    }

    /** Runs [work] for a broadcast, which would otherwise be over (and the app with it) before the work is. */
    internal fun BroadcastReceiver.whileReceiving(limitMs: Long, work: suspend () -> Unit) {
        // Null when a check calls the receiver by itself.
        val pending: BroadcastReceiver.PendingResult? = goAsync()
        scope.launch {
            try {
                withTimeoutOrNull(limitMs) { work() }
            } finally {
                pending?.finish()
            }
        }
    }
}

/** "In riproduzione". */
class NowPlayingWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = draw(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle?) = draw(context)

    private fun draw(context: Context) = with(Widgets) {
        val drawing = drawPlaying(context.applicationContext) ?: return@with
        whileReceiving(8_000) { drawing.join() }
    }
}

/** "Avvio rapido". */
class QuickPlayWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.drawQuick(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle?) = Widgets.drawQuick(context)
}

/** The widgets' buttons: the player is started if needed, and the app kept alive until the music has begun. */
class WidgetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = WidgetAction.entries.firstOrNull { it.name == intent.action } ?: return
        with(Widgets) {
            // Android allows ten seconds.
            whileReceiving(8_500) {
                PlayerController.connected()
                action.run()
                if (action.startsMusic) PlayerController.state.first { it.isPlaying }
            }
        }
    }
}
