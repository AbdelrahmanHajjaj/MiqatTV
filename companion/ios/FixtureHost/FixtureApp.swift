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
            if ProcessInfo.processInfo.environment["MIQAT_VERIFICATION_REJECTION"] != nil {
                let preferences = PhonePreferences()
                let action: PairedInstallerAction = LGIdentityProtocol.manageApps
                    ? .manageApps(LGIdentityProtocol.tv) : .updateLG(LGIdentityProtocol.tv)
                NavigationStack {
                    TVPackageView(preferences: preferences, page: .paired(action),
                                  identityConfiguration: LGIdentityProtocol.configuration)
                }
                    .environmentObject(LGIdentityProtocol.pairings)
                    .environment(\.layoutDirection, preferences.arabic ? .rightToLeft : .leftToRight)
            } else {
                PhoneRoot(delegate: delegate, adhan: PhoneAdhan(remote: remote, makePlayer: Self.adhanPlayer),
                          radio: QuranRadio(remote: remote, makePlayer: Self.radioPlayer))
                    .environment(\.referenceConfiguration, {
                        let configuration = URLSessionConfiguration.ephemeral
                        configuration.protocolClasses = [ComparisonProtocol.self]
                        return configuration
                    })
            }
        }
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
