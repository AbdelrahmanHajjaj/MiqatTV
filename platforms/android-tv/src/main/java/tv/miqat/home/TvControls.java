package tv.miqat.home;

import tv.miqat.ui.AndroidUiBinding;
import tv.miqat.ui.AndroidUiBinding.*;
import tv.miqat.ui.DeclaredUiGaps;

final class TvControls extends DeclaredUiGaps {
    static final TvControls INSTANCE = new TvControls();

    private TvControls() {}

    @Override public AndroidUiBinding bindPrayerLocation(Choice control) { return control.list(); }
    @Override public AndroidUiBinding bindPrayerMethod(Choice control) { return control.list(); }
    @Override public AndroidUiBinding bindPrayerAsr(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindPrayerZone(Choice control) { return control.list(); }
    @Override public AndroidUiBinding bindPrayerHijri(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindPrayerFacing(NumberControl control) { return control.compass(); }
    @Override public AndroidUiBinding bindPrayerToday(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindPrayerOnline(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindPrayerOffsets(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindRemindersEnabled(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindRemindersBefore(Choice control) { return control.list(); }
    @Override public AndroidUiBinding bindRemindersLargeCard(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindRemindersSpoken(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindRemindersAdhan(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindRemindersPauseMedia(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindRemindersAnnounce(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindRemindersVoice(Choice control) { return control.list(); }
    @Override public AndroidUiBinding bindRemindersFajrVoice(Choice control) { return control.list(); }
    @Override public AndroidUiBinding bindRemindersVolume(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindRemindersScreen(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindRemindersClose(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindRemindersAdhanCircle(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindRemindersAdhanBackground(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindRemindersPerPrayer(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindTestsOpen(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindTestsPrayer(Choice control) { return control.list(); }
    @Override public AndroidUiBinding bindTestsBanner(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindTestsCard(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindTestsAdhanShort(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindTestsAdhanFull(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindTestsSpoken(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindTestsAnnouncement(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindTestsBackground(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindTestsCancel(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindRadioStation(Choice control) { return control.list(); }
    @Override public AndroidUiBinding bindRadioPlayback(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindRadioPlay(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindRadioStop(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindRadioResume(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindRadioScreenOff(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindDisplayLanguage(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindDisplayDigits(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindDisplayClock(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindDisplaySize(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindDisplayHideSystemApps(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindDisplayQuickLabels(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindDisplayBarMode(Choice control) { return control.list(); }
    @Override public AndroidUiBinding bindDisplayBarPosition(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindDisplayBarTimeout(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindDisplayOpenBar(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindDisplayOpenClock(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindAppearanceCountdown(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindAppearancePosition(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindAppearancePrayers(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindAppearanceFavourites(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindAppearanceMode(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindAppearancePresets(Choice control) { return control.carousel(); }
    @Override public AndroidUiBinding bindAppearanceAdvanced(Action control) { return control.disclosure(); }
    @Override public AndroidUiBinding bindAppearanceTheme(Choice control) { return control.carousel(); }
    @Override public AndroidUiBinding bindAppearanceBackground(Choice control) { return control.carousel(); }
    @Override public AndroidUiBinding bindAppearancePalette(Action control) { return control.disclosure(); }
    @Override public AndroidUiBinding bindAppearanceCancel(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindAppearanceApply(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindAppearanceMihrabOpacity(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindAppearanceLighting(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindAppearanceCycle(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindAppearanceFocusLighting(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindAppearanceSkyMotion(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindAppearanceCounterclockwise(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindAppearancePrayerGlow(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindAppearanceReduceMotion(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindAppearanceReset(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindAppearanceHome(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindNetworkSettings(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindDeviceSettings(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindDeviceHome(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindDeviceInputs(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindDeviceApps(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindDeviceScreensaver(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindDeviceRemote(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindDeviceHealth(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindDeviceRepair(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindDeviceAbout(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindAboutCheckUpdates(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindAboutAutoUpdates(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindAboutChangelog(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindAboutCredits(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindOffsetsFajr(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindOffsetsSunrise(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindOffsetsDhuhr(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindOffsetsAsr(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindOffsetsMaghrib(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindOffsetsIsha(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindOffsetsReset(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindPrayerAdhanFajr(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindPrayerAdhanDhuhr(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindPrayerAdhanAsr(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindPrayerAdhanMaghrib(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindPrayerAdhanIsha(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindFavouritesAdd(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindFavouritesRemove(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindFavouritesMoveEarlier(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindFavouritesMoveLater(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindFavouritesReplace(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindFavouritesCancel(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindDeviceCompanion(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindPairingOpen(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindPairingCancel(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindPairingApprove(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindPairingReject(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindPairingRevoke(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindAppsUninstall(Action control) { return control.button(); }
}
