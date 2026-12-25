import BackgroundTasks
import Foundation
import UIKit
import UserNotifications

/// "Nuove uscite" (Settings › Riproduzione, off until the user turns it on): once a day the pages of the
/// artists listened to most are read from YouTube Music, and an album or single that wasn't there the time
/// before becomes a notification (see `ReleaseNews`). It looks when Seaglass is opened and, on an iPhone or
/// iPad, when the system wakes it in the background. Nothing leaves the device but those page requests.
@MainActor
final class NewReleases: NSObject {
    static let shared = NewReleases()
    /// Declared in Info.plist (`BGTaskSchedulerPermittedIdentifiers`).
    nonisolated static let taskID = "com.onda.player.new-releases"

    private static let day: TimeInterval = 24 * 3600
    /// The artists whose pages are read each day.
    private static let mostArtists = 12
    /// The most notifications of one day.
    private static let mostNews = 4
    nonisolated private static let albumKey = "album"
    private static var file: URL { Storage.support.appending(path: "known-releases.json") }

    private var checking = false
    private var isOn: Bool { UserDefaults.standard.bool(forKey: Preferences.newReleases) }

    /// At launch, before a tap on a notification is delivered.
    func start() {
        UNUserNotificationCenter.current().delegate = self
        // Midnight, for a Mac where Seaglass stays open for days: no timer of its own.
        NotificationCenter.default.addObserver(forName: UIApplication.significantTimeChangeNotification, object: nil, queue: .main) { _ in
            Task { await NewReleases.shared.checkIfDue() }
        }
    }

    /// Turns it on or off. False when notifications aren't allowed: then it stays off.
    func set(_ on: Bool) async -> Bool {
        guard on else {
            UserDefaults.standard.set(false, forKey: Preferences.newReleases)
            BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: Self.taskID)
            return true
        }
        let allowed = (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])) ?? false
        UserDefaults.standard.set(allowed, forKey: Preferences.newReleases)
        if allowed { Task { await checkIfDue() } }
        return allowed
    }

    /// Asks the system to wake the app in the background when the next look is due.
    func schedule() {
        guard isOn, !ProcessInfo.processInfo.isMacCatalystApp else { return }
        let request = BGAppRefreshTaskRequest(identifier: Self.taskID)
        request.earliestBeginDate = max(Date.now.addingTimeInterval(3600), lastCheck.addingTimeInterval(Self.day))
        try? BGTaskScheduler.shared.submit(request)
    }

    private var lastCheck: Date {
        Date(timeIntervalSince1970: UserDefaults.standard.double(forKey: Preferences.newReleasesChecked))
    }

    func checkIfDue() async {
        // A clock set back doesn't stop it for good.
        let since = Date.now.timeIntervalSince(lastCheck)
        guard isOn, !checking, since >= Self.day || since < 0, !NetworkMonitor.shared.isOffline else { return }
        checking = true
        defer { checking = false }
        UserDefaults.standard.set(Date.now.timeIntervalSince1970, forKey: Preferences.newReleasesChecked)
        var found: [String: [ReleaseNews.Release]] = [:]
        // One page after the other: it isn't urgent, and YouTube isn't hurried.
        let hidden = HiddenArtists.shared
        for artist in ReleaseNews.artists(history: hidden.keep(Library.shared.history), liked: hidden.keep(Library.shared.liked),
                                          limit: Self.mostArtists) {
            if Task.isCancelled { break }
            guard let page = try? await InnerTube.shared.artist(artist.id) else { continue }
            found[artist.id] = Self.releases(on: page, artistID: artist.id, name: artist.name)
        }
        let result = ReleaseNews.compare(known: Self.load(), found: found)
        Self.save(result.known)
        for release in result.news.prefix(Self.mostNews) { await notify(release) }
    }

    /// The albums and singles on an artist's page.
    private static func releases(on page: ArtistPage, artistID: String, name: String) -> [ReleaseNews.Release] {
        page.shelves.flatMap(\.items)
            .filter { $0.kind == .album && $0.id.hasPrefix("MPREb") }
            .map { ReleaseNews.Release(id: $0.id, title: $0.title, artistID: artistID, artist: page.name.isEmpty ? name : page.name) }
    }

    private func notify(_ release: ReleaseNews.Release) async {
        let content = UNMutableNotificationContent()
        content.title = release.title
        content.body = String(localized: "Nuova uscita di \(release.artist)")
        content.sound = .default
        content.userInfo = [Self.albumKey: release.id]
        try? await UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: release.id, content: content, trigger: nil))
    }

    private static func load() -> [String: [String]] {
        (try? Data(contentsOf: file)).flatMap { try? JSONDecoder().decode([String: [String]].self, from: $0) } ?? [:]
    }

    private static func save(_ known: [String: [String]]) {
        guard let data = try? JSONEncoder().encode(known) else { return }
        try? data.write(to: file, options: .atomic)
    }
}

extension NewReleases: UNUserNotificationCenterDelegate {
    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                            withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        completionHandler([.banner, .list, .sound])
    }

    /// A tap opens the album.
    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
                                            withCompletionHandler completionHandler: @escaping () -> Void) {
        let album = response.notification.request.content.userInfo[Self.albumKey] as? String
        Task { @MainActor in
            if let album, album.hasPrefix("MPREb") { AppRouter.shared.page = .album(id: album) }
            completionHandler()
        }
    }
}
