import MediaPlayer

@MainActor
final class ObservedPlaybackSystem: SystemPlayback {
    private let observation = PlaybackObservation()
    private var registrations: [ObjectIdentifier: MPRemoteCommand] = [:]

    override init() {
        super.init()
        observation.owner = owner(of: nowPlaying)
    }

    override func addTarget(to command: MPRemoteCommand, handler: @escaping Handler) -> Any {
        let target = super.addTarget(to: command, handler: handler)
        registrations[ObjectIdentifier(target as AnyObject)] = command
        return target
    }

    override func removeTarget(_ target: Any, from command: MPRemoteCommand) {
        super.removeTarget(target, from: command)
        let id = ObjectIdentifier(target as AnyObject)
        precondition(registrations.removeValue(forKey: id) === command)
    }

    override var nowPlaying: [String: Any]? {
        get { super.nowPlaying }
        set {
            super.nowPlaying = newValue
            observation.owner = owner(of: super.nowPlaying)
        }
    }

    private func owner(of info: [String: Any]?) -> PlaybackOwner {
        let system = MPRemoteCommandCenter.shared()
        let commands = [system.playCommand, system.pauseCommand, system.togglePlayPauseCommand, system.stopCommand]
        if registrations.isEmpty && info == nil {
            return .none
        }
        guard registrations.count == commands.count,
              commands.allSatisfy({ command in registrations.values.contains { $0 === command } }),
              let info, info[MPMediaItemPropertyTitle] is String else { return .inconsistent }
        if info[MPNowPlayingInfoPropertyIsLiveStream] as? Bool == true { return .radio }
        if info[MPMediaItemPropertyPlaybackDuration] is NSNumber { return .adhan }
        return .inconsistent
    }
}
