package com.onda.seaglass

import com.onda.seaglass.account.Account
import com.onda.seaglass.account.PremiumTrial
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The free Premium trial: what the service says of it, and that its Premium ends by itself, offline too. */
class PremiumTrialCheck {
    private val now = System.currentTimeMillis()
    private fun details(premium: Boolean, trial: PremiumTrial?) = Account.Details("a@example.com", "Ada", null, confirmedPremium = premium, trial = trial)

    @Test
    fun readsWhatTheServiceSays() {
        val offered = PremiumTrial.read(JSONObject("""{"premium":false,"trial":{"available":true,"active":false,"endsAt":null,"days":7}}"""))!!
        assertTrue(offered.available)
        assertFalse(offered.active || offered.ended)
        assertEquals(7, offered.days)
        val running = PremiumTrial.read(JSONObject("""{"premium":true,"trial":{"available":false,"active":true,"endsAt":1800000000,"days":7}}"""))!!
        assertTrue(running.active)
        assertEquals(1_800_000_000_000L, running.endsAt)
        val ended = PremiumTrial.read(JSONObject("""{"premium":false,"trial":{"available":false,"active":false,"endsAt":1700000000,"days":7}}"""))!!
        assertTrue(ended.ended)
    }

    @Test
    fun aServiceWithoutTrialsOffersNone() {
        assertNull(PremiumTrial.read(null))
        assertNull(PremiumTrial.read(JSONObject("""{"premium":true}""")))
        assertNull(PremiumTrial.read(JSONObject("""{"trial":"soon"}""")))
        assertFalse(PremiumTrial.read(JSONObject("""{"trial":{}}"""))!!.available)
        // Active without an end can't be trusted to end: it isn't Premium.
        assertFalse(details(true, PremiumTrial.read(JSONObject("""{"trial":{"active":true}}"""))).premium)
    }

    @Test
    fun theTrialsPremiumEndsByItself() {
        assertTrue(details(true, PremiumTrial(false, true, now + 60_000, 7)).premium)
        assertFalse(details(true, PremiumTrial(false, true, now - 1, 7)).premium)
    }

    @Test
    fun aPaidPremiumDoesNotEndWithAnOldTrial() {
        assertTrue(details(true, PremiumTrial(false, false, now - 86_400_000, 7)).premium)
        assertTrue(details(true, null).premium)
        assertFalse(details(false, PremiumTrial(true, false, 0, 7)).premium)
    }
}
