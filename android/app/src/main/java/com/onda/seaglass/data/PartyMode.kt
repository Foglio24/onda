package com.onda.seaglass.data

import com.onda.seaglass.core.tr
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** The moments of Modalità serata: how far AutoMix pushes its mixes, as a DJ builds an evening. */
enum class PartyPhase(
    /** As the iPhone stores it. */
    val key: String,
    /** The most bars of a mix on the beat. */
    val maxBars: Int,
    /** How far the next song's speed may change to lock the beats. */
    val maxRateChange: Double,
) {
    /** Aperitivo: long, soft mixes, the bass passed slowly. */
    WARM_UP("warmUp", 32, 0.06),
    /** Pista: mixes on the beat of up to 16 bars. */
    FLOOR("floor", 16, 0.08),
    /** Picco: short mixes of up to 8 bars, and a cut on the downbeat where the beats can't be matched. */
    PEAK("peak", 8, 0.10);

    val title: String
        get() = when (this) {
            WARM_UP -> tr("Aperitivo")
            FLOOR -> tr("Pista")
            PEAK -> tr("Picco")
        }

    val description: String
        get() = when (this) {
            WARM_UP -> tr("Aperitivo: mix lunghi e morbidi, fino a 32 battute quando il ritmo lo permette, con i bassi che passano piano.")
            FLOOR -> tr("Pista: mix a tempo fino a 16 battute, con i bassi che passano da un brano all'altro a metà del mix.")
            PEAK -> tr("Picco: mix brevi e decisi, fino a 8 battute, con l'uscita filtrata e stacchi sul battere quando i brani sono troppo lontani per andare a tempo.")
        }
}

/**
 * Modalità serata, as on the iPhone: AutoMix pushed further, for an evening. Off by default, and while it is off nothing
 * here is read and AutoMix plans as it always has. On, each mix is planned for the evening's moment ([PartyPhase]), chosen
 * by hand or following the evening's arc over the hours chosen, and the coming songs can be put in a DJ's order
 * ([PartyOrder]).
 */
object PartyMode {
    val HOURS = listOf(1, 2, 3, 4)

    data class Settings(
        val on: Boolean = false,
        /** Whether the moment follows the evening's arc, or stays the one chosen. */
        val automatic: Boolean = true,
        val hours: Int = 2,
        val phase: PartyPhase = PartyPhase.FLOOR,
        /** Whether the coming songs are put in a DJ's order when the evening, or a queue, starts. */
        val reorder: Boolean = true,
        /** When the evening started (milliseconds since 1970); 0 when it didn't. */
        val start: Long = 0,
    ) {
        val length: Double get() = hours * 3600.0
    }

    /**
     * Whether two songs of one album, one after the other, follow it as it is (and then run into each other, unmixed): not
     * in a playlist or shuffled, nor once the evening has put the coming songs in its own order ([reordered]).
     */
    fun playsAlbum(inPlaylist: Boolean, shuffled: Boolean, reordered: Boolean): Boolean = !inPlaylist && !shuffled && !reordered

    /** Where the evening is: 0 at its start, 1 at the end of the hours chosen (and after it). */
    fun progress(settings: Settings, now: Long): Double =
        if (settings.start <= 0 || settings.hours <= 0) 0.0 else ((now - settings.start) / 1000.0 / settings.length).coerceIn(0.0, 1.0)

    /** The moment at a point of the arc: the first 30 % Aperitivo, then Pista to 75 %, then Picco (until it is turned off). */
    fun phase(progress: Double): PartyPhase = if (progress < 0.3) PartyPhase.WARM_UP else if (progress < 0.75) PartyPhase.FLOOR else PartyPhase.PEAK

    /** The moment mixes are planned for now: the one chosen, or the arc's. */
    fun phase(settings: Settings, now: Long): PartyPhase = if (settings.automatic) phase(progress(settings, now)) else settings.phase

    /**
     * The energy the evening asks for, from 0 (its calmest songs) to 1, for the song at place [song] in the order: rising
     * with the arc, in waves of six songs (a DJ builds up, lets the floor breathe, then goes higher).
     */
    fun targetEnergy(progress: Double, song: Int): Double = (0.1 + 0.85 * progress.coerceIn(0.0, 1.0) + wave(song)).coerceIn(0.0, 1.0)

    /** The same for a moment chosen by hand: around a quarter, the middle or the top, in waves. */
    fun targetEnergy(phase: PartyPhase, song: Int): Double {
        val base = when (phase) {
            PartyPhase.WARM_UP -> 0.2
            PartyPhase.FLOOR -> 0.55
            PartyPhase.PEAK -> 0.85
        }
        return (base + wave(song)).coerceIn(0.0, 1.0)
    }

    private fun wave(song: Int) = 0.1 * sin(2 * PI * song / 6)
}

/**
 * The order Modalità serata gives the coming songs, the iPhone's: each song next to one close in tempo and key
 * ([MixOrder.cost]), and the energy following the evening. Only songs whose energy was measured move; the others stay in
 * their places. The same songs always give the same order.
 */
object PartyOrder {
    /** A song at its place in the stretch being ordered, with its length in seconds when known. */
    data class Item(val position: Int, val features: MixFeatures?, val duration: Double?)

    /** What the energy follows: the evening's arc (where it is when the first song plays), or a moment chosen by hand. */
    sealed interface Arc {
        data class Evening(val progress: Double, val length: Double) : Arc
        data class Moment(val phase: PartyPhase) : Arc
    }

    const val TYPICAL_LENGTH = 210.0
    /** How much fitting the song before counts against fitting the evening's energy. */
    private const val FIT = 0.55

    /** What the energy follows from [settings], for a stretch whose first song plays in [ahead] seconds. */
    fun arc(settings: PartyMode.Settings, now: Long, ahead: Double): Arc =
        if (settings.automatic) Arc.Evening(PartyMode.progress(settings, now) + ahead / settings.length, settings.length) else Arc.Moment(settings.phase)

    /** The stretch's places in the new order; [previous] is the song before it. */
    fun arrange(items: List<Item>, arc: Arc, previous: MixFeatures?): List<Int> {
        if (items.size <= 1) return items.map { it.position }
        // The energy as a rank within the stretch: the evening asks for more or less than the songs around, whatever
        // their loudness in decibels.
        val ranked = items.indices.filter { items[it].features?.energy != null }
            .sortedWith(compareBy({ items[it].features?.energy }, { items[it].position }))
        val rank = ranked.withIndex().associate { (place, index) -> index to if (ranked.size > 1) place.toDouble() / (ranked.size - 1) else 0.5 }
        val left = ranked.sortedBy { items[it].position }.toMutableList()
        var before = previous
        var elapsed = 0.0
        return items.indices.map { slot ->
            val chosen = if (items[slot].features?.energy == null) slot else {
                val target = when (arc) {
                    is Arc.Evening -> PartyMode.targetEnergy(arc.progress + if (arc.length > 0) elapsed / arc.length else 0.0, slot)
                    is Arc.Moment -> PartyMode.targetEnergy(arc.phase, slot)
                }
                // The cheapest; between equals, the one earlier in the queue.
                left.minBy { index ->
                    val features = items[index].features ?: MixFeatures()
                    FIT * (before?.let { MixOrder.cost(it, features) } ?: 0.5) + (1 - FIT) * abs(rank.getValue(index) - target)
                }.also(left::remove)
            }
            before = items[chosen].features
            elapsed += items[chosen].duration?.takeIf { it.isFinite() && it > 0 } ?: TYPICAL_LENGTH
            items[chosen].position
        }
    }
}

/** What became of putting the coming songs in order, for the page. */
sealed interface PartyStatus {
    data object Idle : PartyStatus
    data class Analysing(val done: Int, val total: Int) : PartyStatus
    /** [placed] of [total] songs moved by their analysis (the others kept their places). */
    data class Ordered(val placed: Int, val total: Int) : PartyStatus
    /** Fewer than two songs after the next one. */
    data object NothingToOrder : PartyStatus
    /** The coming songs aren't analysed yet. */
    data object NoneAnalysed : PartyStatus
    /** The queue changed while its songs were being looked at: nothing moved. */
    data object QueueChanged : PartyStatus

    val text: String?
        get() = when (this) {
            Idle -> null
            is Analysing -> tr("Analisi dei brani in coda: %lld di %lld", done, total)
            is Ordered ->
                if (placed == total) tr("Coda riordinata: %lld brani", placed)
                else tr("Coda riordinata: %lld brani su %lld. Gli altri restano al loro posto finché non vengono analizzati.", placed, total)
            NothingToOrder -> tr("Niente da riordinare: dopo il prossimo brano ce ne sono meno di due.")
            NoneAnalysed -> tr("I brani in coda non sono ancora analizzati: si riordinano quelli scaricati e quelli già ascoltati con AutoMix.")
            QueueChanged -> tr("La coda è cambiata nel frattempo: riprova.")
        }
}
