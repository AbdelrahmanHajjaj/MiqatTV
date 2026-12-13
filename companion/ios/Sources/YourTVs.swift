import MiqatKit
import SwiftUI

struct YourTVs: View {
    @Environment(\.dynamicTypeSize) private var typeSize
    @EnvironmentObject private var store: PairedTVs
    let preferences: PhonePreferences
    @State private var forget: PairedTV?
    @State private var forgetFailed = false
#if DEBUG
    @AppStorage("show-demo-tvs") private var demo = false
    @AppStorage("demo-tv-name-android") private var androidName = "Android / Google TV"
    @AppStorage("demo-tv-name-lg") private var lgName = "LG webOS"
#endif

    var body: some View {
        let records = store.records
        ScrollView {
            VStack(spacing: 16) {
#if DEBUG
                Toggle(preferences.text("try_demo"), isOn: $demo)
#endif
                tvGrid(records)
                if forgetFailed || store.inaccessible {
                    Text(preferences.text("phone_save_failed")).foregroundStyle(.secondary)
                } else if records.isEmpty && !showsDemo {
                    Text(preferences.text("no_tvs"))
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
            }
            .padding(16)
        }
        .safeAreaInset(edge: .top, spacing: 0) {
            tvActions
        }
        .navigationTitle(preferences.text("tvs"))
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { store.load() }
        .alert(preferences.text("forget_tv_info"), isPresented: Binding(
            get: { forget != nil }, set: { if !$0 { forget = nil } }
        )) {
            Button(preferences.text("forget_tv"), role: .destructive) {
                guard let forget else { return }
                do {
                    try store.remove(forget)
                    forgetFailed = false
                } catch {
                    forgetFailed = true
                }
            }
            Button(preferences.text("cancel"), role: .cancel) {}
        }
    }

    private var tvActions: some View {
        HStack(spacing: 12) {
            NavigationLink {
                TVPairing(preferences: preferences)
            } label: {
                actionLabel("pair")
            }
            .buttonStyle(.borderedProminent)
            NavigationLink {
                setupOptions
            } label: {
                actionLabel("tv_setup")
            }
            .buttonStyle(.bordered)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .background(.regularMaterial)
    }

    private var setupOptions: some View {
        List {
            NavigationLink(preferences.text("tv_adb_setup")) { TVPackageView(preferences: preferences, page: .setup(.android)) }
            NavigationLink(preferences.text("lg_intro")) { TVPackageView(preferences: preferences, page: .setup(.lg)) }
            NavigationLink(preferences.text("tv_find_search")) { TVSetupDiscoveryView(preferences: preferences) }
            NavigationLink(preferences.text("tv_public_download")) { TVPackageView(preferences: preferences) }
        }
        .navigationTitle(preferences.text("tv_setup"))
    }

    private var showsDemo: Bool {
#if DEBUG
        demo
#else
        false
#endif
    }

    private func tvGrid(_ records: [PairedTV]) -> some View {
        let columns = [GridItem(.adaptive(minimum: typeSize.isAccessibilitySize ? 240 : 136),
                                spacing: 12, alignment: .top)]
        return LazyVGrid(columns: columns, spacing: 12) {
            ForEach(records) { tv in
                ZStack(alignment: .topTrailing) {
                    NavigationLink {
                        if tv.pending {
                            TVPendingGrant(preferences: preferences, saved: tv)
                        } else {
                            TVDetails(preferences: preferences, tv: tv, profile: tv.profile)
                        }
                    } label: {
                        thumbnail(tv.name)
                    }
                    Menu {
                        Button(preferences.text("forget_tv"), role: .destructive) { forget = tv }
                    } label: {
                        Image(systemName: "ellipsis")
                            .foregroundStyle(.primary)
                            .frame(width: 32, height: 32)
                            .background(.regularMaterial, in: Circle())
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    .accessibilityLabel(preferences.text("more_actions"))
                    .accessibilityValue(tv.name)
                    .padding(4)
                }
            }
#if DEBUG
            if demo {
                NavigationLink {
                    TVDetails(preferences: preferences, tv: nil, profile: "android", demoName: $androidName)
                } label: {
                    thumbnail(androidName)
                }
                NavigationLink {
                    TVDetails(preferences: preferences, tv: nil, profile: "lg", demoName: $lgName)
                } label: {
                    thumbnail(lgName)
                }
            }
#endif
        }
        .buttonStyle(.plain)
    }

    private func actionLabel(_ key: String) -> some View {
        Text(preferences.text(key))
            .multilineTextAlignment(.center)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, minHeight: 36)
    }

    private func thumbnail(_ name: String) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            RoundedRectangle(cornerRadius: 12)
                .fill(Color.accentColor.opacity(0.12))
                .aspectRatio(16.0 / 9.0, contentMode: .fit)
                .overlay {
                    Image(systemName: "tv")
                        .font(.system(size: 28, weight: .medium))
                        .foregroundStyle(Color.accentColor)
                }
                .accessibilityHidden(true)
            Text(name)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(.primary)
                .multilineTextAlignment(.leading)
                .lineLimit(2, reservesSpace: true)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(8)
        .background(.thinMaterial, in: RoundedRectangle(cornerRadius: 16))
        .contentShape(RoundedRectangle(cornerRadius: 16))
        .accessibilityLabel(name)
    }
}

struct TVControl: Decodable, Identifiable {
    struct Option: Decodable { let value: String; let en: String; let ar: String }
    let id: String
    let section: String
    let kind: String
    let title: Localized<String>
    let options: [Option]
    let available: Bool
    let range: String?
    let maximum: Int?
    let `default`: String?

    private var canonical: TVControl? {
        TVProfileCatalog.data.profiles.values.lazy.flatMap { $0 }.first { $0.id == id && $0.kind == kind }
    }

    var supported: Bool {
        available && (["toggle", "choice", "number", "list"].contains(kind)
            || (kind == "text" && ["appearance.custom-theme", "device.redirects"].contains(id)))
            && (canonical != nil || id.range(of: "^remote\\.key-[0-9]{1,5}$", options: .regularExpression) != nil && kind == "choice")
            && (kind != "number" || canonical?.range != nil)
    }

    var limit: Int { min(9, max(1, canonical?.maximum ?? 9)) }
    var textLimit: Int { min(8192, max(0, canonical?.maximum ?? 0)) }
}

struct TVSettingsState: Decodable {
    let controls: [TVControl]
    var values: [String: String]
    var status: String?
    var systemLanguage: String?
    var systemClock: TVPreviewLayout.SystemClock? = nil
    var customPalette: TVThemeDraft.PreviewPalette? = nil
    var conflicts: [String]?
    var customAdhanSync: Bool? = nil
    var customAdhanDefault: Bool? = nil
    var customAdhanFajr: Bool? = nil

    var previewLayout: TVPreviewLayout {
        let twelveHourClock = DisplayText.shared.previewTwelveHourClock(
            choice: values["display.clock"], systemClock: systemClock?.value)
        return TVPreviewLayout(values: values, systemLanguage: systemLanguage, twelveHourClock: twelveHourClock)
    }

    var customThemeControl: TVControl? {
        controls.first { $0.id == "appearance.custom-theme" && $0.supported }
    }
}

struct TVProfileCatalog: Decodable {
    let profiles: [String: [TVControl]]
    let sections: [String: Localized<String>]
    let themeKeys: [String]
    let themeSurfaces: [String]
    let demoSystemLanguage: String
    static let data: Self = PhoneData.load("tv-profiles")
}

struct TVDetails: View {
    @Environment(\.scenePhase) private var scenePhase
    @EnvironmentObject private var store: PairedTVs
    @EnvironmentObject private var adhanLibrary: AdhanLibrary
    let preferences: PhonePreferences
    let tv: PairedTV?
    let profile: String
    var demoName: Binding<String>?
    @State private var page = "settings"
    @State private var snapshot: TVSettingsState?
    @State private var remote: TVRemoteInventory?
    @State private var action: Task<Void, Never>?
    @State private var status: String?
    @State private var editable = false
    @State private var demoTV: TVDemo?
    @State private var themeEdit: ThemeEdit?
    @State private var redirectEdit: RedirectEdit?
    @State private var rename = false
    @State private var draftName = ""
    @State private var syncOpen = false
    @State private var syncGroups: Set<String> = []
    @State private var syncReport: TvSyncProgressSnapshot?

    private var pendingEdit: TVSettingEdit? {
        get { store.settingsEdits[tv?.id ?? "demo-" + profile] }
        nonmutating set { store.settingsEdits[tv?.id ?? "demo-" + profile] = newValue }
    }

    private var name: String {
        if let tv { return store.records.first(where: { $0.id == tv.id })?.name ?? tv.name }
        return demoName?.wrappedValue ?? (profile == "lg" ? "LG webOS" : "Android / Google TV")
    }

    private struct ThemeEdit: Identifiable {
        let id = UUID()
        let baseline: [String: String]
        let title: String
        let backgrounds: [String]
        let maximum: Int
        let draft: TVThemeDraft
        let layout: TVPreviewLayout
    }

    private struct RedirectEdit: Identifiable {
        let id = UUID()
        let baseline: [String: String]
        let title: String
        let apps: [TVControl.Option]
        let savedValue: String?
        let draft: TVRedirects
    }

    var body: some View {
        Form {
            if tv == nil {
                Text(preferences.text("demo")).foregroundStyle(.secondary)
                if let demoTV {
                    Section(preferences.text("demo_tools")) {
                        Button(preferences.text(editable ? "disconnect" : "reconnect")) {
                            demoTV.endpoint.online.toggle()
                            load()
                        }
                        Button(preferences.text("fail_next")) {
                            demoTV.endpoint.failNextSave = true
                            status = "fail_armed"
                        }
                        .disabled(!editable)
                    }
                }
            }
            Picker(preferences.text("tvs"), selection: $page) {
                Text(preferences.text("settings")).tag("settings")
                Text(preferences.text("remote_title")).tag("remote")
            }
            .pickerStyle(.segmented)
            if let status { Text(preferences.text(status)).foregroundStyle(.secondary) }
            if action != nil { ProgressView() }
            if let tv, !tv.pending, tv.endpoint.valid, let update = TVInstallerPage.update(tv) {
                NavigationLink(preferences.text("aboutCheckUpdates")) {
                    TVPackageView(preferences: preferences, page: update)
                        .id(tv.endpoint.url)
                }
            }
            if page == "settings", profile == "android", let tv {
                NavigationLink(preferences.text("tv_adb_cleanup_manage")) {
                    TVPackageView(preferences: preferences, page: .paired(.manageApps(tv)))
                        .id(tv.endpoint.url)
                }
                .disabled(action != nil || pendingEdit != nil)
            }
            if page == "settings", let snapshot {
                if let tv {
                    Button {
                        syncGroups = Set(UserDefaults.standard.stringArray(forKey: "sync-categories-" + tv.id)
                            ?? TvSync.shared.defaults)
                        syncOpen = true
                    } label: {
                        Label(preferences.text("tv_sync_settings"), systemImage: "arrow.triangle.2.circlepath")
                    }
                    .disabled(!editable || action != nil || pendingEdit != nil)
                }
                let controls = snapshot.controls.filter { $0.supported && snapshot.values[$0.id] != nil }
                if let pendingEdit { review(pendingEdit, snapshot: snapshot, controls: controls) }
                let sections = Dictionary(grouping: controls, by: \.section)
                ForEach(sections.keys.sorted(), id: \.self) { section in
                    Section(TVProfileCatalog.data.sections[section]?.value(preferences.arabic)
                        ?? preferences.text("settings")) {
                        if section == "appearance" {
                            appearancePreview(snapshot)
                        }
                        ForEach(sections[section] ?? []) { control in
                            if control.id == "appearance.custom-theme" {
                                Button(control.title.value(preferences.arabic)) { editTheme(snapshot) }
                            } else if control.id == "device.redirects" {
                                Button(control.title.value(preferences.arabic)) { editRedirects(snapshot, control: control) }
                            } else {
                                TVSettingRow(preferences: preferences, control: control,
                                             value: snapshot.values[control.id] ?? "", save: { set(control.id, $0) })
                            }
                        }
                    }
                    .disabled(!editable || action != nil || pendingEdit != nil)
                }
            } else if page == "remote", let remote {
                remoteRows(remote.state)
            }
        }
        .navigationTitle(name)
        .alert(preferences.text("rename"), isPresented: $rename) {
            TextField(preferences.text("rename"), text: $draftName)
            Button(preferences.text("done")) { renameTV() }
                .disabled(validName == nil)
            Button(preferences.text("cancel"), role: .cancel) {}
        }
        .sheet(item: $themeEdit) { edit in
            TVThemeEditor(preferences: preferences, title: edit.title,
                backgrounds: edit.backgrounds, maximum: edit.maximum, editable: editable && action == nil,
                save: { changes in apply(changes, expected: edit.baseline) }, layout: edit.layout, draft: edit.draft)
        }
        .sheet(item: $redirectEdit) { edit in
            TVRedirectEditor(preferences: preferences, title: edit.title, apps: edit.apps,
                savedValue: edit.savedValue, editable: editable && action == nil,
                save: { value in apply(["device.redirects": value], expected: edit.baseline) }, draft: edit.draft)
        }
        .sheet(isPresented: $syncOpen) {
            NavigationStack {
                Form {
                    if let status, TVConnectionError.isUpdateMessage(status) {
                        Text(preferences.text(status)).foregroundStyle(.secondary)
                    }
                    if let syncReport {
                        Section {
                            ForEach(syncReport.rows, id: \.id) { row in
                                syncProgressRow(row)
                            }
                        } header: {
                            HStack {
                                Text(preferences.text("tv_sync_progress"))
                                Spacer()
                                Text(preferences.displayDigits("\(syncReport.percent)%"))
                            }
                        }
                    }
                    if action == nil {
                        Section {
                            ForEach(TvSync.shared.categories, id: \.self) { category in
                                Toggle(preferences.text("tv_sync_" + category), isOn: Binding(
                                    get: { syncGroups.contains(category) },
                                    set: { enabled in
                                        if enabled { syncGroups.insert(category) }
                                        else { syncGroups.remove(category) }
                                        if let tv {
                                            UserDefaults.standard.set(Array(syncGroups), forKey: "sync-categories-" + tv.id)
                                        }
                                    }))
                            }
                            Button(preferences.text("tv_sync_now"), action: syncPhone)
                                .disabled(syncGroups.isEmpty || !editable)
                        }
                    }
                }
                .navigationTitle(preferences.text("tv_sync_settings"))
                .toolbar {
                    Button(preferences.text("done")) { syncOpen = false }.disabled(action != nil)
                }
                .interactiveDismissDisabled(action != nil)
            }
        }
        .toolbar {
            Button {
                demoTV?.endpoint.online = true
                load()
            } label: {
                Image(systemName: "arrow.clockwise").accessibilityLabel(preferences.text("refresh"))
            }
            .disabled(action != nil)
            Menu {
                Button(preferences.text("rename")) { draftName = name; rename = true }
                    .disabled(store.inaccessible && tv != nil)
            } label: {
                Image(systemName: "ellipsis.circle").accessibilityLabel(preferences.text("more_actions"))
            }
        }
        .task {
            await action?.value
            if !Task.isCancelled { load() }
        }
        .onChange(of: page) { _, _ in editable = false; action?.cancel(); loadAfterCancel() }
        .onDisappear {
            action?.cancel()
            if tv != nil { editable = false }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .background {
                action?.cancel()
                if tv != nil {
                    editable = false
                    if !TVConnectionError.isUpdateMessage(status) { status = "stale" }
                }
            }
        }
    }

    private var validName: String? {
        let name = draftName.trimmingCharacters(in: .whitespacesAndNewlines)
        guard (1...60).contains(name.utf16.count), !name.unicodeScalars.contains(where: CharacterSet.controlCharacters.contains)
        else { return nil }
        return name
    }

    private func renameTV() {
        guard let validName else { return }
        if let tv {
            do { try store.rename(tv.id, to: validName) }
            catch { status = "vault_failed" }
        } else {
            demoName?.wrappedValue = validName
        }
    }

    private func loadAfterCancel() {
        let previous = action
        Task {
            await previous?.value
            if scenePhase == .active { load() }
        }
    }

    private func load() {
        guard action == nil, scenePhase == .active else { return }
        guard let tv else {
            if demoTV == nil { demoTV = TVDemo(profile: profile, controls: TVProfileCatalog.data.profiles[profile] ?? []) }
            guard let demoTV else { return }
            editable = demoTV.endpoint.online
            if editable { useRefreshedSettings(demoTV.read()) }
            remote = TVRemoteInventory(version: Int32(TVProtocol.current.version), state: demoTV.remote)
            status = editable ? nil : "disconnected"
            return
        }
        editable = false
        status = nil
        let selected = page
        connect(failure: selected == "settings" ? "stale" : "remote_failed") {
            if selected == "settings" {
                let state = try await $0.request("settings", as: TVSettingsState.self, credential: $1)
                try Task.checkCancellation()
                useRefreshedSettings(state)
            } else {
                let state = try await $0.remote(for: tv)
                try Task.checkCancellation()
                remote = state
            }
            editable = true
        }
    }

    private func set(_ id: String, _ value: String) {
        guard action == nil, editable, let snapshot, snapshot.values[id] != value else { return }
        if id == "appearance.theme", value == "custom",
           TVThemeDraft.opensEditor(palette: snapshot.values["appearance.custom-theme"],
                                    editingAvailable: snapshot.customThemeControl != nil) {
            editTheme(snapshot)
            return
        }
        apply([id: value], expected: snapshot.values)
    }

    private func useRefreshedSettings(_ state: TVSettingsState) {
        snapshot = state
        if let pendingEdit, pendingEdit.remaining(against: state.values).isEmpty { self.pendingEdit = nil }
    }

    private func syncProgressRow(_ row: TvSyncProgressRow) -> some View {
        let percent = row.percent?.intValue
        let message = row.message.isEmpty ? "" : preferences.text(row.message)
        return HStack(alignment: .top, spacing: 14) {
            Group {
                switch row.state {
                case .working:
                    if let percent {
                        ZStack {
                            Circle().stroke(Color.secondary.opacity(0.3), lineWidth: 2)
                            Circle().trim(from: 0, to: CGFloat(percent) / 100)
                                .stroke(Color.accentColor, style: StrokeStyle(lineWidth: 2, lineCap: .round))
                                .rotationEffect(.degrees(-90))
                        }
                    } else {
                        ProgressView().controlSize(.small)
                    }
                case .checked:
                    Image(systemName: "checkmark.circle.fill").foregroundStyle(Color.accentColor)
                case .failed:
                    Image(systemName: "xmark.circle.fill").foregroundStyle(.red)
                case .skipped:
                    Image(systemName: "minus.circle").foregroundStyle(.secondary)
                default:
                    Image(systemName: "circle").foregroundStyle(.secondary)
                }
            }
            .frame(width: 22, height: 22)
            .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 4) {
                Text(preferences.text("tv_sync_" + row.id))
                if let percent {
                    Text(message + " · " + preferences.displayDigits("\(percent)%")).font(.footnote).foregroundStyle(.secondary)
                } else if !message.isEmpty {
                    Text(message).font(.footnote).foregroundStyle(.secondary)
                }
            }
            .accessibilityElement(children: .combine)
        }
        .padding(.vertical, 4)
    }

    private func syncPhone() {
        guard editable, action == nil, scenePhase == .active, !syncGroups.isEmpty else { return }
        var phone: [String: String] = [
            "prayer.method": preferences.method, "prayer.asr": preferences.hanafi ? "hanafi" : "shafi",
            "prayer.hijri": String(preferences.hijriOffset), "reminders.adhan": String(preferences.alertsEnabled),
            "reminders.voice": preferences.adhan.selection.voice, "reminders.volume": String(preferences.adhan.selection.level),
            "reminders.fajr-voice": preferences.adhan.forPrayer(0, settings: preferences.prayerAlerts[0]).voice,
            "appearance.theme": preferences.theme,
            "appearance.reduce-motion": String(preferences.reduceMotion), "display.language": preferences.language,
            "display.clock": preferences.clock, "display.digits": preferences.digits,
            "display.size": String(preferences.displaySize), "radio.station": preferences.radioStation
        ]
        phone["appearance.background"] = PhoneAppearance.catalog.resolved(preferences.background, preferences: preferences)
        if preferences.locationConfirmed && preferences.custom == nil {
            phone["prayer.location"] = preferences.cityID
        }
        for (index, prayer) in ["fajr", "sunrise", "dhuhr", "asr", "maghrib", "isha"].enumerated() {
            phone["offsets." + prayer] = String(preferences.offsets[index])
            if index != 1 {
                let alert = preferences.prayerAlerts[index]
                phone["prayer.adhan-" + prayer] = String(preferences.alertsEnabled && alert.enabled && alert.mode == 2)
            }
        }
        let selected = Array(syncGroups)
        let voices = ["reminders.voice", "reminders.fajr-voice"]
        let customVoices = selected.contains("custom") ? voices.filter { id in
            adhanLibrary.records.contains { $0.id == phone[id] }
        } : []
        let files: [String: URL] = Dictionary(uniqueKeysWithValues: customVoices.compactMap { id in
            phone[id].flatMap(adhanLibrary.url).map { (id, $0) }
        })
        struct RecordingResponse: Decodable { let status: String }

        let progress = TvSyncProgress(selected: selected)
        syncReport = progress.snapshot()
        connect(failure: "uncertain", onFailure: {
            progress.failUnfinished(message: "tv_sync_failed")
            syncReport = progress.snapshot()
        }) { link, credential in
            let current = try await link.request("settings", as: TVSettingsState.self, credential: credential)
            let choices = Dictionary(current.controls.filter { $0.kind == "choice" }.map {
                ($0.id, $0.options.map(\.value))
            }, uniquingKeysWith: { first, _ in first })
            let uploads = profile == "android" && current.customAdhanSync == true
                ? voices.filter { files[$0] != nil } : []
            let customSlots = [current.customAdhanDefault == true ? voices[0] : nil,
                               current.customAdhanFajr == true ? voices[1] : nil].compactMap { $0 }
            let patch = TvSync.shared.patch(selected: selected, phone: phone, current: current.values,
                                            choices: choices, customSlots: customSlots, uploads: uploads)
            progress.settingsRead(patch: patch)
            syncReport = progress.snapshot()
            if !patch.changes.isEmpty {
                let saved = try await link.request("settings", as: TVSettingsState.self,
                    body: ["expected": current.values, "changes": patch.changes], credential: credential)
                try Task.checkCancellation()
                guard let outcome = saved.status, ["saved", "conflict", "busy", "uncertain"].contains(outcome)
                    else { throw TVConnectionError.unconfirmed }
                useRefreshedSettings(saved)
                if outcome != "saved" {
                    editable = outcome != "uncertain"
                    status = outcome
                    progress.settingsRejected(status: outcome)
                    syncReport = progress.snapshot()
                    return
                }
            } else {
                useRefreshedSettings(current)
            }
            progress.settingsWritten(patch: patch)
            syncReport = progress.snapshot()
            var failed = Set(customVoices)
            var copied = false
            for (index, id) in uploads.enumerated() {
                guard let file = files[id] else { continue }
                let report: (Int) -> Void = { percent in
                    progress.recordingProgress(id: id, percent: Int32(percent), completed: Int32(index),
                                               total: Int32(uploads.count))
                    syncReport = progress.snapshot()
                }
                report(0)
                do {
                    let result = try await link.request(id == voices[0] ? "adhan-default" : "adhan-fajr",
                        as: RecordingResponse.self, credential: credential, recording: file, progress: report)
                    if result.status == "saved" {
                        failed.remove(id)
                        copied = true
                    }
                } catch {
                    try Task.checkCancellation()
                    if TVConnectionError.invalidatesAccess(error) { throw error }
                    TVConnection.reportFailure(error, action: "TV recording upload")
                }
            }
            if selected.contains("custom") {
                let supported = profile == "android" && current.customAdhanSync == true
                progress.recordingsFinished(supported: supported, expected: customVoices, failed: Array(failed))
                syncReport = progress.snapshot()
            }
            if copied {
                useRefreshedSettings(try await link.request("settings", as: TVSettingsState.self, credential: credential))
            }
            try Task.checkCancellation()
            status = nil
        }
    }

    private func apply(_ changes: [String: String], expected: [String: String]) {
        guard action == nil, editable, page == "settings", scenePhase == .active, let snapshot else { return }
        let draft = TVSettingEdit(baseline: expected, changes: changes)
        guard !draft.remaining(against: snapshot.values).isEmpty else {
            pendingEdit = nil
            return
        }
        pendingEdit = draft
        if tv == nil {
            guard let result = demoTV?.apply(expected: expected, changes: changes) else { status = "invalid"; return }
            finishEdit(result)
            return
        }
        connect(failure: "uncertain") {
            let result = try await $0.request("settings", as: TVSettingsState.self,
                body: ["expected": expected, "changes": changes], credential: $1)
            guard let resultStatus = result.status, ["saved", "conflict", "busy", "uncertain"].contains(resultStatus) else {
                throw TVConnectionError.unconfirmed
            }
            try Task.checkCancellation()
            finishEdit(result)
        }
    }

    private func finishEdit(_ result: TVSettingsState) {
        snapshot = result
        status = result.status == "saved" ? nil : result.status
        editable = result.status != "uncertain"
        if result.status == "saved" || (editable && pendingEdit?.remaining(against: result.values).isEmpty == true) {
            pendingEdit = nil
        } else {
            pendingEdit?.conflicts = (result.conflicts ?? []).filter { result.values[$0] != nil }
        }
    }

    private func review(_ draft: TVSettingEdit, snapshot: TVSettingsState, controls: [TVControl]) -> some View {
        let changes = draft.remaining(against: snapshot.values)
        let available = Set(controls.map(\.id))
        let canReplace = editable && action == nil && Set(changes.keys).isSubset(of: available)
        return Section(preferences.text("tv_unsaved_settings")) {
            ForEach(draft.reviewKeys, id: \.self) { id in
                let control = controls.first { $0.id == id }
                VStack(alignment: .leading, spacing: 4) {
                    Text(control?.title.value(preferences.arabic) ?? id).font(.headline)
                    if editable {
                        LabeledContent(preferences.text("current"), value: reviewValue(snapshot.values[id], control: control))
                    }
                    LabeledContent(preferences.text("your_edit"), value: reviewValue(draft.requestedValue(for: id), control: control))
                }
                .lineLimit(3)
            }
            Button(preferences.text(draft.conflicts.isEmpty ? "tv_retry_save" : "replace")) {
                apply(changes, expected: snapshot.values)
            }
            .disabled(!canReplace)
            Button(preferences.text("keep_current"), role: .cancel) {
                pendingEdit = nil
                if !TVConnectionError.isUpdateMessage(status) { status = nil }
            }
            .disabled(action != nil)
        }
    }

    private func reviewValue(_ value: String?, control: TVControl?) -> String {
        guard let value, !value.isEmpty else { return "—" }
        if let option = control?.options.first(where: { $0.value == value }) {
            return preferences.arabic ? option.ar : option.en
        }
        return preferences.displayDigits(value)
    }

    private func editTheme(_ snapshot: TVSettingsState) {
        let values = snapshot.values
        guard editable, action == nil,
              let control = snapshot.customThemeControl,
              let value = values[control.id], var draft = TVThemeDraft.read(value) else {
            status = "invalid"
            return
        }
        let keys = TVProfileCatalog.data.themeKeys
        let backgrounds = snapshot.controls.first(where: { $0.id == "appearance.background" })?.options.map(\.value) ?? []
        guard draft.changes(keys: keys, backgrounds: backgrounds, surfaces: TVProfileCatalog.data.themeSurfaces,
                            maximum: control.textLimit) != nil else {
            status = "invalid"
            return
        }
        let colors = themeColors(values)
        draft.colors = Dictionary(uniqueKeysWithValues: keys.compactMap { key in
            (draft.colors?[key] ?? colors[key]).map { (key, $0) }
        })
        themeEdit = ThemeEdit(baseline: values, title: control.title.value(preferences.arabic),
                              backgrounds: backgrounds, maximum: control.textLimit, draft: draft,
                              layout: snapshot.previewLayout)
    }

    private func editRedirects(_ snapshot: TVSettingsState, control: TVControl) {
        guard editable, action == nil, let value = snapshot.values[control.id],
              let options = snapshot.controls.first(where: { $0.id == "favourites.order" })?.options else { return }
        let apps = options.filter { !$0.value.isEmpty && !$0.value.contains(",") && !$0.value.contains("=") }
        let ids = Set(apps.map(\.value))
        let installed = TVRedirects(value, apps: ids, maximum: control.textLimit)
        guard let draft = installed else { status = "invalid"; return }
        redirectEdit = RedirectEdit(baseline: snapshot.values, title: control.title.value(preferences.arabic),
                                    apps: apps, savedValue: installed?.value, draft: draft)
    }

    private func themeColors(_ values: [String: String], previewPalette: [String: String]? = nil) -> [String: String] {
        let themes = PhoneAppearance.catalog.themes
        let id = values["appearance.theme"] ?? "mihrab"
        let base = themes["mihrab"]?.colors ?? [:]
        if id == "custom" {
            let editable = values["appearance.custom-theme"].flatMap(TVThemeDraft.read)?.colors
            return base.merging(previewPalette ?? editable ?? [:]) { _, custom in custom }
        }
        return base.merging(themes[id]?.colors ?? [:]) { _, selected in selected }
    }

    private func appearancePreview(_ snapshot: TVSettingsState) -> some View {
        let values = snapshot.values
        let id = values["appearance.theme"] ?? "mihrab"
        let theme = PhoneAppearance.catalog.themes[id]
        let custom = id == "custom" ? TVThemeDraft.read(values["appearance.custom-theme"] ?? "") : nil
        let background = values["appearance.background"]
        let previewPalette: [String: String]?
        if profile == "lg", id == "custom", let reported = snapshot.customPalette?.colors,
           ThemePalette.shared.completePalette(roles: TVProfileCatalog.data.themeKeys, colors: reported) {
            previewPalette = reported
        } else {
            previewPalette = nil
        }
        return TVAppearancePreview(layout: snapshot.previewLayout,
            colors: themeColors(values, previewPalette: previewPalette),
            background: background == "theme" || background == nil ? custom?.background ?? theme?.background : background,
            lighting: values["appearance.lighting"].flatMap { Int($0) } ?? custom?.lighting ?? theme?.lighting)
    }

    private func connect(failure: String = "stale", onFailure: (() -> Void)? = nil,
                         _ operation: @escaping (TVConnection, String) async throws -> Void) {
        guard let tv, action == nil, scenePhase == .active else { return }
        action = Task {
            defer { action = nil }
            do {
                let link = try TVConnection(tv.endpoint)
                defer { link.close() }
                try await operation(link, tv.credential)
            } catch {
                onFailure?()
                if !Task.isCancelled {
                    TVConnection.reportFailure(error, action: "Paired TV request")
                    status = TVConnectionError.message(for: error, fallback: failure)
                    editable = false
                    if TVConnectionError.invalidatesAccess(error) { remote = nil }
                }
            }
        }
    }

    @ViewBuilder private func remoteRows(_ state: TVRemoteState) -> some View {
        let commands = state.commands.filter { TVProtocol.current.commands.contains($0) }
        if commands.isEmpty {
            Text(preferences.text("remote_unavailable")).foregroundStyle(.secondary)
        } else {
            Section {
                if commands.contains("device.home") { commandButton("tv_home", command: "device.home", icon: "house") }
                if commands.contains("device.inputs") {
                    if state.inputs.isEmpty {
                        commandButton("tv_inputs", command: "device.inputs", icon: "rectangle.connected.to.line.below")
                    } else {
                        Menu {
                            Button(preferences.text("tv_inputs")) { command("device.inputs", value: "") }
                            ForEach(state.inputs, id: \.value) { input in
                                Button(input.label) { command("device.inputs", value: input.value) }
                            }
                        } label: {
                            Label(preferences.text("tv_inputs"), systemImage: "rectangle.connected.to.line.below")
                        }
                        .disabled(!canSend("device.inputs"))
                    }
                }
                if commands.contains("device.exit-input") {
                    commandButton("tv_input", command: "device.exit-input", icon: "tv")
                }
                if let selectedInput = state.inputs.first(where: { $0.value == state.input }) {
                    LabeledContent(preferences.text("tv_inputs"), value: selectedInput.label)
                }
            }
            mediaControls(state, kind: "radio", title: "radio_title", play: "radio.play", stop: "radio.stop")
            mediaControls(state, kind: "adhan", title: "adhan_preview", play: "tests.adhan-short", stop: "tests.cancel")
        }
    }

    @ViewBuilder private func mediaControls(_ state: TVRemoteState, kind: String, title: String, play: String, stop: String) -> some View {
        if state.commands.contains(play) || state.commands.contains(stop) {
            Section(preferences.text(title)) {
                if editable, let status = state.statusKey(for: kind) {
                    Text(preferences.text(status)).foregroundStyle(.secondary)
                }
                HStack(spacing: 14) {
                    if state.commands.contains(play) {
                        commandButton("play", command: play, icon: "play.fill")
                            .accessibilityLabel(preferences.text("play") + " · " + preferences.text(title))
                    }
                    if state.commands.contains(stop) {
                        commandButton("stop", command: stop, icon: "stop.fill")
                            .accessibilityLabel(preferences.text("stop") + " · " + preferences.text(title))
                    }
                }
                .buttonStyle(.bordered)
            }
        }
    }

    private func commandButton(_ text: String, command id: String, icon: String) -> some View {
        Button { command(id, value: "") } label: { Label(preferences.text(text), systemImage: icon) }
            .disabled(!canSend(id))
    }

    private func canSend(_ id: String, value: String = "") -> Bool {
        action == nil && page == "remote" && scenePhase == .active
            && remote?.permits(id, value: value, fresh: editable, allowed: TVProtocol.current.commands) == true
    }

    private func command(_ id: String, value: String) {
        guard canSend(id, value: value) else { return }
        guard let tv else {
            guard let demoTV else { return }
            demoTV.send(id, value: value)
            remote = TVRemoteInventory(version: Int32(TVProtocol.current.version), state: demoTV.remote)
            return
        }
        connect(failure: "remote_uncertain") { link, _ in
            let result = try await link.command(id, value: value, on: tv, previous: remote)
            try Task.checkCancellation()
            self.remote = result.inventory
            switch result.status {
            case .uncertain:
                self.status = "remote_uncertain"
                self.editable = false
            case .busy: self.status = "tv_busy"
            case .unavailable where !result.needsReadback: self.status = "unavailable"
            case .accepted, .unavailable:
                do {
                    let state = try await link.remote(for: tv)
                    try Task.checkCancellation()
                    self.remote = state
                    self.status = result.status == .accepted ? "remote_accepted" : "unavailable"
                    self.editable = true
                } catch {
                    if !Task.isCancelled {
                        TVConnection.reportFailure(error, action: "TV remote readback")
                        let fallback = result.status == .accepted ? "remote_readback_failed" : "unavailable"
                        self.status = TVConnectionError.message(for: error, fallback: fallback)
                        self.editable = false
                        if TVConnectionError.invalidatesAccess(error) { self.remote = nil }
                    }
                }
            }
        }
    }
}

struct TVSettingRow: View {
    let preferences: PhonePreferences
    let control: TVControl
    let value: String
    let save: (String) -> Void

    var body: some View {
        let title = control.title.value(preferences.arabic)
        switch control.kind {
        case "toggle":
            Toggle(title, isOn: Binding(get: { value == "true" }, set: { save($0 ? "true" : "false") }))
        case "choice":
            Picker(title, selection: Binding(get: { value }, set: { save($0) })) {
                if !control.options.contains(where: { $0.value == value }) { Text(value).tag(value) }
                ForEach(control.options.indices, id: \.self) { index in
                    let option = control.options[index]
                    Text(preferences.arabic ? option.ar : option.en).tag(option.value)
                }
            }
        case "number":
            if let number = Int(value) {
                Stepper {
                    LabeledContent(title, value: preferences.displayDigits(value))
                } onIncrement: {
                    adjust(number, direction: 1)
                } onDecrement: {
                    adjust(number, direction: -1)
                }
            }
        case "list":
            NavigationLink(title) {
                TVFavouriteList(preferences: preferences, options: control.options, limit: control.limit,
                                initial: value.split(separator: ",").map(String.init), save: save)
            }
        default:
            EmptyView()
        }
    }

    private func adjust(_ number: Int, direction: Double) {
        let adjusted = UiContract.shared.adjustNumber(id: control.id, value: Double(number), direction: direction)
        save(String(adjusted))
    }
}

struct TVFavouriteList: View {
    @Environment(\.dismiss) private var dismiss
    let preferences: PhonePreferences
    let options: [TVControl.Option]
    let limit: Int
    let initial: [String]
    let save: (String) -> Void
    @State private var order: [String] = []

    var body: some View {
        List {
            ForEach(order, id: \.self) { value in
                if let option = options.first(where: { $0.value == value }) { Text(preferences.arabic ? option.ar : option.en) }
            }
            .onDelete { order.remove(atOffsets: $0) }
            .onMove { order.move(fromOffsets: $0, toOffset: $1) }
            ForEach(options.indices, id: \.self) { index in
                let option = options[index]
                if !order.contains(option.value) {
                    Button(preferences.arabic ? option.ar : option.en) { order.append(option.value) }
                        .disabled(order.count >= limit || option.value.contains(","))
                }
            }
        }
        .environment(\.editMode, .constant(.active))
        .navigationTitle(preferences.text("homeFavourites"))
        .onAppear { order = initial.filter { id in options.contains { $0.value == id } } }
        .toolbar {
            Button(preferences.text("done")) { save(order.joined(separator: ",")); dismiss() }
        }
    }
}
