import AVFoundation
import SwiftUI

@main
@MainActor
struct FixtureApp: App {
    @UIApplicationDelegateAdaptor(PhoneApplicationDelegate.self) private var delegate
    private let remote = PhoneRemotePlayback(system: ObservedPlaybackSystem())

    init() {
        let store = PhoneStore.shared
        if let voice = ProcessInfo.processInfo.environment["MIQAT_SCHEDULED_VOICE"], !store.preferences.setupStarted {
            var preferences = store.preferences
            preferences.adhan.fajrVoice = voice
            preferences.adhan.selection.voice = voice
            preferences.adhan.selection.length = 5
            precondition(store.save(preferences))
        }
    }

    var body: some Scene {
        WindowGroup {
            PhoneRoot(delegate: delegate, adhan: PhoneAdhan(remote: remote, makePlayer: Self.adhanPlayer),
                      radio: QuranRadio(remote: remote, makePlayer: Self.radioPlayer))
                .environment(\.referenceConfiguration, {
                    let configuration = URLSessionConfiguration.ephemeral
                    configuration.protocolClasses = [ComparisonProtocol.self]
                    return configuration
                })
        }
    }

    static func settingsFile() -> Result<URL, Error>? {
        guard let json = ProcessInfo.processInfo.environment["MIQAT_PHONE_SETTINGS"] else { return nil }
        return Result {
            let url = URL.temporaryDirectory.appending(path: "miqat-settings.json")
            try Data(json.utf8).write(to: url, options: .atomic)
            return url
        }
    }

    static func tvGuide(_ preferences: PhonePreferences, _ platform: TVPackagePlatform) -> TVPackageView? {
        let launch = ProcessInfo.processInfo.environment
        let endpoint = TVEndpoint(url: URL(string: "https://192.168.1.70")!, pin: "")
        let tv = PairedTV(endpoint: endpoint, clientID: "", secret: "", name: "TV", profile: platform.rawValue, pending: false)
        if platform == .android && launch["MIQAT_MANUAL_APK"] == "1" {
            return TVPackageView(preferences: preferences, updatingAndroid: tv)
        }
        guard launch[platform == .android ? "MIQAT_MANAGE_APPS" : "MIQAT_LG_UPDATE"] == "1" else { return nil }
        var retry = false
        let grant = TVAppGrant(local: TVProtocol.current.version, profile: tv.profile, current: { true }) {
            if retry { throw TVPairingError.denied }
            retry = true
            throw URLError(.networkConnectionLost)
        }
        return TVPackageView(preferences: preferences, managedTV: platform == .android ? tv : nil,
                             updatingLG: platform == .lg ? tv : nil, grant: grant)
    }

    private static func radioPlayer(_: URL) -> AVPlayer {
        let recording = Bundle.main.url(forResource: "almalki", withExtension: "mp3", subdirectory: "Adhan")!
        let player = AVPlayer(url: recording)
        player.isMuted = true
        return player
    }

    private static func adhanPlayer(_ url: URL, _: Float) throws -> AVAudioPlayer {
        let player = try AVAudioPlayer(contentsOf: url)
        player.volume = 0
        return player
    }
}
