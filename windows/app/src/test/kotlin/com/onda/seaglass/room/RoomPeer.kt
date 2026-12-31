package com.onda.seaglass.room

import com.onda.seaglass.audio.Player
import com.onda.seaglass.core.Prefs
import com.onda.seaglass.data.SongCache
import com.onda.seaglass.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/**
 * The app's real player and room in a process of its own, without a window or a sound card, for [TogetherTest]:
 * it does what it's told on its input and answers on its output. Songs are files made here, put where the app
 * keeps the songs heard lately, so nothing is asked of YouTube.
 */
object RoomPeer {
    const val LENGTH = 40.0

    fun song(index: Int) = Track("roomsong%03d".format(index), "Song $index", listOf("Seaglass"), duration = LENGTH)

    private fun wav(seconds: Double, note: Double, bpm: Double? = null): ByteArray {
        val rate = 48_000
        val frames = (seconds * rate).toInt()
        val data = ByteBuffer.allocate(44 + frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + frames * 4).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2)
            .putInt(rate).putInt(rate * 4).putShort(4).putShort(16).put("data".toByteArray()).putInt(frames * 4)
        for (i in 0 until frames) {
            val time = i.toDouble() / rate
            val click = if (bpm == null) 0.0 else {
                val beat = time * bpm / 60
                val within = (beat % 1) * 60 / bpm
                val frequency = if (beat.toInt() % 4 == 0) 60.0 else 2000.0
                if (within < 0.03) 0.55 * sin(2 * PI * frequency * within) * (1 - within / 0.03) else 0.0
            }
            val tone = (if (bpm == null) 0.3 else 0.05) * sin(2 * PI * note * time)
            val value = ((click + tone) * 32767).toInt().toShort()
            data.putShort(value).putShort(value)
        }
        return data.array()
    }

    @JvmStatic
    fun main(args: Array<String>) {
        com.onda.seaglass.data.Library.init()
        Player.headless = true
        Player.init()
        Prefs.autoRadio.value = false
        Prefs.transition.value = "automix"
        val rhythms = args.firstOrNull() == "rhythms"
        repeat(4) {
            val bpm = if (rhythms) 120.0 + 4 * it else null
            SongCache.store(song(it).videoId, "wav", wav(LENGTH, 220.0 + 40 * it, bpm))
        }
        println("ready")
        for (line in generateSequence(::readLine)) {
            val words = line.split(' ')
            val answer = runBlocking {
                withContext(Dispatchers.Main) {
                    when (words[0]) {
                        "play" -> Player.play(List(4) { song(it) }, words[1].toInt(), shuffled = false)
                        "open" -> ListenTogether.open(words[1])
                        "join" -> ListenTogether.join(words[1], words[2])
                        "watch" -> ListenTogether.join(words[1], words[2], listens = false)
                        "listens" -> ListenTogether.setListens(words[1] == "true")
                        "add" -> Player.addToQueue(listOf(song(words[1].toInt())))
                        "leave" -> ListenTogether.leave()
                        "toggle" -> Player.toggle()
                        "next" -> Player.next()
                        "seek" -> Player.seek(words[1].toDouble())
                        "remove" -> Player.removeFromQueue(Player.state.value.queue[words[1].toInt()].id)
                        "hiccup" -> Player.engine.pause()
                        "carry-on" -> Player.engine.resume()
                    }
                    // The place on the clock both processes share, so that asking one after the other doesn't count.
                    val state = Player.state.value
                    val place = Player.heard
                    val room = ListenTogether.state.value
                    listOf(
                        state.index, "%.4f".format(java.util.Locale.ROOT, place - System.currentTimeMillis() % 100_000_000 / 1000.0), "%.3f".format(java.util.Locale.ROOT, place),
                        state.isPlaying, room.info?.code, room.info?.holds, room.info?.people?.count { it.here }, room.info?.connected, state.queue.size, room.end, Player.engine.trim,
                        Player.engine.current != null, state.queue.joinToString(",") { it.track.videoId.takeLast(1) }, room.info?.by?.joinToString(",") { "${it ?: "-"}" }?.ifEmpty { "-" },
                        Player.engine.nextTransition?.plan?.style, Player.engine.mixing,
                    ).joinToString(" ")
                }
            }
            println(answer)
        }
        ListenTogether.shutdown()
        Thread.sleep(200)
        kotlin.system.exitProcess(0)
    }
}
