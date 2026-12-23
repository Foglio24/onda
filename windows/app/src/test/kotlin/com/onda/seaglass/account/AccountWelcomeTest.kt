package com.onda.seaglass.account

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The account's welcome screen: when it is due, and that it never insists (as on the iPhone and Android). */
class AccountWelcomeTest {
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L

    private fun due(signedIn: Boolean = false, serviceAnswers: Boolean = true, shownAt: Long = 0) =
        AccountWelcome.isDue(signedIn, serviceAnswers, shownAt, now)

    @Test
    fun isShownToWhoNeverSawIt() {
        assertTrue(due(), "a new installation, or after an update")
        assertFalse(due(signedIn = true), "never to who has an account")
        assertFalse(due(serviceAnswers = false), "not offline, or while the service doesn't answer")
    }

    @Test
    fun comesBackAWeekLaterAndNotBefore() {
        assertFalse(due(shownAt = now - 60_000), "at the next opening, after \"Più tardi\"")
        assertFalse(due(shownAt = now - 7 * day + 1), "within the week")
        assertTrue(due(shownAt = now - 7 * day), "after a week")
    }

    @Test
    fun aClockThatWasAheadDoesNotHideItForGood() {
        assertTrue(due(shownAt = now + 30 * day))
    }
}
