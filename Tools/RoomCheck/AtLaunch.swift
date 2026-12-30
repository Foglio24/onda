/// "Apri una stanza all'avvio" (RoomAtLaunch): the same cases as Android's RoomAtLaunchTest.
@MainActor
func launchCases() {
    section("at launch a room opens once, and only when asked for") {
        var off = RoomAtLaunch()
        check(!off.opens(isOn: false, isBusy: false, canOpen: true), "opened with the setting off")
        check(!off.opens(isOn: true, isBusy: false, canOpen: true), "turned on later, it opened before the next launch")
        off.appOpened()
        check(off.opens(isOn: true, isBusy: false, canOpen: true), "not opened at the next launch")
        check(!off.opens(isOn: true, isBusy: false, canOpen: true), "opened twice")
    }

    section("at launch an invitation or a room comes first") {
        var invited = RoomAtLaunch()
        check(!invited.opens(isOn: true, isBusy: true, canOpen: true), "opened over an invitation")
        check(!invited.opens(isOn: true, isBusy: false, canOpen: true), "opened after the invitation was answered")
        var chose = RoomAtLaunch()
        chose.choseRoom()
        check(!chose.opens(isOn: true, isBusy: false, canOpen: true), "opened after the user chose a room")
    }

    section("without a connection the room waits for the app to come back") {
        var launch = RoomAtLaunch()
        check(!launch.opens(isOn: true, isBusy: false, canOpen: false), "opened without a connection")
        check(launch.opens(isOn: true, isBusy: false, canOpen: true), "not opened once connected")
        check(launch.ended(.offline, alone: true) && launch.isDue, "a failed connection was said, or not tried again")
        check(launch.opens(isOn: true, isBusy: false, canOpen: true), "not tried again")
    }

    section("a room opened by itself that ran out empty is opened again, any other end isn't") {
        for why in [RoomEnd.expired, .lost] {
            var launch = RoomAtLaunch()
            _ = launch.opens(isOn: true, isBusy: false, canOpen: true)
            check(launch.ended(why, alone: true) && launch.isDue, "\(why): not opened again")
            _ = launch.opens(isOn: true, isBusy: false, canOpen: true)
            check(!launch.ended(why, alone: false) && !launch.isDue, "\(why): the others' room was replaced without a word")
        }
        for why in [RoomEnd.left, .closed, .elsewhere, .full, .update, .notFound, .busy, .unavailable] {
            var launch = RoomAtLaunch()
            _ = launch.opens(isOn: true, isBusy: false, canOpen: true)
            check(!launch.ended(why, alone: true) && !launch.isDue, "\(why): opened again")
        }
        var own = RoomAtLaunch()
        own.choseRoom()
        check(!own.ended(.expired, alone: true) && !own.isDue, "a room the user opened was opened again")
    }

    section("the player's end takes away only a room opened by itself") {
        var launch = RoomAtLaunch()
        _ = launch.opens(isOn: true, isBusy: false, canOpen: true)
        launch.playerEnded()
        check(launch.isDue && !launch.ended(.left, alone: true) && launch.isDue, "not opened again after the player ended")
        var own = RoomAtLaunch()
        own.choseRoom()
        own.playerEnded()
        check(!own.isDue, "opened after the user's own room")
    }
}
