import MiqatKit
import SwiftUI
import UniformTypeIdentifiers

@MainActor
struct TVPackageView: View {
    private struct VerificationRequest: Equatable {
        let saved: PairedTV?
        let active: Bool
        let retry: Int
    }

    private struct Platform: Decodable {
        let id: String
        let en: String
        let ar: String
    }

    private static let platforms: [Platform] = PhoneData.load("tv-platforms")
    let preferences: PhonePreferences
    private let identityConfiguration: () -> URLSessionConfiguration
    private let installerPage: TVInstallerPage
    private var setup: TVPackagePlatform? { installerPage.installer }
    private var pairedAction: PairedInstallerAction? { installerPage.pairedAction }
    private var managedTV: PairedTV? {
        if case let .manageApps(tv)? = pairedAction { return tv }
        return nil
    }
    @Environment(\.scenePhase) private var scenePhase
    @EnvironmentObject private var tvs: PairedTVs
    @StateObject private var lg: LGSetup
    @StateObject private var android: AndroidTVSetup
    @State private var platform: TVPackagePlatform
    @State private var channel = TVPackageChannel.production
    @State private var task: Task<Void, Never>?
    @State private var progress: TVPackageDownload.Progress?
    @State private var status: String?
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
    @State private var verification = InstallerVerification()
    @State private var verificationFailure: InstallerVerificationFailure?
    @State private var cleanupPackage: String?

    init(preferences: PhonePreferences, page: TVInstallerPage = .packages, host: String = "", port: Int = 5555,
         wireless: Bool = false, pairingPort: Int? = nil, identityConfiguration: @escaping () -> URLSessionConfiguration = { .ephemeral }) {
        self.preferences = preferences
        self.identityConfiguration = identityConfiguration
        installerPage = page
        let address = page.pairedAction.map { TVSetupAddress.paired($0.tv.endpoint.url.host ?? "") } ?? .editable(host)
        _lg = StateObject(wrappedValue: LGSetup(address: address))
        _android = StateObject(wrappedValue: AndroidTVSetup(address: address, port: port, wireless: wireless,
                                                           pairingPort: pairingPort))
        _platform = State(initialValue: page.installer ?? .android)
    }

    private var savedTV: PairedTV? {
        guard let pairedAction, !tvs.inaccessible else { return nil }
        return tvs.records.first { $0.id == pairedAction.tv.id }
    }

    private var installerAvailable: Bool {
        guard let pairedAction else { return true }
        return scenePhase == .active && pairedAction.matches(verification.target?.tv) && pairedAction.matches(savedTV)
    }

    private var setupGuide: (steps: String, beforeConnect: String?) {
        platform.setupGuide(paired: pairedAction != nil, wireless: android.wireless)
    }

    private var connected: Bool { setup == .lg ? lg.connected : android.connected }
    private var setupBusy: Bool { setup == .lg ? lg.busy : android.busy }
    private var title: String {
        if installerPage == .updateOnTV || installerPage.updatesLG { return "aboutCheckUpdates" }
        if managedTV != nil { return "tv_adb_cleanup_manage" }
        return switch setup {
        case .lg: "lg_intro"
        case .android: "tv_adb_setup"
        case nil: "tv_public"
        }
    }

    var body: some View {
        Form {
            if installerPage == .updateOnTV {
                if channel == .production { Text(preferences.text("tv_manual_update_on_tv")) }
                Text(preferences.text("tv_manual_update_usb"))
            } else if setup == .lg {
                Section {
                    lgPreparation
                    lgConnection.disabled(!installerAvailable)
                }
            } else if setup == .android {
                if installerAvailable { androidConnection }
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
            if let verificationFailure {
                Text(preferences.text(verificationFailure.message)).foregroundStyle(.secondary)
                if managedTV != nil && verificationFailure == .unavailable {
                    Text(preferences.text("tv_adb_paired_continue"))
                }
                Button(preferences.text("refresh")) { verification.refresh() }
                if case .repair = verificationFailure {
                    NavigationLink(preferences.text("scan_qr")) { TVPairing(preferences: preferences) }
                }
            } else if pairedAction != nil && !installerAvailable {
                ProgressView(preferences.text("pair_verify"))
            }
            if managedTV == nil && installerAvailable {
                Picker(preferences.text("tv_public"), selection: $channel) {
                    ForEach(TVPackageChannel.allCases, id: \.self) { value in
                        Text(preferences.text("tv_channel_" + value.rawValue)).tag(value)
                    }
                }
                .disabled(task != nil || setupBusy)
                if let progress {
                    switch progress {
                    case .lookup: ProgressView(preferences.text("tv_public_lookup"))
                    case .receiving(let fraction): ProgressView(preferences.text("tv_public_downloading"), value: fraction)
                    case .verifying: ProgressView(preferences.text("tv_public_verifying"))
                    }
                }
                if let status { Text(preferences.text(status)).foregroundStyle(.secondary) }
                if let package {
                    LabeledContent(package.url.lastPathComponent, value: setup != nil ? (package.version ?? package.tag) : package.tag)
                    if setup != nil {
                        Button(preferences.text("lg_install")) { confirmingInstall = true }
                            .disabled(!connected || setupBusy || !canInstall(package))
                            .confirmationDialog(preferences.text("lg_install_confirm"), isPresented: $confirmingInstall,
                                                titleVisibility: .visible) {
                                Button(preferences.text("lg_install")) {
                                    performInstallerAction {
                                        guard self.package?.url == package.url, canInstall(package) else { return }
                                        if setup == .lg {
                                            lg.install(package, updateOnly: installerPage.updatesLG) {
                                                if self.package?.url == package.url { self.package = nil }
                                            }
                                        } else { android.install(package) }
                                    }
                                }
                                Button(preferences.text("cancel"), role: .cancel) {}
                            }
                    }
                    ShareLink(item: package.url).disabled(setupBusy)
                }
                if let task {
                    Button(preferences.text("cancel")) { task.cancel() }
                } else if !setupBusy {
                    Button(preferences.text("tv_public_download")) { start() }
                        .disabled(setup != nil && !connected)
                    Button(preferences.text("tv_local")) { importing = true }
                }
            }
        }
        .navigationTitle(preferences.text(title))
        .navigationDestination(isPresented: $finishCleanupSetup) { TVPairing(preferences: preferences) }
        .task(id: VerificationRequest(saved: savedTV, active: scenePhase == .active, retry: verification.retry)) {
            guard let pairedAction else { return }
            verification.clear()
            verificationFailure = nil
            guard scenePhase == .active else { return }
            if await verify(pairedAction), setup == .android, !verification.preparingWireless {
                android.reconnectRemembered()
            }
        }
        .onChange(of: savedTV) { _, _ in
            stopSetup()
            clearPackage()
        }
        .onChange(of: platform) { _, _ in clearPackage() }
        .onChange(of: channel) { _, _ in clearPackage() }
        .task(id: package?.url) {
            guard let package, let verified = package.verifiedUpdate else { return }
            while !Task.isCancelled {
                let elapsed = (ProcessInfo.processInfo.systemUptime - verified.uptime) * 1_000
                guard WebOsRelease.shared.canRetryPackage(elapsedMillis: elapsed) else { break }
                let remaining = Double(WebOsRelease.shared.packageRetryWindowMillis) - elapsed
                do { try await Task.sleep(for: .milliseconds(remaining)) }
                catch is CancellationError { return }
                catch {
                    TVConnection.reportFailure(error, action: "Waiting for staged LG update expiry")
                    break
                }
            }
            guard !Task.isCancelled, self.package?.url == package.url else { return }
            checkRetainedPackage()
        }
        .onAppear { if setup == .lg { lg.refreshIdentity() } }
        .onDisappear {
            verification.clear()
            stopSetup()
            clearPackage()
        }
        .onChange(of: scenePhase) { _, phase in
            guard setup != nil, phase == .background else { return }
            verification.clear()
            confirmingInstall = false
            confirmingForget = false
            confirmingSetup = false
            confirmingRestore = false
            selectedOption = nil
            confirmingCleanup = false
            cleanupRestore = []
            stopSetup()
            if package?.verifiedUpdate != nil { clearPackage() }
        }
        .onChange(of: connected) { _, connected in
            guard installerAvailable else { return }
            if connected && managedTV != nil { android.reviewCleanup() }
            else if connected, package?.verifiedUpdate != nil { checkRetainedPackage() }
            else if (setup == .lg || (setup == .android && installerPage == .setup(.android))),
                    connected, package == nil, !importing, task == nil { start() }
        }
        .onChange(of: lg.installed) { _, _ in checkRetainedPackage() }
        .onChange(of: lg.busy) { _, busy in if !busy { checkRetainedPackage() } }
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
                  primaryButton: .default(Text(preferences.text("lg_trust"))) {
                      performInstallerAction { lg.approve(candidate, for: verification.target?.tv) }
                  },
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
                Picker(preferences.text("tv_adb_connection_type"), selection: Binding(get: { android.wireless }, set: { enabled in
                    guard enabled != android.wireless else { return }
                    if pairedAction != nil { verification.selectWireless(enabled) }
                    android.pairingCode = ""
                    android.wireless = enabled
                })) {
                    Text(preferences.text("tv_find_classic")).tag(false)
                    Text(preferences.text("tv_find_wireless")).tag(true)
                }
                .disabled(android.busy || android.wirelessApproval != nil || (pairedAction != nil && task != nil))
                DisclosureGroup(preferences.text("tv_adb_enable")) {
                    Text(preferences.text(setupGuide.steps))
                }
                TextField(preferences.text("lg_address"), text: $android.address)
                    .keyboardType(.numbersAndPunctuation)
                    .autocorrectionDisabled()
                    .textInputAutocapitalization(.never)
                    .environment(\.layoutDirection, .leftToRight)
                    .disabled(pairedAction != nil || android.busy || android.wirelessApproval != nil)
                    .onChange(of: android.address) { _, _ in android.pairingCode = "" }
                TextField(preferences.text(android.wireless ? "tv_adb_wireless_port" : "tv_adb_port"),
                          text: android.wireless ? $android.wirelessPort : $android.port)
                    .keyboardType(.numberPad)
                    .environment(\.layoutDirection, .leftToRight)
                    .disabled(android.busy || android.wirelessApproval != nil)
                if android.wireless && android.paired {
                    Button(preferences.text("tv_adb_pair_wireless")) {
                        if pairedAction != nil { verification.selectWireless(true) }
                        android.pairAgain()
                    }
                    .disabled(android.busy || (pairedAction != nil && task != nil))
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
                Button(preferences.text("cancel")) {
                    if pairedAction != nil && android.wireless && !android.paired { verification.selectWireless(true) }
                    android.disconnect()
                }
            } else if android.connected {
                LabeledContent(preferences.text("lg_address"), value: android.address)
                if let version = android.installed {
                    LabeledContent(preferences.text("tv_adb_version"), value: String(version))
                    if installerPage == .setup(.android) {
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
                if installerPage == .setup(.android) {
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
            } else if android.wireless && !android.paired {
                Button(preferences.text("tv_adb_pair_wireless")) { submitWirelessCode() }
                    .disabled(task != nil || importing || android.pairingCode.isEmpty)
            } else {
                if installerAvailable, let instruction = setupGuide.beforeConnect {
                    Text(preferences.text(instruction)).foregroundStyle(.secondary)
                }
                Button(preferences.text(pairedAction != nil && android.wireless && android.paired ? "lg_phase_connect" : "lg_connect")) {
                    performInstallerAction { android.connect() }
                }
                .disabled(task != nil || importing)
            }
            if let status = android.status { Text(preferences.text(status)).foregroundStyle(.secondary) }
            if installerPage == .setup(.android) && ["lg_installed", "lg_launched", "tv_adb_configured", "tv_adb_personal_saved"].contains(android.status ?? "") {
                NavigationLink(preferences.text("tv_already")) { TVPairing(preferences: preferences) }
            }
        }
        .alert(item: $android.wirelessApproval) { candidate in
            Alert(title: Text(preferences.text("tv_adb_wireless_approve")),
                  message: Text(preferences.text("tv_adb_wireless_approve_info") + "\n\n"
                                + candidate.endpoint + "\n" + candidate.fingerprint),
                  primaryButton: .default(Text(preferences.text("lg_connect"))) { performInstallerAction { android.approveWireless(candidate) } },
                  secondaryButton: .cancel(Text(preferences.text("cancel"))))
        }
    }

    private var androidCleanup: some View {
        Group {
            cleanupOutcomes
            if let review = android.cleanupReview {
                let recommended = review.candidates.filter(\.suggested)
                let optional = review.candidates.filter { !$0.suggested }
                let previouslyOff = review.other.filter { $0.state == .miqatOff }
                let otherStatus = review.other.filter { $0.state != .miqatOff }
                Text(preferences.text(!review.matched ? "tv_adb_cleanup_no_profile"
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
            Text(android.cleanupSelection.sorted().map(cleanupName).joined(separator: "\n"))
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
                Text(preferences.text("tv_adb_cleanup_" + app.state.rawValue)).foregroundStyle(.secondary)
            }
            if let guidance = app.guidance {
                Text(guidance.text(arabic: preferences.arabic)).font(.footnote).foregroundStyle(.secondary)
            } else if app.state == .on {
                let kind = app.suggested ? app.kind : "optional"
                Text(preferences.text("tv_adb_cleanup_impact_" + kind)).font(.footnote).foregroundStyle(.secondary)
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

    @ViewBuilder private var lgPreparation: some View {
        let steps = Text(preferences.text(setupGuide.steps))
        if installerPage.updatesLG && !lg.connected {
            steps
        } else {
            DisclosureGroup(preferences.text("lg_setup_steps")) { steps }
        }
        if !lg.connected {
            TextField(preferences.text("lg_address"), text: $lg.address)
                .keyboardType(.numbersAndPunctuation)
                .autocorrectionDisabled()
                .textInputAutocapitalization(.never)
                .environment(\.layoutDirection, .leftToRight)
                .onChange(of: lg.address) { _, _ in lg.refreshIdentity() }
                .disabled(pairedAction != nil || lg.busy)
            SecureField(preferences.text(lg.savedPassphrase ? "lg_saved_passphrase" : "lg_passphrase"),
                        text: Binding(get: { lg.passphrase }, set: lg.editPassphrase))
                .autocorrectionDisabled()
                .textInputAutocapitalization(.never)
                .disabled(lg.busy)
            Toggle(preferences.text("lg_remember"), isOn: $lg.remember).disabled(lg.busy)
        }
    }

    private var lgConnection: some View {
        Group {
            if let stage = lg.stage {
                if let fraction = lg.fraction { ProgressView(preferences.text(stage), value: fraction) }
                else { ProgressView(preferences.text(stage)) }
                Button(preferences.text("cancel"), action: disconnectLGInGuide)
            } else if lg.connected {
                LabeledContent(preferences.text("lg_address"), value: lg.address)
                if let version = lg.installed {
                    LabeledContent(preferences.text("lg_current_version"), value: version)
                    Button(preferences.text("lg_launch")) { lg.launch(ifAuthorized: authorizeInstallerAction) }
                        .disabled(task != nil)
                } else {
                    Text(preferences.text("lg_not_installed")).foregroundStyle(.secondary)
                }
                Button(preferences.text("lg_disconnect"), action: disconnectLGInGuide)
            } else {
                Button(preferences.text("lg_connect")) {
                    performInstallerAction { lg.connect(for: verification.target?.tv) }
                }.disabled(task != nil || importing)
                if lg.hasIdentity {
                    Button(preferences.text("lg_forget_key"), role: .destructive) { confirmingForget = true }
                        .confirmationDialog(preferences.text("lg_forget_key_info"), isPresented: $confirmingForget,
                                            titleVisibility: .visible) {
                            Button(preferences.text("lg_forget_key"), role: .destructive) {
                                if package?.verifiedUpdate != nil { clearPackage() }
                                lg.forgetIdentity()
                            }
                            Button(preferences.text("cancel"), role: .cancel) {}
                        }
                }
            }
            if let status = lg.status { Text(preferences.text(status)).foregroundStyle(.secondary) }
            if lg.storageError { Text(preferences.text("lg_save_failed")).foregroundStyle(.secondary) }
            if lg.status == "lg_launched" || lg.status == "lg_installed" {
                NavigationLink(preferences.text("tv_already")) { TVPairing(preferences: preferences) }
            }
        }
    }

    private func verify(_ action: PairedInstallerAction) async -> Bool {
        let retry = verification.retry
        do {
            let verified = try await action.authorize(saved: savedTV) { tv in
                let link = try TVConnection(tv.endpoint, configuration: identityConfiguration())
                defer { link.close() }
                return try await link.verifiedVersion(for: tv)
            }
            guard !Task.isCancelled, retry == verification.retry else { return false }
            guard scenePhase == .active, action.matches(savedTV) else { throw TVConnectionError.invalid }
            verification.target = VerifiedInstallerTarget(tv: verified.tv,
                wirelessCode: WirelessCodeHandoff(verifiedAtMillis: uptimeMillis, windowMillis: Int64(TVProtocol.current.pairWindowMillis)))
            verificationFailure = nil
            return true
        } catch {
            if !Task.isCancelled, retry == verification.retry {
                TVConnection.reportFailure(error, action: "Paired TV installer identity")
                verification.clear()
                let failure: InstallerVerificationFailure = tvs.inaccessible ? .status("vault_failed")
                    : InstallerVerificationFailure(error, samePairing: action.matches(savedTV),
                                                   statusMessage: TVConnectionError.message(for: error, fallback: "disconnected"))
                verificationFailure = failure
                if failure == .unavailable, installerPage.updatesLG, scenePhase == .active {
                    lg.closeConnection()
                    task?.cancel()
                } else {
                    stopSetup()
                }
            }
            return false
        }
    }

    private var uptimeMillis: Int64 { Int64(ProcessInfo.processInfo.systemUptime * 1_000) }

    private func submitWirelessCode() {
        guard installerAvailable, task == nil, let input = android.pairingInput() else { return }
        guard let pairedAction else { android.pair(input); return }
        let submitted = verification.target?.submitCode(input, for: pairedAction, saved: savedTV, foreground: scenePhase == .active,
                                                  nowMillis: uptimeMillis) { input in
            android.pair(input) { message in
                verification.clear()
                verificationFailure = .status(message)
            }
        }
        guard submitted == true else {
            verification.clear()
            verificationFailure = InstallerVerificationFailure(TVConnectionError.unconfirmed, samePairing: pairedAction.matches(savedTV))
            return
        }
    }

    private func performInstallerAction(_ perform: @escaping @MainActor () -> Void) {
        guard installerAvailable, task == nil else { return }
        guard pairedAction != nil else { perform(); return }
        task = Task {
            defer { task = nil }
            if await authorizeInstallerAction() { perform() }
        }
    }

    private func authorizeInstallerAction() async -> Bool {
        guard installerAvailable else { return false }
        guard let pairedAction else { return true }
        return await verify(pairedAction)
    }

    private func canInstall(_ package: TVPackageDownload.Package) -> Bool {
        guard installerPage.updatesLG else { return package.version != nil }
        return package.lgUpdateState(connected: lg.connected, installed: lg.installed, uptime: ProcessInfo.processInfo.systemUptime) == .ready
    }

    private func checkRetainedPackage() {
        guard let package, package.verifiedUpdate != nil, !lg.busy else { return }
        switch package.lgUpdateState(connected: lg.connected, installed: lg.installed, uptime: ProcessInfo.processInfo.systemUptime) {
        case .expired:
            clearPackage()
        case .noUpdate:
            clearPackage()
            status = "aboutNoUpdate"
        case .disconnected, .ready: break
        }
    }

    private func clearPackage() {
        package?.discard()
        package = nil
        status = nil
    }

    private func disconnectLGInGuide() {
        task?.cancel()
        if installerPage.updatesLG { lg.closeConnection() }
        else { lg.disconnect() }
    }

    private func stopSetup() {
        verification.target?.wirelessCode.cancel()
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
        let target = savedTV
        let currentGuide: @MainActor @Sendable () -> Bool = {
            installerAvailable && savedTV == target && platform == selection.0 && channel == selection.1
        }
        let currentSelection: @MainActor @Sendable () -> Bool = {
            currentGuide() && lg.updateConnection === connection
        }
        let readInstalled: TVPackageDownload.LGVersionReader?
        if installerPage.updatesLG {
            guard let connection else { return }
            readInstalled = {
                try Task.checkCancellation()
                guard currentSelection() else { throw CancellationError() }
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
                if !Task.isCancelled { TVConnection.reportFailure(error, action: "Download TV update") }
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
                package = ready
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
