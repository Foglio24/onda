// Checks "Ascolta insieme" (Seaglass/Services/Rooms). Run from the repository root: bash Tools/RoomCheck/run.sh
import Foundation

Task { @MainActor in
    roomCases()
    launchCases()
    await nearbyCases()
    if let address = ProcessInfo.processInfo.environment["SEAGLASS_ROOMS"].flatMap(URL.init) { await liveCases(address) }
    print(failures == 0 ? "\nAll room checks passed" : "\n\(failures) failed")
    exit(failures == 0 ? 0 : 1)
}
RunLoop.main.run()
