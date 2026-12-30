package com.onda.seaglass.recognition

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The songs recognised with the microphone, the last one first, as the iPhone's RecognizedList: one place for each song, the
 * most recent time it was heard.
 */
data class RecognizedList(val entries: List<Entry> = emptyList()) {
    data class Entry(val song: RecognizedSong, val date: Long) {
        val id: String get() = "${song.artist.lowercase()}|${song.title.lowercase()}"
    }

    fun add(song: RecognizedSong, date: Long): RecognizedList {
        val entry = Entry(song, date)
        return RecognizedList((listOf(entry) + entries.filterNot { it.id == entry.id }).take(LIMIT))
    }

    fun remove(id: String) = RecognizedList(entries.filterNot { it.id == id })

    fun toJson(): JSONArray = JSONArray().also { array ->
        for ((song, date) in entries) {
            array.put(
                JSONObject().put("title", song.title).put("artist", song.artist).put("date", date)
                    .putOpt("album", song.album).putOpt("artwork", song.artwork).putOpt("released", song.released)
                    .putOpt("label", song.label).putOpt("genre", song.genre),
            )
        }
    }

    companion object {
        const val LIMIT = 200

        fun of(array: JSONArray) = RecognizedList(
            (0 until array.length()).mapNotNull { index ->
                val json = array.optJSONObject(index) ?: return@mapNotNull null
                fun text(key: String) = json.optString(key).takeIf { it.isNotEmpty() }
                val title = text("title") ?: return@mapNotNull null
                Entry(RecognizedSong(title, text("artist").orEmpty(), text("album"), text("artwork"), text("released"), text("label"), text("genre")), json.optLong("date"))
            },
        )
    }
}

/** "Brani riconosciuti", kept only on this phone until the user takes them out. Used from the main thread. */
object RecognizedSongs {
    private var file: File? = null
    private val _list = MutableStateFlow(RecognizedList())
    val list: StateFlow<RecognizedList> = _list

    fun init(file: File) {
        this.file = file
        runCatching { _list.value = RecognizedList.of(JSONArray(file.readText())) }
    }

    fun add(song: RecognizedSong) = change(_list.value.add(song, System.currentTimeMillis()))
    fun remove(id: String) = change(_list.value.remove(id))
    fun clear() = change(RecognizedList())

    private fun change(list: RecognizedList) {
        _list.value = list
        val file = file ?: return
        runCatching {
            val temporary = File(file.path + ".tmp")
            temporary.writeText(list.toJson().toString())
            temporary.renameTo(file)
        }
    }
}
