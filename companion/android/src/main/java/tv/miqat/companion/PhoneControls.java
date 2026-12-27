package tv.miqat.companion;

import tv.miqat.ui.AndroidUiBinding;
import tv.miqat.ui.AndroidUiBinding.*;
import tv.miqat.ui.SharedUiBindings;

final class PhoneControls implements SharedUiBindings {
    static final PhoneControls INSTANCE = new PhoneControls();

    private PhoneControls() {}

    static String id(String id, Widget widget) {
        return INSTANCE.binding(id).require(widget).getId();
    }

    @Override public AndroidUiBinding bindFilesOpen(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindFilesImport(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindFilesExport(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindFilesShare(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindFilesSelectAll(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindFilesClear(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindFilesCategory(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindFilesOverwrite(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindPrayerLocation(Choice control) { return control.list(); }
    @Override public AndroidUiBinding bindPrayerMethod(Choice control) { return control.list(); }
    @Override public AndroidUiBinding bindPrayerAsr(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindPrayerZone(Choice control) { return control.list(); }
    @Override public AndroidUiBinding bindPrayerHijri(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindPrayerToday(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindPrayerOnline(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindRemindersEnabled(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindRemindersBefore(Choice control) { return control.list(); }
    @Override public AndroidUiBinding bindRemindersSpoken(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindRemindersAdhan(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindRemindersAnnounce(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindRemindersPerPrayer(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindPrayerAdhanFajr(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindPrayerAdhanDhuhr(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindPrayerAdhanAsr(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindPrayerAdhanMaghrib(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindPrayerAdhanIsha(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindPrayerOffsets(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindRemindersPauseMedia(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindRemindersVoice(Choice control) { return control.list(); }
    @Override public AndroidUiBinding bindRemindersFajrVoice(Choice control) { return control.list(); }
    @Override public AndroidUiBinding bindRemindersVolume(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindRemindersAdhanCircle(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindRemindersClose(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindRadioStation(Choice control) { return control.list(); }
    @Override public AndroidUiBinding bindRadioPlay(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindRadioStop(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindRadioResume(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindDisplayLanguage(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindDisplayDigits(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindDisplayClock(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindDisplaySize(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindDisplayOpenClock(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindAppearanceMode(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindAppearancePresets(Choice control) { return control.carousel(); }
    @Override public AndroidUiBinding bindAppearanceAdvanced(Action control) { return control.disclosure(); }
    @Override public AndroidUiBinding bindAppearanceTheme(Choice control) { return control.carousel(); }
    @Override public AndroidUiBinding bindAppearanceBackground(Choice control) { return control.carousel(); }
    @Override public AndroidUiBinding bindAppearancePalette(Action control) { return control.disclosure(); }
    @Override public AndroidUiBinding bindAppearanceCancel(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindAppearanceApply(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindAppearanceCountdown(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindAppearancePrayers(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindAppearanceReset(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindAppearanceLighting(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindAppearanceCycle(Choice control) { return control.segments(); }
    @Override public AndroidUiBinding bindAppearanceSkyMotion(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindAppearanceCounterclockwise(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindAppearancePrayerGlow(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindAppearanceReduceMotion(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindAppearanceHome(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindDeviceAbout(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindDeviceHealth(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindAboutCheckUpdates(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindAboutAutoUpdates(Toggle control) { return control.switchRow(); }
    @Override public AndroidUiBinding bindAboutChangelog(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindAboutCredits(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindTestsCancel(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindTestsOpen(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindTestsPrayer(Choice control) { return control.list(); }
    @Override public AndroidUiBinding bindTestsAdhanShort(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindTestsAdhanFull(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindTestsSpoken(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindTestsAnnouncement(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindTestsBackground(Action control) { return control.button(); }
    @Override public AndroidUiBinding bindOffsetsFajr(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindOffsetsSunrise(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindOffsetsDhuhr(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindOffsetsAsr(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindOffsetsMaghrib(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindOffsetsIsha(NumberControl control) { return control.stepper(); }
    @Override public AndroidUiBinding bindOffsetsReset(Action control) { return control.button(); }
}
