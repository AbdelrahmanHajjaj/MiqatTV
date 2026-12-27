package tv.miqat.companion;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.util.Log;
import android.view.*;
import android.widget.*;

import org.json.*;

import tv.miqat.companion.about.AboutMiqat;
import tv.miqat.companion.about.AboutUpdates;
import tv.miqat.companion.about.AboutText;
import tv.miqat.companion.about.ReleaseNotes;
import tv.miqat.companion.about.UpdateJob;
import tv.miqat.companion.core.CompanionContract;
import tv.miqat.companion.core.SettingSpec;
import tv.miqat.ui.AndroidUiBinding.Widget;

import java.util.*;

/** Independent phone screens; TV settings never enter this controller. */
final class PhoneUi {
    private static final String TAG = "MiqatPhoneUi";
    private android.app.AlertDialog updateDialog;
    final MainActivity a;
    PhoneData data;
    PhoneStore settings;
    PhoneStore displayedAppearance;
    final PhoneLocationUi locationUi;
    AlertDialog choiceDialog;
    final PhoneHome home;
    final PhoneCalendar calendar;
    String pending = "", draft = "";
    final PhoneSound sound;
    final PhoneAppearance appearance;
    final PhoneSettingsFiles files;
    final PhoneOnlinePrayerUi onlinePrayer;
    private final ArrayList<Bundle> history = new ArrayList<>();

    PhoneUi(MainActivity a) {
        this.a = a;
        home = new PhoneHome(a, this);
        calendar = new PhoneCalendar(a, this);
        locationUi = new PhoneLocationUi(a, this);
        appearance = new PhoneAppearance(a);
        files = new PhoneSettingsFiles(this);
        sound = new PhoneSound(a, this);
        onlinePrayer = new PhoneOnlinePrayerUi(this);
    }

    @SuppressWarnings("deprecation")
    void restore(Bundle b) {
        appearance.restore(b);
        calendar.restore(b);
        files.restore(b);
        locationUi.background.restore(b);
        ArrayList<Bundle> saved = b.getParcelableArrayList("phone-history");
        if (saved != null)
            for (Bundle place : saved)
                if (history.size() < 32
                        && place != null
                        && CompanionContract.INSTANCE
                                .getScreens()
                                .contains(place.getString("page", ""))) history.add(place);

        sound.audioImport = b.getString("phone-audio-import", "");
        locationUi.advancedLocation = b.getBoolean("phone-location-advanced");
        pending = b.getString("phone-pending", "");
        draft = b.getString("phone-draft", "");
        locationUi.latitude = b.getString("phone-lat", "");
        locationUi.longitude = b.getString("phone-lng", "");
        locationUi.selectedCountry = b.getString("phone-country", "");
        locationUi.locationPermissionPending = b.getBoolean("phone-location-permission-pending");
    }

    void save(Bundle b) {
        appearance.save(b);
        calendar.save(b);
        files.save(b);
        locationUi.background.save(b);
        b.putParcelableArrayList("phone-history", new ArrayList<>(history));
        b.putString("phone-audio-import", sound.audioImport);
        b.putBoolean("phone-location-advanced", locationUi.advancedLocation);
        b.putString("phone-pending", pending);
        b.putString("phone-draft", draft);
        b.putString("phone-lat", locationUi.latitude);
        b.putString("phone-lng", locationUi.longitude);
        b.putString("phone-country", locationUi.selectedCountry);
        b.putBoolean("phone-location-permission-pending",locationUi.locationPermissionPending);
    }

    void stop() {
        onlinePrayer.clear();
        home.stop();
        locationUi.cancelLocation();
        if (choiceDialog != null) choiceDialog.dismiss();
    }

    void palette() {
        try {
            data = PhoneData.get(a);
            settings = PhoneStore.read(a);
            displayedAppearance = a.page.equals("prayers")
                    ? home.displayedAppearance(settings, System.currentTimeMillis()) : appearance.shown(settings);
            a.setVolumeControlStream(PhonePlayback.attributes(settings).getVolumeControlStream());
            a.setPalette(a.page.equals("onboarding") && (a.onboarding == null || !a.onboarding.style())
                    ? settings.colors("mihrab") : displayedAppearance.colors());
            a.look(settings.light);
        } catch (Exception invalid) {
            Log.w(TAG, "Settings unavailable", invalid);
            settings = null;
        }
    }

    void render() {
        if (settings == null) {
            a.body.addView(a.views.text(a.t("phone_settings_failed"), 16, a.ink));
            reset(a.body);
            return;
        }
        try {
            startPage();
            if (a.page.equals("prayers")) home.render(System.currentTimeMillis());
            else if (a.page.equals("calendar")) calendar.render();
            else preferences();
            endGroup();
        } catch (Exception invalid) {
            Log.e(TAG, "Settings unavailable", invalid);
            endGroup();
            a.body.addView(a.views.text(a.t("phone_settings_failed"), 16, a.ink));
            reset(a.body);
        }
        home.start();
    }

    private LinearLayout page;

    void startPage() {
        page = a.body;
    }

    /** Starts a titled card. Rows go into it until the next group or {@link #endGroup()}. */
    void group(String title) {
        endGroup();
        a.body.addView(a.views.groupTitle(title));
        a.body = a.views.navigationGroup(a.body);
    }

    void endGroup() {
        a.body = page;
    }

    /** A row that lines up with its card, or with the page when it stands alone. */
    LinearLayout block() {
        LinearLayout row = a.views.column();
        int side = a.views.dp(grouped() ? 14 : 4);
        int edge = a.views.dp(grouped() ? 6 : 2);
        row.setPadding(side, edge, side, edge);
        a.body.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    private boolean grouped() {
        return "navigation.group".equals(a.body.getTag());
    }

    /** Explains the control above it. */
    private void hint(String key) {
        LinearLayout row = (LinearLayout) a.body.getChildAt(a.body.getChildCount() - 1);
        TextView hint = a.views.text(a.t(key), 12, a.muted);
        hint.setPadding(0, 0, 0, a.views.dp(8));
        row.addView(hint);
    }

    String digits(String value) {
        String mode = settings.value("display.digits");
        boolean eastern = mode.equals("eastern") || mode.equals("auto") && a.ar;
        return tv.miqat.core.DisplayText.INSTANCE.digits(value, eastern);
    }

    Locale locale() {
        return Locale.forLanguageTag(a.ar ? "ar" : "en");
    }

    String time(double stamp) {
        return PhoneTime.at(a, settings, stamp, a.ar);
    }

    String location() throws JSONException {
        return settings.locationLabel(locale(), a.ar);
    }

    void resetNavigation() {
        files.clear();
        onlinePrayer.clear();
        calendar.reset();
        pending = "";
        history.clear();
        locationUi.cancelLocation();
    }

    void open(String section) {
        if (a.page.equals("phone-settings") && a.section.equals(section)) return;
        onlinePrayer.clear();
        PhonePlayback.stopPreview(a);
        int existing = -1;
        for (int i = 0; i < history.size(); i++)
            if (history.get(i).getString("page", "").equals("phone-settings")
                    && history.get(i).getString("section", "").equals(section)) existing = i;
        if (existing >= 0) history.subList(existing, history.size()).clear();
        else {
            Bundle place = new Bundle();
            place.putString("page", a.page);
            place.putString("section", a.section);
            if (section.equals("clock")) {
                place.putInt("clockScroll", a.scroll.getScrollY());
                place.putBoolean("clockFocus", a.getCurrentFocus() == a.body.findViewWithTag("phone.display.open-clock"));
            }
            history.add(place);
        }
        if (!section.equals("calculation")) locationUi.cancelLocation();
        pending = "";
        a.section = section;
        a.page = "phone-settings";
        a.render();
    }

    boolean back() {
        if (a.section.equals("settings_files") && files.back()) return true;
        onlinePrayer.clear();
        pending = "";
        if (history.isEmpty()) return false;
        Bundle place = history.remove(history.size() - 1);
        boolean fromClock = a.section.equals("clock");
        locationUi.cancelLocation();
        a.page = place.getString("page", "prayers");
        a.section = place.getString("section", "");
        if (fromClock) a.render(place.getInt("clockScroll"), place.getBoolean("clockFocus"));
        else a.render();
        return true;
    }

    void preferences() throws Exception {
        if (a.section.isEmpty()) {
            group(a.t("phone_settings_prayer"));
            LinearLayout prayer = a.body;
            settingsRow(prayer, "bell", "audio", a.t(settings.enabled ? "on" : "off"));
            settingsRow(prayer, "pin", "calculation", location());
            settingsRow(prayer, "moon", "fasting", a.t(PhoneFasting.preferences(settings).getEnabled() ? "on" : "off"));

            group(a.t("phone_settings_app"));
            LinearLayout app = a.body;
            settingsRow(app, "image", "appearance", value("appearance.theme", settings.value("appearance.theme")));
            settingsRow(app, "sun", "display", "");
            a.views
                    .navigationRow(
                            app, "widgets", a.t("phone_widgets"), "", () -> a.widgetUi.open())
                    .setTag("phone.section.widgets");
            String filesId = PhoneControls.id("files.open", Widget.BUTTON);
            a.views.navigationRow(app, "folder", a.t(data.actionLabel(filesId)), "", () -> open("settings_files"))
                    .setTag(filesId);

            group(a.t("phone_settings_support"));
            LinearLayout support = a.body;
            a.views.navigationRow(support, "health", a.t("phone_device_health"),
                    a.t(PhoneAlarms.status(a, settings)), () -> open("health"))
                    .setTag(PhoneControls.id("device.health", Widget.BUTTON));
            a.views.navigationRow(
                    support, "refresh", a.t("setup_again"), "", () -> a.onboarding.open());
            a.views.navigationRow(support, "book", a.t(data.actionLabel(PhoneControls.id("device.about", Widget.BUTTON))), "",
                    () -> open("about")).setTag("phone.section.about");
            endGroup();
            reset(a.body);
            return;
        }
        if (a.section.equals("settings_files")) {
            files.render();
            return;
        }
        if (a.section.startsWith("days:") || a.section.startsWith("day:")) {
            new PhoneDayOverrides(a, this).render(a.section.split(":")[1]);
            return;
        }
        if (Arrays.asList(PhoneStore.PRAYERS).contains(a.section) && !a.section.equals("sunrise")) {
            prayerEditor();
            return;
        }
        if (a.section.equals("legacy-quiet")) {
            a.body.addView(a.views.text(a.t("phone_legacy_quiet_body"), 14, a.muted));
            group(a.t("phone_legacy_quiet"));
            for (JSONObject c : data.controls.values())
                if (c.getString("id").startsWith("quiet.")) control(c);
            return;
        }
        if (a.section.equals("default-audio")) {
            group(a.t("phone_adhan_sound"));
            for (String id :
                    new String[] {
                        "reminders.voice", "reminders.volume", "reminders.length-percent"
                    }) control(data.controls.get(id));
            return;
        }
        if (a.section.equals("health")) {
            health();
            return;
        }
        if (a.section.equals("about")) {
            about();
            return;
        }
        if (a.section.equals(PhoneOnlinePrayerUi.SECTION)) {
            onlinePrayer.render();
            return;
        }
        if (a.section.equals("audio")) {
            audio();
            return;
        }
        if (a.section.equals("tests")) {
            group(a.t(data.actionLabel("tests.open")));
            PhoneTestUi.render(a, a.body, true);
            return;
        }
        if (a.section.equals("fasting")) {
            fasting();
            return;
        }
        if (a.section.equals("offsets")) {
            Map<String, String> reset = new LinkedHashMap<>();
            group(a.t("phone_offsets"));
            for (int i = 0; i < PhoneStore.PRAYERS.length; i++) {
                String id = i == 1 ? "prayer.sunrise-offset" : "call." + PhoneStore.PRAYERS[i] + ".offset";
                control(data.controls.get(id), data.prayerName(i, a.ar));
                if (data.controls.containsKey(id)) reset.put(id, "0");
            }
            endGroup();
            String id = PhoneControls.id("offsets.reset", Widget.BUTTON);
            a.views.button(a.body, a.t(data.actionLabel(id)), () -> save(reset, false)).setTag("phone." + id);
            return;
        }
        if (a.section.equals("adhan-prayers")) {
            a.body.addView(a.views.text(a.t("phone_full_adhan_help"), 14, a.muted));
            group(a.t("perPrayerAdhan"));
        }
        if (a.section.equals("calculation")) {
            group(a.t("phone_location_title"));
            locationUi.locationEditor();
            locationUi.advancedRow();
            group(a.t("phone_calculation_title"));
        }
        if (a.section.equals("clock")) {
            home.renderClock(System.currentTimeMillis());
            return;
        }
        if (a.section.equals("appearance")) {
            control(data.controls.get("appearance.mode"));
            appearance.editor(a.body);
            appearance.layout();
        }
        if (a.section.equals("display")) {
            group(a.t("phone_display_language"));
            a.languageChoices(block());
        }
        org.json.JSONArray rows = data.source.getJSONObject("contract").getJSONObject("settingsRows").optJSONArray(a.section);
        if (rows != null)
            for (int i = 0; i < rows.length(); i++) control(data.controls.get(rows.getString(i)));
        if (a.section.equals("display")) {
            endGroup();
            String clock = PhoneControls.id("display.open-clock", Widget.BUTTON);
            a.views.navigationRow(a.body, "clock", a.t(data.actionLabel(clock)), "", () -> open("clock"))
                    .setTag("phone." + clock);
        }
        if (a.section.equals("calculation")) {
            locationUi.confirmLocation();
            String comparisonId = PhoneControls.id("prayer.online", Widget.BUTTON);
            View compare = a.views.navigationRow(a.body, "clock", a.t(data.actionLabel(comparisonId)), "",
                    () -> open(PhoneOnlinePrayerUi.SECTION));
            compare.setTag("phone." + comparisonId);
            compare.setTag(R.id.companion_action, comparisonId);
        }
    }

    private void settingsRow(LinearLayout group, String icon, String section, String summary) {
        String label = section.equals("offsets") ? data.actionLabel(PhoneControls.id("prayer.offsets", Widget.BUTTON)) : sectionLabel(section);
        a.views.navigationRow(group, icon, a.t(label), summary, () -> open(section))
                .setTag("phone.section." + section);
    }

    static String sectionLabel(String section) {
        return section.equals("appearance") ? "appearance_title"
                : section.equals("display") ? "phone_display_language" : "phone_" + section;
    }

    private void about() throws Exception {
        TextView version = a.views.text(a.t("aboutVersion") + " \u2066" + AboutMiqat.version(a) + "\u2069", 18, a.ink);
        version.setTag("phone.about.version");
        LinearLayout release = a.views.card(a.body);
        version.setTypeface(a.regular, android.graphics.Typeface.BOLD);
        release.addView(version);
        release.addView(a.views.text(a.t("aboutDeveloper"), 16, a.ink));
        release.addView(a.views.text(a.t("aboutSadaqah"), 14, a.muted));
        if (AboutUpdates.available(a)) {
            AboutUpdates.Labels labels = updateLabels();
            a.views.button(a.body, labels.title(),
                    () -> updateDialog = AboutUpdates.show(a, a.views.dialog(), a.ar, labels))
                    .setTag("phone.about.check-updates");
            control(data.controls.get("about.auto-updates"));
        }
        String changelog = a.t(data.actionLabel(PhoneControls.id("about.changelog", Widget.BUTTON)));
        a.views.button(a.body, changelog, () -> updateDialog = ReleaseNotes.show(
                a.views.dialog(), a.ar, changelog, AboutText.changelog(a, a.ar), a.t("back")))
                .setTag("phone.about.changelog");
        String credits = a.t(data.actionLabel(PhoneControls.id("about.credits", Widget.BUTTON)));
        a.views.button(a.body, credits, () -> updateDialog = ReleaseNotes.show(
                a.views.dialog(), a.ar, credits, AboutText.credits(a, a.ar), a.t("back")))
                .setTag("phone.about.credits");
        a.views.button(a.body, a.t(data.actionLabel("about.github")),
                () -> openAboutLink(AboutMiqat.FEEDBACK_URL)).setTag("phone.about.github");
        Button email = a.views.button(a.body, a.t(data.actionLabel("about.email")), () -> {});
        email.setEnabled(false);
        email.setTag("phone.about.email");
    }

    private AboutUpdates.Labels updateLabels() {
        return new AboutUpdates.Labels(a.t(data.actionLabel(PhoneControls.id("about.check-updates", Widget.BUTTON))),
                a.t("aboutCheckingUpdates"), a.t("aboutNoUpdate"), a.t("aboutNewUpdate"),
                a.t("aboutUpdateFailed"), a.t("aboutInstallUpdate"), a.t("aboutDownloadingUpdate"), a.t("aboutVerifyingUpdate"),
                a.t("aboutInstallUpdateFailed"), a.t("back"));
    }

    void showReleaseNotesAfterUpdate() {
        if (updateDialog != null && updateDialog.isShowing()) return;
        updateDialog = ReleaseNotes.showAfterUpdate(a.views.dialog(), a.ar, a.t(data.actionLabel(PhoneControls.id("about.changelog", Widget.BUTTON))), a.t("back"));
    }

    void checkForUpdates() {
        if (data == null) return;
        AboutUpdates.Labels labels = updateLabels();
        if (!UpdateJob.reconcileDaily(a, labels)) Log.w(TAG, "Could not schedule daily updates");
    }

    boolean showUpdateResultOnFocus() {
        return (updateDialog == null || !updateDialog.isShowing()) && tv.miqat.companion.about.UpdateVisits.takeFocus(a)
                && AboutUpdates.onVisit(a, a.views.dialog(), a.ar, updateLabels()) != null;
    }

    private void openAboutLink(String url) {
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException missing) {
            Log.w(TAG, "Browser unavailable", missing);
            a.notice("aboutBrowserUnavailable");
        }
    }

    private void fasting() throws Exception {
        group(a.t("phone_reminders"));
        control(data.controls.get("fasting.eve"));
        if (settings.value("fasting.eve").equals("true"))
            control(data.controls.get("fasting.eve-time"));
        control(data.controls.get("fasting.suhoor"));
        if (settings.value("fasting.suhoor").equals("true"))
            control(data.controls.get("fasting.suhoor-minutes"));
        control(data.controls.get("fasting.iftar"));
        group(a.t("phone_fasting_days"));
        for (String id : new String[] {"ramadan", "ashura", "arafah", "white-days", "monday-thursday"})
            control(data.controls.get("fasting." + id));
        endGroup();
        if (!PhoneFasting.preferences(settings).getEnabled()) return;
        if (!settings.locationReady)
            a.views.button(a.body, a.t("phone_location_needed"), () -> open("calculation"));
        if (!PhoneAlarms.notifications(a))
            a.views.button(a.body, a.t("phone_permission_notifications"), this::requestNotifications);
        else if (!PhoneAlarms.channel(a, PhoneAlarms.FASTING))
            a.views.button(a.body, a.t("phone_channel_settings"), () -> system(
                    new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, a.getPackageName())
                            .putExtra(Settings.EXTRA_CHANNEL_ID, PhoneAlarms.FASTING)));
        if (!PhoneAlarms.exact(a))
            a.views.button(a.body, a.t("phone_permission_exact"), this::requestExact);
    }

    private void prayerRows() throws Exception {
        group(a.t("phone_prayer_settings"));
        for (int i = 0; i < 6; i++)
            if (i != 1) {
                final String id = PhoneStore.PRAYERS[i];
                String mode = settings.value("call." + id + ".mode");
                String summary =
                        value("call." + id + ".mode", mode.equals("vibration") ? "silent" : mode)
                                + " · "
                                + value(
                                        "call." + id + ".weekdays",
                                        settings.value("call." + id + ".weekdays"))
                                + (settings.vibrate(i) ? " · " + a.t("phone_vibrate") : "");
                a.views
                        .navigationRow(
                                a.body,
                                id,
                                data.prayerName(i, a.ar),
                                settings.prayerEnabled(i) ? summary : a.t("off"),
                                () -> open(id))
                        .setTag("phone.prayer-settings." + id);
            }
    }

    private void audio() throws Exception {
        prayerRows();

        group(a.t("phone_adhan_sound"));
        a.views.navigationRow(
                a.body, "speaker", a.t("phone_default_audio_title"), value("reminders.voice", settings.value("reminders.voice")),
                () -> open("default-audio"));
        control(data.controls.get("reminders.adhan"));
        hint("phone_full_adhan_help");
        String perPrayer = PhoneControls.id("reminders.per-prayer", Widget.BUTTON);
        a.views.navigationRow(a.body, "mihrab", a.t(data.actionLabel(perPrayer)), "", () -> open("adhan-prayers"))
                .setTag("phone." + perPrayer);
        control(data.controls.get("reminders.alarm-mode"));
        hint("phone_alarm_sound_hint");
        control(data.controls.get("reminders.pause-media"));

        group(a.t("phone_reminders"));
        control(data.controls.get("reminders.before"));
        control(data.controls.get("reminders.spoken"));
        hint("phone_spoken_help");
        control(data.controls.get("reminders.announce"));
        hint("phone_announce_help");

        group(a.t("phone_adhan_screen"));
        control(data.controls.get("reminders.full-screen"));
        if (settings.value("reminders.full-screen").equals("true")
                && !PhoneAlarms.fullScreenAllowed(a))
            a.views.navigationRow(
                    a.body,
                    "lock",
                    a.t("phone_full_screen_access"),
                    "",
                    () ->
                            system(
                                    new Intent(
                                            Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                            android.net.Uri.parse(
                                                    "package:" + a.getPackageName()))));
        control(data.controls.get("reminders.volume-keys"));
        String frame = PhoneControls.id("reminders.adhan-circle", Widget.SWITCH);
        android.content.SharedPreferences player = a.getSharedPreferences("adhan-player", android.content.Context.MODE_PRIVATE);
        LinearLayout frameRow = block();
        frameRow.setTag("phone." + frame);
        a.views.toggle(frameRow, a.t(data.actionLabel(frame)), player.getBoolean("circle", false),
                on -> player.edit().putBoolean("circle", on).apply()).setTag("phone." + frame + ".edit");
        control(data.controls.get("reminders.close"));

        group(a.t("phone_alerts_check"));
        settingsRow(a.body, "clock", "offsets", "");
        a.views.navigationRow(a.body, "health", a.t("phone_device_health"),
                a.t(PhoneAlarms.status(a, settings)), () -> open("health"))
                .setTag("phone.section.health");
        PhoneTestUi.render(a, a.body, false);
        String tests = PhoneControls.id("tests.open", Widget.BUTTON);
        a.views.navigationRow(a.body, "play", a.t(data.actionLabel(tests)), "", () -> open("tests"))
                .setTag(tests);
        if (settings.value("quiet.enabled").equals("true"))
            a.views.navigationRow(
                    a.body,
                    "bell_off",
                    a.t("phone_legacy_quiet"),
                    a.t("phone_legacy_quiet_summary"),
                    () -> open("legacy-quiet"));
    }

    private void prayerEditor() throws Exception {
        int prayer = Arrays.asList(PhoneStore.PRAYERS).indexOf(a.section);
        String base = "call." + a.section + ".";
        LinearLayout heading = a.views.horizontal(a.views.navigationGroup(a.body));
        heading.setPadding(a.views.dp(14), a.views.dp(4), a.views.dp(14), a.views.dp(4));
        ImageView glyph = new ImageView(a);
        glyph.setImageDrawable(Icons.get(a, a.section, a.accent));
        heading.addView(glyph, new LinearLayout.LayoutParams(a.views.dp(28), a.views.dp(28)));
        Switch enabled =
                a.views.toggle(
                        heading,
                        data.prayerName(prayer, a.ar),
                        settings.prayerEnabled(prayer),
                        on -> {
                            PhonePlayback.stopPreview(a);
                            Map<String, String> changes = new LinkedHashMap<>();
                            changes.put(base + "enabled", Boolean.toString(on));
                            if (on && settings.value(base + "mode").equals("off"))
                                changes.put(base + "mode", "adhan");
                            save(changes, false);
                        });
        a.views.flex(enabled);
        enabled.setTag("phone." + base + "enabled.edit");
        int start = page.getChildCount();
        group(a.t("phone_prayer_alert"));
        for (String suffix : new String[] {"mode", "vibrate", "weekdays"})
            control(data.controls.get(base + suffix));
        a.views
                .navigationRow(
                        a.body,
                        "calendar",
                        a.t("phone_day_overrides"),
                        "",
                        () -> open("days:" + a.section))
                .setTag("phone.day-overrides");

        group(a.t("phone_timing"));
        control(data.controls.get(base + "offset"), a.t("phone_offset"));
        control(data.controls.get(base + "before"), a.t("phone_before"), Integer.toString(settings.before[prayer]));
        if (settings.value(base + "before-explicit").equals("true"))
            a.views.button(block(), a.t("phone_before_use_default"),
                    () -> save(Map.of(base + "before-explicit", "false"), false))
                    .setTag("phone." + base + "before.default");
        control(data.controls.get(base + "after"));
        refreshPrayerTimePreviews(base + "offset");

        group(a.t("phone_adhan_sound"));
        for (String suffix : new String[] {"voice", "default-audio", "volume", "length-percent"})
            control(data.controls.get(base + suffix));
        if (!settings.value(base + "mode").equals("adhan")) dim(a.body, .4f);
        endGroup();
        if (!settings.prayerEnabled(prayer))
            for (int i = start; i < page.getChildCount(); i++) dim(page.getChildAt(i), .38f);
    }

    private void dim(View view, float alpha) {
        a.views.disableContent(view);
        view.setAlpha(alpha);
    }

    String sectionTitle() {
        if (a.section.equals("settings_files")) return a.t(data.actionLabel("files.open"));
        if (a.section.equals("clock")) return a.t("clockScreen");
        if (a.section.equals("tests")) return a.t(data.actionLabel("tests.open"));
        if (a.section.equals(PhoneOnlinePrayerUi.SECTION)) return onlinePrayer.title();
        if (a.section.equals("health")) return a.t("phone_device_health");
        if (a.section.equals("about")) return a.t(data.actionLabel(PhoneControls.id("device.about", Widget.BUTTON)));
        if (a.section.startsWith("days:") || a.section.startsWith("day:"))
            return a.t("phone_day_overrides");
        if (a.section.equals("default-audio")) return a.t("phone_default_audio_title");
        if (a.section.equals("adhan-prayers")) return a.t("perPrayerAdhan");
        if (a.section.equals("legacy-quiet")) return a.t("phone_legacy_quiet");
        if (Arrays.asList(PhoneStore.PRAYERS).contains(a.section))
            try {
                return data.prayerName(Arrays.asList(PhoneStore.PRAYERS).indexOf(a.section), a.ar);
            } catch (Exception unavailable) {
                android.util.Log.w("Miqat", "Prayer name unavailable", unavailable);
            }
        return a.t(sectionLabel(a.section.isEmpty() ? "settings" : a.section));
    }

    String value(String id, String value) throws JSONException {
        JSONObject control = data.controls.get(id);
        JSONObject labels = control == null ? null : control.optJSONObject("choiceLabels");
        if (labels != null && labels.has(value)) return a.t(labels.getString(value));
        if (id.equals("prayer.method") && value.equals(tv.miqat.core.PrayerRules.CITY_DEFAULT_METHOD)) return a.t("cityDefaultMethod");
        if (id.equals("prayer.week-start"))
            return new java.text.DateFormatSymbols(locale()).getWeekdays()[Integer.parseInt(value)];
        if (id.endsWith(".mode") || id.endsWith(".high-latitude") || value.equals("inherit"))
            return a.t("phone_" + value);
        if (id.equals("display.digits") && value.equals("auto")) return a.t("phone_auto");
        if (id.equals("display.clock") && value.equals("system")) return a.t("phone_clock_system");
        if (id.equals("prayer.zone")) return value.equals("system") ? a.t("phone_system") : value;
        if (id.endsWith(".duration") && value.equals("0")) return a.t("phone_full");
        if (id.equals("appearance.background")) {
            if (value.equals("plain")) return a.t("phone_plain");
            return data.source.getJSONObject("backgroundArt").getJSONObject("labels")
                    .getJSONObject(value).getString(a.ar ? "ar" : "en");
        }
        if (id.endsWith(".volume") || id.equals("display.size")) return digits(value) + "%";
        if (value.equals("custom")) {
            if (id.equals("appearance.theme")) return a.catalog.value("android", id, value, a.ar);
            if (id.endsWith(".voice")) {
                try { return PhoneAudio.name(a, settings, id); }
                catch (Exception unavailable) { Log.w(TAG, "Custom label unavailable", unavailable); return a.t("phone_custom"); }
            }
            return a.t("phone_custom");
        }
        if (id.equals("quiet.mode")) return a.t("phone_" + value);
        if (id.equals("quiet.start") || id.equals("quiet.end") || id.equals("fasting.eve-time")) {
            java.text.SimpleDateFormat format = PhoneTime.formatter(a, settings, locale());
            format.setTimeZone(TimeZone.getTimeZone("UTC"));
            return digits(format.format(new Date(Integer.parseInt(value) * 60_000L)));
        }
        if (id.endsWith(".weekdays")) {
            int mask = Integer.parseInt(value);
            if (mask == 127) return a.t("phone_every_day");
            if (mask == 0) return a.t("phone_no_days");
            java.util.List<String> names = new ArrayList<>();
            String[] weekdays = new java.text.DateFormatSymbols(locale()).getShortWeekdays();
            for (int i = 0; i < 7; i++) {
                int day = settings.weekdayAt(i);
                if ((mask & (1 << day)) != 0) names.add(weekdays[day + 1]);
            }
            return android.text.TextUtils.join(" · ", names);
        }
        if (id.endsWith(".voice")) return data.voiceName(value, a.ar);
        String source = id.startsWith("call.") ? "reminders.voice" : id;
        try {
            String label = a.catalog.value("android", source, value, a.ar);
            return id.equals("display.digits") ? label : digits(label);
        } catch (Exception absent) {
            Log.w(TAG, "Number formatting failed", absent);
            return digits(value);
        }
    }

    void control(JSONObject c) throws Exception {
        if (c == null) return;
        String label = c.getString("id").equals("call.fajr.voice") ? data.actionLabel("reminders.fajr-voice") : c.getString("label");
        control(c, a.t(label));
    }

    private void control(JSONObject c, String label) throws Exception {
        if (c != null) control(c, label, data.presentedValue(c, settings.value(c.getString("id"))));
    }

    private void control(JSONObject c, String label, String saved) throws Exception {
        String id = c.getString("id");
        if (id.equals("prayer.background-location")) {
            locationUi.background.control(a.body);
            return;
        }
        if (id.endsWith(".length-percent")) {
            sound.length(id);
            return;
        }
        if (c.optString("editor").equals("weekdays")) {
            weekdayButtons(id, saved, label);
            return;
        }
        if (id.startsWith("call.") && id.endsWith(".mode")) {
            LinearLayout row = block();
            row.addView(a.views.text(label, 14, a.ink));
            java.util.List<Choices.Option> choices = new ArrayList<>();
            for (String mode : new String[] {"adhan", "notification", "silent"})
                choices.add(new Choices.Option(mode, a.t("phone_" + mode)));
            String selected =
                    saved.equals("vibration") ? "silent" : saved.equals("off") ? "adhan" : saved;
            a.views.segmentedChoices(
                    row,
                    "phone." + id + ".choices",
                    choices,
                    selected,
                    v -> {
                        Map<String, String> changes = new LinkedHashMap<>();
                        changes.put(id, v);
                        if (saved.equals("vibration"))
                            changes.put(id.replace(".mode", ".vibrate"), "true");
                        save(changes, false);
                    });
            return;
        }
        Widget widget = editor(c);
        SettingSpec spec = data.spec(c);
        LinearLayout row = block();
        row.setMinimumHeight(a.views.dp(52));
        row.setTag("phone." + id);
        if (widget == Widget.SWITCH) {
            Switch toggle =
                    a.views.toggle(
                            row,
                            label,
                            saved.equals("true")
                                    || id.startsWith("call.")
                                            && id.endsWith(".vibrate")
                                            && settings.value(id.replace(".vibrate", ".mode"))
                                                    .equals("vibration"),
                            on -> {
                                if (id.startsWith("call.")
                                        && id.endsWith(".vibrate")
                                        && settings.value(id.replace(".vibrate", ".mode"))
                                                .equals("vibration")) {
                                    Map<String, String> changes = new LinkedHashMap<>();
                                    changes.put(id, Boolean.toString(on));
                                    changes.put(id.replace(".vibrate", ".mode"), "silent");
                                    save(changes, false);
                                    return;
                                }
                                if (id.equals("reminders.enabled")
                                        && on
                                        && !settings.locationReady) {
                                    a.notice("phone_location_needed");
                                    if (!a.page.equals("onboarding")) open("calculation");
                                    return;
                                }
                                save(id, Boolean.toString(on));
                            });
            toggle.setTag("phone." + id + ".edit");
            return;
        }
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView title = a.views.text(label, 14, a.ink);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if (widget == Widget.STEPPER) {
            if (c.optString("editor").equals("time")) {
                summary(
                        row,
                        id,
                        value(id, saved),
                        () -> {
                            int minute = Integer.parseInt(saved);
                            showEditor(
                                    new TimePickerDialog(
                                            a,
                                            (view, h, m) -> save(id, Integer.toString(h * 60 + m)),
                                            minute / 60,
                                            minute % 60,
                                            PhoneTime.is24Hour(a, settings)));
                        });
                return;
            }
            if (prayerTimePreview(id)) {
                LinearLayout labels = a.views.column();
                row.removeView(title);
                row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
                labels.addView(title, new LinearLayout.LayoutParams(-1, -2));
                TextView preview = a.views.text("", 13, a.accent);
                preview.setTag("phone." + id + ".preview");
                labels.addView(preview);
                if (a.section.equals("offsets")) refreshPrayerTimePreviews(id);
            }
            number(row, spec, saved, label);
            if (id.startsWith("call.")
                    && id.endsWith(".volume")
                    && settings.value(id.substring(0, id.lastIndexOf('.') + 1) + "default-audio")
                            .equals("true")) {
                a.views.disableContent(row);
                row.setAlpha(.4f);
            }
            return;
        }
        if (widget != Widget.SEGMENTS && widget != Widget.LIST)
            throw new IllegalStateException("Unexpected phone editor for " + id + ": " + widget);
        java.util.List<String> options = data.options(c);
        if (widget == Widget.SEGMENTS
                || !c.has("semanticId") && !c.has("component") && options.size() <= 5 && !id.endsWith(".voice")) {
            java.util.List<Choices.Option> choices = new ArrayList<>();
            for (String option : options)
                choices.add(new Choices.Option(option, value(id, option)));
            row.setOrientation(LinearLayout.VERTICAL);
            title.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
            a.views.segmentedChoices(row, "phone." + id + ".choices", choices, saved, choice -> {
                if (!choice.equals(saved)) save(id, choice);
            });
            return;
        }
        summary(
                row,
                id,
                value(id, saved),
                () -> {
                    try {
                        choose(id, data.options(c));
                    } catch (Exception invalid) {
                        Log.w(TAG, "Settings input invalid: " + invalid.getClass().getSimpleName());
                        a.notice("invalid");
                    }
                });
    }

    private Widget editor(JSONObject control) throws org.json.JSONException {
        if (control.has("semanticId")) return PhoneControls.INSTANCE.binding(control.getString("semanticId")).widget();
        return switch (control.getString("kind")) {
            case "toggle" -> Widget.SWITCH;
            case "number" -> Widget.STEPPER;
            case "choice" -> control.optString("component").equals("segments") ? Widget.SEGMENTS : Widget.LIST;
            default -> throw new IllegalArgumentException("Unknown phone editor: " + control.getString("id"));
        };
    }

    void summary(LinearLayout row, String id, String value, Runnable edit) {
        TextView selected = a.views.text(value + (a.ar ? "  ‹" : "  ›"), 14, a.accent);
        selected.setPaddingRelative(a.views.dp(8), 0, 0, 0);
        selected.setMinHeight(a.views.dp(48));
        selected.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_END);
        selected.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        selected.setMaxLines(2);
        selected.setEllipsize(android.text.TextUtils.TruncateAt.END);
        selected.setTag("phone." + id + ".edit");
        selected.setContentDescription(
                a.t(data.controls.get(id).optString("label")) + ", " + value);
        selected.setBackground(
                new RippleDrawable(
                        ColorStateList.valueOf((a.accent & 0xffffff) | 0x22000000), null, null));
        selected.setFocusable(true);
        selected.setOnClickListener(v -> edit.run());
        row.addView(
                selected,
                new LinearLayout.LayoutParams(
                        row.getOrientation() == LinearLayout.HORIZONTAL ? 0 : -1,
                        -2,
                        row.getOrientation() == LinearLayout.HORIZONTAL ? 1 : 0));
    }

    void showEditor(AlertDialog dialog) {
        if (choiceDialog != null) choiceDialog.dismiss();
        choiceDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (choiceDialog == dialog) choiceDialog = null;
        });
        dialog.show();
        a.views.styleDialog(dialog);
    }

    private void weekdayButtons(String id, String saved, String label) {
        LinearLayout row = block();
        row.addView(a.views.text(label, 14, a.ink));
        row.setClipChildren(false);
        row.setClipToPadding(false);
        HorizontalScrollView viewport = new HorizontalScrollView(a);
        viewport.setHorizontalScrollBarEnabled(false);
        LinearLayout.LayoutParams space = new LinearLayout.LayoutParams(-1, -2);
        space.setMargins(-a.views.dp(8), 0, -a.views.dp(8), 0);
        row.addView(viewport, space);
        LinearLayout track = new LinearLayout(a);
        track.setGravity(Gravity.CENTER_VERTICAL);
        track.setTag("phone." + id);
        viewport.addView(track);
        int mask = Integer.parseInt(saved);
        String[] names = new java.text.DateFormatSymbols(locale()).getWeekdays();
        for (int n = 0; n < 7; n++) {
            final int day = settings.weekdayAt(n);
            boolean on = (mask & (1 << day)) != 0;
            String name = names[day + 1];
            Button button =
                    a.views.button(
                            track,
                            a.t("phone_weekday_letters").split(",")[day],
                            () -> save(id, Integer.toString(mask ^ (1 << day))));
            LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(a.views.dp(48), a.views.dp(48));
            cell.setMargins(0, a.views.dp(3), 0, a.views.dp(3));
            button.setLayoutParams(cell);
            button.setPadding(0, 0, 0, 0);
            button.setTextSize(14);
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setContentDescription(name);
            button.setSelected(on);
            button.setTag("phone." + id + "." + day);
            button.setBackground(new InsetDrawable(a.views.background(on ? a.accent : a.surface, 28), a.views.dp(6)));
            button.setPadding(0, 0, 0, 0);
            button.setTextColor(on ? a.ground : a.ink);
            button.setAccessibilityDelegate(
                    new View.AccessibilityDelegate() {
                        @Override
                        @SuppressWarnings("deprecation") // The replacement needs Android 16.
                        public void onInitializeAccessibilityNodeInfo(
                                View v, android.view.accessibility.AccessibilityNodeInfo info) {
                            super.onInitializeAccessibilityNodeInfo(v, info);
                            info.setCheckable(true);
                            info.setChecked(on);
                        }
                    });
        }
    }

    void number(LinearLayout row, SettingSpec spec, String saved, String label) {
        String id = spec.getId();
        boolean editing = pending.equals(id);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int side = a.views.dp(grouped() ? 14 : 12);
        row.setPadding(side, a.views.dp(6), side, a.views.dp(6));
        if (!grouped()) row.setBackground(a.views.background(a.surface, 18));
        LinearLayout track = a.views.horizontal(row);
        track.setLayoutParams(new LinearLayout.LayoutParams(a.views.dp(144), -2));
        track.setBackground(a.views.background(a.ground, 28));
        EditText input = new EditText(a);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN
                | android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        input.setSingleLine(true);
        input.setTextColor(a.ink);
        input.setTextSize(14);
        input.setTypeface(a.regular);
        input.setGravity(Gravity.CENTER);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
        input.setText(editing ? draft : digits(saved));
        input.setTextDirection(View.TEXT_DIRECTION_LTR);
        input.setContentDescription(label);
        input.setTag("phone." + id + ".input");
        track.setTag("phone." + id + ".edit");
        track.setOnClickListener(v -> {
            if (editing) return;
            pending = id;
            draft = digits(saved);
            a.render();
        });
        input.setFocusableInTouchMode(editing);
        input.setFocusable(editing);
        input.setMinWidth(0);
        input.setPadding(0, 0, 0, 0);
        if (!editing) input.setBackground(null);
        input.setOnClickListener(v -> {
            if (!editing) {
                pending = id;
                draft = digits(saved);
                a.render();
                View next = a.body.findViewWithTag("phone." + id + ".input");
                if (next != null) next.requestFocus();
            }
        });
        for (int direction : new int[] {-1, 1}) {
            if (direction == 1)
                track.addView(input, new LinearLayout.LayoutParams(0, a.views.dp(48), 1));
            Button button =
                    a.views.button(
                            track,
                            direction < 0 ? "−" : "+",
                            () -> {
                                try {
                                    save(id, spec.adjust(numberValue(spec, input.getText().toString()), direction));
                                } catch (Exception invalid) {
                                    Log.w(TAG, "Settings input invalid: " + invalid.getClass().getSimpleName());
                                    input.setError(a.t("invalid"));
                                }
                            });
            a.views.square(button);
            button.setLayoutParams(new LinearLayout.LayoutParams(a.views.dp(48), a.views.dp(48)));
            button.setBackground(new RippleDrawable(
                    android.content.res.ColorStateList.valueOf((a.accent & 0xffffff) | 0x33000000),
                    new InsetDrawable(a.views.background(a.surface, 20), a.views.dp(5)), null));
            button.setTextColor(a.accent);
            button.setTextSize(18);
            button.setTag("phone." + id + (direction < 0 ? ".minus" : ".plus"));
            button.setContentDescription(
                    a.t(direction < 0 ? "decrease" : "increase") + " " + label);
        }
        if (!editing) return;
        input.addTextChangedListener(MainActivity.watcher(text -> {
            pending = id;
            draft = text;
            if (!input.isEnabled()) return;
            try {
                String next = numberValue(spec, text);
                if (!saveTypedNumber(id, next)) {
                    input.setError(a.t("phone_save_failed"));
                    return;
                }
                input.setError(null);
                if (prayerTimePreview(id)) refreshPrayerTimePreviews(id);
            } catch (Exception invalid) {
                Log.w(TAG, "Settings input invalid: " + invalid.getClass().getSimpleName());
                input.setError(text.isEmpty() || normalize(text).equals("-") ? null : a.t("invalid"));
            }
        }));
        input.setOnEditorActionListener((field, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE) return false;
            try {
                String next = numberValue(spec, input.getText().toString());
                if (!saveTypedNumber(id, next)) {
                    input.setError(a.t("phone_save_failed"));
                    return true;
                }
                pending = "";
                a.render();
                editorFocus(id);
            } catch (Exception invalid) { Log.w(TAG, "Settings input invalid: " + invalid.getClass().getSimpleName()); input.setError(a.t("invalid")); }
            return true;
        });
    }

    private boolean saveTypedNumber(String id, String next) {
        return settings.value(id).equals(next)
                        && (!id.endsWith(".before") || settings.value(id + "-explicit").equals("true"))
                || save(Collections.singletonMap(id, next), id.equals("display.size"), id.equals("display.size"));
    }

    private static boolean prayerTimePreview(String id) {
        return id.equals("prayer.sunrise-offset") || id.startsWith("call.")
                && (id.endsWith(".offset") || id.endsWith(".before") || id.endsWith(".after"));
    }

    private void refreshPrayerTimePreviews(String id) {
        boolean sunrise = id.equals("prayer.sunrise-offset");
        int prayer = sunrise ? 1
                : Arrays.asList(PhoneStore.PRAYERS).indexOf(id.substring(5, id.lastIndexOf('.')));
        String base = "call." + PhoneStore.PRAYERS[prayer] + ".";
        double[] times = settings.locationReady ? settings.day(System.currentTimeMillis(), 0).times : null;
        for (String key : sunrise ? new String[] {id}
                : new String[] {base + "offset", base + "before", base + "after"}) {
            TextView preview = a.body.findViewWithTag("phone." + key + ".preview");
            if (preview == null) continue;
            int minutes = key.endsWith(".before") ? -settings.before[prayer]
                    : key.endsWith(".after") ? settings.after[prayer] : 0;
            boolean isOffset = key.endsWith("offset");
            preview.setText(times == null || !isOffset && minutes == 0
                    ? "—" : time(times[prayer] + minutes * 60_000L));
        }
    }

    private static String numberValue(SettingSpec spec, String text) {
        String next = normalize(text);
        spec.validate(next);
        int value = Integer.parseInt(next);
        if ((value - spec.getMinimum()) % spec.getStep() != 0) throw new IllegalArgumentException();
        return Integer.toString(value);
    }

    void editorFocus(String id) {
        ((android.view.inputmethod.InputMethodManager)
                        a.getSystemService(Context.INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(a.getWindow().getDecorView().getWindowToken(), 0);
        View field = a.body.findViewWithTag("phone." + id + ".edit");
        if (field != null) field.requestFocus();
    }

    static String normalize(String value) {
        StringBuilder out = new StringBuilder();
        for (char c : value.trim().toCharArray()) {
            int d = Character.digit(c, 10);
            out.append(d >= 0 ? (char) ('0' + d) : c == '٫' ? '.' : c == '−' ? '-' : c);
        }
        return out.toString();
    }

    void choose(String id, java.util.List<String> options) {
        try {
            java.util.List<Choices.Option> list = new ArrayList<>();
            for (String v : options) list.add(new Choices.Option(v, value(id, v)));
            if (id.endsWith(".voice")) sound.choose(id, list);
            else
                picker(
                        a.t(data.controls.get(id).getString("label")),
                        list,
                        data.presentedValue(data.controls.get(id), settings.value(id)),
                        choice -> save(id, choice));
        } catch (Exception invalid) {
            Log.w(TAG, "Settings input invalid: " + invalid.getClass().getSimpleName());
            a.notice("invalid");
        }
    }

    void picker(
            String title,
            java.util.List<Choices.Option> options,
            java.util.function.Consumer<String> picked) {
        picker(title, options, "", picked);
    }

    void picker(
            String title,
            java.util.List<Choices.Option> options,
            String selected,
            java.util.function.Consumer<String> picked) {
        if (choiceDialog != null) choiceDialog.dismiss();
        LinearLayout layout = a.views.column();
        layout.setPadding(a.views.dp(16), a.views.dp(8), a.views.dp(16), a.views.dp(8));
        layout.setLayoutDirection(a.ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        EditText search = a.views.searchField();
        search.setTag("phone.choice.search");
        if (options.size() > 8) layout.addView(search);
        ListView list = new ListView(a);
        list.setTag("phone.choice.list");
        list.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        ArrayAdapter<Choices.Option> adapter = a.views.choices(options);
        list.setAdapter(adapter);
        int index = -1;
        for (int i = 0; i < options.size(); i++)
            if (options.get(i).value.equals(selected)) index = i;
        if (index >= 0) {
            list.setItemChecked(index, true);
            list.setSelection(index);
        }
        int height =
                Math.min(
                        a.getResources().getDisplayMetrics().heightPixels / 2,
                        a.views.dp(60) * options.size());
        layout.addView(list, new LinearLayout.LayoutParams(-1, height));
        AlertDialog dialog =
                a.views
                        .dialog()
                        .setTitle(title)
                        .setView(layout)
                        .setNegativeButton(a.t("cancel"), null)
                        .create();
        choiceDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (choiceDialog == dialog) choiceDialog = null;
        });
        a.views.filterChoices(search, list, adapter, () -> selected);
        list.setOnItemClickListener((parent, view, position, item) -> {
            Choices.Option option = adapter.getItem(position);
            dialog.dismiss();
            if (option != null) picked.accept(option.value);
        });
        dialog.show();
        dialog.getWindow().setBackgroundDrawable(a.views.background(a.surface, 24));
        dialog.getWindow().setGravity(Gravity.BOTTOM);
        dialog.getWindow().setLayout(-1, -2);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(a.accent);
    }

    void save(String id, String value) {
        Map<String, String> changes = new LinkedHashMap<>();
        changes.put(id, value);
        if (id.endsWith(".length-percent"))
            changes.put(id.replace(".length-percent", ".duration"), "0");
        if (id.equals("prayer.zone")) {
            changes.put("prayer.location-ready", "false");
            changes.put("prayer.background-location", "false");
            changes.put("prayer.travel-refresh", "false");
        }
        if (!save(changes, id.equals("display.size"))) return;
        if (id.equals("about.auto-updates") && value.equals("true") && Build.VERSION.SDK_INT >= 33
                && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) requestNotifications();
        if (!id.equals("display.size")) editorFocus(id);
        if (id.equals("prayer.travel-refresh")) {
            if (value.equals("true")) {
                locationUi.travelAttempt = 0;
                locationUi.refreshTravel();
            } else if (locationUi.travelRequest) locationUi.cancelLocation();
        }
        if (!a.page.equals("onboarding")
                && id.equals("reminders.enabled")
                && value.equals("true")
                && !PhoneAlarms.notifications(a)) open("health");
    }

    boolean save(Map<String, String> changes, boolean recreate) {
        return save(changes, recreate, true);
    }

    private boolean save(Map<String, String> changes, boolean recreate, boolean redraw) {
        try {
            synchronized (PhoneStore.LOCK) {
                if (changes.keySet().stream().anyMatch(id -> id.startsWith("prayer.") && !id.startsWith("prayer.adhan-"))
                        && !PhoneBackgroundLocation.cancel(a))
                    throw new java.io.IOException("Could not cancel earlier location request");
                PhoneStore next = PhoneStore.read(a).changed(changes);
                next.save(a, changes.containsKey("reminders.enabled") && !changes.containsKey("prayer.location-ready"));
                settings = next;
            }
            if (redraw) pending = "";
            if (changes.containsKey("about.auto-updates") && !UpdateJob.reconcileDaily(a, updateLabels())) {
                a.notice("aboutUpdateFailed");
            }
            PhoneAlarms.rebuild(a);
            PhoneBackgroundLocation.sync(a);
            if (redraw) {
                if (recreate) a.recreate();
                else a.render();
            }
            return true;
        } catch (Exception failure) {
            Log.e(TAG, "Saving settings failed", failure);
            a.notice("phone_save_failed");
            return false;
        }
    }

    void health() throws Exception {
        group(a.t("phone_audio"));
        control(data.controls.get("reminders.enabled"));
        TextView status = a.views.text(a.t(PhoneAlarms.status(a, settings)), 14, a.muted);
        status.setTag("phone.health.alerts");
        LinearLayout summary = block();
        summary.setMinimumHeight(a.views.dp(48));
        summary.setGravity(Gravity.CENTER_VERTICAL);
        summary.addView(status);

        boolean notifications = PhoneAlarms.notifications(a), exact = PhoneAlarms.exact(a);
        group(a.t("phone_access"));
        healthStatus("location", "phone_location", settings.locationReady,
                settings.locationReady ? "phone_health_confirmed" : "phone_health_unconfirmed");
        if (!settings.locationReady)
            a.views.button(block(), a.t("phone_calculation"), () -> open("calculation"))
                    .setTag("phone.health.location-settings");
        healthStatus("notifications", "phone_notifications", notifications,
                notifications ? "phone_health_allowed" : "phone_health_blocked");
        if (!notifications)
            a.views.button(block(), a.t("phone_permission_notifications"), this::requestNotifications)
                    .setTag("phone.health.notification-permission");
        healthStatus("timing", "phone_health_exact_timing", exact,
                exact ? "phone_health_exact" : "phone_health_approximate");
        if (!exact)
            a.views.button(block(), a.t("phone_permission_exact"), this::requestExact)
                    .setTag("phone.health.timing-permission");
        boolean optimized = !a.getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(a.getPackageName());
        healthStatus("battery", "phone_health_battery", !optimized, optimized ? "on" : "off");

        group(a.t("phone_android_settings"));
        a.views.navigationRow(a.body, "bell", a.t("phone_channel_settings"), "", () -> system(
                new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, a.getPackageName())))
                .setTag("phone.health.notification-settings");
        a.views.navigationRow(a.body, "gear", a.t("phone_app_settings"), "", () -> system(
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:" + a.getPackageName()))))
                .setTag("phone.power-settings");
        endGroup();
    }

    private void healthStatus(String id, String label, boolean ready, String value) {
        LinearLayout row = block();
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(a.views.dp(48));
        row.addView(a.views.text(a.t(label), 14, a.ink), new LinearLayout.LayoutParams(0, -2, 1));
        TextView state = a.views.text(a.t(value), 14, ready ? a.muted : a.accent);
        state.setTag("phone.health." + id);
        row.addView(state, new LinearLayout.LayoutParams(-2, -2));
    }

    void requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33
                && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED)
            a.requestPermissions(new String[] {android.Manifest.permission.POST_NOTIFICATIONS}, 75);
        else
            system(
                    new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, a.getPackageName()));
    }

    void requestExact() {
        if (Build.VERSION.SDK_INT < 31) return;
        system(
                new Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        android.net.Uri.parse("package:" + a.getPackageName())));
    }

    void system(Intent intent) {
        try {
            a.startActivity(intent);
        } catch (ActivityNotFoundException missing) {
            Log.w(TAG, "Permission screen unavailable", missing);
            a.notice("phone_permission_missing");
        }
    }

    void reset(LinearLayout parent) {
        a.views.button(
                parent,
                a.t("phone_reset"),
                () ->
                        a.views
                                .dialog()
                                .setMessage(a.t("phone_reset_confirm"))
                                .setNegativeButton(a.t("cancel"), null)
                                .setPositiveButton(
                                        a.t("reset"),
                                        (d, w) -> {
                                            try {
                                                PhonePlayback.stop(a);
                                                PhoneAlarms.cancel(a);
                                                if (!PhoneStore.preferences(a)
                                                        .edit()
                                                        .clear()
                                                        .commit())
                                                    throw new IllegalStateException();
                                                PhoneAudio.cleanup(a);
                                                UpdateJob.reconcileDaily(a, updateLabels());
                                                resetNavigation();
                                                a.section = "";
                                                a.page = "onboarding";
                                                a.recreate();
                                            } catch (Exception failure) {
                                                Log.e(TAG, "Saving settings failed", failure);
                                                a.notice("phone_save_failed");
                                            }
                                        })
                                .show());
    }
}
