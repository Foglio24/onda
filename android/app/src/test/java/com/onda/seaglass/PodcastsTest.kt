package com.onda.seaglass

import com.onda.seaglass.account.LibraryMerge
import com.onda.seaglass.account.LibrarySnapshot
import com.onda.seaglass.data.PodcastChapter
import com.onda.seaglass.data.PodcastEpisode
import com.onda.seaglass.data.PodcastShelfState
import com.onda.seaglass.data.PodcastShow
import com.onda.seaglass.data.Podcasts
import com.onda.seaglass.model.Track
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Podcasts: chapters, lengths, YouTube Music's answers, where each episode was left, and what the account keeps. */
class PodcastsTest {
    private val show = PodcastShow("MPSPshow", "Il podcast", "Autrice", "https://i/show.jpg")
    private fun episode(id: String, length: Double? = null) = PodcastEpisode(id, "Puntata $id", show.title, show.id, listedLength = length)

    @Test
    fun chaptersAreReadFromTheDescription() {
        fun titles(notes: String) = PodcastChapter.chapters(notes).map { it.time.toInt() to it.title }
        assertEquals(
            listOf(0 to "Intro", 750 to "Ospite", 3723 to "Domande"),
            titles("Di cosa si parla\n00:00 Intro\n(12:30) - Ospite\n[1:02:03] Domande\nCiao"),
        )
        assertEquals("the time after the title", listOf(0 to "Intro", 90 to "Uno", 200 to "Due"), titles("Intro - 0:00\nUno 1:30\nDue | 3:20"))
        assertEquals("a reference isn't a list", emptyList<Pair<Int, String>>(), titles("Al minuto 12:30 si ride\n0:00 Intro"))
        assertEquals("a list that starts late isn't one", emptyList<Pair<Int, String>>(), titles("10:00 A\n11:00 B\n12:00 C"))
        assertEquals("a second list is left out", 3, titles("0:00 A\n1:00 B\n2:00 C\n0:30 Sponsor\n5:00 D").size)
        assertNull("no such time", PodcastChapter.seconds("1:75"))
        val chapters = PodcastChapter.chapters("0:00 A\n1:00 B\n2:00 C")
        assertEquals(1, PodcastChapter.at(60.0, chapters))
        assertEquals(0, PodcastChapter.at(30.0, chapters))
    }

    @Test
    fun lengthsAreReadInSeveralLanguages() {
        assertEquals(34 * 60.0, Podcasts.listedLength("34 min"))
        assertEquals(2 * 3600 + 43 * 60.0, Podcasts.listedLength("2 h 43 min"))
        assertEquals(3600 + 5 * 60.0, Podcasts.listedLength("1 hr 5 min"))
        assertEquals(45.0, Podcasts.listedLength("45 sec"))
        assertNull(Podcasts.listedLength("ieri"))
    }

    @Test
    fun episodesAreFoundInASearch() {
        val json = JSONObject(
            """{"contents":{"list":[
            {"musicResponsiveListItemRenderer":{"playlistItemData":{"videoId":"abcdefghijk"},"flexColumns":[
              {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"Prima puntata","navigationEndpoint":{"watchEndpoint":{"videoId":"abcdefghijk"}}}]}}},
              {"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"22 ott"},{"text":" • "},{"text":"Il podcast","navigationEndpoint":{"browseEndpoint":{"browseId":"MPSPshow"}}}]}}}]}},
            {"musicResponsiveListItemRenderer":{"flexColumns":[]}},
            {"musicResponsiveListItemRenderer":{}}]}}""",
        )
        val found = Podcasts.parseEpisodes(json)
        assertEquals("rows that can't be read are left out", 1, found.size)
        assertEquals("Prima puntata", found[0].title)
        assertEquals("Il podcast", found[0].showTitle)
        assertEquals("MPSPshow", found[0].showId)
        assertEquals("22 ott", found[0].date)
        assertTrue("nothing is a crash", Podcasts.parseEpisodes(JSONObject()).isEmpty() && Podcasts.parseShelves(JSONObject()).isEmpty() && Podcasts.parseShows(JSONObject()).isEmpty())
        assertNull(Podcasts.parsePage("MPSPshow", JSONObject()))
    }

    @Test
    fun followedPodcastsComeFirstAndGoAgain() {
        val other = PodcastShow("MPSPother", "Altro")
        val state = PodcastShelfState().toggleFollow(show).toggleFollow(other)
        assertEquals(listOf(other, show), state.followed)
        assertTrue(state.isFollowing(show.id))
        assertFalse(state.toggleFollow(show).isFollowing(show.id))
    }

    @Test
    fun anEpisodeStartsAgainWhereItWasLeft() {
        val first = episode("a", 600.0)
        var state = PodcastShelfState().played(first)
        assertNull("never started", state.startTime("a"))
        assertNull(state.fraction(first))
        state = state.note("a", 5.0, 600.0)
        assertNull("only just started", state.startTime("a"))
        state = state.note("a", 303.0, 600.0)
        assertEquals("a few seconds back", 300.0, state.startTime("a"))
        assertEquals(listOf(first), state.inProgress)
        assertEquals(0.505f, state.fraction(first)!!, 0.001f)
        state = state.note("a", 575.0, 600.0)
        assertTrue("the last half minute is the end", state.isFinished("a"))
        assertNull(state.startTime("a"))
        assertEquals(1f, state.fraction(first))
        assertTrue(state.inProgress.isEmpty())
        assertTrue("rewound after its end, still finished", state.note("a", 0.0, 600.0).isFinished("a"))
        assertFalse("listened again", state.note("a", 60.0, 600.0).isFinished("a"))
        assertFalse(state.finished("a", false).isFinished("a"))
        assertNull(state.finished("a", false).startTime("a"))
    }

    @Test
    fun lengthsAsTheListsSayThem() {
        assertEquals(listOf("1 min", "34 min", "1 h", "2 h 43 min"), listOf(20.0, 34 * 60.0, 3600.0, 2 * 3600.0 + 43 * 60).map(Podcasts::lengthText))
    }

    @Test
    fun whatWasKnownOfAnEpisodeStays() {
        val full = episode("a", 600.0).copy(notes = "0:00 A\n1:00 B\n2:00 C", showArtworkUrl = "https://i/show.jpg")
        val state = PodcastShelfState().played(full).played(episode("b")).played(PodcastEpisode("a", "Puntata a", show.title))
        assertEquals(listOf("a", "b"), state.recent.map { it.videoId })
        assertEquals(full, state.episode("a"))
        var many = PodcastShelfState()
        repeat(130) { many = many.played(episode("e$it")) }
        assertEquals(100, many.recent.size)
        assertEquals("e129", many.recent.first().videoId)
    }

    @Test
    fun whatIsKeptIsReadBack() {
        val state = PodcastShelfState().toggleFollow(show).played(episode("a", 600.0).copy(notes = "Ciao", date = "ieri")).note("a", 120.0, 598.5).played(episode("b"))
            .finished("b", true)
        assertEquals(state, PodcastShelfState.of(JSONObject(state.toJson().toString())))
        assertEquals("a file it can't make sense of", PodcastShelfState(), PodcastShelfState.of(JSONObject("""{"followed":3,"recent":[{}],"progress":[]}""")))
    }

    @Test
    fun anEpisodeStaysOneInTheQueueAndInTheDownloads() {
        val track = episode("abcdefghijk").track
        assertTrue(track.isPodcastEpisode)
        assertEquals(track, Track.fromJson(JSONObject(track.toJson().toString())))
        // Which podcast isn't always known: it's still an episode.
        val unknown = PodcastEpisode("abcdefghijk", "Puntata", "Il podcast").track
        assertEquals("", Track.fromJson(JSONObject(unknown.toJson().toString()))!!.podcastId)
        assertNull(PodcastEpisode.of(unknown)!!.showId)
        val song = Track("abcdefghijk", "Brano", listOf("Artista"))
        assertFalse(Track.fromJson(JSONObject(song.toJson().toString()))!!.isPodcastEpisode)
        assertNull(PodcastEpisode.of(song))
    }

    @Test
    fun theAccountKeepsWhatAnEpisodeIs() {
        val episode = episode("abcdefghijk").track
        val account = LibrarySnapshot(liked = listOf(episode))
        val read = LibrarySnapshot.fromJson(JSONObject(account.toJson().toString()))
        assertEquals(show.id, read.liked.single().podcastId)
        assertNull("the account writes null for a song", LibrarySnapshot.trackFrom(JSONObject(LibrarySnapshot.trackJson(episode.copy(podcastId = null)).toString()).put("podcastID", JSONObject.NULL))!!.podcastId)
        assertEquals("", LibraryMerge.uploadable(LibrarySnapshot(liked = listOf(episode.copy(podcastId = "")))).liked.single().podcastId)
        assertNull(LibraryMerge.uploadable(LibrarySnapshot(liked = listOf(episode.copy(podcastId = "x".repeat(256))))).liked.single().podcastId)
        // An earlier version kept it as a song: with something else changed here too, the account's copy says what it is.
        val asSong = episode.copy(podcastId = null)
        val added = Track("lmnopqrstuv", "Brano", listOf("Artista"))
        val merged = LibraryMerge.merge(LibrarySnapshot(liked = listOf(added, asSong)), LibrarySnapshot(liked = listOf(asSong)), account)
        assertEquals(listOf(added.videoId, episode.videoId), merged.liked.map { it.videoId })
        assertEquals(show.id, merged.liked.last().podcastId)
        assertNotNull(merged.liked.first())
        assertNull("a song stays one", merged.liked.first().podcastId)
    }
}
