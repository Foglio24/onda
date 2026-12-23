package com.onda.seaglass

import com.onda.seaglass.account.Account
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the app tells the account service about itself: the service reads exactly this form (server/account/src/activity.mjs). */
class AppHeaderCheck {
    @Test
    fun saysThePlatformTheVersionAndTheLook() {
        assertEquals("android/1.14.1; look=onda", Account.appHeader("1.14.1", "onda"))
        assertEquals("android/0.13.1; look=seaglass", Account.appHeader("0.13.1", "seaglass"))
    }

    /** A version or a look the service doesn't know must not leave the app unnamed. */
    @Test
    fun leavesOutALookTheServiceWouldNotRead() {
        assertEquals("android/0.13.1", Account.appHeader("0.13.1", ""))
        assertEquals("android/0.13.1", Account.appHeader("0.13.1", "new look"))
    }
}
