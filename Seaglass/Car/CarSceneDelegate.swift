#if canImport(CarPlay) && !targetEnvironment(macCatalyst)
import CarPlay
import UIKit

/// Seaglass on a car's screen. The system makes it when the car connects, also with the app closed and the
/// iPhone locked: there may be no window, and nothing the app's window does (`SeaglassApp`) has happened.
///
/// The scene is declared, with Apple's CarPlay entitlement, only in what Apple signs
/// (Tools/TestFlight/carplay.py): the entitlement belongs to the owner's account, and an app signed with
/// someone else's (AltStore) doesn't get it. The code is in every version, and without the scene never runs.
@MainActor
final class CarSceneDelegate: UIResponder, CPTemplateApplicationSceneDelegate {
    private var screen: CarScreen?

    func templateApplicationScene(_ templateApplicationScene: CPTemplateApplicationScene,
                                  didConnect interfaceController: CPInterfaceController) {
        screen?.close()
        screen = CarScreen(interfaceController)
        #if targetEnvironment(simulator)
        let phoneForeground = UIApplication.shared.connectedScenes.contains {
            $0.session.role == .windowApplication && $0.activationState == .foregroundActive
        }
        NSLog("CAR-COVER-PROBE car scene; phone foreground %@", phoneForeground ? "true" : "false")
        #endif
    }

    func sceneDidBecomeActive(_ scene: UIScene) {
        screen?.retryCovers()
    }

    func templateApplicationScene(_ templateApplicationScene: CPTemplateApplicationScene,
                                  didDisconnectInterfaceController interfaceController: CPInterfaceController) {
        screen?.close()
        screen = nil
        // What was listened to on the way, as when the app's window leaves the screen.
        AccountService.shared.appEnteredBackground()
    }
}
#endif
