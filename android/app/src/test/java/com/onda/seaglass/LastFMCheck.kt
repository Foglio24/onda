package com.onda.seaglass

import com.onda.seaglass.data.LastFM
import com.onda.seaglass.data.ListeningLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.security.MessageDigest

/** Last.fm as on the iPhone and Windows: the request signature and when a song counts. */
class LastFMCheck {
    private fun md5(text: String) = MessageDigest.getInstance("MD5").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    @Test
    fun signatureIsTheSortedParametersAndTheSecret() {
        val params = mapOf("token" to "t0k", "method" to "auth.getSession", "api_key" to "k3y")
        // Last.fm's documented recipe: name+value, sorted by name, then the secret; "format" is never signed.
        assertEquals(md5("api_keyk3ymethodauth.getSessiontokent0ks3cret"), LastFM.signature(params, "s3cret"))
        // Arrays sort as text ("artist[0]" before "timestamp[0]"), and non-ASCII titles sign as UTF-8.
        val batch = mapOf("timestamp[0]" to "1700000000", "artist[0]" to "Måneskin", "track[0]" to "Zitti e buoni")
        assertEquals(md5("artist[0]Måneskintimestamp[0]1700000000track[0]Zitti e buonix"), LastFM.signature(batch, "x"))
    }

    @Test
    fun aSongCountsAfterHalfOrFourMinutes() {
        assertEquals(90.0, requireNotNull(ListeningLog.scrobbleMark(180.0)), 0.0)
        assertEquals(240.0, requireNotNull(ListeningLog.scrobbleMark(600.0)), 0.0)
        // Short or unknown songs are never scrobbled.
        assertNull(ListeningLog.scrobbleMark(30.0))
        assertNull(ListeningLog.scrobbleMark(null))
    }
}
