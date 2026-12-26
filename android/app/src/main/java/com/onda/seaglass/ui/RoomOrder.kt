package com.onda.seaglass.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.onda.seaglass.model.Track
import com.onda.seaglass.room.RoomInfo

// (The same file on Android and on Windows.)

/** A song still to come: its place in the room's queue, who added it, and what tells it from the same song added twice. */
internal class ComingSong(val track: Track, val by: Int?, val place: Int, val key: String)

internal fun coming(info: RoomInfo): List<ComingSong> {
    val seen = HashMap<String, Int>()
    return info.queue.mapIndexed { place, track ->
        val times = seen.merge(track.videoId, 1, Int::plus)
        ComingSong(track, info.by.getOrNull(place), place, "${track.videoId} $times")
    }.drop(info.index + 1)
}

/**
 * The songs to come while one is being moved by its handle: they make room for it here, and only where it's left is
 * told to the room. They stay as they were left until the room's queue changes, or for a moment when it doesn't.
 */
internal class QueueHold(val list: LazyListState) {
    var songs by mutableStateOf(emptyList<ComingSong>())
    var held by mutableStateOf<String?>(null)
    /** How far the song held is from where it would be. */
    var lift by mutableFloatStateOf(0f)
    /** The song held is at an end of the list, which scrolls under it. */
    var pulls by mutableStateOf(false)
    /** Times a song was left somewhere else. */
    var moves by mutableIntStateOf(0)

    /** The room's queue has changed: that's the order now. The song held may have gone, or be the one playing. */
    fun follow(info: RoomInfo) {
        songs = coming(info)
        if (songs.none { it.key == held }) drop()
    }

    fun drag(by: Float) {
        lift += by
        settle()
        pulls = pull() != 0f
    }

    fun drop() {
        held = null
        pulls = false
    }

    /** The song held goes where its middle is. */
    fun settle() {
        val me = here() ?: return
        val middle = me.offset + lift + me.size / 2
        val other = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key != held && middle >= it.offset && middle < it.offset + it.size && songs.any { song -> song.key == it.key } } ?: return
        val from = songs.indexOfFirst { it.key == held }
        val to = songs.indexOfFirst { it.key == other.key }
        if (from < 0 || to < 0) return
        // The list follows its first song on the screen, unless it's told to stay where it is.
        if (minOf(me.index, other.index) == list.firstVisibleItemIndex) list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        songs = songs.toMutableList().apply { add(to, removeAt(from)) }
        lift += me.offset - other.offset
    }

    /** How far to scroll now, the song held being at an end of the list. */
    fun pull(): Float {
        val me = here() ?: return 0f
        val top = me.offset + lift - list.layoutInfo.viewportStartOffset
        val bottom = me.offset + lift + me.size - list.layoutInfo.viewportEndOffset
        return if (top < 0) maxOf(top / 6, -24f) else if (bottom > 0) minOf(bottom / 6, 24f) else 0f
    }

    private fun here() = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == held }
}
