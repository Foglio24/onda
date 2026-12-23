package com.onda.seaglass.account

import kotlin.test.Test
import kotlin.test.assertEquals

/** What the app tells the account service about itself: the service reads exactly this form (server/account/src/activity.mjs). */
class AppHeaderTest {
    @Test
    fun saysThePlatformTheVersionAndTheLook() {
        assertEquals("windows/1.14.1; look=onda", Account.appHeader("1.14.1", "onda"))
        assertEquals("windows/0.13.1; look=seaglass", Account.appHeader("0.13.1", "seaglass"))
    }

    /** A version or a look the service doesn't know must not leave the app unnamed. */
    @Test
    fun leavesOutALookTheServiceWouldNotRead() {
        assertEquals("windows/0.13.1", Account.appHeader("0.13.1", ""))
        assertEquals("windows/0.13.1", Account.appHeader("0.13.1", "new look"))
    }
}
