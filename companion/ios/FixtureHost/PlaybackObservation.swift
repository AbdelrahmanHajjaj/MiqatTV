import notify

enum PlaybackOwner: UInt64 {
    case inconsistent, none, radio, adhan
}

final class PlaybackObservation {
    private var token: Int32 = 0

    init() {
        precondition(notify_register_check("tv.miqat.ios.fixture.playback", &token) == NOTIFY_STATUS_OK)
    }

    deinit { _ = notify_cancel(token) }

    var owner: PlaybackOwner {
        get {
            var value: UInt64 = 0
            precondition(notify_get_state(token, &value) == NOTIFY_STATUS_OK)
            return PlaybackOwner(rawValue: value) ?? .inconsistent
        }
        set { precondition(notify_set_state(token, newValue.rawValue) == NOTIFY_STATUS_OK) }
    }
}
