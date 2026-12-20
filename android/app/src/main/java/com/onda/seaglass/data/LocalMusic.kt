package com.onda.seaglass.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.onda.seaglass.model.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.text.Normalizer

/**
 * The music on the phone, as the iPhone's "File locali": the songs Android's media library knows
 * (what is in Music, Download and the other folders it reads), played from where they are. Seaglass
 * only reads them, with the permission the user gives: it never writes, copies, moves or deletes them,
 * and the files never leave the phone (a song's title and artist go only where any song's do: the
 * lyrics lookup, the artist's card under the classic player, Last.fm when it is connected, and the
 * library sync when the song is liked or saved).
 *
 * A song's ID is `local:<the media library's number>`, so it never looks like a YouTube video ID: the
 * player reads it from the phone (see `streamUri`), and what only works for YouTube songs (downloads,
 * the radio, AutoMix's mixes, the karaoke) leaves it alone.
 */
object LocalMusic {
    const val PREFIX = "local:"

    enum class State { NEEDS_PERMISSION, LOADING, READY }

    private val _tracks = MutableStateFlow<List<Track>>(emptyList())
    val tracks: StateFlow<List<Track>> = _tracks
    private val _state = MutableStateFlow(State.NEEDS_PERMISSION)
    val state: StateFlow<State> = _state

    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var reading: Job? = null
    /** Each song with its title, artists and album folded for the search (see [matches]), made with the list. */
    @Volatile private var index: List<Pair<Track, String>> = emptyList()
    private var observing = false

    /** What reads the phone's audio: the music permission from Android 13, the storage one before. */
    val permission: String
        get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    fun init(context: Context) {
        app = context.applicationContext
        if (allowed()) refresh()
    }

    fun allowed(): Boolean =
        ::app.isInitialized && ContextCompat.checkSelfPermission(app, permission) == PackageManager.PERMISSION_GRANTED

    fun isLocal(id: String): Boolean = id.startsWith(PREFIX)

    /** The song's file in the media library, for the player; null for any other song. */
    fun contentUri(id: String): Uri? {
        if (!isLocal(id)) return null
        val number = id.removePrefix(PREFIX).toLongOrNull() ?: return null
        return ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, number)
    }

    /** The app's context, for what reads these files (the player's data source). */
    val context: Context? get() = if (::app.isInitialized) app else null

    /** Reads the list again (after the permission is given, or when the media library changes). */
    fun refresh() {
        if (!allowed()) {
            _state.value = State.NEEDS_PERMISSION
            return
        }
        observe()
        if (_tracks.value.isEmpty()) _state.value = State.LOADING
        reading?.cancel()
        reading = scope.launch {
            val list = runCatching { query() }.getOrNull()
            if (list != null) {
                index = list.map { it to haystack(it) }
                _tracks.value = list
            }
            _state.value = State.READY
        }
    }

    /** Songs whose title, artists or album have all the query's words, ignoring case and accents. */
    fun matching(query: String, limit: Int): List<Track> {
        val words = words(query)
        if (words.isEmpty()) return emptyList()
        return index.asSequence().filter { (_, text) -> matches(text, words) }.map { it.first }.take(limit).toList()
    }

    fun words(query: String): List<String> = fold(query).split(' ').filter { it.isNotEmpty() }

    fun haystack(track: Track): String = fold("${track.title} ${track.artists.joinToString(" ")} ${track.album.orEmpty()}")

    fun matches(haystack: String, words: List<String>): Boolean = words.all { it in haystack }

    /** Follows the media library: a song added or removed shows here without a visit to Settings. */
    private fun observe() {
        if (observing) return
        observing = true
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            private var pending: Job? = null
            override fun onChange(selfChange: Boolean) {
                // A copy of a whole album changes the library once per file: read it once, after.
                pending?.cancel()
                pending = scope.launch {
                    delay(1500)
                    refresh()
                }
            }
        }
        runCatching { app.contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer) }
    }

    private fun query(): List<Track> {
        val columns = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DISPLAY_NAME,
        )
        // Music, not ringtones, notifications or voice notes; and not a few seconds of sound.
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 20000"
        val list = mutableListOf<Track>()
        app.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, columns, selection, null,
            "${MediaStore.Audio.Media.TITLE} COLLATE LOCALIZED ASC",
        )?.use { cursor ->
            val id = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val title = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artist = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val album = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumId = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val duration = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val name = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            while (cursor.moveToNext()) {
                val number = cursor.getLong(id)
                list += song(
                    number = number,
                    title = cursor.getString(title),
                    artist = cursor.getString(artist),
                    album = cursor.getString(album),
                    albumId = cursor.getLong(albumId),
                    durationMs = cursor.getLong(duration),
                    fileName = cursor.getString(name),
                )
            }
        }
        return list
    }

    /** One row of the media library as a song; tags it doesn't know are left empty, not "<unknown>". */
    fun song(number: Long, title: String?, artist: String?, album: String?, albumId: Long, durationMs: Long, fileName: String?): Track {
        fun known(value: String?) = value?.trim()?.takeIf { it.isNotEmpty() && it != MediaStore.UNKNOWN_STRING }
        val shownTitle = known(title) ?: fileName?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "—"
        return Track(
            videoId = "$PREFIX$number",
            title = shownTitle,
            artists = known(artist)?.let { listOf(it) } ?: emptyList(),
            album = known(album),
            duration = durationMs.takeIf { it > 0 }?.let { it / 1000.0 },
            artworkUrl = if (albumId > 0) "content://media/external/audio/albumart/$albumId" else null,
        )
    }

    private fun fold(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
}
