package com.onda.seaglass.room

/**
 * "Apri una stanza all'avvio": when Seaglass opens a room of "Ascolta insieme" by itself. Once each time the app is opened,
 * never over a room or an invitation, and again when the one it opened is gone with nobody in it (the service forgets a room
 * left empty for ten minutes, as when the app slept in the background). A room the user leaves or closes stays so.
 * The iPhone's rules (RoomAtLaunch.swift).
 */
class RoomAtLaunch {
    /** The app was opened, and has no room yet. */
    var isDue = true
        private set
    /** The room, or the way into it, is one opened by itself. */
    var isOwn = false
        private set

    /** The app was opened. */
    fun appOpened() {
        isDue = true
    }

    /**
     * Whether to open a room now. [isBusy]: in a room, on the way into one, or invited to one. [canOpen]: there's a
     * connection, and the music isn't on a Google Cast device; if not, it's asked again when the app comes to the front.
     */
    fun opens(isOn: Boolean, isBusy: Boolean, canOpen: Boolean): Boolean {
        if (!isDue) return false
        if (!isOn || isBusy) {
            isDue = false
            return false
        }
        if (!canOpen) return false
        isDue = false
        isOwn = true
        return true
    }

    /** The user opened a room or joined one. */
    fun choseRoom() {
        isDue = false
        isOwn = false
    }

    /** The room ended. True when there's nothing to say, because another will be opened: the user never asked for that one. */
    fun ended(why: RoomEnd, alone: Boolean): Boolean {
        if (!isOwn) return false
        isOwn = false
        isDue = when (why) {
            RoomEnd.EXPIRED, RoomEnd.LOST, RoomEnd.OFFLINE -> alone
            RoomEnd.LEFT, RoomEnd.CLOSED, RoomEnd.ELSEWHERE, RoomEnd.FULL, RoomEnd.UPDATE, RoomEnd.NOT_FOUND, RoomEnd.BUSY, RoomEnd.UNAVAILABLE -> false
        }
        return isDue
    }

    /** The player ended, and the room with it: the user didn't ask for that either. */
    fun playerEnded() {
        isDue = isDue || isOwn
        isOwn = false
    }
}
