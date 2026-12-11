import SwiftUI

@main
@MainActor
struct MiqatApp: App {
    @UIApplicationDelegateAdaptor(PhoneApplicationDelegate.self) private var delegate
    private let remote = PhoneRemotePlayback(system: SystemPlayback())

    var body: some Scene {
        WindowGroup {
            PhoneRoot(delegate: delegate, adhan: PhoneAdhan(remote: remote), radio: QuranRadio(remote: remote))
        }
    }
}
