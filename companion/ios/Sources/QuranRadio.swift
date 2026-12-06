import AVFoundation
import Combine
import MediaPlayer
import MiqatKit
import OSLog
import SwiftUI

struct RadioStation: Decodable, Identifiable {
    let id: String
    let ar: String
    let en: String
    let whereAr: String
    let whereEn: String
    let url: URL

    static let catalog: [Self] = PhoneData.load("stations")
    func title(_ preferences: PhonePreferences) -> String { preferences.arabic ? ar : en }
    func place(_ preferences: PhonePreferences) -> String { preferences.arabic ? whereAr : whereEn }
}

@MainActor
final class QuranRadio: ObservableObject {
    @Published private(set) var status: String?
    private var player: AVPlayer?
    private var itemWatch: NSKeyValueObservation?
    private var statusWatch: NSKeyValueObservation?
    private var endWatch: AnyCancellable?
    private var timeout: Task<Void, Never>?
    private var station: RadioStation?
    private var preferences: PhonePreferences?
    private let adhanResume = PhoneRadioResume()
    private var retries = 0
    private static let maxRetries = 4
    private static let logger = Logger(subsystem: "tv.miqat.ios", category: "radio")
    static var fixtureEnabled: Bool {
        #if DEBUG
        ProcessInfo.processInfo.arguments.contains("--miqat-radio-fixture")
        #else
        false
        #endif
    }

    var wantsPlay: Bool {
        switch status {
        case "phone_radio_connecting", "phone_radio_buffering", "phone_radio_retrying", "phone_radio_live": true
        default: false
        }
    }
    var requested: Bool { wantsPlay || adhanResume.pending }
    var hasSession: Bool { status != nil }

    var fixtureMediaOwner: String {
        #if DEBUG
        if Self.fixtureEnabled {
            if PhoneRemotePlayback.shared.fixtureOwns(.radio) { return "radio" }
            if PhoneRemotePlayback.shared.fixtureOwns(.adhan) { return "adhan" }
            return "none"
        }
        #endif
        return ""
    }

    func play(station: RadioStation, preferences: PhonePreferences) {
        adhanResume.cancel()
        self.station = station
        self.preferences = preferences
        retries = 0
        connect("phone_radio_connecting")
    }

    func refreshMetadata(_ preferences: PhonePreferences) {
        self.preferences = preferences
        if !preferences.radioResume { adhanResume.cancel() }
        if station != nil { metadata() }
    }

    func pause() {
        guard requested else { return }
        adhanResume.cancel()
        closeStream()
        status = "phone_radio_paused"
        metadata()
    }

    func pauseForAdhan(_ adhan: Bool, preferences: PhonePreferences) {
        let wasPlaying = wantsPlay
        self.preferences = preferences
        adhanResume.interrupt(engaged: wasPlaying, adhan: adhan, enabled: preferences.radioResume)
        guard wasPlaying else { return }
        closeStream()
        status = "phone_radio_adhan"
        PhoneRemotePlayback.shared.end(.radio)
    }

    func adhanEnded(_ preferences: PhonePreferences) {
        let sameStation = station?.id == preferences.radioStation
        if adhanResume.finish(enabled: preferences.radioResume, sameStation: sameStation), let station {
            play(station: station, preferences: preferences)
        } else if status == "phone_radio_adhan" {
            status = "phone_radio_paused"
        }
    }

    func stop() {
        guard hasSession else { return }
        adhanResume.cancel()
        closeStream()
        PhoneRemotePlayback.shared.end(.radio)
        station = nil
        status = nil
    }

    private func connect(_ message: String) {
        closeStream()
        guard let station, station.url.scheme == "https" else { stop(); return }
        status = message
        #if DEBUG
        let url: URL
        if Self.fixtureEnabled {
            guard let recording = Bundle.main.url(forResource: "almalki", withExtension: "mp3", subdirectory: "Adhan") else {
                Self.logger.error("Missing bundled radio fixture recording")
                status = "phone_radio_failed"
                return
            }
            url = recording
        } else {
            url = station.url
        }
        #else
        let url = station.url
        #endif
        let session = AVAudioSession.sharedInstance()
        do {
            try session.setCategory(.playback)
            try session.setActive(true)
        } catch {
            Self.logger.error("Radio audio session activation failed: \(error.localizedDescription, privacy: .private)")
            status = "phone_radio_failed"
            return
        }
        let item = AVPlayerItem(url: url)
        let source = AVPlayer(playerItem: item)
        source.isMuted = Self.fixtureEnabled
        player = source
        itemWatch = item.observe(\.status, options: [.new]) { [weak self] item, _ in
            guard item.status == .failed else { return }
            Task { @MainActor in
                if self?.player?.currentItem === item { self?.retry() }
            }
        }
        let center = NotificationCenter.default
        endWatch = center.publisher(for: AVPlayerItem.didPlayToEndTimeNotification, object: item)
            .merge(with: center.publisher(for: AVPlayerItem.failedToPlayToEndTimeNotification, object: item))
            .sink { [weak self, weak item] _ in
                Task { @MainActor in
                    guard let self, let item, self.player?.currentItem === item else { return }
                    self.retry()
                }
            }
        statusWatch = source.observe(\.timeControlStatus, options: [.new]) { [weak self] source, _ in
            Task { @MainActor in
                guard let self, self.player === source else { return }
                if source.timeControlStatus == .playing {
                    self.resetRetriesAfterStablePlayback()
                    self.status = "phone_radio_live"
                    self.metadata()
                } else if source.timeControlStatus == .waitingToPlayAtSpecifiedRate {
                    self.status = "phone_radio_buffering"
                    self.armTimeout()
                }
            }
        }
        PhoneRemotePlayback.shared.begin(.radio) { [weak self] action in
            guard let self else { return }
            switch action {
            case .play: self.resume()
            case .pause: self.pause()
            case .toggle: if self.wantsPlay { self.pause() } else { self.resume() }
            case .stop: self.stop()
            }
        }
        metadata()
        source.play()
        armTimeout()
    }

    private func armTimeout() {
        timeout?.cancel()
        timeout = Task { [weak self] in
            try? await Task.sleep(for: .seconds(16))
            if !Task.isCancelled { self?.retry() }
        }
    }

    private func resetRetriesAfterStablePlayback() {
        timeout?.cancel()
        guard retries > 0 else { return }
        timeout = Task { [weak self] in
            try? await Task.sleep(for: .seconds(30))
            if !Task.isCancelled { self?.retries = 0 }
        }
    }

    private func retry() {
        closeStream()
        if retries < Self.maxRetries {
            retries += 1
            status = "phone_radio_retrying"
            metadata()
            let delay = Duration.milliseconds(1500 * retries)
            timeout = Task { [weak self] in
                try? await Task.sleep(for: delay)
                if !Task.isCancelled { self?.connect("phone_radio_connecting") }
            }
        } else {
            status = "phone_radio_failed"
            metadata()
        }
    }

    private func closeStream() {
        timeout?.cancel()
        statusWatch = nil
        itemWatch = nil
        endWatch = nil
        guard let player else { return }
        self.player = nil
        player.pause()
        player.replaceCurrentItem(with: nil)
        do { try AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation) }
        catch { Self.logger.error("Radio audio session deactivation failed: \(error.localizedDescription, privacy: .private)") }
    }

    private func metadata() {
        guard let station, let preferences, status != "phone_radio_adhan" else { return }
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: station.title(preferences),
            MPMediaItemPropertyArtist: station.place(preferences),
            MPNowPlayingInfoPropertyIsLiveStream: true,
            MPNowPlayingInfoPropertyPlaybackRate: status == "phone_radio_live" ? 1 : 0,
        ]
        if let artwork = PhoneRemotePlayback.artwork(preferences) { info[MPMediaItemPropertyArtwork] = artwork }
        PhoneRemotePlayback.shared.publish(info, for: .radio)
    }

    private func resume() {
        guard !wantsPlay, let station, let preferences else { return }
        play(station: station, preferences: preferences)
    }
}

struct RadioSettings: View {
    @EnvironmentObject private var radio: QuranRadio
    @EnvironmentObject private var audio: PhoneAdhan
    @Binding var preferences: PhonePreferences
    @State private var query = ""

    var body: some View {
        let stationPicker = PhoneUi.bindRadioStation()
        let stations = RadioStation.catalog.filter { stationPicker.choices.contains($0.id) }
        let station = stations.first { $0.id == preferences.radioStation } ?? stations[0]
        Form {
            Section {
                LabeledContent(station.title(preferences), value: station.place(preferences))
                PhoneUi.bindRadioPlayback().toggle(preferences, value: Binding(
                    get: { radio.requested },
                    set: { enabled in
                        if enabled { play(station) }
                        else { radio.stop() }
                    }))
                    .disabled(audio.prayer != nil && !radio.requested)
                if let status = radio.status {
                    Text(preferences.text(status)).foregroundStyle(.secondary)
                        .accessibilityIdentifier("radio.status")
                        .accessibilityValue(radio.fixtureMediaOwner)
                }
                Group {
                    if radio.wantsPlay {
                        Button(preferences.text("phone_pause")) { radio.pause() }.accessibilityIdentifier("radio.pause")
                    } else {
                        PhoneUi.bindRadioPlay().button(preferences) { play(station) }
                    }
                }
                .disabled(audio.prayer != nil)
                if radio.hasSession { PhoneUi.bindRadioStop().button(preferences) { radio.stop() } }
            }
            Section {
                PhoneUi.bindRadioResume().toggle(preferences, value: $preferences.radioResume)
            }
            Section {
                ForEach(stations.filter(matches)) { option in
                    stationPicker.identify(Button {
                        guard option.id != station.id else { return }
                        let playing = radio.wantsPlay
                        preferences.radioStation = option.id
                        guard preferences.radioStation == option.id else { return }
                        if playing && audio.prayer == nil { radio.play(station: option, preferences: preferences) }
                        else if radio.hasSession { radio.stop() }
                    } label: {
                        HStack {
                            VStack(alignment: .leading) {
                                Text(option.title(preferences))
                                Text(option.place(preferences)).font(.caption).foregroundStyle(.secondary)
                            }
                            Spacer()
                            if option.id == station.id { Image(systemName: "checkmark") }
                        }
                    }, option: option.id)
                }
            } header: {
                Text(stationPicker.title(preferences))
            }
        }
        .navigationTitle(preferences.text("phone_radio"))
        .searchable(text: $query, prompt: preferences.text("phone_search"))
    }

    private func play(_ station: RadioStation) {
        guard audio.prayer == nil else { return }
        audio.stop(previewOnly: true)
        radio.play(station: station, preferences: preferences)
    }

    private func matches(_ station: RadioStation) -> Bool {
        query.isEmpty || [station.en, station.ar, station.whereEn, station.whereAr].contains { $0.localizedStandardContains(query) }
    }
}
