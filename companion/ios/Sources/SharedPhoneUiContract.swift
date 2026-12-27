// Generated from the shared UI and phone profiles by tools/catalogs.mjs. Do not edit.
protocol SharedPhoneUiContract {
    static func bindPrayerLocation() -> PhoneChoiceBinding
    static func bindPrayerMethod() -> PhoneChoiceBinding
    static func bindPrayerAsr() -> PhoneChoiceBinding
    static func bindPrayerZone() -> PhoneChoiceBinding
    static func bindPrayerHijri() -> PhoneNumberBinding
    static func bindPrayerFacing() -> HiddenPhoneUiBinding<PhoneNumberBinding>
    static func bindPrayerToday() -> PhoneActionBinding
    static func bindPrayerOnline() -> PhoneActionBinding
    static func bindRemindersEnabled() -> PhoneToggleBinding
    static func bindPrayerOffsets() -> PhoneActionBinding
    static func bindRemindersBefore() -> PhoneChoiceBinding
    static func bindRemindersLargeCard() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindRemindersSpoken() -> PhoneToggleBinding
    static func bindRemindersAdhan() -> PhoneToggleBinding
    static func bindRemindersPauseMedia() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindRemindersAnnounce() -> PhoneToggleBinding
    static func bindRemindersVoice() -> PhoneChoiceBinding
    static func bindRemindersFajrVoice() -> PhoneChoiceBinding
    static func bindRemindersVolume() -> PhoneNumberBinding
    static func bindRemindersScreen() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindRemindersClose() -> PhoneChoiceBinding
    static func bindRemindersAdhanCircle() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindRemindersAdhanBackground() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindRemindersPerPrayer() -> PhoneActionBinding
    static func bindTestsOpen() -> PhoneActionBinding
    static func bindRadioStation() -> PhoneChoiceBinding
    static func bindRadioPlayback() -> HiddenPhoneUiBinding<PhoneLiveToggleBinding>
    static func bindRadioPlay() -> PhoneActionBinding
    static func bindRadioStop() -> PhoneActionBinding
    static func bindRadioResume() -> PhoneToggleBinding
    static func bindRadioScreenOff() -> HiddenPhoneUiBinding<PhoneChoiceBinding>
    static func bindDisplayLanguage() -> PhoneChoiceBinding
    static func bindDisplayDigits() -> PhoneChoiceBinding
    static func bindDisplayClock() -> PhoneChoiceBinding
    static func bindDisplaySize() -> PhoneNumberBinding
    static func bindDisplayHideSystemApps() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindDisplayQuickLabels() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindDisplayBarMode() -> HiddenPhoneUiBinding<PhoneChoiceBinding>
    static func bindDisplayBarPosition() -> HiddenPhoneUiBinding<PhoneChoiceBinding>
    static func bindDisplayBarTimeout() -> HiddenPhoneUiBinding<PhoneChoiceBinding>
    static func bindDisplayOpenBar() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindDisplayOpenClock() -> PhoneActionBinding
    static func bindAppearanceCountdown() -> PhoneChoiceBinding
    static func bindAppearancePosition() -> HiddenPhoneUiBinding<PhoneChoiceBinding>
    static func bindAppearancePrayers() -> PhoneChoiceBinding
    static func bindAppearanceFavourites() -> HiddenPhoneUiBinding<PhoneChoiceBinding>
    static func bindAppearanceMode() -> PhoneChoiceBinding
    static func bindAppearancePresets() -> PhoneChoiceBinding
    static func bindAppearanceAdvanced() -> PhoneActionBinding
    static func bindAppearanceTheme() -> PhoneChoiceBinding
    static func bindAppearanceBackground() -> PhoneChoiceBinding
    static func bindAppearancePalette() -> PhoneActionBinding
    static func bindAppearanceCancel() -> PhoneActionBinding
    static func bindAppearanceApply() -> PhoneActionBinding
    static func bindAppearanceMihrabOpacity() -> HiddenPhoneUiBinding<PhoneNumberBinding>
    static func bindAppearanceLighting() -> PhoneNumberBinding
    static func bindAppearanceCycle() -> PhoneChoiceBinding
    static func bindAppearanceFocusLighting() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindAppearanceSkyMotion() -> PhoneToggleBinding
    static func bindAppearanceCounterclockwise() -> PhoneToggleBinding
    static func bindAppearancePrayerGlow() -> PhoneToggleBinding
    static func bindAppearanceReduceMotion() -> PhoneToggleBinding
    static func bindAppearanceReset() -> PhoneActionBinding
    static func bindAppearanceHome() -> PhoneActionBinding
    static func bindNetworkSettings() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindDeviceSettings() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindDeviceHome() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindDeviceInputs() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindDeviceApps() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindDeviceScreensaver() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindDeviceRemote() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindDeviceHealth() -> PhoneActionBinding
    static func bindDeviceRepair() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindDeviceAbout() -> PhoneActionBinding
    static func bindAboutCheckUpdates() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindAboutAutoUpdates() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindAboutChangelog() -> PhoneActionBinding
    static func bindAboutCredits() -> PhoneActionBinding
    static func bindDeviceStartup() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindDeviceStartupShowInput() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindDeviceStartupInput() -> HiddenPhoneUiBinding<PhoneChoiceBinding>
    static func bindDeviceExitInput() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindTestsPrayer() -> PhoneChoiceBinding
    static func bindTestsBanner() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindTestsCard() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindTestsAdhanShort() -> PhoneActionBinding
    static func bindTestsAdhanFull() -> PhoneActionBinding
    static func bindTestsSpoken() -> PhoneActionBinding
    static func bindTestsAnnouncement() -> PhoneActionBinding
    static func bindTestsBackground() -> PhoneActionBinding
    static func bindTestsCancel() -> PhoneActionBinding
    static func bindOffsetsFajr() -> PhoneNumberBinding
    static func bindOffsetsSunrise() -> PhoneNumberBinding
    static func bindOffsetsDhuhr() -> PhoneNumberBinding
    static func bindOffsetsAsr() -> PhoneNumberBinding
    static func bindOffsetsMaghrib() -> PhoneNumberBinding
    static func bindOffsetsIsha() -> PhoneNumberBinding
    static func bindOffsetsReset() -> PhoneActionBinding
    static func bindPrayerAdhanFajr() -> PhoneToggleBinding
    static func bindPrayerAdhanDhuhr() -> PhoneToggleBinding
    static func bindPrayerAdhanAsr() -> PhoneToggleBinding
    static func bindPrayerAdhanMaghrib() -> PhoneToggleBinding
    static func bindPrayerAdhanIsha() -> PhoneToggleBinding
    static func bindFavouritesAdd() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindFavouritesRemove() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindFavouritesMoveEarlier() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindFavouritesMoveLater() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindFavouritesReplace() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindFavouritesCancel() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindDeviceCompanion() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindPairingOpen() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindPairingCancel() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindPairingApprove() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindPairingReject() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindPairingRevoke() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindAdhanQuietInput() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindAppsUninstall() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindFilesOpen() -> PhoneActionBinding
    static func bindFilesImport() -> PhoneActionBinding
    static func bindFilesExport() -> PhoneActionBinding
    static func bindFilesShare() -> PhoneActionBinding
    static func bindFilesSelectAll() -> PhoneActionBinding
    static func bindFilesClear() -> PhoneActionBinding
    static func bindFilesCategory() -> PhoneActionBinding
    static func bindFilesOverwrite() -> PhoneActionBinding
}

extension SharedPhoneUiContract {
    static func bindPrayerFacing() -> HiddenPhoneUiBinding<PhoneNumberBinding> {
        HiddenPhoneUiBinding(id: "prayer.facing", state: "product-hidden",
                             reason: "iPhone Qibla uses the phone’s compass. The manual room-bearing editor is reserved for stationary displays.")
    }
    static func bindRemindersLargeCard() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "reminders.large-card", state: "product-hidden",
                             reason: "This preference sizes reminders over TV content.")
    }
    static func bindRemindersPauseMedia() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "reminders.pause-media", state: "os-unsupported",
                             reason: "iOS audio sessions can interrupt other audio, while playback commands belong to the app playing the media.")
    }
    static func bindRemindersScreen() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "reminders.screen", state: "product-hidden",
                             reason: "TV playback screen settings are local to the TV.")
    }
    static func bindRemindersAdhanCircle() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "reminders.adhan-circle", state: "product-hidden",
                             reason: "The iPhone player uses its own layout.")
    }
    static func bindRemindersAdhanBackground() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "reminders.adhan-background", state: "product-hidden",
                             reason: "Phone Adhan playback always has a full background.")
    }
    static func bindRadioPlayback() -> HiddenPhoneUiBinding<PhoneLiveToggleBinding> {
        HiddenPhoneUiBinding(id: "radio.playback", state: "product-hidden",
                             reason: "Play and Stop already control the phone stream.")
    }
    static func bindRadioScreenOff() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "radio.screen-off", state: "os-unsupported",
                             reason: "Phone radio can continue after the user locks the handset. Miqat cannot switch off its panel.")
    }
    static func bindDisplayHideSystemApps() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "display.hide-system-apps", state: "os-unsupported",
                             reason: "iOS does not expose a general inventory of installed apps that Miqat could filter by system status.")
    }
    static func bindDisplayQuickLabels() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "display.quick-labels", state: "product-hidden",
                             reason: "The iPhone interface supplies labels for its own controls and omits the TV quick-control label switch.")
    }
    static func bindDisplayBarMode() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "display.bar-mode", state: "product-hidden",
                             reason: "The iPhone app uses widgets and alerts for glanceable prayer times and omits an in-app prayer-bar mode.")
    }
    static func bindDisplayBarPosition() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "display.bar-position", state: "product-hidden",
                             reason: "The iPhone layout omits the movable in-app prayer bar and its position setting.")
    }
    static func bindDisplayBarTimeout() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "display.bar-timeout", state: "product-hidden",
                             reason: "The iPhone app omits timed dismissal of an in-app prayer bar.")
    }
    static func bindDisplayOpenBar() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "display.open-bar", state: "product-hidden",
                             reason: "The iPhone app opens prayer times on Home and omits a shortcut for an in-app prayer bar.")
    }
    static func bindAppearancePosition() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "appearance.position", state: "product-hidden",
                             reason: "The phone countdown has a fixed place in the date and city card.")
    }
    static func bindAppearanceFavourites() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "appearance.favourites", state: "product-hidden",
                             reason: "The iPhone Home layout omits the row-layout setting for app-owned favourite shortcuts.")
    }
    static func bindAppearanceMihrabOpacity() -> HiddenPhoneUiBinding<PhoneNumberBinding> {
        HiddenPhoneUiBinding(id: "appearance.mihrab-opacity", state: "product-hidden",
                             reason: "Phone Home displays the countdown without a mihrab panel.")
    }
    static func bindAppearanceFocusLighting() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "appearance.focus-lighting", state: "product-hidden",
                             reason: "Miqat on iPhone reserves app-tile focus lighting for the TV interface.")
    }
    static func bindNetworkSettings() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "network.settings", state: "os-unsupported",
                             reason: "iOS provides no public link for Miqat to open the general Wi-Fi settings panel.")
    }
    static func bindDeviceSettings() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "device.settings", state: "os-unsupported",
                             reason: "iOS provides links to Miqat’s own settings but no public link to the top-level Settings screen.")
    }
    static func bindDeviceHome() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "device.home", state: "os-unsupported",
                             reason: "iOS does not offer a third-party default Home launcher role.")
    }
    static func bindDeviceInputs() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "device.inputs", state: "os-unsupported",
                             reason: "The phone app has no integrated TV tuner or HDMI inputs.")
    }
    static func bindDeviceApps() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "device.apps", state: "os-unsupported",
                             reason: "iOS does not expose a general list of installed, launchable apps for a third-party app drawer.")
    }
    static func bindDeviceScreensaver() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "device.screensaver", state: "os-unsupported",
                             reason: "iOS has no public role for a third-party app to supply a selectable system screensaver.")
    }
    static func bindDeviceRemote() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "device.remote", state: "os-unsupported",
                             reason: "iOS does not allow Miqat to intercept and remap physical keys across other apps.")
    }
    static func bindDeviceRepair() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "device.repair", state: "os-unsupported",
                             reason: "iOS has no equivalent to the launcher accessibility service that this control recovers.")
    }
    static func bindAboutCheckUpdates() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "about.check-updates", state: "os-unsupported",
                             reason: "The iPhone app is updated through its Apple distribution channel.")
    }
    static func bindAboutAutoUpdates() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "about.auto-updates", state: "os-unsupported",
                             reason: "Apple manages automatic app updates on iPhone.")
    }
    static func bindDeviceStartup() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "device.startup", state: "os-unsupported",
                             reason: "iOS does not allow Miqat to open its foreground interface automatically when the phone boots.")
    }
    static func bindDeviceStartupShowInput() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "device.startup-show-input", state: "os-unsupported",
                             reason: "The phone app has no integrated TV tuner or HDMI inputs.")
    }
    static func bindDeviceStartupInput() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "device.startup-input", state: "os-unsupported",
                             reason: "The phone app has no integrated TV tuner or HDMI inputs.")
    }
    static func bindDeviceExitInput() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "device.exit-input", state: "os-unsupported",
                             reason: "The phone app has no integrated TV tuner or HDMI inputs.")
    }
    static func bindTestsBanner() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "tests.banner", state: "product-hidden",
                             reason: "The iPhone reminder tests exercise notifications and omit an in-app banner preview.")
    }
    static func bindTestsCard() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "tests.card", state: "product-hidden",
                             reason: "The iPhone reminder tests exercise notifications and omit an in-app reminder-card preview.")
    }
    static func bindFavouritesAdd() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "favourites.add", state: "product-hidden",
                             reason: "iPhone Home shows prayer information and omits adding shortcuts to an app-owned favourites list.")
    }
    static func bindFavouritesRemove() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "favourites.remove", state: "product-hidden",
                             reason: "The iPhone app omits the favourite-shortcut list from which this action would remove an item.")
    }
    static func bindFavouritesMoveEarlier() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "favourites.move-earlier", state: "product-hidden",
                             reason: "The iPhone app reserves moving a favourite shortcut earlier for the TV interface.")
    }
    static func bindFavouritesMoveLater() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "favourites.move-later", state: "product-hidden",
                             reason: "The iPhone app reserves moving a favourite shortcut later for the TV interface.")
    }
    static func bindFavouritesReplace() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "favourites.replace", state: "product-hidden",
                             reason: "The iPhone app omits replacement of shortcuts in the TV-style favourites list.")
    }
    static func bindFavouritesCancel() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "favourites.cancel", state: "product-hidden",
                             reason: "The iPhone app omits the favourite-shortcut editor and its cancel action.")
    }
    static func bindDeviceCompanion() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "device.companion", state: "product-hidden",
                             reason: "Miqat on iPhone pairs with TVs as a client and leaves management of trusted phones on the TV.")
    }
    static func bindPairingOpen() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "pairing.open", state: "product-hidden",
                             reason: "The iPhone app joins the TV’s pairing session and leaves opening a host pairing window to the TV.")
    }
    static func bindPairingCancel() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "pairing.cancel", state: "product-hidden",
                             reason: "The iPhone app acts as a pairing client and leaves cancellation of the host’s pairing window to the TV.")
    }
    static func bindPairingApprove() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "pairing.approve", state: "product-hidden",
                             reason: "The iPhone app requests pairing and leaves approval of an incoming client to the TV host.")
    }
    static func bindPairingReject() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "pairing.reject", state: "product-hidden",
                             reason: "The iPhone app sends pairing requests and leaves rejection of an incoming phone to the TV host.")
    }
    static func bindPairingRevoke() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "pairing.revoke", state: "product-hidden",
                             reason: "The iPhone app manages its own TV connection and leaves revoking another phone’s credentials to the TV host.")
    }
    static func bindAdhanQuietInput() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "adhan.quiet-input", state: "os-unsupported",
                             reason: "The phone app has no integrated TV tuner or HDMI inputs.")
    }
    static func bindAppsUninstall() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "apps.uninstall", state: "os-unsupported",
                             reason: "iOS does not let an ordinary app request removal of another installed app.")
    }
    static var offsets: [(prayer: Int, control: PhoneNumberBinding)] {
        [(0, bindOffsetsFajr()), (1, bindOffsetsSunrise()), (2, bindOffsetsDhuhr()), (3, bindOffsetsAsr()), (4, bindOffsetsMaghrib()), (5, bindOffsetsIsha())]
    }
}

enum SharedPhoneUiDefinition {
    static let prayerLocation = PhoneUiDefinition(id: "prayer.location", label: "location",
        choices: ["cairo", "giza", "alexandria", "mansoura", "tanta", "portsaid", "suez", "asyut", "luxor", "aswan", "makkah", "madinah", "riyadh", "jeddah", "dammam", "taif", "tabuk", "abha", "dubai", "abudhabi", "sharjah", "alain", "kuwait", "doha", "amman", "irbid", "zarqa", "aqaba", "jerusalem", "ramallah", "nablus", "hebron", "bethlehem", "jenin", "tulkarm", "qalqilya", "salfit", "tubas", "jericho", "gaza", "jabalia", "deiralbalah", "khanyunis", "rafah", "beirut", "tripoli", "sidon", "tyre", "baalbek", "damascus", "aleppo", "homs", "hama", "latakia", "deirezzor", "baghdad", "basra", "mosul", "erbil", "najaf", "karbala", "kirkuk", "sulaymaniyah", "manama", "muharraq", "muscat", "salalah", "sohar", "nizwa", "sanaa", "aden", "taiz", "hodeidah", "mukalla", "newyork", "chicago", "dallas", "houston", "losangeles", "toronto", "bangalore", "kozhikode", "mumbai", "delhi", "hyderabad", "chennai", "kolkata", "ahmedabad", "pune", "lucknow", "srinagar", "kochi", "malappuram", "bhopal", "patna", "karachi", "lahore", "islamabad", "rawalpindi", "peshawar", "dhaka", "chittagong", "colombo", "male", "jakarta", "surabaya", "bandung", "medan", "kualalumpur", "penang", "singapore", "brunei", "bangkok", "tokyo", "seoul", "istanbul", "ankara", "london", "birmingham", "manchester", "leamingtonspa", "paris", "berlin", "frankfurt", "amsterdam", "brussels", "vienna", "zurich", "rome", "madrid", "sarajevo", "nairobi", "lagos", "johannesburg", "sydney", "melbourne", "auckland"])
    static let prayerMethod = PhoneUiDefinition(id: "prayer.method", label: "method",
        choices: ["city-default", "EGYPTIAN", "UMM_AL_QURA", "MUSLIM_WORLD_LEAGUE", "KARACHI", "DUBAI", "KUWAIT", "QATAR", "NORTH_AMERICA", "MOON_SIGHTING_COMMITTEE", "SINGAPORE", "FRANCE", "TURKEY", "RUSSIA", "JAKIM", "KEMENAG", "TUNISIA", "ALGERIA", "MOROCCO", "GULF"])
    static let prayerAsr = PhoneUiDefinition(id: "prayer.asr", label: "asrSchool",
        choices: ["shafi", "hanafi"])
    static let prayerZone = PhoneUiDefinition(id: "prayer.zone", label: "timeZone")
    static let prayerHijri = PhoneUiDefinition(id: "prayer.hijri", label: "hijriAdjust", storageId: "prayer.hijri-offset")
    static let prayerToday = PhoneUiDefinition(id: "prayer.today", label: "today")
    static let prayerOnline = PhoneUiDefinition(id: "prayer.online", label: "checkOnline")
    static let remindersEnabled = PhoneUiDefinition(id: "reminders.enabled", label: "scheduledAlerts")
    static let prayerOffsets = PhoneUiDefinition(id: "prayer.offsets", label: "prayerOffsets")
    static let remindersBefore = PhoneUiDefinition(id: "reminders.before", label: "remind",
        choices: ["5", "10", "15", "20", "30", "0"])
    static let remindersSpoken = PhoneUiDefinition(id: "reminders.spoken", label: "remindVoiceRow")
    static let remindersAdhan = PhoneUiDefinition(id: "reminders.adhan", label: "adhanRow")
    static let remindersAnnounce = PhoneUiDefinition(id: "reminders.announce", label: "announceRow")
    static let remindersVoice = PhoneUiDefinition(id: "reminders.voice", label: "voiceRow")
    static let remindersFajrVoice = PhoneUiDefinition(id: "reminders.fajr-voice", label: "fajrVoiceRow",
        choices: ["almalki", "alarkani", "chebae_fajr", "alhamathani", "alzahrani", "deghreri", "alqatami", "khatba", "menshawy", "refaat", "abdulbasit", "nuyne", "makkah"])
    static let remindersVolume = PhoneUiDefinition(id: "reminders.volume", label: "appVolume")
    static let remindersClose = PhoneUiDefinition(id: "reminders.close", label: "callCloseRow",
        choices: ["0", "1", "5", "10"])
    static let remindersPerPrayer = PhoneUiDefinition(id: "reminders.per-prayer", label: "perPrayerAdhan")
    static let testsOpen = PhoneUiDefinition(id: "tests.open", label: "testPrayerAlerts")
    static let radioStation = PhoneUiDefinition(id: "radio.station", label: "stationRow",
        choices: ["cairo", "nablus", "shabab", "qatar", "qatar2", "jordan", "mishary_alafasi", "abdulbasit_abdulsamad", "mohammed_siddiq_alminshawi", "mahmoud_khalil_alhussary", "maher", "saad_alghamdi", "abdulrahman_alsudaes", "yasser_aldosari", "nasser_alqatami", "mohammad_rashad_alshareef"])
    static let radioPlay = PhoneUiDefinition(id: "radio.play", label: "radioPlay")
    static let radioStop = PhoneUiDefinition(id: "radio.stop", label: "radioStop")
    static let radioResume = PhoneUiDefinition(id: "radio.resume", label: "afterAdhanRow")
    static let displayLanguage = PhoneUiDefinition(id: "display.language", label: "language",
        choices: ["system", "ar", "en"])
    static let displayDigits = PhoneUiDefinition(id: "display.digits", label: "digits",
        choices: ["auto", "western", "eastern"])
    static let displayClock = PhoneUiDefinition(id: "display.clock", label: "clockRow",
        choices: ["system", "12", "24"])
    static let displaySize = PhoneUiDefinition(id: "display.size", label: "uiSize")
    static let displayOpenClock = PhoneUiDefinition(id: "display.open-clock", label: "clockScreen")
    static let appearanceCountdown = PhoneUiDefinition(id: "appearance.countdown", label: "homeCountdown",
        choices: ["compact", "hidden"])
    static let appearancePrayers = PhoneUiDefinition(id: "appearance.prayers", label: "homePrayers",
        choices: ["all", "current", "next", "both", "none"])
    static let appearanceMode = PhoneUiDefinition(id: "appearance.mode", label: "lookRow",
        choices: ["dark", "light", "system"])
    static let appearancePresets = PhoneUiDefinition(id: "appearance.presets", label: "appearancePresets", storageId: "appearance.preset",
        choices: ["mihrab", "aurora", "ember", "forest", "midnight", "rose", "sand", "slate", "glass", "frost", "cinema", "carbon", "neon", "blueprint", "signal", "arcade", "dusk", "oasis", "brass", "mosaic"])
    static let appearanceAdvanced = PhoneUiDefinition(id: "appearance.advanced", label: "customizeAppearance")
    static let appearanceTheme = PhoneUiDefinition(id: "appearance.theme", label: "themeRow",
        choices: ["mihrab", "aurora", "ember", "forest", "midnight", "rose", "sand", "slate", "glass", "frost", "cinema", "carbon", "neon", "blueprint", "signal", "arcade", "dusk", "oasis", "brass", "mosaic", "custom"])
    static let appearanceBackground = PhoneUiDefinition(id: "appearance.background", label: "backgroundRow",
        choices: ["miqat_signature", "theme", "lattice", "plain", "panorama", "daylight", "mountains", "dunes", "halo", "night_sky", "arches", "eight_point_stars", "mashrabiya", "arabesque", "star_tiles", "rosettes", "octagon_lattice", "corner_medallions", "dusk_peaks", "golden_coast", "moon_lake", "aurora_sky", "tea_hills", "monsoon", "miqat_quiet"])
    static let appearancePalette = PhoneUiDefinition(id: "appearance.palette", label: "paletteOwn")
    static let appearanceCancel = PhoneUiDefinition(id: "appearance.cancel", label: "cancel")
    static let appearanceApply = PhoneUiDefinition(id: "appearance.apply", label: "applyAppearance")
    static let appearanceLighting = PhoneUiDefinition(id: "appearance.lighting", label: "lightingRow")
    static let appearanceCycle = PhoneUiDefinition(id: "appearance.cycle", label: "appearanceCycle",
        choices: ["0", "15", "30"])
    static let appearanceSkyMotion = PhoneUiDefinition(id: "appearance.sky-motion", label: "skyMotion")
    static let appearanceCounterclockwise = PhoneUiDefinition(id: "appearance.counterclockwise", label: "counterclockwise")
    static let appearancePrayerGlow = PhoneUiDefinition(id: "appearance.prayer-glow", label: "prayerGlow")
    static let appearanceReduceMotion = PhoneUiDefinition(id: "appearance.reduce-motion", label: "reduceMotion", storageId: "display.reduce-motion")
    static let appearanceReset = PhoneUiDefinition(id: "appearance.reset", label: "homeReset")
    static let appearanceHome = PhoneUiDefinition(id: "appearance.home", label: "home")
    static let deviceHealth = PhoneUiDefinition(id: "device.health", label: "serviceHealth")
    static let deviceAbout = PhoneUiDefinition(id: "device.about", label: "aboutMiqat")
    static let aboutChangelog = PhoneUiDefinition(id: "about.changelog", label: "aboutChangelog")
    static let aboutCredits = PhoneUiDefinition(id: "about.credits", label: "aboutCredits")
    static let testsPrayer = PhoneUiDefinition(id: "tests.prayer", label: "testPrayer",
        choices: ["0", "2", "3", "4", "5"])
    static let testsAdhanShort = PhoneUiDefinition(id: "tests.adhan-short", label: "testAdhanShort")
    static let testsAdhanFull = PhoneUiDefinition(id: "tests.adhan-full", label: "testAdhanFull")
    static let testsSpoken = PhoneUiDefinition(id: "tests.spoken", label: "testSpoken")
    static let testsAnnouncement = PhoneUiDefinition(id: "tests.announcement", label: "testAnnouncement")
    static let testsBackground = PhoneUiDefinition(id: "tests.background", label: "testBackground")
    static let testsCancel = PhoneUiDefinition(id: "tests.cancel", label: "cancelTest")
    static let offsetsFajr = PhoneUiDefinition(id: "offsets.fajr", label: "prayerNames:0", storageId: "call.fajr.offset")
    static let offsetsSunrise = PhoneUiDefinition(id: "offsets.sunrise", label: "prayerNames:1", storageId: "prayer.sunrise-offset")
    static let offsetsDhuhr = PhoneUiDefinition(id: "offsets.dhuhr", label: "prayerNames:2", storageId: "call.dhuhr.offset")
    static let offsetsAsr = PhoneUiDefinition(id: "offsets.asr", label: "prayerNames:3", storageId: "call.asr.offset")
    static let offsetsMaghrib = PhoneUiDefinition(id: "offsets.maghrib", label: "prayerNames:4", storageId: "call.maghrib.offset")
    static let offsetsIsha = PhoneUiDefinition(id: "offsets.isha", label: "prayerNames:5", storageId: "call.isha.offset")
    static let offsetsReset = PhoneUiDefinition(id: "offsets.reset", label: "resetOffsets")
    static let prayerAdhanFajr = PhoneUiDefinition(id: "prayer.adhan-fajr", label: "prayerNames:0")
    static let prayerAdhanDhuhr = PhoneUiDefinition(id: "prayer.adhan-dhuhr", label: "prayerNames:2")
    static let prayerAdhanAsr = PhoneUiDefinition(id: "prayer.adhan-asr", label: "prayerNames:3")
    static let prayerAdhanMaghrib = PhoneUiDefinition(id: "prayer.adhan-maghrib", label: "prayerNames:4")
    static let prayerAdhanIsha = PhoneUiDefinition(id: "prayer.adhan-isha", label: "prayerNames:5")
    static let filesOpen = PhoneUiDefinition(id: "files.open", label: "settingsFiles")
    static let filesImport = PhoneUiDefinition(id: "files.import", label: "settingsImport")
    static let filesExport = PhoneUiDefinition(id: "files.export", label: "settingsExport")
    static let filesShare = PhoneUiDefinition(id: "files.share", label: "settingsShare")
    static let filesSelectAll = PhoneUiDefinition(id: "files.select-all", label: "settingsSelectAll")
    static let filesClear = PhoneUiDefinition(id: "files.clear", label: "settingsClear")
    static let filesCategory = PhoneUiDefinition(id: "files.category", label: "settingsCategory")
    static let filesOverwrite = PhoneUiDefinition(id: "files.overwrite", label: "settingsOverwrite")
}

enum SharedPhoneAppearanceRow: CaseIterable, Hashable {
    case appearancePresets
    case appearanceAdvanced
    case appearanceCancel
    case appearanceApply
}

enum SharedPhoneCustomizeRow: CaseIterable, Hashable {
    case appearanceTheme
    case appearanceBackground
    case appearancePalette
}
