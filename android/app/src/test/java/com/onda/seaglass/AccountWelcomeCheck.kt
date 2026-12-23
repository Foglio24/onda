package com.onda.seaglass

import com.onda.seaglass.account.AccountWelcome
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The account's welcome screen: when it is due, and that it never insists (as on the iPhone, Tools/AccountSyncCheck). */
class AccountWelcomeCheck {
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L

    private fun due(signedIn: Boolean = false, serviceAnswers: Boolean = true, shownAt: Long = 0) =
        AccountWelcome.isDue(signedIn, serviceAnswers, shownAt, now)

    @Test
    fun isShownToWhoNeverSawIt() {
        assertTrue("a new installation, or after an update", due())
        assertFalse("never to who has an account", due(signedIn = true))
        assertFalse("not offline, or while the service doesn't answer", due(serviceAnswers = false))
    }

    @Test
    fun comesBackAWeekLaterAndNotBefore() {
        assertFalse("at the next opening, after \"Più tardi\"", due(shownAt = now - 60_000))
        assertFalse("within the week", due(shownAt = now - 7 * day + 1))
        assertTrue("after a week", due(shownAt = now - 7 * day))
    }

    @Test
    fun aClockThatWasAheadDoesNotHideItForGood() {
        assertTrue(due(shownAt = now + 30 * day))
    }
}
