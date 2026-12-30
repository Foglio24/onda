package com.onda.seaglass.room

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Apri una stanza all'avvio": the same cases as the iPhone's (Tools/RoomCheck/AtLaunch.swift). */
class RoomAtLaunchTest {
    private fun RoomAtLaunch.open(isOn: Boolean = true, isBusy: Boolean = false, canOpen: Boolean = true) = opens(isOn, isBusy, canOpen)

    @Test
    fun aRoomOpensOnceAndOnlyWhenAskedFor() {
        val launch = RoomAtLaunch()
        assertFalse("opened with the setting off", launch.open(isOn = false))
        assertFalse("turned on later, it opened before the next launch", launch.open())
        launch.appOpened()
        assertTrue("not opened at the next launch", launch.open())
        assertFalse("opened twice", launch.open())
    }

    @Test
    fun anInvitationOrARoomComesFirst() {
        val invited = RoomAtLaunch()
        assertFalse("opened over an invitation", invited.open(isBusy = true))
        assertFalse("opened after the invitation was answered", invited.open())
        val chose = RoomAtLaunch().apply { choseRoom() }
        assertFalse("opened after the user chose a room", chose.open())
    }

    @Test
    fun withoutAConnectionItWaitsForTheAppToComeBack() {
        val launch = RoomAtLaunch()
        assertFalse("opened without a connection", launch.open(canOpen = false))
        assertTrue("not opened once connected", launch.open())
        assertTrue("a failed connection was said", launch.ended(RoomEnd.OFFLINE, alone = true))
        assertTrue("not tried again", launch.open())
    }

    @Test
    fun oneThatRanOutEmptyIsOpenedAgain() {
        for (why in listOf(RoomEnd.EXPIRED, RoomEnd.LOST)) {
            val launch = RoomAtLaunch().apply { open() }
            assertTrue("$why: not opened again", launch.ended(why, alone = true) && launch.isDue)
            launch.open()
            assertFalse("$why: the others' room was replaced without a word", launch.ended(why, alone = false) || launch.isDue)
        }
    }

    @Test
    fun anyOtherEndIsTheEnd() {
        for (why in RoomEnd.entries - setOf(RoomEnd.EXPIRED, RoomEnd.LOST, RoomEnd.OFFLINE)) {
            val launch = RoomAtLaunch().apply { open() }
            assertFalse("$why: opened again", launch.ended(why, alone = true) || launch.isDue)
        }
        val own = RoomAtLaunch().apply { choseRoom() }
        assertFalse("a room the user opened was opened again", own.ended(RoomEnd.EXPIRED, alone = true) || own.isDue)
    }

    @Test
    fun thePlayersEndTakesAwayOnlyARoomOpenedByItself() {
        val launch = RoomAtLaunch().apply { open(); playerEnded() }
        assertFalse("its end is not the user's to read", launch.ended(RoomEnd.LEFT, alone = true))
        assertTrue("not opened again after the player ended", launch.isDue)
        val own = RoomAtLaunch().apply { choseRoom(); playerEnded() }
        assertFalse("opened after the user's own room", own.isDue)
    }
}
