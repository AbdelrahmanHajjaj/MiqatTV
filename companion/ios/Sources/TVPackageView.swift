import MiqatKit
import SwiftUI
import UniformTypeIdentifiers

@MainActor
struct TVPackageView: View {
    private struct Platform: Decodable {
        let id: String
        let en: String
        let ar: String
    }

    private static let platforms: [Platform] = PhoneData.load("tv-platforms")
    let preferences: PhonePreferences
    private let setup: TVPackagePlatform?
    private let managedTV: PairedTV?
    @EnvironmentObject private var pairedTVs: PairedTVs
    @Environment(\.scenePhase) private var scenePhase
    private let updatingAndroid: PairedTV?
    private let updatingLG: PairedTV?
    private let lgGrant: TVAppGrant?
    @State private var lgVerification: Task<Void, Never>?
    @State private var lgFailure: String?
    @State private var downloadOnConnect = true
    @StateObject private var lg: LGSetup
    @StateObject private var android: AndroidTVSetup
    @State private var platform: TVPackagePlatform
    @State private var channel = TVPackageChannel.production
    @State private var task: Task<Void, Never>?
    @State private var progress: TVPackageDownload.Progress?
    @State private var status: String?
    @State private var tvUpdate: TVRemoteState.Update?
    @State private var package: TVPackageDownload.Package?
    @State private var importing = false
    @State private var confirmingInstall = false
    @State private var confirmingForget = false
    @State private var confirmingSetup = false
    @State private var confirmingRestore = false
    @State private var selectedOption: AndroidTVOptions.Step?
    @State private var exportingRecovery = false
    @State private var confirmingCleanup = false
    @State private var cleanupRestore: [String] = []
    @State private var finishCleanupSetup = false
    @State private var showOtherApps = false
    @State private var showOtherStatus = false
    @State private var preparingWireless = false
    @State private var cleanupPackage: String?

    init(preferences: PhonePreferences, setup: TVPackagePlatform? = nil, host: String = "", port: Int = 5555,
         wireless: Bool = false, pairingPort: Int? = nil, managedTV: PairedTV? = nil,
         updatingAndroid: PairedTV? = nil, updatingLG: PairedTV? = nil, grant: TVAppGrant? = nil) {
        self.preferences = preferences
        let store = PairedTVs.shared
        let paired = managedTV ?? updatingLG
        let selected: TVPackagePlatform? = managedTV != nil ? .android : updatingLG != nil ? .lg : setup
        let authorization = grant ?? paired.map { tv in
            TVAppGrant(local: TVProtocol.current.version, profile: tv.profile, current: {
                tv.profile == selected?.rawValue && !tv.pending && store.contains(tv)
            }, read: {
                let link = try store.connection(to: tv)
                defer { link.close() }
                return try await link.identity(tv, scanned: nil)
            })
        }
        self.updatingAndroid = updatingAndroid
        self.updatingLG = updatingLG
        self.lgGrant = updatingLG == nil ? nil : authorization
        self.setup = selected
        self.managedTV = managedTV
        _lg = StateObject(wrappedValue: LGSetup(address: updatingLG.map { .paired($0.endpoint.url.host ?? "") } ?? .editable(host)))
        _android = StateObject(wrappedValue: AndroidTVSetup(address: managedTV?.endpoint.url.host ?? host, port: port,
                                    wireless: wireless, pairingPort: pairingPort, grant: managedTV == nil ? nil : authorization))
        _platform = State(initialValue: selected ?? .android)
    }

    private var connected: Bool { setup == .lg ? lg.connected : android.connected }
    private var setupBusy: Bool { setup == .lg ? lg.busy || lgVerification != nil : android.busy }
    private var title: String {
        if updatingAndroid != nil || updatingLG != nil { return "aboutCheckUpdates" }
        if managedTV != nil { return "tv_adb_cleanup_manage" }
        return switch setup {
        case .lg: "lg_intro"
        case .android: "tv_adb_setup"
        case nil: "tv_public"
        }
    }

    var body: some View {
        Form {
            if let updatingAndroid {
                channelPicker
                Section {
                    if let tvUpdate {
                        ProgressView(preferences.text(Self.label(for: tvUpdate.state)),
                                     value: tvUpdate.percent >= 0 ? Double(tvUpdate.percent) / 100 : nil)
                    } else {
                        Button(preferences.text("tv_update_now")) { updateNow(updatingAndroid) }
                            .disabled(task != nil || !pairedTVs.contains(updatingAndroid))
                    }
                } footer: { Text(preferences.text("tv_update_now_info")) }
                Section {
                    NavigationLink(preferences.text("tv_update_from_phone")) {
                        TVPackageView(preferences: preferences, setup: .android, host: updatingAndroid.endpoint.url.host ?? "")
                    }
                    .disabled(task != nil)
                } footer: { Text(preferences.text("tv_update_from_phone_info")) }
                Text(preferences.text("tv_update_other")).font(.headline)
                Text(preferences.text("tv_manual_update_usb"))
            } else if setup == .lg {
                lgConnection.disabled(lgVerification != nil)
                if lgVerification != nil { ProgressView(preferences.text("pair_verify")) }
                if let lgFailure, !lg.busy {
                    Text(preferences.text(lgFailure))
                    if lgFailure == "pairing_rejected" {
                        NavigationLink(preferences.text("scan_qr")) { TVPairing(preferences: preferences) }
                    }
                }
            } else if setup == .android {
                androidConnection
            } else {
                Picker(preferences.text("tv_platform"), selection: $platform) {
                    ForEach(TVPackagePlatform.allCases, id: \.self) { value in
                        if let name = Self.platforms.first(where: { $0.id == value.rawValue }) {
                            Text(preferences.arabic ? name.ar : name.en).tag(value)
                        }
                    }
                }
                .disabled(task != nil)
            }
            if managedTV != nil, !android.busy, !android.verified {
                if android.verificationFailure == "pairing_rejected" {
                    NavigationLink(preferences.text("scan_qr")) { TVPairing(preferences: preferences) }
                } else {
                    if let failure = android.verificationFailure {
                        if failure == "disconnected" { Text(preferences.text("tv_reopen_miqat")) }
                        else { Text(preferences.text(failure)) }
                    }
                    Button(preferences.text("refresh")) { android.prepareCleanup(reconnect: !preparingWireless) }
                }
            }
            if managedTV == nil, updatingLG == nil || lg.connected {
                if updatingAndroid == nil { channelPicker }
                if let progress {
                    switch progress {
                    case .lookup: ProgressView(preferences.text("tv_public_lookup"))
                    case .receiving(let fraction): ProgressView(preferences.text("tv_public_downloading"), value: fraction)
                    case .verifying: ProgressView(preferences.text("tv_public_verifying"))
                    }
                }
                if let status { Text(preferences.text(status)).foregroundStyle(.secondary) }
                if let package, updatingLG == nil || canInstall(package) {
                    LabeledContent(package.url.lastPathComponent, value: setup != nil ? (package.version ?? package.tag) : package.tag)
                    if setup != nil {
                        Button(preferences.text("lg_install")) { confirmingInstall = true }
                            .disabled(!connected || setupBusy || !canInstall(package))
                            .confirmationDialog(preferences.text("lg_install_confirm"), isPresented: $confirmingInstall,
                                                titleVisibility: .visible) {
                                Button(preferences.text("lg_install")) {
                                    if setup == .lg {
                                        verifyLG {
                                            guard self.package?.url == package.url, canInstall(package) else { return }
                                            lg.install(package, verifyUpdate: installCheck) {
                                                if self.package?.url == package.url {
                                                    self.package = nil
                                                    downloadOnConnect = false
                                                }
                                            }
                                        }
                                    } else { android.install(package) }
                                }
                                Button(preferences.text("cancel"), role: .cancel) {}
                            }
                    }
                    ShareLink(item: package.url).disabled(setupBusy)
                }
                if let task {
                    Button(preferences.text("cancel")) { task.cancel() }
                } else if !setupBusy {
                    Button(preferences.text(updatingAndroid == nil ? "tv_public_download" : "tv_manual_update_save")) { start() }
                        .disabled(setup != nil && !connected)
                    Button(preferences.text("tv_local")) { importing = true }
                }
            }
        }
        .navigationTitle(preferences.text(title))
        .navigationDestination(isPresented: $finishCleanupSetup) { TVPairing(preferences: preferences) }
        .onChange(of: scenePhase, initial: true) { _, phase in
            if managedTV != nil, phase == .active { android.prepareCleanup(reconnect: !preparingWireless) }
        }
        .onChange(of: managedTV.map { pairedTVs.contains($0) }) { _, current in
            if current == false {
                confirmingCleanup = false
                cleanupRestore = []
                android.grantChanged()
            }
        }
        .onChange(of: updatingLG.map { pairedTVs.contains($0) }) { _, current in
            if current == false {
                stopSetup()
                clearPackage()
                lgFailure = "pairing_rejected"
            }
        }
        .task(id: package?.url) {
            guard let package, let verified = package.verifiedUpdate else { return }
            let elapsed = (ProcessInfo.processInfo.systemUptime - verified.uptime) * 1000
            let remaining = Double(WebOsRelease.shared.packageRetryWindowMillis) - elapsed
            if remaining > 0 {
                do { try await Task.sleep(for: .milliseconds(remaining)) }
                catch {
                    if !Task.isCancelled { TVConnectionError.report(error, action: "Expire LG update") }
                    return
                }
            }
            if !Task.isCancelled && self.package?.url == package.url && !lg.busy { clearPackage() }
        }
        .onChange(of: platform) { _, _ in clearPackage() }
        .onChange(of: channel) { _, _ in clearPackage() }
        .onAppear { if setup == .lg { lg.refreshIdentity() } }
        .onDisappear {
            stopSetup()
            clearPackage()
        }
        .onChange(of: scenePhase) { _, phase in
            guard setup != nil, phase == .background || (managedTV != nil && phase != .active) else { return }
            confirmingInstall = false
            confirmingForget = false
            confirmingSetup = false
            confirmingRestore = false
            selectedOption = nil
            confirmingCleanup = false
            cleanupRestore = []
            stopSetup()
            if updatingLG != nil { clearPackage() }
        }
        .onChange(of: lg.busy) { _, busy in
            if !busy {
                if lg.status == "lg_changed_key" || lg.rejectedConnection { clearPackage() }
                else { checkRetainedPackage() }
            }
        }
        .onChange(of: connected) { _, connected in
            if connected && managedTV != nil { android.reviewCleanup() }
            else if connected && updatingLG != nil && package != nil { checkRetainedPackage() }
            else if setup != nil && connected && package == nil && !importing && task == nil && downloadOnConnect { start() }
        }
        .onChange(of: android.recoveryBackup) { _, backup in
            exportingRecovery = backup != nil
        }
        .sheet(item: $android.personalization) { draft in
            AndroidTVPersonalizationView(setup: android, preferences: preferences, snapshot: draft)
        }
        .fileExporter(isPresented: Binding(get: { exportingRecovery }, set: { presented in
            exportingRecovery = presented
            if !presented { android.finishRecoveryExport() }
        }),
                      document: android.recoveryBackup.map(TVRecoveryDocument.init(data:)),
                      contentType: .json, defaultFilename: "recovery") { result in
            if case .failure = result { android.finishRecoveryExport(failed: true) }
        }
        .alert(item: $lg.approval) { candidate in
            Alert(title: Text(preferences.text("lg_trust")),
                  message: Text(preferences.text("lg_trust_info") + "\n\n" + candidate.address + "\n" + candidate.fingerprint),
                  primaryButton: .default(Text(preferences.text("lg_trust"))) { verifyLG { lg.approve(candidate, for: updatingLG) } },
                  secondaryButton: .cancel(Text(preferences.text("cancel"))))
        }
        .fileImporter(isPresented: $importing, allowedContentTypes: [.data]) { result in
            switch result {
            case .success(let url): importLocal(url)
            case .failure: status = "tv_local_invalid"
            }
        }
    }

    private var androidConnection: some View {
        Section {
            if !android.connected {
                Picker(preferences.text("tv_adb_connection_type"), selection: Binding(get: { android.wireless }, set: {
                    android.wireless = $0
                    preparingWireless = $0 && !android.paired
                    if preparingWireless { android.prepareCleanup(reconnect: false) }
                })) {
                    Text(preferences.text("tv_find_classic")).tag(false)
                    Text(preferences.text("tv_find_wireless")).tag(true)
                }
                .disabled(android.busy || android.wirelessApproval != nil)
                .onChange(of: android.wireless) { _, _ in android.pairingCode = "" }
                DisclosureGroup(preferences.text("tv_adb_enable")) {
                    Text(preferences.text(android.wireless ? "tv_adb_wireless_steps" : "tv_adb_steps"))
                }
                TextField(preferences.text("lg_address"), text: $android.address)
                    .keyboardType(.numbersAndPunctuation)
                    .autocorrectionDisabled()
                    .textInputAutocapitalization(.never)
                    .environment(\.layoutDirection, .leftToRight)
                    .disabled(managedTV != nil || android.busy || android.wirelessApproval != nil)
                    .onChange(of: android.address) { _, _ in android.pairingCode = "" }
                TextField(preferences.text(android.wireless ? "tv_adb_wireless_port" : "tv_adb_port"),
                          text: android.wireless ? $android.wirelessPort : $android.port)
                    .keyboardType(.numberPad)
                    .environment(\.layoutDirection, .leftToRight)
                    .disabled(android.busy || android.wirelessApproval != nil)
                if android.wireless && android.paired && (managedTV == nil || android.verified) {
                    Button(preferences.text("tv_adb_pair_wireless")) {
                        android.pairAgain()
                        preparingWireless = true
                        android.prepareCleanup(reconnect: false)
                    }
                    .disabled(android.busy)
                }
                if android.wireless && !android.paired {
                    TextField(preferences.text("tv_adb_pairing_port"), text: $android.pairingPort)
                        .keyboardType(.numberPad)
                        .environment(\.layoutDirection, .leftToRight)
                        .disabled(android.busy)
                    SecureField(preferences.text("tv_adb_pairing_code"), text: $android.pairingCode)
                        .keyboardType(.numberPad)
                        .environment(\.layoutDirection, .leftToRight)
                        .disabled(android.busy)
                }
            }
            if let stage = android.stage {
                if let value = android.fraction { ProgressView(preferences.text(stage), value: value) }
                else { ProgressView(preferences.text(stage)) }
                Button(preferences.text("cancel")) { android.disconnect() }
            } else if android.connected {
                LabeledContent(preferences.text("lg_address"), value: android.address)
                if let version = android.installed {
                    LabeledContent(preferences.text("tv_adb_version"), value: String(version))
                    if managedTV == nil {
                    Button(preferences.text("lg_launch")) { android.launch() }.disabled(task != nil)
                    Button(preferences.text("tv_adb_configure")) { confirmingSetup = true }
                        .disabled(task != nil)
                        .confirmationDialog(preferences.text("tv_adb_configure_info"), isPresented: $confirmingSetup,
                                            titleVisibility: .visible) {
                            Button(preferences.text("tv_adb_configure")) { android.configureTV() }
                            Button(preferences.text("cancel"), role: .cancel) {}
                        }
                    androidOptions
                    Button(preferences.text("tv_adb_personal")) { android.reviewPersonalization() }.disabled(task != nil)
                    }
                    androidCleanup
                } else {
                    Text(preferences.text("lg_not_installed")).foregroundStyle(.secondary)
                }
                if managedTV == nil {
                Button(preferences.text("tv_adb_restore")) { confirmingRestore = true }
                    .disabled(task != nil)
                    .confirmationDialog(preferences.text("tv_adb_restore_info"), isPresented: $confirmingRestore,
                                        titleVisibility: .visible) {
                        Button(preferences.text("tv_adb_restore")) { android.restoreTV() }
                        Button(preferences.text("cancel"), role: .cancel) {}
                    }
                Button(preferences.text("tv_adb_export")) { android.prepareRecoveryBackup() }
                    .disabled(task != nil)
                }
                Button(preferences.text("lg_disconnect")) { stopSetup() }
            } else if managedTV == nil || android.verified {
                if android.wireless && !android.paired {
                    Button(preferences.text("tv_adb_pair_wireless")) { android.pair() }
                        .disabled(task != nil || importing || android.pairingCode.isEmpty)
                } else {
                    if managedTV != nil { Text(preferences.text("tv_reopen_miqat")) }
                    Button(preferences.text("lg_connect")) { android.connect() }
                        .disabled(task != nil || importing)
                }
            }
            if let status = android.status { Text(preferences.text(status)).foregroundStyle(.secondary) }
            if managedTV == nil && ["lg_installed", "lg_launched", "tv_adb_configured", "tv_adb_personal_saved"].contains(android.status ?? "") {
                NavigationLink(preferences.text("tv_already")) { TVPairing(preferences: preferences) }
            }
        }
        .alert(item: $android.wirelessApproval) { candidate in
            Alert(title: Text(preferences.text("tv_adb_wireless_approve")),
                  message: Text(preferences.text("tv_adb_wireless_approve_info") + "\n\n"
                                + candidate.endpoint + "\n" + candidate.fingerprint),
                  primaryButton: .default(Text(preferences.text("lg_connect"))) { android.approveWireless(candidate) },
                  secondaryButton: .cancel(Text(preferences.text("cancel"))))
        }
    }

    private var androidCleanup: some View {
        Group {
            cleanupOutcomes
            if let review = android.cleanupReview {
                let recommended = review.candidates.filter(\.suggested)
                let optional = review.candidates.filter { !$0.suggested } + review.other.filter { $0.state == .protected }
                let previouslyOff = review.other.filter { $0.state == .miqatOff }
                let otherStatus = review.other.filter { $0.state != .miqatOff && $0.state != .protected }
                Text(preferences.text(!review.checkedServices ? "tv_adb_cleanup_services_unavailable"
                    : !review.matched ? "tv_adb_cleanup_no_profile"
                    : recommended.isEmpty ? "tv_adb_cleanup_no_recommendations" : "tv_adb_cleanup_exact"))
                    .foregroundStyle(.secondary)
                    .accessibilityAddTraits(.updatesFrequently)
                if managedTV == nil && recommended.isEmpty { cleanupLater }
                if !recommended.isEmpty {
                    Text(preferences.text("tv_adb_cleanup_recommended")).font(.headline)
                    ForEach(recommended) { cleanupRow($0) }
                }
                ForEach(previouslyOff) { cleanupRow($0) }
                let last = previouslyOff.filter { review.lastCleanup.contains($0.id) }.map(\.id)
                if !last.isEmpty {
                    Button(preferences.text("tv_adb_cleanup_undo_last")) { cleanupRestore = last }
                }
                if !optional.isEmpty {
                    DisclosureGroup(preferences.text("tv_adb_cleanup_other"), isExpanded: $showOtherApps) {
                        ForEach(optional.filter { $0.guidance != nil } + optional.filter { $0.guidance == nil }) {
                            cleanupRow($0)
                        }
                    }
                }
                if !otherStatus.isEmpty {
                    DisclosureGroup(preferences.text("tv_adb_cleanup_off_heading"), isExpanded: $showOtherStatus) {
                        ForEach(otherStatus) { cleanupRow($0) }
                    }
                }
                if review.candidates.isEmpty && review.other.isEmpty {
                    Text(preferences.text("tv_adb_cleanup_empty_review")).foregroundStyle(.secondary)
                }
                Button(preferences.text("tv_adb_cleanup_apply")) { confirmingCleanup = true }
                    .disabled(android.cleanupSelection.isEmpty)
                Button(preferences.text("refresh")) { android.reviewCleanup() }
                if managedTV == nil && !recommended.isEmpty { cleanupLater }
            } else {
                if managedTV == nil && android.cleanupResult.isEmpty {
                    Text(preferences.text("tv_adb_cleanup_intro")).foregroundStyle(.secondary)
                }
                Button(preferences.text("tv_adb_cleanup_review")) { android.reviewCleanup() }
                if managedTV == nil { cleanupLater }
            }
        }
        .disabled(task != nil)
        .confirmationDialog(preferences.text("tv_adb_cleanup_apply"), isPresented: $confirmingCleanup,
                            titleVisibility: .visible) {
            Button(preferences.text("tv_adb_cleanup_confirm_turn_off")) { android.applyCleanup() }
            Button(preferences.text("cancel"), role: .cancel) {}
        } message: {
            Text(android.cleanupSelection.sorted().map { id in
                guard let row = android.cleanupReview?.candidates.first(where: { $0.id == id }) else { return cleanupName(id) }
                return cleanupName(id) + "\n" + cleanupImpact(row)
            }.joined(separator: "\n\n"))
        }
        .confirmationDialog(preferences.text(cleanupRestore.count > 1 ? "tv_adb_cleanup_undo_last" : "tv_adb_cleanup_restore_one"),
                            isPresented: Binding(get: { !cleanupRestore.isEmpty }, set: { if !$0 { cleanupRestore = [] } }),
                            titleVisibility: .visible, presenting: cleanupRestore) { names in
            Button(preferences.text("tv_adb_cleanup_restore_one")) { android.undoCleanup(names) }
            Button(preferences.text("cancel"), role: .cancel) {}
        } message: { names in
            Text(names.map(cleanupName).joined(separator: "\n"))
        }
        .alert(preferences.text("tv_adb_cleanup_package_details"), isPresented: Binding(
            get: { cleanupPackage != nil }, set: { if !$0 { cleanupPackage = nil } }
        )) {
            Button(preferences.text("done"), role: .cancel) {}
        } message: {
            Text(cleanupPackage ?? "")
        }
    }

    @ViewBuilder private var cleanupOutcomes: some View {
        if !android.cleanupResult.isEmpty {
            Text(preferences.text("tv_adb_cleanup_results")).font(.headline)
            ForEach(android.cleanupResult.keys.sorted(), id: \.self) { id in
                if let outcome = android.cleanupResult[id] {
                    VStack(alignment: .leading) {
                        Text(cleanupName(id))
                        Text(preferences.text("tv_adb_cleanup_" + outcome.rawValue)).foregroundStyle(.secondary)
                        if outcome == .miqatOff {
                            Button(preferences.text("tv_adb_cleanup_restore_one")) { cleanupRestore = [id] }
                        }
                    }
                }
            }
        }
    }

    private var cleanupLater: some View {
        Button(preferences.text(android.cleanupResult.isEmpty ? "tv_adb_cleanup_later" : "tv_adb_cleanup_done")) {
            finishCleanupSetup = true
        }
    }

    private func cleanupName(_ package: String) -> String {
        let review = android.cleanupReview
        let row = review?.candidates.first(where: { $0.id == package }) ?? review?.other.first(where: { $0.id == package })
        return row?.label(arabic: preferences.arabic) ?? AndroidTVCleanup.packageLabel(package)
    }

    private func cleanupImpact(_ app: AndroidTVCleanup.Candidate) -> String {
        app.guidance?.text(arabic: preferences.arabic)
            ?? preferences.text("tv_adb_cleanup_impact_" + (app.suggested ? app.kind : "optional"))
    }

    private func cleanupUse(_ app: AndroidTVCleanup.Candidate) -> String {
        let saver = preferences.text("tv_adb_cleanup_screensaver")
        var lines = app.screensaver ? [saver] : []
        for process in app.clientProcesses {
            lines.append(preferences.text("tv_adb_cleanup_used_by") + " " + process)
        }
        return lines.joined(separator: "\n")
    }

    private func cleanupRow(_ app: AndroidTVCleanup.Candidate) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            if app.state == .on {
                Toggle(isOn: Binding(get: { android.cleanupSelection.contains(app.id) }, set: { checked in
                    if checked { android.cleanupSelection.insert(app.id) }
                    else { android.cleanupSelection.remove(app.id) }
                })) {
                    VStack(alignment: .leading) {
                        Text(app.label(arabic: preferences.arabic))
                        Text(preferences.text("tv_adb_cleanup_on")).foregroundStyle(.secondary)
                    }
                }
            } else {
                Text(app.label(arabic: preferences.arabic))
                let use = cleanupUse(app)
                if use.isEmpty || app.state != .protected {
                    Text(preferences.text("tv_adb_cleanup_" + app.state.rawValue)).foregroundStyle(.secondary)
                }
                if !use.isEmpty { Text(use).foregroundStyle(.secondary) }
            }
            if app.guidance != nil || app.state == .on {
                Text(cleanupImpact(app)).font(.footnote).foregroundStyle(.secondary)
            }
            Button(preferences.text("tv_adb_cleanup_package_details")) { cleanupPackage = app.id }
                .buttonStyle(.borderless)
                .accessibilityLabel(app.label(arabic: preferences.arabic) + " · " + preferences.text("tv_adb_cleanup_package_details"))
            if app.state == .miqatOff {
                Button(preferences.text("tv_adb_cleanup_restore_one")) { cleanupRestore = [app.id] }
                    .buttonStyle(.borderless)
                    .accessibilityLabel(preferences.text("tv_adb_cleanup_restore_one") + " · " + app.label(arabic: preferences.arabic))
            }
        }
    }

    private var androidOptions: some View {
        DisclosureGroup(preferences.text("tv_adb_optional")) {
            ForEach(AndroidTVOptions.bundled) { option in
                Button(preferences.arabic ? option.ar : option.en) { selectedOption = option }
                if let verified = android.optionStatus[option.id] {
                    Text(preferences.text(verified ? "tv_adb_option_verified" : "tv_adb_option_unconfirmed"))
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }
        }
        .disabled(task != nil)
        .confirmationDialog(preferences.text(selectedOption?.id.confirmation ?? "tv_adb_optional"),
                            isPresented: Binding(get: { selectedOption != nil }, set: { if !$0 { selectedOption = nil } }),
                            titleVisibility: .visible, presenting: selectedOption) { option in
            Button(preferences.arabic ? option.ar : option.en) { android.apply(option) }
            Button(preferences.text("cancel"), role: .cancel) {}
        }
    }

    private var lgConnection: some View {
        Section {
            DisclosureGroup(preferences.text("lg_setup_steps")) {
                Text(preferences.text(updatingLG == nil ? "tv_lg_steps" : "tv_lg_paired_steps"))
            }
            if !lg.connected {
                TextField(preferences.text("lg_address"), text: $lg.address)
                    .keyboardType(.numbersAndPunctuation)
                    .autocorrectionDisabled()
                    .textInputAutocapitalization(.never)
                    .environment(\.layoutDirection, .leftToRight)
                    .onChange(of: lg.address) { _, _ in lg.refreshIdentity() }
                    .disabled(lg.busy || updatingLG != nil)
                SecureField(preferences.text(lg.savedPassphrase ? "lg_saved_passphrase" : "lg_passphrase"), text: Binding(get: { lg.passphrase }, set: lg.editPassphrase))
                    .autocorrectionDisabled()
                    .textInputAutocapitalization(.never)
                    .disabled(lg.busy)
                Toggle(preferences.text("lg_remember"), isOn: $lg.remember).disabled(lg.busy)
            }
            if let stage = lg.stage {
                if let fraction = lg.fraction { ProgressView(preferences.text(stage), value: fraction) }
                else { ProgressView(preferences.text(stage)) }
                Button(preferences.text("cancel")) { lg.closeConnection() }
            } else if lg.connected {
                LabeledContent(preferences.text("lg_address"), value: lg.address)
                if let version = lg.installed {
                    LabeledContent(preferences.text("lg_current_version"), value: version)
                    Button(preferences.text("lg_launch")) { lg.launch(ifAuthorized: authorizeLG) }.disabled(task != nil)
                } else {
                    Text(preferences.text("lg_not_installed")).foregroundStyle(.secondary)
                }
                Button(preferences.text("lg_disconnect")) {
                    task?.cancel()
                    lg.closeConnection()
                }
            } else {
                Button(preferences.text("lg_connect")) { verifyLG { lg.connect(for: updatingLG) } }.disabled(task != nil || importing)
                if lg.hasIdentity {
                    Button(preferences.text("lg_forget_key"), role: .destructive) { confirmingForget = true }
                        .confirmationDialog(preferences.text("lg_forget_key_info"), isPresented: $confirmingForget,
                                            titleVisibility: .visible) {
                            Button(preferences.text("lg_forget_key"), role: .destructive) { clearPackage(); lg.forgetIdentity() }
                            Button(preferences.text("cancel"), role: .cancel) {}
                        }
                }
            }
            if let status = lg.status { Text(preferences.text(status)).foregroundStyle(.secondary) }
            if lg.storageError { Text(preferences.text("lg_save_failed")).foregroundStyle(.secondary) }
            if updatingLG == nil, lg.status == "lg_launched" || lg.status == "lg_installed" {
                NavigationLink(preferences.text("tv_already")) { TVPairing(preferences: preferences) }
            }
        }
    }

    private var installCheck: LGInstallation.UpdateCheck? {
        guard updatingLG != nil else { return nil }
        return { try await verifyLGGrant() }
    }

    private func authorizeLG() async -> Bool {
        do {
            try await requireLGGrant()
            return true
        } catch {
            if !Task.isCancelled { TVConnectionError.report(error, action: "Verify paired LG TV") }
            return false
        }
    }

    private func requireLGGrant() async throws {
        do {
            _ = try await verifyLGGrant()
        } catch {
            try Task.checkCancellation()
            let revoked = lgFailure == "pairing_rejected"
            if revoked || lg.connected { lg.closeConnection() }
            if revoked || !TVPackageDownload.interruptedLGCheck(error) { clearPackage() }
            throw error
        }
    }

    private func verifyLGGrant() async throws -> String? {
        guard let lgGrant else {
            if updatingLG != nil { throw TVPairingError.pairingChanged }
            return nil
        }
        lgFailure = nil
        let identity: TVIdentity
        do {
            identity = try await lgGrant.verify()
        } catch {
            try Task.checkCancellation()
            if lgGrant.needsScan(error) {
                lgFailure = "pairing_rejected"
                lg.clearPassphrase()
            } else {
                lgFailure = TVPairingError.message(for: error, fallback: "tv_reopen_miqat")
            }
            throw error
        }
        try Task.checkCancellation()
        guard scenePhase == .active else { throw CancellationError() }
        return identity.version
    }

    private func verifyLG(_ next: @escaping @MainActor () -> Void) {
        guard lgVerification == nil else { return }
        lgVerification = Task {
            defer { if !Task.isCancelled { lgVerification = nil } }
            if await authorizeLG() { next() }
        }
    }

    private func canInstall(_ candidate: TVPackageDownload.Package) -> Bool {
        guard updatingLG != nil else { return candidate.version != nil }
        return lgGrant?.current() == true && candidate.lgUpdateState(connected: lg.connected,
            installed: lg.installed, uptime: ProcessInfo.processInfo.systemUptime) == .ready
    }

    private func checkRetainedPackage() {
        guard updatingLG != nil, let package, !lg.busy else { return }
        switch package.lgUpdateState(connected: lg.connected, installed: lg.installed, uptime: ProcessInfo.processInfo.systemUptime) {
        case .expired: clearPackage()
        case .noUpdate:
            clearPackage()
            status = "aboutNoUpdate"
        case .disconnected, .ready: break
        }
    }

    private var channelPicker: some View {
        Picker(preferences.text("tv_public"), selection: $channel) {
            ForEach(TVPackageChannel.allCases, id: \.self) { value in
                Text(preferences.text("tv_channel_" + value.rawValue)).tag(value)
            }
        }
        .disabled(task != nil || setupBusy)
    }

    private static func label(for state: String) -> String {
        switch state {
        case "waiting": "tv_update_waiting"
        case "downloading": "aboutDownloadingUpdate"
        case "verifying": "aboutVerifyingUpdate"
        case "installing": "tv_update_installing"
        case "approval": "tv_update_approve"
        default: "aboutCheckingUpdates"
        }
    }

    private func updateNow(_ tv: PairedTV) {
        guard task == nil, tv.profile == "android", !tv.pending, pairedTVs.contains(tv) else { return }
        status = nil
        let command = channel == .staging ? "about.update-staging" : "about.check-updates"
        task = Task {
            defer {
                task = nil
                tvUpdate = nil
            }
            do {
                let link = try pairedTVs.connection(to: tv)
                defer { link.close() }
                let client = link.remote(for: tv), session = TVRemoteSession()
                _ = try await session.refresh(client)
                guard let before = session.state?.update else { status = "tv_update_old_tv"; return }
                guard session.state?.commands.contains(command) == true else { status = "tv_update_store"; return }
                tvUpdate = .init(installed: before.installed, state: "checking", percent: -1)
                let result = try await session.command(command, value: "", on: client)
                if result.status == .unavailable { status = "tv_update_store"; return }
                let ended = try await follow(client, session, from: before.installed)
                if !Task.isCancelled { status = ended }
            } catch {
                TVConnectionError.report(error, action: "Update Android TV")
                if !Task.isCancelled { status = TVPairingError.message(for: error, fallback: "tv_reopen_miqat") }
            }
        }
    }

    /// The TV leaves the network while Android installs, so a lost connection is only an answer after a while.
    private func follow(_ client: TVRemoteClient, _ session: TVRemoteSession, from installed: Int64) async throws -> String {
        var heard = ContinuousClock.now
        while true {
            try await Task.sleep(for: .seconds(2))
            do {
                _ = try await session.refresh(client)
                if let now = session.state?.update {
                    if now.installed > installed { return "tv_update_installed" }
                    switch now.state {
                    case "current": return "tv_sync_current_item"
                    case "cancelled": return "tv_update_cancelled"
                    case "failed": return "tv_update_failed"
                    case "idle": break
                    default:
                        tvUpdate = now
                        heard = .now
                    }
                }
            } catch {
                try Task.checkCancellation()
                TVConnectionError.report(error, action: "Follow Android TV update")
            }
            let installing = ["downloading", "verifying", "installing", "approval"].contains(tvUpdate?.state)
            if ContinuousClock.now - heard > .seconds(installing ? 180 : 30) { return "tv_update_lost" }
        }
    }

    private func clearPackage() {
        package?.discard()
        package = nil
        status = nil
    }

    private func stopSetup() {
        lgVerification?.cancel()
        lgVerification = nil
        selectedOption = nil
        confirmingCleanup = false
        if setup == .lg { lg.disconnect() }
        if setup == .android { android.disconnect() }
        task?.cancel()
    }

    private func start() {
        guard task == nil, setup == nil || (connected && !setupBusy) else { return }
        let selection = (platform, channel)
        let connection = lg.updateConnection
        let currentGuide: @MainActor @Sendable () -> Bool = {
            (lgGrant?.current() ?? true) && platform == selection.0 && channel == selection.1
        }
        let currentSelection: @MainActor @Sendable () -> Bool = {
            currentGuide() && lg.updateConnection === connection
        }
        let readInstalled: TVPackageDownload.LGVersionReader?
        if updatingLG != nil {
            guard let connection else { return }
            downloadOnConnect = false
            readInstalled = {
                try Task.checkCancellation()
                guard currentSelection() else { throw CancellationError() }
                try await requireLGGrant()
                let version = try await lg.refreshInstalled(on: connection)
                try Task.checkCancellation()
                guard currentSelection() else { throw CancellationError() }
                return version
            }
        } else {
            readInstalled = nil
        }
        clearPackage()
        progress = .lookup
        task = Task {
            defer {
                task = nil
                progress = nil
            }
            do {
                let ready = try await TVPackageDownload.download(platform: selection.0, channel: selection.1,
                                                                 readInstalled: readInstalled) { update in
                    await MainActor.run { if !Task.isCancelled { progress = update } }
                }
                if Task.isCancelled { ready.discard(); return }
                if let readInstalled {
                    let disconnectedGuide = { currentGuide() && lg.updateConnection == nil }
                    try await ready.confirmLGUpdate(keepOnDisconnect: disconnectedGuide, readInstalled: readInstalled)
                    guard !Task.isCancelled, currentSelection() || disconnectedGuide() else { ready.discard(); return }
                }
                package = ready
            } catch TVReleaseError.noUpdate {
                if !Task.isCancelled, currentSelection() { status = "aboutNoUpdate" }
            } catch TVReleaseError.unavailable {
                if currentSelection() { status = "tv_public_unavailable" }
            } catch {
                if !Task.isCancelled { TVConnectionError.report(error, action: "Download TV update") }
                if currentSelection() { status = Task.isCancelled ? "tv_public_cancelled" : "tv_public_failed" }
            }
        }
    }

    private func importLocal(_ url: URL) {
        guard task == nil, !setupBusy else { return }
        clearPackage()
        progress = .verifying
        let selection = platform
        task = Task {
            defer { task = nil; progress = nil }
            do {
                let ready = try await TVPackageDownload.importLocal(url, platform: selection)
                if Task.isCancelled { ready.discard(); return }
                if updatingLG != nil {
                    try await ready.confirmLGUpdate(keepOnDisconnect: { false }) {
                        guard let connection = lg.updateConnection, await authorizeLG() else { throw CancellationError() }
                        return try await lg.refreshInstalled(on: connection)
                    }
                }
                package = ready
            } catch TVReleaseError.noUpdate {
                status = "aboutNoUpdate"
            } catch {
                status = Task.isCancelled ? "tv_public_cancelled" : "tv_local_invalid"
            }
        }
    }
}

private struct TVRecoveryDocument: FileDocument {
    static let readableContentTypes: [UTType] = [.json]
    let data: Data

    init(data: Data) { self.data = data }

    init(configuration: ReadConfiguration) throws {
        guard let contents = configuration.file.regularFileContents else { throw CocoaError(.fileReadCorruptFile) }
        data = contents
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: data)
    }
}
