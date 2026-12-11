import Foundation
import MediaPlayer
import UIKit

@MainActor
class SystemPlayback {
    typealias Handler = (MPRemoteCommandEvent) -> MPRemoteCommandHandlerStatus

    func addTarget(to command: MPRemoteCommand, handler: @escaping Handler) -> Any {
        command.addTarget(handler: handler)
    }

    func removeTarget(_ target: Any, from command: MPRemoteCommand) {
        command.removeTarget(target)
    }

    var nowPlaying: [String: Any]? {
        get { MPNowPlayingInfoCenter.default().nowPlayingInfo }
        set { MPNowPlayingInfoCenter.default().nowPlayingInfo = newValue }
    }
}

@MainActor
final class PhoneRemotePlayback {
    enum Source: Equatable { case adhan, radio }
    enum Action: Sendable { case play, pause, toggle, stop }

    private var owner: Source?
    private var registration: UUID?
    private let system: SystemPlayback
    private var targets: [(MPRemoteCommand, Any)] = []

    init(system: SystemPlayback) {
        self.system = system
    }

    func begin(_ source: Source, handle: @escaping @MainActor (Action) -> Void) {
        if let owner { end(owner) }
        owner = source
        let token = UUID()
        registration = token
        let commands = MPRemoteCommandCenter.shared()
        let actions: [(MPRemoteCommand, Action)] = [
            (commands.playCommand, .play), (commands.pauseCommand, .pause),
            (commands.togglePlayPauseCommand, .toggle), (commands.stopCommand, .stop),
        ]
        targets = actions.map { command, action in
            let target = system.addTarget(to: command) { [weak self] _ in
                Task { @MainActor in
                    guard self?.registration == token else { return }
                    handle(action)
                }
                return .success
            }
            return (command, target)
        }
    }

    func publish(_ information: [String: Any], for source: Source) {
        guard owner == source else { return }
        system.nowPlaying = information
    }

    func end(_ source: Source) {
        guard owner == source else { return }
        owner = nil
        registration = nil
        for (command, target) in targets { system.removeTarget(target, from: command) }
        targets.removeAll()
        system.nowPlaying = nil
    }

    static func artwork(_ preferences: PhonePreferences) -> MPMediaItemArtwork? {
        let scene = PhoneAppearance.catalog.resolved(preferences.background, preferences: preferences)
        guard preferences.showArtwork, let image = PhoneBackgroundImage.artwork(scene, preferences: preferences,
            portrait: true, maxPixelSize: 1600) else { return nil }
        return MPMediaItemArtwork(boundsSize: image.size) { _ in image }
    }
}
