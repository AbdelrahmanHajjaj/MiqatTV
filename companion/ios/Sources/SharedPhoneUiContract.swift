// Generated from the shared UI and phone profiles by tools/catalogs.mjs. Do not edit.
protocol SharedPhoneUiContract {
    static func bindPrayerLocation() -> PhoneChoiceBinding
    static func bindPrayerMethod() -> PhoneChoiceBinding
    static func bindPrayerAsr() -> PhoneChoiceBinding
    static func bindPrayerZone() -> PhoneChoiceBinding
    static func bindPrayerHijri() -> PhoneNumberBinding
    static func bindPrayerFacing() -> HiddenPhoneUiBinding<PhoneNumberBinding>
    static func bindPrayerToday() -> PhoneActionBinding
    static func bindPrayerOnline() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindRemindersEnabled() -> PhoneToggleBinding
    static func bindPrayerOffsets() -> PhoneActionBinding
    static func bindRemindersBefore() -> HiddenPhoneUiBinding<PhoneChoiceBinding>
    static func bindRemindersSpoken() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindRemindersAdhan() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindRemindersPauseMedia() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindRemindersAnnounce() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindRemindersVoice() -> PhoneChoiceBinding
    static func bindRemindersFajrVoice() -> PhoneChoiceBinding
    static func bindRemindersVolume() -> PhoneNumberBinding
    static func bindRemindersClose() -> HiddenPhoneUiBinding<PhoneChoiceBinding>
    static func bindRemindersPerPrayer() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindTestsOpen() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindRadioStation() -> PhoneChoiceBinding
    static func bindRadioPlayback() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindRadioPlay() -> PhoneActionBinding
    static func bindRadioStop() -> PhoneActionBinding
    static func bindRadioResume() -> HiddenPhoneUiBinding<PhoneToggleBinding>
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
    static func bindDisplayOpenClock() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindAppearanceCountdown() -> HiddenPhoneUiBinding<PhoneChoiceBinding>
    static func bindAppearancePosition() -> HiddenPhoneUiBinding<PhoneChoiceBinding>
    static func bindAppearancePrayers() -> HiddenPhoneUiBinding<PhoneChoiceBinding>
    static func bindAppearanceFavourites() -> HiddenPhoneUiBinding<PhoneChoiceBinding>
    static func bindAppearancePresets() -> PhoneChoiceBinding
    static func bindAppearanceAdvanced() -> PhoneActionBinding
    static func bindAppearanceTheme() -> PhoneChoiceBinding
    static func bindAppearanceBackground() -> PhoneChoiceBinding
    static func bindAppearanceApply() -> PhoneActionBinding
    static func bindAppearanceMihrabOpacity() -> HiddenPhoneUiBinding<PhoneNumberBinding>
    static func bindAppearanceLighting() -> HiddenPhoneUiBinding<PhoneNumberBinding>
    static func bindAppearanceCycle() -> HiddenPhoneUiBinding<PhoneChoiceBinding>
    static func bindAppearanceFocusLighting() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindAppearanceReduceMotion() -> PhoneToggleBinding
    static func bindAppearanceReset() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindAppearanceHome() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindNetworkSettings() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindDeviceSettings() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindDeviceHome() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindDeviceInputs() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindDeviceApps() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindDeviceScreensaver() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindDeviceRemote() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindDeviceHealth() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindDeviceRepair() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindDeviceAbout() -> PhoneActionBinding
    static func bindAboutCheckUpdates() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindAboutChangelog() -> PhoneActionBinding
    static func bindAboutCredits() -> PhoneActionBinding
    static func bindDeviceStartup() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindDeviceStartupShowInput() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindDeviceStartupInput() -> HiddenPhoneUiBinding<PhoneChoiceBinding>
    static func bindDeviceExitInput() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindTestsPrayer() -> HiddenPhoneUiBinding<PhoneChoiceBinding>
    static func bindTestsBanner() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindTestsCard() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindTestsAdhanShort() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindTestsAdhanFull() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindTestsSpoken() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindTestsAnnouncement() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindTestsBackground() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindTestsCancel() -> PhoneActionBinding
    static func bindOffsetsFajr() -> PhoneNumberBinding
    static func bindOffsetsSunrise() -> PhoneNumberBinding
    static func bindOffsetsDhuhr() -> PhoneNumberBinding
    static func bindOffsetsAsr() -> PhoneNumberBinding
    static func bindOffsetsMaghrib() -> PhoneNumberBinding
    static func bindOffsetsIsha() -> PhoneNumberBinding
    static func bindOffsetsReset() -> HiddenPhoneUiBinding<PhoneActionBinding>
    static func bindPrayerAdhanFajr() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindPrayerAdhanDhuhr() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindPrayerAdhanAsr() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindPrayerAdhanMaghrib() -> HiddenPhoneUiBinding<PhoneToggleBinding>
    static func bindPrayerAdhanIsha() -> HiddenPhoneUiBinding<PhoneToggleBinding>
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
}

extension SharedPhoneUiContract {
    static func bindPrayerFacing() -> HiddenPhoneUiBinding<PhoneNumberBinding> {
        HiddenPhoneUiBinding(id: "prayer.facing", state: "unimplemented",
                             reason: "The phone compass tracks the handset heading and needs no fixed TV room-bearing setup.")
    }
    static func bindPrayerOnline() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "prayer.online", state: "unimplemented",
                             reason: "Standalone phone prayer times are calculated locally. The TV reference comparison has no phone screen.")
    }
    static func bindRemindersBefore() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "reminders.before", state: "unimplemented",
                             reason: "The phone offers independent before-prayer minute controls for each prayer.")
    }
    static func bindRemindersSpoken() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "reminders.spoken", state: "unimplemented",
                             reason: "Phone alerts have no TV spoken reminder or fallback announcement clip.")
    }
    static func bindRemindersAdhan() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "reminders.adhan", state: "unimplemented",
                             reason: "The phone selects an alert type per prayer and applies weekday rules. It has no separate TV Adhan bell switch.")
    }
    static func bindRemindersPauseMedia() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "reminders.pause-media", state: "os-unsupported",
                             reason: "iOS audio sessions can interrupt other audio, while playback commands belong to the app playing the media.")
    }
    static func bindRemindersAnnounce() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "reminders.announce", state: "unimplemented",
                             reason: "Phone alerts have no TV spoken reminder or fallback announcement clip.")
    }
    static func bindRemindersClose() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "reminders.close", state: "unimplemented",
                             reason: "The phone Adhan screen closes with playback or on user action. It has no TV return-to-input timer.")
    }
    static func bindRemindersPerPrayer() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "reminders.per-prayer", state: "unimplemented",
                             reason: "The phone lists all prayer alert types directly in Settings. It has no separate TV Adhan switches shortcut.")
    }
    static func bindTestsOpen() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "tests.open", state: "unimplemented",
                             reason: "The phone renders its real scheduled alert tests directly in Settings. It has no separate TV preview menu.")
    }
    static func bindRadioPlayback() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "radio.playback", state: "unimplemented",
                             reason: "Phone radio has separate Play, Pause and Stop session actions.")
    }
    static func bindRadioResume() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "radio.resume", state: "unimplemented",
                             reason: "Phone radio waits for Play after Adhan.")
    }
    static func bindRadioScreenOff() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "radio.screen-off", state: "os-unsupported",
                             reason: "Phone radio can continue after the user locks the handset. Miqat cannot switch off its panel.")
    }
    static func bindDisplayHideSystemApps() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "display.hide-system-apps", state: "unimplemented",
                             reason: "This control applies to installed apps or favourite tiles in a TV launcher. The standalone phone app has no launcher grid.")
    }
    static func bindDisplayQuickLabels() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "display.quick-labels", state: "unimplemented",
                             reason: "This control applies to installed apps or favourite tiles in a TV launcher. The standalone phone app has no launcher grid.")
    }
    static func bindDisplayBarMode() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "display.bar-mode", state: "unimplemented",
                             reason: "The standalone phone does not host the TV prayer dock. Phone widgets and alerts provide glanceable times.")
    }
    static func bindDisplayBarPosition() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "display.bar-position", state: "unimplemented",
                             reason: "The standalone phone does not host the TV prayer dock. Phone widgets and alerts provide glanceable times.")
    }
    static func bindDisplayBarTimeout() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "display.bar-timeout", state: "unimplemented",
                             reason: "The standalone phone does not host the TV prayer dock. Phone widgets and alerts provide glanceable times.")
    }
    static func bindDisplayOpenBar() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "display.open-bar", state: "unimplemented",
                             reason: "The standalone phone does not host the TV prayer dock. Phone widgets and alerts provide glanceable times.")
    }
    static func bindDisplayOpenClock() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "display.open-clock", state: "unimplemented",
                             reason: "The standalone phone prayer page shows the time. It does not host a TV clock or screensaver.")
    }
    static func bindAppearanceCountdown() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "appearance.countdown", state: "unimplemented",
                             reason: "The standalone phone prayer page has no TV countdown layout picker.")
    }
    static func bindAppearancePosition() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "appearance.position", state: "unimplemented",
                             reason: "The phone prayer page uses a responsive portrait layout and has no TV edge-position editor.")
    }
    static func bindAppearancePrayers() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "appearance.prayers", state: "unimplemented",
                             reason: "Phone prayer presentation has its own grid and timetable, with no TV prayer-list mode editor.")
    }
    static func bindAppearanceFavourites() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "appearance.favourites", state: "unimplemented",
                             reason: "Miqat Phone does not host the TV launcher app grid or its favourite slots.")
    }
    static func bindAppearanceMihrabOpacity() -> HiddenPhoneUiBinding<PhoneNumberBinding> {
        HiddenPhoneUiBinding(id: "appearance.mihrab-opacity", state: "unimplemented",
                             reason: "The phone prayer page has no independent mihrab opacity editor.")
    }
    static func bindAppearanceLighting() -> HiddenPhoneUiBinding<PhoneNumberBinding> {
        HiddenPhoneUiBinding(id: "appearance.lighting", state: "unimplemented",
                             reason: "The phone appearance renderer has no adjustable ambient lighting.")
    }
    static func bindAppearanceCycle() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "appearance.cycle", state: "unimplemented",
                             reason: "Phone appearance supports saved selections and has no automatic appearance cycle.")
    }
    static func bindAppearanceFocusLighting() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "appearance.focus-lighting", state: "unimplemented",
                             reason: "The phone prayer page does not host TV app tiles with directional focus lighting.")
    }
    static func bindAppearanceReset() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "appearance.reset", state: "unimplemented",
                             reason: "Phone settings have no appearance-only reset action.")
    }
    static func bindAppearanceHome() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "appearance.home", state: "unimplemented",
                             reason: "The phone prayer page is available through its navigation, with no separate Home shortcut in Appearance.")
    }
    static func bindNetworkSettings() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "network.settings", state: "unimplemented",
                             reason: "The standalone phone does not open settings panels on a television.")
    }
    static func bindDeviceSettings() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "device.settings", state: "unimplemented",
                             reason: "The standalone phone does not open settings panels on a television.")
    }
    static func bindDeviceHome() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "device.home", state: "unimplemented",
                             reason: "The phone prayer app does not replace the phone Home launcher.")
    }
    static func bindDeviceInputs() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "device.inputs", state: "os-unsupported",
                             reason: "The phone app has no integrated TV tuner or HDMI inputs.")
    }
    static func bindDeviceApps() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "device.apps", state: "unimplemented",
                             reason: "This control applies to installed apps or favourite tiles in a TV launcher. The standalone phone app has no launcher grid.")
    }
    static func bindDeviceScreensaver() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "device.screensaver", state: "unimplemented",
                             reason: "The standalone phone prayer page shows the time. It does not host a TV clock or screensaver.")
    }
    static func bindDeviceRemote() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "device.remote", state: "unimplemented",
                             reason: "Global TV remote key mappings belong to the television. The standalone phone does not intercept TV keys.")
    }
    static func bindDeviceHealth() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "device.health", state: "unimplemented",
                             reason: "The phone does not run the TV accessibility or LG service. Phone alert status and permissions have their own controls.")
    }
    static func bindDeviceRepair() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "device.repair", state: "unimplemented",
                             reason: "The phone does not run the TV accessibility or LG service. Phone alert status and permissions have their own controls.")
    }
    static func bindAboutCheckUpdates() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "about.check-updates", state: "os-unsupported",
                             reason: "The iPhone app is updated through its Apple distribution channel.")
    }
    static func bindDeviceStartup() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "device.startup", state: "unimplemented",
                             reason: "Phone prayer scheduling has a separate OS lifecycle with no TV startup switch.")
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
    static func bindTestsPrayer() -> HiddenPhoneUiBinding<PhoneChoiceBinding> {
        HiddenPhoneUiBinding(id: "tests.prayer", state: "unimplemented",
                             reason: "Phone tests use the configured phone alert. They offer no independent test-prayer picker.")
    }
    static func bindTestsBanner() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "tests.banner", state: "unimplemented",
                             reason: "The phone test exercises native notification delivery. It does not render the TV banner or card.")
    }
    static func bindTestsCard() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "tests.card", state: "unimplemented",
                             reason: "The phone test exercises native notification delivery. It does not render the TV banner or card.")
    }
    static func bindTestsAdhanShort() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "tests.adhan-short", state: "unimplemented",
                             reason: "Phone tests exercise the saved Adhan configuration. They have no fixed short or forced full TV preview.")
    }
    static func bindTestsAdhanFull() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "tests.adhan-full", state: "unimplemented",
                             reason: "Phone tests exercise the saved Adhan configuration. They have no fixed short or forced full TV preview.")
    }
    static func bindTestsSpoken() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "tests.spoken", state: "unimplemented",
                             reason: "Phone alerts have no TV spoken reminder or fallback announcement clip to test.")
    }
    static func bindTestsAnnouncement() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "tests.announcement", state: "unimplemented",
                             reason: "Phone alerts have no TV spoken reminder or fallback announcement clip to test.")
    }
    static func bindTestsBackground() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "tests.background", state: "unimplemented",
                             reason: "The phone test schedules real OS delivery. It has no separate TV background-launch switch.")
    }
    static func bindOffsetsReset() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "offsets.reset", state: "unimplemented",
                             reason: "Phone adjustment steppers have no adjustment-only reset action.")
    }
    static func bindPrayerAdhanFajr() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "prayer.adhan-fajr", state: "unimplemented",
                             reason: "The phone selects an alert type per prayer and applies weekday rules. It has no separate TV Adhan bell switch.")
    }
    static func bindPrayerAdhanDhuhr() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "prayer.adhan-dhuhr", state: "unimplemented",
                             reason: "The phone selects an alert type per prayer and applies weekday rules. It has no separate TV Adhan bell switch.")
    }
    static func bindPrayerAdhanAsr() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "prayer.adhan-asr", state: "unimplemented",
                             reason: "The phone selects an alert type per prayer and applies weekday rules. It has no separate TV Adhan bell switch.")
    }
    static func bindPrayerAdhanMaghrib() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "prayer.adhan-maghrib", state: "unimplemented",
                             reason: "The phone selects an alert type per prayer and applies weekday rules. It has no separate TV Adhan bell switch.")
    }
    static func bindPrayerAdhanIsha() -> HiddenPhoneUiBinding<PhoneToggleBinding> {
        HiddenPhoneUiBinding(id: "prayer.adhan-isha", state: "unimplemented",
                             reason: "The phone selects an alert type per prayer and applies weekday rules. It has no separate TV Adhan bell switch.")
    }
    static func bindFavouritesAdd() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "favourites.add", state: "unimplemented",
                             reason: "This control applies to installed apps or favourite tiles in a TV launcher. The standalone phone app has no launcher grid.")
    }
    static func bindFavouritesRemove() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "favourites.remove", state: "unimplemented",
                             reason: "This control applies to installed apps or favourite tiles in a TV launcher. The standalone phone app has no launcher grid.")
    }
    static func bindFavouritesMoveEarlier() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "favourites.move-earlier", state: "unimplemented",
                             reason: "This control applies to installed apps or favourite tiles in a TV launcher. The standalone phone app has no launcher grid.")
    }
    static func bindFavouritesMoveLater() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "favourites.move-later", state: "unimplemented",
                             reason: "This control applies to installed apps or favourite tiles in a TV launcher. The standalone phone app has no launcher grid.")
    }
    static func bindFavouritesReplace() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "favourites.replace", state: "unimplemented",
                             reason: "This control applies to installed apps or favourite tiles in a TV launcher. The standalone phone app has no launcher grid.")
    }
    static func bindFavouritesCancel() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "favourites.cancel", state: "unimplemented",
                             reason: "This control applies to installed apps or favourite tiles in a TV launcher. The standalone phone app has no launcher grid.")
    }
    static func bindDeviceCompanion() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "device.companion", state: "unimplemented",
                             reason: "This action hosts the TV pairing screen. The phone manages paired TVs in its TV tab.")
    }
    static func bindPairingOpen() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "pairing.open", state: "unimplemented",
                             reason: "This action belongs to the television hosting the pairing and TV trust list. The phone has its own Scan, Connect and Forget TV actions.")
    }
    static func bindPairingCancel() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "pairing.cancel", state: "unimplemented",
                             reason: "This action belongs to the television hosting the pairing and TV trust list. The phone has its own Scan, Connect and Forget TV actions.")
    }
    static func bindPairingApprove() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "pairing.approve", state: "unimplemented",
                             reason: "This action belongs to the television hosting the pairing and TV trust list. The phone has its own Scan, Connect and Forget TV actions.")
    }
    static func bindPairingReject() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "pairing.reject", state: "unimplemented",
                             reason: "This action belongs to the television hosting the pairing and TV trust list. The phone has its own Scan, Connect and Forget TV actions.")
    }
    static func bindPairingRevoke() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "pairing.revoke", state: "unimplemented",
                             reason: "This action belongs to the television hosting the pairing and TV trust list. The phone has its own Scan, Connect and Forget TV actions.")
    }
    static func bindAdhanQuietInput() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "adhan.quiet-input", state: "os-unsupported",
                             reason: "The phone app has no integrated TV tuner or HDMI inputs.")
    }
    static func bindAppsUninstall() -> HiddenPhoneUiBinding<PhoneActionBinding> {
        HiddenPhoneUiBinding(id: "apps.uninstall", state: "unimplemented",
                             reason: "This control applies to installed apps or favourite tiles in a TV launcher. The standalone phone app has no launcher grid.")
    }
    static var offsets: [(prayer: Int, control: PhoneNumberBinding)] {
        [(0, bindOffsetsFajr()), (1, bindOffsetsSunrise()), (2, bindOffsetsDhuhr()), (3, bindOffsetsAsr()), (4, bindOffsetsMaghrib()), (5, bindOffsetsIsha())]
    }
}

enum SharedPhoneUiDefinition {
    static let prayerLocation = PhoneUiDefinition(id: "prayer.location", label: "location",
        choices: ["cairo", "giza", "alexandria", "mansoura", "tanta", "portsaid", "suez", "asyut", "luxor", "aswan", "makkah", "madinah", "riyadh", "jeddah", "dammam", "taif", "tabuk", "abha", "dubai", "abudhabi", "sharjah", "alain", "kuwait", "doha", "amman", "irbid", "zarqa", "aqaba", "jerusalem", "ramallah", "nablus", "hebron", "bethlehem", "jenin", "tulkarm", "qalqilya", "salfit", "tubas", "jericho", "gaza", "jabalia", "deiralbalah", "khanyunis", "rafah", "beirut", "tripoli", "sidon", "tyre", "baalbek", "damascus", "aleppo", "homs", "hama", "latakia", "deirezzor", "baghdad", "basra", "mosul", "erbil", "najaf", "karbala", "kirkuk", "sulaymaniyah", "manama", "muharraq", "muscat", "salalah", "sohar", "nizwa", "sanaa", "aden", "taiz", "hodeidah", "mukalla", "newyork", "chicago", "dallas", "houston", "losangeles", "toronto", "bangalore", "kozhikode", "mumbai", "delhi", "hyderabad", "chennai", "kolkata", "ahmedabad", "pune", "lucknow", "srinagar", "kochi", "malappuram", "bhopal", "patna", "karachi", "lahore", "islamabad", "rawalpindi", "peshawar", "dhaka", "chittagong", "colombo", "male", "jakarta", "surabaya", "bandung", "medan", "kualalumpur", "penang", "singapore", "brunei", "bangkok", "tokyo", "seoul", "istanbul", "ankara", "london", "birmingham", "manchester", "leamingtonspa", "paris", "berlin", "frankfurt", "amsterdam", "brussels", "vienna", "zurich", "rome", "madrid", "sarajevo", "nairobi", "lagos", "johannesburg", "sydney", "melbourne", "auckland"])
    static let prayerMethod = PhoneUiDefinition(id: "prayer.method", label: "method",
        choices: ["EGYPTIAN", "UMM_AL_QURA", "MUSLIM_WORLD_LEAGUE", "KARACHI", "DUBAI", "KUWAIT", "QATAR", "NORTH_AMERICA", "MOON_SIGHTING_COMMITTEE", "SINGAPORE", "FRANCE", "TURKEY", "RUSSIA", "JAKIM", "KEMENAG", "TUNISIA", "ALGERIA", "MOROCCO", "GULF"])
    static let prayerAsr = PhoneUiDefinition(id: "prayer.asr", label: "asrSchool",
        choices: ["shafi", "hanafi"])
    static let prayerZone = PhoneUiDefinition(id: "prayer.zone", label: "timeZone")
    static let prayerHijri = PhoneUiDefinition(id: "prayer.hijri", label: "hijriAdjust", storageId: "prayer.hijri-offset")
    static let prayerToday = PhoneUiDefinition(id: "prayer.today", label: "today")
    static let remindersEnabled = PhoneUiDefinition(id: "reminders.enabled", label: "scheduledAlerts")
    static let prayerOffsets = PhoneUiDefinition(id: "prayer.offsets", label: "prayerOffsets")
    static let remindersVoice = PhoneUiDefinition(id: "reminders.voice", label: "voiceRow")
    static let remindersFajrVoice = PhoneUiDefinition(id: "reminders.fajr-voice", label: "fajrVoiceRow",
        choices: ["almalki", "alarkani", "chebae_fajr", "alhamathani", "alzahrani", "deghreri", "alqatami", "khatba", "menshawy", "refaat", "abdulbasit", "nuyne", "makkah"])
    static let remindersVolume = PhoneUiDefinition(id: "reminders.volume", label: "appVolume")
    static let radioStation = PhoneUiDefinition(id: "radio.station", label: "stationRow",
        choices: ["cairo", "nablus", "shabab", "qatar", "qatar2", "jordan", "mishary_alafasi", "abdulbasit_abdulsamad", "mohammed_siddiq_alminshawi", "mahmoud_khalil_alhussary", "maher", "saad_alghamdi", "abdulrahman_alsudaes", "yasser_aldosari", "nasser_alqatami", "mohammad_rashad_alshareef"])
    static let radioPlay = PhoneUiDefinition(id: "radio.play", label: "radioPlay")
    static let radioStop = PhoneUiDefinition(id: "radio.stop", label: "radioStop")
    static let displayLanguage = PhoneUiDefinition(id: "display.language", label: "language",
        choices: ["system", "ar", "en"])
    static let displayDigits = PhoneUiDefinition(id: "display.digits", label: "digits",
        choices: ["auto", "western", "eastern"])
    static let displayClock = PhoneUiDefinition(id: "display.clock", label: "clockRow",
        choices: ["12", "24"])
    static let displaySize = PhoneUiDefinition(id: "display.size", label: "uiSize")
    static let appearancePresets = PhoneUiDefinition(id: "appearance.presets", label: "appearancePresets", storageId: "appearance.preset",
        choices: ["mihrab", "aurora", "ember", "forest", "midnight", "rose", "sand", "slate", "glass", "frost", "cinema", "carbon", "neon", "blueprint", "signal", "arcade", "dusk", "oasis", "brass", "mosaic"])
    static let appearanceAdvanced = PhoneUiDefinition(id: "appearance.advanced", label: "customizeAppearance")
    static let appearanceTheme = PhoneUiDefinition(id: "appearance.theme", label: "themeRow",
        choices: ["mihrab", "aurora", "ember", "forest", "midnight", "rose", "sand", "slate", "glass", "frost", "cinema", "carbon", "neon", "blueprint", "signal", "arcade", "dusk", "oasis", "brass", "mosaic"])
    static let appearanceBackground = PhoneUiDefinition(id: "appearance.background", label: "backgroundRow",
        choices: ["miqat_signature", "theme", "lattice", "plain", "panorama", "daylight", "mountains", "dunes", "halo", "night_sky", "arches", "eight_point_stars", "mashrabiya", "arabesque", "star_tiles", "rosettes", "octagon_lattice", "corner_medallions", "dusk_peaks", "golden_coast", "moon_lake", "aurora_sky", "tea_hills", "monsoon", "miqat_quiet"])
    static let appearanceApply = PhoneUiDefinition(id: "appearance.apply", label: "applyAppearance")
    static let appearanceReduceMotion = PhoneUiDefinition(id: "appearance.reduce-motion", label: "reduceMotion")
    static let deviceAbout = PhoneUiDefinition(id: "device.about", label: "aboutMiqat")
    static let aboutChangelog = PhoneUiDefinition(id: "about.changelog", label: "aboutChangelog")
    static let aboutCredits = PhoneUiDefinition(id: "about.credits", label: "aboutCredits")
    static let testsCancel = PhoneUiDefinition(id: "tests.cancel", label: "cancelTest")
    static let offsetsFajr = PhoneUiDefinition(id: "offsets.fajr", label: "prayerNames:0", storageId: "call.fajr.offset")
    static let offsetsSunrise = PhoneUiDefinition(id: "offsets.sunrise", label: "prayerNames:1", storageId: "prayer.sunrise-offset")
    static let offsetsDhuhr = PhoneUiDefinition(id: "offsets.dhuhr", label: "prayerNames:2", storageId: "call.dhuhr.offset")
    static let offsetsAsr = PhoneUiDefinition(id: "offsets.asr", label: "prayerNames:3", storageId: "call.asr.offset")
    static let offsetsMaghrib = PhoneUiDefinition(id: "offsets.maghrib", label: "prayerNames:4", storageId: "call.maghrib.offset")
    static let offsetsIsha = PhoneUiDefinition(id: "offsets.isha", label: "prayerNames:5", storageId: "call.isha.offset")
}

enum SharedPhoneAppearanceRow: CaseIterable, Hashable {
    case appearancePresets
    case appearanceAdvanced
    case appearanceApply
}

enum SharedPhoneCustomizeRow: CaseIterable, Hashable {
    case appearanceTheme
    case appearanceBackground
}
