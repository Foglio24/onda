package com.onda.seaglass.account

/**
 * When the account's welcome screen (ui/pages/AccountWelcomePage.kt) is due: on opening Seaglass signed out,
 * once, and again a week later, as on the iPhone and Android. It invites, it doesn't insist; nothing in the app
 * waits for it.
 */
object AccountWelcome {
    const val PAUSE_MS = 7 * 86_400_000L

    /**
     * [serviceAnswers]: the account service was just heard from, so that its buttons work (never offline).
     * [shownAt]: when it was last shown, or the user last signed out (0: never).
     */
    fun isDue(signedIn: Boolean, serviceAnswers: Boolean, shownAt: Long, now: Long): Boolean {
        if (signedIn || !serviceAnswers) return false
        // A time still to come was written by a clock that was ahead.
        return shownAt <= 0 || shownAt > now || now - shownAt >= PAUSE_MS
    }
}
