package com.onda.seaglass

import com.onda.seaglass.data.DailyMixPlanner
import com.onda.seaglass.data.DailyRandom
import com.onda.seaglass.data.ListenEvent
import com.onda.seaglass.data.ListeningLog
import com.onda.seaglass.data.RecommendationMixer
import com.onda.seaglass.data.SmartCollections
import com.onda.seaglass.data.TasteProfile
import com.onda.seaglass.model.Track
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The iPhone app's recommendation rules (Tools/RecommendationCheck), without the network. */
class TasteCheck {
    private fun track(id: String, artist: String, length: Double = 200.0) = Track(id, "Song $id", listOf(artist), duration = length)

    private val now = 1_800_000_000_000L
    private val day = 86_400_000L

    @Test
    fun dailyRandomIsTheSameForADayAndSalt() {
        val a = DailyRandom(100, "mixes").let { r -> List(4) { r.next() } }
        assertEquals(a, DailyRandom(100, "mixes").let { r -> List(4) { r.next() } })
        assertNotEquals(a, DailyRandom(101, "mixes").let { r -> List(4) { r.next() } })
        assertNotEquals(a, DailyRandom(100, "picks").let { r -> List(4) { r.next() } })
        // SplitMix64's published first value from 0, and the iPhone's DailyRandom for day 100 and "mixes".
        assertEquals(java.lang.Long.parseUnsignedLong("16294208416658607535"), SplitMix(0).next())
        assertEquals(java.lang.Long.parseUnsignedLong("8841540484441791654"), DailyRandom(100, "mixes").next())

        val counter = DailyRandom(1, "weights")
        val heavy = (0 until 2000).count { counter.sample(listOf("heavy" to 9.0, "light" to 1.0), 1) == listOf("heavy") }
        assertTrue("a weight of 9 against 1 is drawn about 90% of the time: $heavy", heavy in 1651..1949)
        assertEquals("a draw never repeats an item", 3, counter.sample((0 until 10).map { it to 1.0 }, 3).toSet().size)
        assertTrue("zero and negative weights are never drawn", counter.sample(listOf(1 to 0.0, 2 to -1.0), 2).isEmpty())
    }

    /** SplitMix64 from a raw state, to check the constants against the published algorithm. */
    private class SplitMix(private var state: Long) {
        fun next(): Long {
            state += -0x61c8864680b583ebL
            var z = state
            z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
            z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
            return z xor (z ushr 31)
        }
    }

    private val loved = track("loved", "Daft Punk")
    private val skipped = track("skipped", "Daft Punk")
    private val old = track("old", "Justice")
    private val recent = track("recent", "Justice")
    private val events = listOf(
        ListenEvent("skipped", "Daft Punk", now - 2 * day, 10.0, 200.0, true),
        ListenEvent("skipped", "Daft Punk", now - 1 * day, 5.0, 200.0, true),
        ListenEvent("old", "Justice", now - 90 * day, 200.0, 200.0, false),
        ListenEvent("recent", "Justice", now - 1 * day, 200.0, 200.0, false),
    )
    private val profile = TasteProfile(events, listOf(recent, skipped, old), listOf(loved), emptyList(), emptyList(), now = now)

    @Test
    fun tasteProfile() {
        assertTrue("a liked song counts more than one play", profile.score(loved) > profile.score(recent))
        assertTrue("a play three months ago counts much less than yesterday's", profile.score(recent) > profile.score(old) * 4)
        assertTrue("skipped songs score below zero", profile.score(skipped) < 0)
        assertTrue("two skips in a month mark a song as disliked", profile.isDisliked(skipped) && !profile.isDisliked(recent))
        assertTrue(profile.wasPlayed(recent, 2 * day, now) && !profile.wasPlayed(old, 2 * day, now))
        assertFalse("disliked songs are not favourites", profile.favourites.contains(skipped))
    }

    private val artistNames = listOf("Daft Punk", "Justice", "Air", "Phoenix", "Kavinsky", "Cassius", "Sebastian", "Breakbot", "Madeon", "Uffie", "Busy P", "Mr. Oizo")
    private val taste: TasteProfile by lazy {
        val library = mutableListOf<Track>()
        val liked = mutableListOf<Track>()
        for ((rank, name) in artistNames.withIndex()) {
            for (song in 0 until 3) {
                val item = track("$rank-$song", name)
                library += item
                if (song < maxOf(0, 3 - rank / 4)) liked += item
            }
        }
        TasteProfile(emptyList(), library, liked, emptyList(), emptyList(), now = now)
    }

    @Test
    fun dailyMixes() {
        val today = DailyMixPlanner.plan(taste, 500)
        assertEquals("the mixes stay the same all day", today, DailyMixPlanner.plan(taste, 500))
        assertEquals("six daily mixes", 6, today.size)
        assertTrue("each mix starts from three of its artist's songs", today.all { mix -> mix.seeds.size == 3 && mix.seeds.all { it.primaryArtist == mix.artist } })
        assertEquals("no artist has two mixes", today.size, today.map { it.artist }.toSet().size)

        var changedDays = 0
        var topArtistDays = 0
        val seen = HashSet<String>()
        var previous = DailyMixPlanner.plan(taste, 999).map { it.artist }.toSet()
        for (number in 1000L until 1030L) {
            val artists = DailyMixPlanner.plan(taste, number).map { it.artist }.toSet()
            if (artists != previous) changedDays++
            if ("Daft Punk" in artists) topArtistDays++
            seen += artists
            previous = artists
        }
        assertTrue("the mixes change from one day to the next: $changedDays", changedDays >= 25)
        assertTrue("the favourite artist has a mix on many days: $topArtistDays", topArtistDays >= 12)
        assertTrue("over a month most artists get a mix: ${seen.size}", seen.size >= 10)
        val monday = DailyMixPlanner.plan(taste, 2000).flatMap { it.seeds }.map { it.videoId }.toSet()
        val tuesday = DailyMixPlanner.plan(taste, 2001).flatMap { it.seeds }.map { it.videoId }.toSet()
        assertNotEquals("the songs the mixes start from change too", monday, tuesday)
    }

    @Test
    fun puttingMixesTogether() {
        val radioA = (0 until 30).map { track("a$it", "Other") }
        val radioB = (0 until 30).map { track("b$it", "Other") }
        val favourites = listOf(track("fav1", "Daft Punk"), track("fav2", "Daft Punk"), skipped)
        val mix = RecommendationMixer.dailyMix(listOf(radioA + skipped, radioB), favourites, profile, 7, "Daft Punk", now = now)
        assertEquals("a mix has 50 songs", 50, mix.size)
        assertEquals("no song twice", mix.size, mix.map { it.videoId }.toSet().size)
        assertTrue("it opens with one of the artist's favourites", mix.first().videoId.startsWith("fav"))
        assertFalse("songs skipped twice lately are left out", mix.contains(skipped))
        assertNotEquals(mix, RecommendationMixer.dailyMix(listOf(radioA, radioB), favourites, profile, 8, "Daft Punk", now = now))
        assertEquals(listOf("1", "3", "2"), RecommendationMixer.interleave(listOf(listOf(track("1", "x"), track("2", "x")), listOf(track("3", "x")))).map { it.videoId })

        val seeds = RecommendationMixer.pickSeeds(taste, 3, "daily")
        assertEquals(4, seeds.size)
        assertEquals("the same seeds all day", seeds, RecommendationMixer.pickSeeds(taste, 3, "daily"))
        assertNotEquals("pulling down draws other seeds", seeds, RecommendationMixer.pickSeeds(taste, 3, "refresh"))
        val picks = RecommendationMixer.quickPicks(listOf(listOf(recent) + radioA, radioB), seeds, profile, 3, "daily", now = now)
        assertEquals("twenty picks", 20, picks.size)
        assertFalse("songs played in the last week are left out of the picks", picks.contains(recent))
        assertTrue("the seeds themselves are not picks", picks.none { it in seeds })
    }

    @Test
    fun followedArtistsAndSavedAlbums() {
        val followedSongs = listOf(track("f1", "Måneskin"), track("f2", "Måneskin"), track("f3", "Måneskin"))
        val withFollowed = TasteProfile(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), listOf("Måneskin" to followedSongs), listOf("Daft Punk"), now)
        val artist = withFollowed.artists.first { it.name == "Måneskin" }
        assertTrue(artist.tracks.size == 3 && artist.score > 0)
        assertTrue(DailyMixPlanner.plan(withFollowed, 500).any { it.artist == "Måneskin" })
        assertTrue(withFollowed.artists.any { it.name == "Daft Punk" && it.score == 1.0 && it.tracks.isEmpty() })
        val likedAndFollowed = TasteProfile(emptyList(), emptyList(), listOf(track("l1", "Air"), track("l2", "Air")), emptyList(), emptyList(), listOf("Måneskin" to followedSongs), now = now)
        assertEquals("two liked songs weigh more than following an artist", "Air", likedAndFollowed.artists.first().name)
    }

    @Test
    fun forgottenFavourites() {
        val a = track("a", "x")
        val b = track("b", "x")
        val c = track("c", "x")
        // No log: the favourites not in the history.
        assertEquals(listOf(b, c), SmartCollections.forgottenFavourites(listOf(a, b, c), emptyList(), listOf(a)).tracks)
        val log = listOf(
            ListenEvent("a", "x", now, 200.0, 200.0, false),
            ListenEvent("a", "x", now + day, 200.0, 200.0, false),
            ListenEvent("b", "x", now, 200.0, 200.0, false),
            // Started and left at once: not a listen.
            ListenEvent("c", "x", now, 3.0, 200.0, false),
        )
        val forgotten = SmartCollections.forgottenFavourites(listOf(a, b, c), log, emptyList())
        assertEquals("the least listened first", listOf(c, b), forgotten.tracks)
        assertEquals(now, forgotten.since)
        assertEquals(mapOf("c" to 0, "b" to 1), forgotten.listens)
    }

    @Test
    fun readsTheLogItWrites() {
        val array = JSONArray("""[{"videoId":"a","artist":"x","date":5,"listened":12.5,"length":200,"skipped":true,"title":"T"},{"artist":"no id"},{"videoId":"b","date":6}]""")
        val parsed = ListeningLog.parse(array)
        assertEquals(2, parsed.size)
        assertEquals(ListenEvent("a", "x", 5, 12.5, 200.0, true, "T"), parsed[0])
        assertEquals(ListenEvent("b", "", 6, 0.0, null, false, null), parsed[1])
    }
}
