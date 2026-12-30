package com.onda.seaglass

import com.onda.seaglass.data.PlaylistImport
import com.onda.seaglass.model.Track
import com.onda.seaglass.spotify.SpotifyLink
import com.onda.seaglass.spotify.SpotifyLink.Row
import com.onda.seaglass.spotify.SpotifyPlaylistContent
import com.onda.seaglass.spotify.SpotifyPlaylists
import com.onda.seaglass.spotify.SpotifySong
import com.onda.seaglass.spotify.SpotifySync
import com.onda.seaglass.spotify.SpotifySyncPlan
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The playlists kept in step with Spotify: the same cases as the iPhone's Tools/SpotifySyncCheck. The same file on Android and Windows. */
class SpotifySyncCheck {
    private fun id(name: String) = name.padEnd(11, '_').take(11)
    private fun track(name: String) = Track(id(name), name, listOf("A"))
    private fun song(name: String) = SpotifySong(name, listOf("A"), null, null)
    private fun key(name: String) = SpotifyLink.key(name, listOf("A"))
    private fun row(name: String) = Row(key(name), id(name))
    private fun link(name: String, vararg songs: String, lastSync: Long? = 100) = SpotifyLink("spotify:playlist:$name", name, songs.map(::row), lastSync)

    // Keys: written the same way as the iPhone's, or the account's links would add every song again.

    @Test
    fun keysAreTheIPhones() {
        val swift = mapOf(
            "İstanbul" to "istanbul", "ŁÓDŹ Øre Æon" to "łodz øre æon", "ẞtraße" to "sstrasse", "Ａ１" to "ａ１", "ど" to "ど",
            "Perché  No" to "perche no", "ΆΣ" to "ασ", "Й" to "и", "か\u3099" to "が", "عَرَبِيّ" to "عَرَبِيّ",
        )
        for ((text, folded) in swift) assertEquals(text, java.text.Normalizer.normalize(folded, java.text.Normalizer.Form.NFC), SpotifyLink.fold(text))
        assertEquals("la vita e bella|nicola piovani, ospite", SpotifyLink.key(" La vita è  bella ", listOf("Nicola Piovani ", "", "Ospite")))
    }

    // The plan

    private fun sync(before: List<String>, now: List<String>, here: List<String>, missing: Set<String> = emptySet(), refused: Set<String> = emptySet()): Pair<List<String>, List<Row>> {
        val plan = SpotifySyncPlan.make(before.map(::row), now.map(::key))
        val found = plan.added.filter { now[it] !in missing && now[it] !in refused }.associateWith { track(now[it]) }
        val (tracks, rows) = plan.apply(found, plan.added.filter { now[it] in refused }.toSet(), here.map(::track))
        return tracks.map { it.title } to rows
    }

    @Test
    fun whatChangesOnSpotifyChangesHereAndTheUsersOwnStays() {
        // "e" was taken out here, "mine" added here; on Spotify "b" went and "g" came.
        val (tracks, rows) = sync(listOf("a", "b", "c", "d", "e", "f"), listOf("a", "c", "d", "e", "f", "g"), listOf("a", "b", "c", "d", "f", "mine"))
        assertEquals(listOf("a", "c", "d", "f", "g", "mine"), tracks)
        assertEquals(6, rows.size)
        // Nothing changed: nothing changes.
        assertEquals(listOf("f", "a"), sync(listOf("a", "f"), listOf("a", "f"), listOf("f", "a")).first)
    }

    @Test
    fun newSongsGoNextToTheirNeighbours() {
        assertEquals(listOf("x", "a", "y", "b"), sync(listOf("a", "b"), listOf("x", "a", "y", "b"), listOf("a", "b")).first)
        assertEquals(listOf("a", "b", "c"), sync(emptyList(), listOf("a", "b", "c"), emptyList()).first)
    }

    @Test
    fun aSongThatWasHereAlreadyIsNotTheSyncs() {
        val (tracks, rows) = sync(listOf("a"), listOf("a", "mine"), listOf("a", "mine"))
        assertEquals(listOf("a", "mine"), tracks)
        assertNull(rows[1].videoId)
        // So when it goes from Spotify, it stays here.
        val plan = SpotifySyncPlan.make(rows, listOf(key("a")))
        assertTrue(plan.removed.isEmpty())
    }

    @Test
    fun aSearchWithoutAnAnswerIsDoneAgain() {
        val (_, rows) = sync(listOf("a"), listOf("a", "b", "c"), listOf("a"), missing = setOf("b"), refused = setOf("c"))
        assertEquals(listOf(key("a"), key("b")), rows.map { it.key })
        assertEquals(listOf(2), SpotifySyncPlan.make(rows, listOf("a", "b", "c").map(::key)).added)
    }

    @Test
    fun theSameSongTwiceIsTwoRows() {
        val plan = SpotifySyncPlan.make(listOf(row("a"), row("a")), listOf(key("a")))
        assertTrue(plan.removed.isEmpty())
        assertTrue(plan.added.isEmpty())
    }

    @Test
    fun aKeyWrittenALittleDifferentlyIsTheSameSong() {
        val plan = SpotifySyncPlan.make(listOf(Row("don’t stop|a", id("a"))), listOf("don't stop|a"))
        assertTrue(plan.added.isEmpty() && plan.removed.isEmpty())
        // Its key stays the one the other app knows.
        assertEquals("don’t stop|a", plan.rows.single().key)
    }

    // What is linked

    @Test
    fun anImportsRowsLeaveOutWhatWasNotAnswered() {
        fun entry(name: String, issue: PlaylistImport.Issue?) =
            PlaylistImport.Entry(PlaylistImport.Row(name, listOf("A")), if (issue == null) track(name) else null, issue)
        val rows = SpotifyLink.rows(
            listOf(entry("a", null), entry("b", PlaylistImport.Issue.NOT_FOUND), entry("c", PlaylistImport.Issue.SEARCH_FAILED), entry("d", PlaylistImport.Issue.UNAVAILABLE), entry("e", null)),
            out = setOf(key("e")),
        )
        assertEquals(listOf(row("a"), Row(key("b"), null)), rows)
        val link = SpotifyLink("spotify:playlist:x", "x", rows)
        assertEquals(row("b"), link.found("b", listOf("A"), id("b")).rows[1])
        assertEquals(3, link.found("c", listOf("A"), id("c")).rows.size)
    }

    @Test
    fun theSameNameAloneIsNotTheSamePlaylist() {
        // (A whole name: songs are never recognised by an artist of a single letter.)
        val songs = listOf("Uno", "Due", "Tre", "Quattro").map { SpotifySong(it, listOf("Artista"), null, null) }
        fun tracks(vararg names: String) = names.map { Track(id(it), it, listOf("Artista")) }
        assertTrue(SpotifyLink.isCopy(tracks("Uno", "Due", "Altro"), songs))
        assertFalse(SpotifyLink.isCopy(tracks("Uno", "Altro", "Altra", "Ancora"), songs))
        assertFalse(SpotifyLink.isCopy(emptyList(), songs))
    }

    @Test
    fun aSongSpotifyCantPlayIsNotAddedNorRemoved() {
        val content = SpotifyPlaylistContent("x", listOf(song("a"), song("b"), song("c"), null), 4, setOf(key("a"), key("c")))
        assertTrue(content.isComplete)
        assertEquals(listOf("a", "b"), SpotifySync.playable(content, link("x", "a")).map { it.title })
        assertFalse(SpotifyPlaylistContent("x", listOf(song("a")), 40).isComplete)
        assertFalse(SpotifyPlaylistContent("x", listOf(song("a"))).isComplete)
    }

    @Test
    fun aPublicPageSaysHowManySongsThereAre() {
        assertEquals(50, SpotifyPlaylists.songCount("""<head><meta property="og:title" content="7"/><meta name="music:song_count" content="50"/></head>"""))
        assertEquals(12, SpotifyPlaylists.songCount("""<meta content="12" name="music:song_count">"""))
        assertNull(SpotifyPlaylists.songCount("<html></html>"))
        val list = JSONArray()
            .put(JSONObject().put("title", "a").put("subtitle", "A").put("entityType", "track").put("isPlayable", true))
            .put(JSONObject().put("title", "b").put("subtitle", "A").put("entityType", "track").put("isPlayable", false))
            .put(JSONObject().put("title", "puntata").put("subtitle", "A").put("entityType", "episode"))
        val entity = JSONObject().put("name", "x").put("trackList", list)
        val page = JSONObject().put("props", JSONObject().put("pageProps", JSONObject().put("state", JSONObject().put("data", JSONObject().put("entity", entity)))))
        val content = SpotifyPlaylists.content(PlaylistImport.parseSpotifyEmbed("""<script id="__NEXT_DATA__" type="application/json">$page</script>"""), 3)
        assertTrue(content.isComplete)
        assertEquals(listOf("a", "b", null), content.songs.map { it?.title })
        assertEquals(setOf(key("b")), content.unplayable)
    }

    // On this device and in the account

    @Test
    fun aLinkIsReadBackAsItWasWritten() {
        val link = link("x", "a", "b").copy(rows = listOf(row("a"), Row(key("b"), null)), lastError = "no", byLink = true, waits = true)
        assertEquals(link, SpotifyLink.fromJson(JSONObject(link.toJson().toString())))
        assertEquals(link.shared, SpotifyLink.fromJson(JSONObject(link.forAccount().toString())))
        // What the iPhone writes, and what can't be read.
        val iPhone = JSONObject("""{"uri":"spotify:playlist:x","name":"x","lastSync":123,"rows":[["a|a","abcdefghijk"],["b|a",null],7,[]]}""")
        assertEquals(listOf(Row("a|a", "abcdefghijk"), Row("b|a", null)), SpotifyLink.fromJson(iPhone)?.rows)
        assertEquals(123L, SpotifyLink.fromJson(iPhone)?.lastSync)
        assertNull(SpotifyLink.fromJson(JSONObject()))
    }

    @Test
    fun theAccountGetsOnlyWhatItTakes() {
        val long = SpotifyLink("spotify:playlist:x", "n".repeat(600), listOf(Row("k".repeat(1001), null), Row("a|a", "short"), row("a")))
        assertEquals(1, long.forAccount().getJSONArray("rows").length())
        assertTrue(long.forAccount().getString("name").length <= 500)
        val links = mapOf("1" to link("uno", *Array(200) { "s$it" }), "2" to link("due", "a"), "3" to SpotifyLink("https://no", "no"))
        val record = SpotifyLink.mapFromJson(SpotifyLink.accountRecord(links, 2_000).getJSONObject("links"))
        assertEquals(setOf("1", "2"), record.keys)
        assertTrue(record.getValue("1").rows.isEmpty())
        assertEquals(1, record.getValue("2").rows.size)
    }

    private fun merge(local: Map<String, SpotifyLink>, base: Map<String, String>?, remote: Map<String, SpotifyLink>, here: Set<String> = setOf("1", "2", "3")) =
        SpotifyLink.merge(local, base, remote) { it in here }

    @Test
    fun linksGoToTheAccountAndComeBack() {
        val one = link("uno", "a")
        val two = link("due", "b")
        val (here, account) = merge(mapOf("1" to one), null, mapOf("2" to two))
        assertEquals(mapOf("1" to one, "2" to two), here)
        assertEquals(here, account)
        // A playlist that isn't here (or the liked songs', which only the iPhone follows) stays in the account.
        val (mine, all) = merge(emptyMap(), emptyMap(), mapOf("9" to two))
        assertTrue(mine.isEmpty())
        assertEquals(mapOf("9" to two), all)
    }

    @Test
    fun onlyTheUserTakesALinkAway() {
        val one = link("uno", "a")
        // Unlinked here.
        assertTrue(merge(emptyMap(), mapOf("1" to one.uri), mapOf("1" to one)).second.isEmpty())
        // Unlinked on another device.
        assertTrue(merge(mapOf("1" to one), mapOf("1" to one.uri), emptyMap()).first.isEmpty())
        // Never compared: nobody took it away.
        assertEquals(1, merge(emptyMap(), null, mapOf("1" to one)).first.size)
        assertEquals(1, merge(mapOf("1" to one), null, emptyMap()).second.size)
    }

    @Test
    fun theLastSyncedOfTwoWins() {
        val old = link("uno", "a", lastSync = 100)
        val new = link("uno", "a", "b", lastSync = 200)
        assertEquals(new, merge(mapOf("1" to old), null, mapOf("1" to new)).first["1"])
        assertEquals(new, merge(mapOf("1" to new), null, mapOf("1" to old)).first["1"])
        // Too long for the account, it comes without its songs: the ones here stay.
        assertEquals(old.rows, merge(mapOf("1" to old), null, mapOf("1" to new.copy(rows = emptyList()))).first["1"]?.rows)
        // Linked to something else on one of the two: that one.
        val other = link("altra", "c", lastSync = 50)
        assertEquals(other, merge(mapOf("1" to other), mapOf("1" to new.uri), mapOf("1" to new)).first["1"])
        assertEquals(other, merge(mapOf("1" to new), mapOf("1" to new.uri), mapOf("1" to other)).first["1"])
    }
}
