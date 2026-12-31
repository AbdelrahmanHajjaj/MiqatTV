package tv.miqat.home;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import com.batoulapps.adhan.Madhab;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import org.json.JSONArray;
import org.json.JSONObject;
import tv.miqat.companion.about.UpdateJob;
import tv.miqat.core.UiContract;
import tv.miqat.core.UiControl;
import tv.miqat.ui.AndroidUiBinding;

final class UiContractDeviceCheck {
    static void run(Instrumentation test) {
        SharedPreferences prefs = Prefs.of(test.getTargetContext());
        Map<String, ?> saved = prefs.getAll();
        Bundle result = new Bundle();
        int code = Activity.RESULT_CANCELED;
        SettingsActivity[] active = new SettingsActivity[1];
        StringBuilder trace = new StringBuilder();
        try {
            JSONObject layout = layout(test);
            checkDefaults(test, prefs, layout);
            checkDailyStartup(test);
            Prefs.City city = Prefs.city(test.getTargetContext());
            PrayerMethod customMethod = city.method == PrayerMethod.EGYPTIAN ? PrayerMethod.UMM_AL_QURA : PrayerMethod.EGYPTIAN;
            prefs.edit().putString("city", city.id).putString("method", customMethod.name())
                .putString("madhab", city.madhab == Madhab.HANAFI ? "shafi" : "hanafi").commit();
            Map<String, ?> customPrayer = prefs.getAll();
            Uri setup = Uri.parse("content://tv.miqat.home.setup/settings");
            ContentValues location = new ContentValues();
            location.put("name", "city");
            location.put("value", city.id);
            check(setup.equals(test.getTargetContext().getContentResolver().insert(setup, location)),
                "Setup accepts the current city");
            check(prefs.getAll().equals(customPrayer), "Keeping the current city preserves the custom prayer settings");
            int differentCity = (Prefs.cityIndex(test.getTargetContext()) + 1) % Prefs.CITIES.length;
            Prefs.setCity(test.getTargetContext(), differentCity);
            check(Prefs.method(test.getTargetContext()) == Prefs.CITIES[differentCity].method
                && Prefs.madhab(test.getTargetContext()) == Prefs.CITIES[differentCity].madhab,
                "A different city takes its calculation defaults");
            focusGlowFollowsLighting(test, prefs);
            radioMeterRestartsForEachStation(test);
            for (String language : new String[] {"ar", "en"}) {
                SharedPreferences.Editor fixture = prefs.edit().remove(AboutActivity.AUTO_UPDATES);
                if (language.equals("ar")) fixture.remove("digits"); else fixture.putString("digits", "");
                check(fixture.putString("locale", language).putString("theme", "mihrab")
                    .remove("theme_json").remove(Appearance.MODE).remove(Prefs.ADHAN_VOLUME).remove(Prefs.SCHEDULED_ALERTS).commit(), "Set test prerequisites");
                active[0] = (SettingsActivity) test.startActivitySync(new Intent(test.getTargetContext(), SettingsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                test.waitForIdleSync();
                long deadline = SystemClock.uptimeMillis() + 5000;
                while (!active[0].hasWindowFocus() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(50);
                check(active[0].hasWindowFocus(), "Settings has window focus");
                test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
                test.waitForIdleSync();
                onMain(test, () -> {
                    FocusTile[] nav = (FocusTile[]) field(active[0], "nav");
                    check(nav[2].requestFocus(), "Native sidebar accepts remote focus (touch mode=" + nav[2].isInTouchMode() + ")");
                });
                test.waitForIdleSync();
                onMain(test, () -> check((int) field(active[0], "section") == 2 && ((FocusTile[]) field(active[0], "nav"))[2].isFocused(), "Native sidebar focus previews Radio without OK"));
                Set<String> previewed = new LinkedHashSet<>();
                collect(test, active[0], previewed, "radio", layout);
                check(previewed.contains("radio.station") && previewed.contains("radio.playback"),
                    "Focused Radio section renders the station picker and one switch");
                key(test, active[0], KeyEvent.KEYCODE_DPAD_UP);
                onMain(test, () -> check((int) field(active[0], "section") == 1 && (boolean) field(active[0], "onNav"), "Up previews Reminders and retains sidebar focus"));
                key(test, active[0], language.equals("ar") ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT);
                onMain(test, () -> check(!(boolean) field(active[0], "onNav"), "Content-direction arrow enters the previewed section"));
                checkScheduledAlerts(test, active[0], prefs);
                int[] volumeIndex = {-1};
                onMain(test, () -> {
                    List<?> rows = (List<?>) field(active[0], "rows");
                    for (int i = 0; i < rows.size(); i++) {
                        SettingsActivity.Row row = (SettingsActivity.Row) rows.get(i);
                        if ("reminders.volume".equals(row.contract.getId())) volumeIndex[0] = i;
                    }
                    check(volumeIndex[0] >= 0 && Prefs.adhanVolume(active[0]) == 100,
                        "Adhan volume renders and preserves the default playback level");
                });
                for (int i = 0; i < volumeIndex[0]; i++) key(test, active[0], KeyEvent.KEYCODE_DPAD_DOWN);
                key(test, active[0], language.equals("ar") ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT);
                onMain(test, () -> {
                    SettingsActivity.Row volume = (SettingsActivity.Row) ((List<?>) field(active[0], "rows")).get(volumeIndex[0]);
                    check(volume.tile.isFocused() && volume.amount() == 95 && prefs.getInt(Prefs.ADHAN_VOLUME, -1) == 95,
                        "Adhan volume saves a 5% step immediately and keeps focus");
                });
                key(test, active[0], KeyEvent.KEYCODE_BACK);
                check(prefs.getInt(Prefs.ADHAN_VOLUME, -1) == 95, "Back retains Adhan volume");
                key(test, active[0], KeyEvent.KEYCODE_DPAD_DOWN);
                checkSectionPress(test, active[0], KeyEvent.KEYCODE_DPAD_DOWN, 3);
                key(test, active[0], KeyEvent.KEYCODE_DPAD_DOWN);
                checkSectionPress(test, active[0], KeyEvent.KEYCODE_DPAD_UP, 3);
                onMain(test, () -> ((FocusTile[]) field(active[0], "nav"))[0].requestFocus());
                test.waitForIdleSync();
                Set<String> bound = new LinkedHashSet<>();
                String[] sections = {"prayer", "reminders", "radio", "appearance", "display", "network", "device"};
                for (int section = 0; section < 7; section++) {
                    collect(test, active[0], bound, sections[section], layout);
                    trace.append(language).append(':').append(section).append(' ').append(bound).append('\n');
                    if (section == 0) {
                        checkCityMethod(test, active[0], prefs);
                        checkPrayerZone(test, active[0], prefs);
                    }
                    if (section == 1) {
                        key(test, active[0], KeyEvent.KEYCODE_DPAD_CENTER);
                        key(test, active[0], KeyEvent.KEYCODE_DPAD_DOWN);
                        key(test, active[0], KeyEvent.KEYCODE_DPAD_CENTER);
                        collect(test, active[0], bound, "offsets", layout);
                        checkResetOffsetsAtScales(test, active[0], prefs);
                        key(test, active[0], KeyEvent.KEYCODE_BACK);
                        onMain(test, () -> {
                            SettingsActivity.Row offset = (SettingsActivity.Row) active[0].getCurrentFocus().getTag();
                            check(offset.contract.getId().equals("prayer.offsets") && offset.tile.isFocused(),
                                "Back from offsets restores focus in Reminders & adhan");
                        });
                        onMain(test, () -> row(active[0], "reminders.screen").open());
                        collect(test, active[0], bound, "adhan-screen", layout);
                        key(test, active[0], KeyEvent.KEYCODE_BACK);
                        checkPrayerTests(test, active[0], prefs, bound, layout);
                        key(test, active[0], KeyEvent.KEYCODE_BACK);
                    }
                    if (section == 2) checkRadioPlayback(test, active[0], prefs);
                    if (section == 4) {
                        checkClockScreen(test, active[0], prefs);
                        checkDigits(test, active[0], prefs, language);
                        checkDockTimeout(test, active[0], prefs);
                    }
                    if (section < 6) key(test, active[0], KeyEvent.KEYCODE_DPAD_DOWN);
                }
                checkAbout(test, active[0], bound, layout);
                key(test, active[0], KeyEvent.KEYCODE_BACK);
                // Rebuild Appearance with a valid imported-theme prerequisite, then visit all position modes.
                check(prefs.edit().remove("appearance_preset").putString("theme_json", "{\"version\":1}").putString("theme", "mihrab")
                        .putString("background", "solid").putInt("lighting", 80).commit(), "Set appearance prerequisites");
                key(test, active[0], KeyEvent.KEYCODE_DPAD_UP);
                key(test, active[0], KeyEvent.KEYCODE_DPAD_UP);
                key(test, active[0], KeyEvent.KEYCODE_DPAD_UP);
                key(test, active[0], KeyEvent.KEYCODE_DPAD_CENTER);
                int towardStart = language.equals("ar") ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
                int towardEnd = language.equals("ar") ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
                checkAppearance(test, active[0], prefs, bound, layout, towardStart, towardEnd);
                key(test, active[0], KeyEvent.KEYCODE_BACK);
                bound.addAll(PrayerUiDeviceCheck.run(test, active[0], layout));
                bound.addAll(FavouriteUiDeviceCheck.run(test));
                bound.addAll(CompanionDeviceCheck.bindings(test));
                UiContract.INSTANCE.validatePresented(bound.toArray(new String[0]), strings(layout.names()));
                for (String id : bound) {
                    AndroidUiBinding binding = TvControls.INSTANCE.binding(id);
                    String component = binding.widget() == AndroidUiBinding.Widget.SWITCH ? "toggle"
                            : binding.widget().name().toLowerCase(java.util.Locale.ROOT);
                    check(component.equals(layout.getJSONObject(id).optString("component", binding.control().getComponent())),
                            "Wrong Android TV editor: " + id);
                }
                checkAppearanceHome(test, active[0], prefs);
                test.waitForIdleSync(); active[0] = null;
            }
            checkDelayedPrayerTest(test, prefs);
            result.putString("stream", "Native UI contract passed: Arabic/English settings, reset of six offsets at 80/100/150%, "
                    + "five prayer switches, room direction, favourite menus, silent prayer test controls and 30-second "
                    + "service delivery with return to the interrupted app, canonical labels and target layout coverage.\n");
            code = Activity.RESULT_OK;
        } catch (Throwable error) {
            result.putString("stream", trace + android.util.Log.getStackTraceString(error));
        } finally {
            test.runOnMainSync(() -> {
                RemoteKeys.cancelPrayerTest();
                Announce.cancelPreview(test.getTargetContext());
                CompanionApplication app = (CompanionApplication) test.getTargetContext().getApplicationContext();
                if (app.activity() instanceof AdhanPreviewActivity) app.activity().finish();
                if (active[0] != null) active[0].finish();
            });
            UiScaleDeviceCheck.restore(prefs, saved);
            if (!prefs.getAll().equals(saved)) {
                code = Activity.RESULT_CANCELED;
                Set<String> changed = new LinkedHashSet<>(prefs.getAll().keySet());changed.addAll(saved.keySet());
                changed.removeIf(key -> java.util.Objects.equals(prefs.getAll().get(key), saved.get(key)));
                result.putString("stream", "UI check did not preserve preferences: " + changed + "\n");
            }
        }
        test.finish(code, result);
    }

    private static void checkResetOffsetsAtScales(Instrumentation test, SettingsActivity activity, SharedPreferences prefs) {
        int[] offsets = {3, -1, 2, -4, 5, -6};
        Prefs.setHijriOffset(activity, 1);
        Prefs.setRemindMinutes(activity, 10);
        Prefs.setAdhan(activity, false);
        check(prefs.edit().putBoolean(Prefs.SCHEDULED_ALERTS, false).commit(), "Disable scheduled alerts for the reset check");
        atInterfaceScales(prefs, scale -> {
            for (int i = 0; i < offsets.length; i++) Prefs.setPrayerOffset(activity, i, offsets[i]);
            onMain(test, () -> { activity.loadSettings(null); activity.build(); });
            test.waitForIdleSync();
            checkResetOffsets(test, activity, offsets, scale);
            key(test, activity, KeyEvent.KEYCODE_BACK);
            onMain(test, () -> {
                View focus = activity.getCurrentFocus();
                check(focus != null && focus.getTag() instanceof SettingsActivity.Row offset
                        && offset.contract.getId().equals("prayer.offsets") && offset.tile.isFocused(),
                    "Back from offsets restores focus in Reminders & adhan at " + scale + "%");
            });
            key(test, activity, KeyEvent.KEYCODE_DPAD_CENTER);
        });
        onMain(test, () -> { activity.loadSettings(null); activity.build(); });
        test.waitForIdleSync();
    }

    private static void checkResetOffsets(Instrumentation test, SettingsActivity activity, int[] offsets, int scale) {
        List<String> before = new ArrayList<>();
        onMain(test, () -> {
            List<?> rows = (List<?>) field(activity, "rows");
            for (int i = 0; i < offsets.length; i++) {
                SettingsActivity.Row row = (SettingsActivity.Row) rows.get(i);
                check(row.amount() == offsets[i], "Offset editor did not show the saved adjustment");
                before.add(row.help.getText().toString());
            }
        });
        for (int i = 0; i < offsets.length; i++) key(test, activity, KeyEvent.KEYCODE_DPAD_DOWN);
        onMain(test, () -> {
            SettingsActivity.Row reset = (SettingsActivity.Row) ((List<?>) field(activity, "rows")).get(offsets.length);
            check(reset.contract.getId().equals("offsets.reset") && reset.tile.isFocused(),
                "Reset adjustments should follow the six offset rows while alerts are off at " + scale + "%");
            RectF viewport = inWindow((ScrollView) field(activity, "rowScroll"), false);
            check(viewport.intersect(inWindow(activity.findViewById(android.R.id.content), false)), "Offset viewport must be on screen");
            RectF focused = inWindow(reset.tile, true);
            viewport.inset(-1f, -1f);
            check(viewport.contains(focused), "Reset adjustments and its focus ring must fit at " + scale + "%");
            android.text.Layout label = reset.label.getLayout();
            check(label != null && activity.t.resetOffsets().contentEquals(reset.label.getText()),
                "Reset adjustments must use its localized label at " + scale + "%");
            for (int line = 0; line < label.getLineCount(); line++)
                check(label.getEllipsisCount(line) == 0, "Reset adjustments text is clipped at " + scale + "%");
        });
        key(test, activity, KeyEvent.KEYCODE_DPAD_CENTER);
        onMain(test, () -> {
            List<?> rows = (List<?>) field(activity, "rows");
            for (int i = 0; i < offsets.length; i++) {
                SettingsActivity.Row row = (SettingsActivity.Row) rows.get(i);
                check(Prefs.prayerOffset(activity, i) == 0 && row.amount() == 0,
                    "Reset adjustments did not clear prayer " + i);
                check(!before.get(i).equals(row.help.getText().toString()),
                    "Reset adjustments did not refresh the preview for prayer " + i);
            }
            check(((SettingsActivity.Row) rows.get(offsets.length)).tile.isFocused(), "Reset adjustments lost focus");
            check(Prefs.hijriOffset(activity) == 1 && Prefs.remindMinutes(activity) == 10
                    && !Prefs.adhan(activity) && !Prefs.scheduledAlerts(activity),
                "Reset adjustments changed Hijri or alert settings");
        });
    }

    private static void checkDelayedPrayerTest(Instrumentation test, SharedPreferences prefs) throws Exception {
        DeviceTestSettings serviceSettings = new DeviceTestSettings(test);
        String fixturePackage = test.getContext().getPackageName();
        String fixtureComponent = fixturePackage + "/" + UiContractAppFixture.class.getName();
        Instrumentation.ActivityMonitor monitor = test.addMonitor(AdhanPreviewActivity.class.getName(), null, false);
        Activity home = null;
        SettingsActivity settings = null;
        try {
            check(prefs.edit().putBoolean("adhan", false).putBoolean("announce", false).putBoolean("remind_voice", false)
                    .putInt("remind", 0).putBoolean("remote_enabled", false).putInt(Prefs.ADHAN_VOLUME, 0)
                    .putInt("test_prayer", PrayerDay.ASR).putBoolean(Prefs.SCHEDULED_ALERTS, false).commit(),
                    "Silence scheduled and preview audio");
            RemoteKeys service = serviceSettings.connectPrayerService();
            check(RemoteKeys.isRunning(), "Background test uses the running service");
            home = test.startActivitySync(new Intent(test.getTargetContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            settings = (SettingsActivity) test.startActivitySync(new Intent(test.getTargetContext(), SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitFocus(settings);
            key(test, settings, KeyEvent.KEYCODE_DPAD_DOWN);
            key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
            focusTestRow(test, settings, "tests.open");
            key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
            focusTestRow(test, settings, "tests.background");
            key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
            key(test, settings, KeyEvent.KEYCODE_DPAD_DOWN);
            key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
            onMain(test, () -> {
                Object watch = field(service, "watch");
                check(watch != null && field(watch, "pendingTest") == null, "Cancel removes the delayed test");
            });
            key(test, settings, KeyEvent.KEYCODE_DPAD_UP);
            long start = SystemClock.elapsedRealtime();
            key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
            CompanionSettings remote = new CompanionSettings((CompanionApplication) settings.getApplication());
            check("accepted".equals(remote.command("tests.adhan-short", "").getString("status")), "Start a paired preview during the TV's delay");
            Activity paired = test.waitForMonitorWithTimeout(monitor, 5000);
            check(paired != null, "The paired preview opens before the delayed TV test");
            waitFocus(paired);
            check("accepted".equals(remote.command("tests.cancel", "").getString("status")), "Phone Stop accepts the paired preview");
            waitFocus(settings);
            monitor = test.addMonitor(AdhanPreviewActivity.class.getName(), null, false);
            test.getTargetContext().startActivity(new Intent(test.getContext(), UiContractAppFixture.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForeground(test, fixtureComponent, "The fixture interrupts Settings before delivery");
            Activity preview = test.waitForMonitorWithTimeout(monitor, 36_000);
            check(preview != null && SystemClock.elapsedRealtime() - start >= 29_000
                    && preview.getIntent().getIntExtra("prayer", -1) == PrayerDay.ASR && !preview.getIntent().getBooleanExtra("full", false),
                    "Service delivers the silent selected-prayer preview after 30 seconds");
            checkLocalPreview(test, remote, preview);
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            waitForeground(test, fixtureComponent, "Back returns to the interrupted fixture app");
            checkScheduledCallInterruptsPreview(test, prefs, fixtureComponent);
        } finally {
            Activity openedHome = home;
            SettingsActivity openedSettings = settings;
            onMain(test, () -> {
                RemoteKeys.cancelPrayerTest();
                CompanionApplication app = (CompanionApplication) test.getTargetContext().getApplicationContext();
                if (app.activity() instanceof AdhanPreviewActivity) app.activity().finish();
                if (openedSettings != null) openedSettings.finish();
                if (openedHome != null) openedHome.finish();
            });
            if (foreground(test, fixtureComponent)) DeviceTestSettings.shell(test, "input keyevent KEYCODE_BACK");
            serviceSettings.restoreAccessibility();
            test.removeMonitor(monitor);
        }
    }

    private static void checkScheduledCallInterruptsPreview(Instrumentation test, SharedPreferences prefs, String fixtureComponent) {
        check(!Prefs.adhan(test.getTargetContext()) && Prefs.adhanVolume(test.getTargetContext()) == 0, "Silent overlap fixture");
        AdhanPreviewActivity preview = (AdhanPreviewActivity) test.startActivitySync(
            AdhanPreviewActivity.intent(test.getTargetContext(), PrayerDay.ASR, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        NowActivity call = null;
        try {
            waitFocus(preview);
            onMain(test, () -> check("playing".equals(preview.companionPlayback()), "Full TV preview owns an active muted player"));
            check(prefs.edit().putBoolean(Prefs.SCHEDULED_ALERTS, true).commit(), "Enable the silent scheduled call");
            call = (NowActivity) test.startActivitySync(new Intent(test.getTargetContext(), NowActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(NowActivity.SCHEDULED_CALL, true).putExtra("prayer", PrayerDay.MAGHRIB));
            waitFocus(call);
            onMain(test, () -> check(preview.isFinishing() && "idle".equals(preview.companionPlayback()),
                "The scheduled call dismisses the preview and releases its player"));
            key(test, call, KeyEvent.KEYCODE_BACK);
            waitForeground(test, fixtureComponent, "Closing the scheduled call returns directly to the interrupted app");
        } finally {
            if (call != null) test.runOnMainSync(call::finish);
            test.runOnMainSync(preview::finish);
            check(prefs.edit().putBoolean(Prefs.SCHEDULED_ALERTS, false).commit(), "Restore the paused schedule");
        }
    }

    private static void checkLocalPreview(Instrumentation test, CompanionSettings remote, Activity preview) throws Exception {
        waitFocus(preview);
        check(!"adhan".equals(remote.remote().getJSONObject("media").getString("kind")), "A TV-local preview is outside paired media controls");
        check("accepted".equals(remote.command("tests.cancel", "").getString("status")), "Phone Stop while a TV preview is active");
        onMain(test, () -> check(!preview.isFinishing() && preview.hasWindowFocus(), "Phone Stop leaves the TV preview open"));
    }

    private static void focusTestRow(Instrumentation test, SettingsActivity settings, String id) {
        for (Object item : (List<?>) field(settings, "rows")) {
            SettingsActivity.Row row = (SettingsActivity.Row) item;
            if (row.contract.getId().equals(id)) {
                onMain(test, () -> check(row.tile.isFocused(), "D-pad focus reaches " + id));
                return;
            }
            key(test, settings, KeyEvent.KEYCODE_DPAD_DOWN);
        }
        throw new AssertionError("Missing test control: " + id);
    }

    private static boolean foreground(Instrumentation test, String component) {
        for (String line : DeviceTestSettings.shell(test, "dumpsys window").split("\n"))
            if (line.contains("mCurrentFocus=") && line.contains(component)) return true;
        return false;
    }

    private static void waitForeground(Instrumentation test, String component, String message) {
        long deadline = SystemClock.uptimeMillis() + 5000;
        while (!foreground(test, component)) {
            check(SystemClock.uptimeMillis() < deadline, message);
            SystemClock.sleep(50);
        }
    }

    private static void checkPrayerTests(Instrumentation test, SettingsActivity settings, SharedPreferences prefs,
                                         Set<String> bound, JSONObject layout) throws Exception {
        CompanionSettings remote = new CompanionSettings((CompanionApplication) settings.getApplication());
        int savedScale = Prefs.uiScale(settings), savedVolume = Prefs.adhanVolume(settings);
        check(prefs.edit().putInt(Prefs.ADHAN_VOLUME, 0).putInt("test_prayer", PrayerDay.FAJR).commit(), "Silent prayer test fixture");
        int parent = ((List<?>) field(settings, "rows")).size() - 1;
        for (int i = 0; i < parent; i++) key(test, settings, KeyEvent.KEYCODE_DPAD_DOWN);
        for (int scale : new int[] {80, 100, 150}) {
            onMain(test, () -> { Prefs.setUiScale(settings, scale); settings.loadSettings(null); settings.build(); });
            key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
            collect(test, settings, bound, "tests", layout);
            List<?> rows = (List<?>) field(settings, "rows");
            for (int i = 0; i < rows.size(); i++) {
                if (i > 0) key(test, settings, KeyEvent.KEYCODE_DPAD_DOWN);
                SettingsActivity.Row row = (SettingsActivity.Row) rows.get(i);
                onMain(test, () -> {
                    RectF viewport = inWindow((View) field(settings, "rowScroll"), false);
                    check(viewport.intersect(inWindow(settings.findViewById(android.R.id.content), false))
                        && row.tile.isFocused() && viewport.contains(inWindow(row.label, false)),
                        "Focused test label is visible at " + scale + ": " + row.contract.getId());
                });
                if (row.contract.getId().equals("tests.card")) {
                    checkTestCard(test, settings, row, scale);
                    continue;
                }
                if (scale != 100) continue;
                switch (row.contract.getId()) {
                    case "tests.prayer":
                        key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
                        test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
                        test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
                        test.waitForIdleSync();
                        check(Prefs.testPrayer(settings) == PrayerDay.DHUHR, "Prayer picker skips sunrise and saves Dhuhr");
                        key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
                        test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
                        key(test, settings, KeyEvent.KEYCODE_BACK);
                        check(Prefs.testPrayer(settings) == PrayerDay.DHUHR, "Back keeps the saved test prayer");
                        break;
                    case "tests.adhan-short":
                    case "tests.adhan-full":
                        Instrumentation.ActivityMonitor monitor = test.addMonitor(AdhanPreviewActivity.class.getName(), null, false);
                        try {
                            key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
                            Activity preview = test.waitForMonitorWithTimeout(monitor, 5000);
                            check(preview != null && preview.getTaskId() == settings.getTaskId()
                                && preview.getIntent().getIntExtra("prayer", -1) == PrayerDay.DHUHR
                                && preview.getIntent().getBooleanExtra("full", false) == row.contract.getId().equals("tests.adhan-full"),
                                "Silent Adhan preview opens with the chosen prayer and duration in the Settings task");
                            checkLocalPreview(test, remote, preview);
                            key(test, preview, KeyEvent.KEYCODE_BACK);
                            waitFocus(settings);
                            onMain(test, () -> check(row.tile.isFocused(), "Back from Adhan preview restores the originating row"));
                        } finally { test.removeMonitor(monitor); }
                        break;
                    default:
                        key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
                        onMain(test, () -> {
                            String message = ((TextView) field(settings, "saved")).getText().toString();
                            String expected = switch (row.contract.getId()) {
                                case "tests.background" -> RemoteKeys.isRunning() ? settings.t.testScheduled() : settings.t.testServiceUnavailable();
                                case "tests.cancel" -> settings.t.testCancelled();
                                case "tests.banner" -> RemoteKeys.isRunning() ? row.label() : settings.t.testServiceUnavailable();
                                default -> row.label();
                            };
                            check(message.equals(expected), "Test reports its result: " + row.contract.getId() + " / " + message);
                        });
                }
            }
            key(test, settings, KeyEvent.KEYCODE_BACK);
            onMain(test, () -> check(settings.getCurrentFocus() != null && settings.getCurrentFocus().getTag() instanceof SettingsActivity.Row
                && ((SettingsActivity.Row) settings.getCurrentFocus().getTag()).contract.getId().equals("tests.open"), "Back returns to Test reminders & adhan"));
        }
        check(prefs.edit().putInt(Prefs.ADHAN_VOLUME, savedVolume).putInt("ui_scale", savedScale).commit(), "Restore preview fixtures");
        onMain(test, () -> { settings.loadSettings(null); settings.build(); });
    }

    private static void checkTestCard(Instrumentation test, SettingsActivity settings, SettingsActivity.Row row, int scale) {
        key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
        onMain(test, () -> {
            android.app.AlertDialog dialog = (android.app.AlertDialog) field(settings, "testCard");
            PrayerDay day = new PrayerDay(settings, new java.util.Date());
            int prayer = Prefs.testPrayer(settings);
            View decor = dialog.getWindow().getDecorView();
            TextView title = matchingText(decor, settings.t.prayerNamesFor(day.friday)[prayer]);
            check(dialog.isShowing() && title != null, "The real reminder card names the selected prayer");
            View card = (View) title.getParent();
            check(card.getScaleX() == scale / 100f && card.getScaleY() == scale / 100f
                && card.getLayoutDirection() == (settings.t.ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR),
                "The reminder card scales and preserves direction at " + scale + "%");
            check(title.getLayout() != null && title.getLayout().getHeight() <= title.getHeight()
                && inWindow(decor, false).contains(inWindow(title, false)), "The reminder card title fits at " + scale + "%");
            check(dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).isFocused(), "D-pad focus reaches the dialog action");
        });
        // A button can have local focus before Android routes remote keys to the dialog window.
        android.app.AlertDialog shown = (android.app.AlertDialog) field(settings, "testCard");
        View window = shown.getWindow().getDecorView();
        long ready = SystemClock.uptimeMillis() + 5000;
        while (!window.hasWindowFocus() && SystemClock.uptimeMillis() < ready) SystemClock.sleep(25);
        check(window.hasWindowFocus(), "Reminder dialog receives remote input at " + scale + "%");
        test.sendKeyDownUpSync(scale == 150 ? KeyEvent.KEYCODE_DPAD_CENTER : KeyEvent.KEYCODE_BACK);
        long deadline = SystemClock.uptimeMillis() + 5000;
        while (field(settings, "testCard") != null && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(25);
        waitFocus(settings);
        onMain(test, () -> check(field(settings, "testCard") == null && row.tile.isFocused(), "Closing the card restores its test row"));
    }

    private static TextView matchingText(View view, String text) {
        if (view instanceof TextView label && label.getText().toString().contains(text)) return label;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView label = matchingText(group.getChildAt(i), text);
                if (label != null) return label;
            }
        }
        return null;
    }

    static void runDockTimeout(Instrumentation test) {
        SharedPreferences prefs = Prefs.of(test.getTargetContext());
        Map<String, ?> saved = prefs.getAll();
        DeviceTestSettings serviceSettings = new DeviceTestSettings(test);
        PrayerDock[] dock = new PrayerDock[1];
        boolean[] stopped = {false};
        Bundle result = new Bundle();
        int code = Activity.RESULT_CANCELED;
        try {
            DeviceTestSettings.quietService(prefs);
            RemoteKeys service = serviceSettings.connectPrayerService();
            onMain(test, () -> {
                prefs.edit().putString("dock_mode", "tab").putString(Prefs.DOCK_TIMEOUT, "10").apply();
                dock[0] = new PrayerDock(service);
                foregroundApp(dock[0]);
                dock[0].toggle();
                expanded(dock[0]);
                prefs.edit().putString(Prefs.DOCK_TIMEOUT, "0").apply();
            });
            SystemClock.sleep(11000);
            onMain(test, () -> {
                check(expanded(dock[0]).isAttachedToWindow(), "Manual keeps the real window attached");
                prefs.edit().putString(Prefs.DOCK_TIMEOUT, "10").apply();
            });
            SystemClock.sleep(6000);
            onMain(test, () -> key(expanded(dock[0]), KeyEvent.KEYCODE_DPAD_RIGHT));
            SystemClock.sleep(5000);
            onMain(test, () -> expanded(dock[0]));
            SystemClock.sleep(6000);
            onMain(test, () -> {
                passive(dock[0]);
                dock[0].toggle();
                View root = expanded(dock[0]);
                ArrayList<View> inputs = new ArrayList<>();
                root.findViewsWithText(inputs, Screen.loadText(test.getTargetContext()).inputsTitle(), View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
                check(inputs.size() == 1 && inputs.get(0).performClick(), "Open the nested input picker");
            });
            SystemClock.sleep(11000);
            onMain(test, () -> {
                View picker = window(dock[0]);
                check(picker != null && picker.isAttachedToWindow() && "inputs".equals(field(dock[0], "page")), "Input picker stays open");
                key(picker, KeyEvent.KEYCODE_BACK);
                expanded(dock[0]);
            });
            SystemClock.sleep(11000);
            onMain(test, () -> {
                passive(dock[0]);
                prefs.edit().putString("dock_mode", "hidden").apply();
                dock[0].toggle();
                expanded(dock[0]);
            });
            SystemClock.sleep(11000);
            onMain(test, () -> {
                check(window(dock[0]) == null, "Hidden mode closes without a passive tab");
                prefs.edit().putString("dock_mode", "tab").apply();
                dock[0].toggle();
                dock[0].stop();
                stopped[0] = true;
            });
            SystemClock.sleep(11000);
            onMain(test, () -> check(window(dock[0]) == null, "A stopped dock cannot recreate a tab at its old deadline"));
            result.putString("stream", "PASS: prayer bar Manual, key reset, timed collapse, nested input picker, passive tab and service teardown.\n");
            code = Activity.RESULT_OK;
        } catch (Throwable error) {
            result.putString("stream", android.util.Log.getStackTraceString(error));
        } finally {
            onMain(test, () -> {
                if (dock[0] != null && !stopped[0]) dock[0].stop();
            });
            serviceSettings.restoreAccessibility();
            UiScaleDeviceCheck.restore(prefs, saved);
        }
        test.finish(code, result);
    }

    @SuppressWarnings("deprecation")
    private static void foregroundApp(PrayerDock dock) {
        AccessibilityEvent event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
        event.setPackageName("tv.miqat.fixture");
        event.setClassName("FixtureActivity");
        dock.onWindow(event);
        event.recycle();
    }

    private static View window(PrayerDock dock) { return (View) field(dock, "window"); }

    private static View expanded(PrayerDock dock) {
        View root = window(dock);
        check(root != null && root.getParent() != null && "dock".equals(field(dock, "page"))
            && ((WindowManager.LayoutParams) root.getLayoutParams()).type == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            "Expanded prayer bar is an accessibility overlay");
        return root;
    }

    private static void passive(PrayerDock dock) {
        View root = window(dock);
        check(root != null && root.isAttachedToWindow() && "".equals(field(dock, "page"))
            && (((WindowManager.LayoutParams) root.getLayoutParams()).flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0,
            "Inactivity restores the non-focusable prayer tab");
    }

    private static void key(View root, int code) {
        root.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        root.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    private static void checkDockTimeout(Instrumentation test, SettingsActivity settings, SharedPreferences prefs) throws InterruptedException {
        int previousScale = Prefs.uiScale(settings);
        check(prefs.edit().remove(Prefs.DOCK_TIMEOUT).commit(), "Use the existing-install default");
        for (int scale : new int[] {80, 100, 150}) {
            onMain(test, () -> { Prefs.setUiScale(settings, scale); settings.loadSettings(null); settings.build(); });
            SettingsActivity.Row row = focusDockTimeout(test, settings);
            CountDownLatch frame = new CountDownLatch(1);
            onMain(test, () -> {
                row.tile.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                    @Override public boolean onPreDraw() {
                        row.tile.getViewTreeObserver().removeOnPreDrawListener(this);
                        frame.countDown();
                        return true;
                    }
                });
                row.tile.postInvalidateOnAnimation();
            });
            check(frame.await(2, TimeUnit.SECONDS), "Prayer bar timeout row is laid out for drawing");
            onMain(test, () -> {
                check(row.selected() == 0 && row.label.getText().equals(settings.t.dockAutoHide()), "Manual default and localized label");
                ViewGroup track = (ViewGroup) row.control.getChildAt(0);
                String[] labels = settings.t.dockAutoHideChoices();
                check(track.getChildCount() == labels.length, "One segment per duration");
                for (int i = 0; i < labels.length; i++) {
                    TextView label = (TextView) track.getChildAt(i);
                    android.graphics.Rect visible = new android.graphics.Rect();
                    RectF bounds = inWindow(label, false);
                    boolean shown = label.getGlobalVisibleRect(visible);
                    check(label.getText().toString().contentEquals(settings.t.d(labels[i])) && label.getWidth() > 0
                        && shown && visible.width() >= bounds.width() - 2
                        && visible.height() >= bounds.height() - 2 && label.getLayout().getEllipsisCount(0) == 0,
                        "Entire timeout choice visible at " + scale + "%: " + labels[i] + " " + visible + " of " + bounds);
                }
            });
            int next = settings.t.ar ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
            int previous = settings.t.ar ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
            for (String value : new String[] {"10", "20", "30"}) {
                key(test, settings, next);
                check(prefs.getString(Prefs.DOCK_TIMEOUT, "").equals(value) && row.keys()[row.selected()].equals(value),
                    "Remote immediately saves timeout " + value);
            }
            key(test, settings, KeyEvent.KEYCODE_BACK);
            SettingsActivity.Row reopened = focusDockTimeout(test, settings);
            check(reopened.selected() == 3, "Re-entering Display preserves 30 seconds");
            for (int i = 0; i < 3; i++) key(test, settings, previous);
            check(prefs.getString(Prefs.DOCK_TIMEOUT, "").equals("0") && reopened.tile.isFocused(), "Remote saves Manual and retains focus");
            key(test, settings, KeyEvent.KEYCODE_BACK);
            Bundle progress = new Bundle();
            progress.putString("stream", "PASS: prayer bar timeout choices " + (settings.t.ar ? "ar " : "en ") + scale + "%\n");
            test.sendStatus(0, progress);
        }
        onMain(test, () -> { Prefs.setUiScale(settings, previousScale); settings.loadSettings(null); settings.build(); });
        test.waitForIdleSync();
    }

    private static SettingsActivity.Row focusDockTimeout(Instrumentation test, SettingsActivity settings) {
        key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
        List<?> rows = (List<?>) field(settings, "rows");
        for (Object item : rows) {
            SettingsActivity.Row row = (SettingsActivity.Row) item;
            if ("display.bar-timeout".equals(row.contract.getId())) {
                check(row.tile.isFocused(), "Remote reaches the prayer bar timeout");
                return row;
            }
            key(test, settings, KeyEvent.KEYCODE_DPAD_DOWN);
        }
        throw new AssertionError("Display contains the prayer bar timeout");
    }

    private static void checkAppearanceHome(Instrumentation test, SettingsActivity activity, SharedPreferences prefs) {
        boolean hadScale = prefs.contains("ui_scale");
        int previousScale = prefs.getInt("ui_scale", 100);
        Activity launcher = null;
        try {
            for (int scale : new int[] {80, 100, 150}) {
                check(prefs.edit().putInt("ui_scale", scale).commit(), "Set Appearance Home test size");
                onMain(test, () -> {
                    activity.loadSettings(null);
                    activity.build();
                    ((FocusTile[]) field(activity, "nav"))[3].requestFocus();
                });
                key(test, activity, KeyEvent.KEYCODE_DPAD_CENTER);
                int[] rows = new int[1];
                onMain(test, () -> rows[0] = ((List<?>) field(activity, "rows")).size());
                for (int index = 1; index < rows[0] - 2; index++) key(test, activity, KeyEvent.KEYCODE_DPAD_DOWN);
                onMain(test, () -> {
                    SettingsActivity.Row home = appearanceRow(activity, rows[0] - 1);
                    check(home.contract.getId().equals("appearance.home") && home.tile.isFocused()
                            && activity.t.home().contentEquals(home.label.getText()), "Home is reachable at " + scale + "%");
                    RectF viewport = inWindow((ScrollView) field(activity, "rowScroll"), false);
                    check(viewport.intersect(inWindow(activity.findViewById(android.R.id.content), false)), "Appearance viewport is visible");
                    viewport.inset(-1f, -1f);
                    check(viewport.contains(inWindow(home.tile, true)), "Home is fully visible at " + scale + "%");
                });
                if (scale != 150) key(test, activity, KeyEvent.KEYCODE_BACK);
            }
            Instrumentation.ActivityMonitor monitor = test.addMonitor(MainActivity.class.getName(), null, false);
            try {
                key(test, activity, KeyEvent.KEYCODE_DPAD_CENTER);
                launcher = test.waitForMonitorWithTimeout(monitor, 5000);
                check(launcher != null, "Home shortcut launches the launcher");
                waitFocus(launcher);
                onMain(test, () -> check(activity.isFinishing(), "Home shortcut leaves Settings"));
            } finally {
                test.removeMonitor(monitor);
            }
        } finally {
            if (launcher != null) test.runOnMainSync(launcher::finish);
            test.waitForIdleSync();
            SharedPreferences.Editor restore = prefs.edit();
            if (hadScale) restore.putInt("ui_scale", previousScale); else restore.remove("ui_scale");
            check(restore.commit(), "Restore Appearance Home test size");
        }
    }

    private static void checkScheduledAlerts(Instrumentation test, SettingsActivity settings, SharedPreferences prefs) {
        int originalSize = Prefs.uiScale(settings);
        int enter = settings.t.ar ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
        check(Prefs.scheduledAlerts(settings) && !prefs.contains(Prefs.SCHEDULED_ALERTS), "Existing TV settings default to enabled");
        check(prefs.edit().putInt("remind", 20).putBoolean("remind_voice", false)
            .putBoolean("bell_0", true).putBoolean("bell_2", false).commit(), "Independent reminder preferences");
        for (int scale : new int[] {80, 100, 150}) {
            onMain(test, () -> { Prefs.setUiScale(settings, scale); settings.loadSettings(null); settings.build(); });
            test.waitForIdleSync();
            key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
            key(test, settings, KeyEvent.KEYCODE_BACK);
            key(test, settings, enter);
            onMain(test, () -> {
                SettingsActivity.Row row = (SettingsActivity.Row) settings.getCurrentFocus().getTag();
                View toggle = row.control.getChildAt(0);
                RectF visible = inWindow((View) field(settings, "rowScroll"), false);
                check(visible.intersect(inWindow(settings.findViewById(android.R.id.content), false))
                    && visible.contains(inWindow(row.label, false)) && visible.contains(inWindow(toggle, false)),
                    "Scheduled alerts label and switch fit at " + scale);
                check(row.contract.getId().equals("reminders.enabled") && toggle instanceof ToggleView
                    && !(boolean) field(toggle, "on") && !prefs.getBoolean(Prefs.SCHEDULED_ALERTS, true),
                    "Scheduled alerts stay off after Back and re-entry");
                for (Object item : (List<?>) field(settings, "rows")) {
                    SettingsActivity.Row child = (SettingsActivity.Row) item;
                    check(child.tile.isEnabled() && child.tile.isFocusable(), child.contract.getId() + " remains accessible while paused");
                }
            });
            key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
            onMain(test, () -> {
                SettingsActivity.Row row = (SettingsActivity.Row) settings.getCurrentFocus().getTag();
                check(row.on() && (boolean) field(row.control.getChildAt(0), "on") && prefs.getBoolean(Prefs.SCHEDULED_ALERTS, false),
                    "Scheduled alerts save immediately and keep focus");
            });
            check(Prefs.remindMinutes(settings) == 20 && !Prefs.remindVoice(settings) && Prefs.bell(settings, 0)
                && !Prefs.bell(settings, 2), "Pause and resume preserve the selected lead, speech and bells");
        }
        onMain(test, () -> { Prefs.setUiScale(settings, originalSize); settings.loadSettings(null); settings.build(); });
    }

    private static void checkDigits(Instrumentation test, SettingsActivity settings, SharedPreferences prefs, String language) {
        boolean arabic = language.equals("ar");
        int next = arabic ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
        int previous = arabic ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
        int originalScale = Prefs.uiScale(settings);
        key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
        key(test, settings, KeyEvent.KEYCODE_DPAD_DOWN);
        onMain(test, () -> check(displayRow(settings, "display.digits").selected() == 0 && settings.t.d("12").equals(arabic ? "١٢" : "12"),
            "Unset and legacy empty digits follow the selected language"));
        for (int scale : new int[] {80, 100, 150}) {
            onMain(test, () -> { Prefs.setUiScale(settings, scale); settings.loadSettings(null); settings.build(); });
            test.waitForIdleSync();
            onMain(test, () -> {
                SettingsActivity.Row row = displayRow(settings, "display.digits");
                check(row.tile.isFocused(), "Digits keeps focus at " + scale);
                ViewGroup segments = (ViewGroup) row.control.getChildAt(0);
                String[] labels = {arabic ? "تلقائي" : "Automatic", "0123", "٠١٢٣"};
                RectF viewport = inWindow((View) field(settings, "rowScroll"), false);
                check(viewport.intersect(inWindow(settings.findViewById(android.R.id.content), false)), "Visible settings list");
                check(segments.getChildCount() == labels.length, "Three digit choices at " + scale);
                for (int i = 0; i < labels.length; i++) {
                    TextView segment = (TextView) segments.getChildAt(i);
                    check(segment.getText().toString().equals(labels[i]) && viewport.contains(inWindow(segment, false))
                        && segment.getLayout() != null && segment.getLayout().getEllipsisCount(0) == 0,
                        "Visible digit choice " + labels[i] + " at " + scale);
                }
            });
            key(test, settings, next);
            checkDigitMode(test, settings, prefs, "western", scale == 100);
            key(test, settings, next);
            checkDigitMode(test, settings, prefs, "eastern", scale == 100);
            key(test, settings, previous);
            key(test, settings, previous);
            checkDigitMode(test, settings, prefs, "auto", scale == 100);
        }
        key(test, settings, KeyEvent.KEYCODE_BACK);
        key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
        key(test, settings, KeyEvent.KEYCODE_DPAD_DOWN);
        checkDigitMode(test, settings, prefs, "auto", false);
        onMain(test, () -> { Prefs.setUiScale(settings, originalScale); settings.loadSettings(null); settings.build(); });
        key(test, settings, KeyEvent.KEYCODE_BACK);
    }

    private static SettingsActivity.Row displayRow(SettingsActivity settings, String id) {
        for (Object item : (List<?>) field(settings, "rows")) {
            SettingsActivity.Row row = (SettingsActivity.Row) item;
            if (id.equals(row.contract.getId())) return row;
        }
        throw new AssertionError("Missing Display row " + id);
    }

    private static void checkDigitMode(Instrumentation test, SettingsActivity settings, SharedPreferences prefs,
                                       String mode, boolean changeLanguage) {
        onMain(test, () -> {
            boolean originalArabic = settings.t.ar;
            for (int i = 0; i < (changeLanguage ? 3 : 1); i++) {
                boolean arabic = i == 1 ? !originalArabic : originalArabic;
                if (i > 0) displayRow(settings, "display.language").select(arabic ? 1 : 2);
                SettingsActivity.Row digits = displayRow(settings, "display.digits");
                check(mode.equals(prefs.getString("digits", "")) && mode.equals(digits.keys()[digits.selected()]),
                    "The saved digit choice remains selected: " + mode);
                boolean eastern = mode.equals("eastern") || mode.equals("auto") && arabic;
                String expected = tv.miqat.core.DisplayText.INSTANCE.digits(Prefs.uiScale(settings) + "%", eastern);
                TextView size = (TextView) displayRow(settings, "display.size").control.getChildAt(1);
                check(settings.t.ar == arabic && expected.contentEquals(size.getText()),
                    "Rendered interface size for " + mode + " in " + (arabic ? "ar" : "en"));
            }
        });
    }

    private static void checkCityMethod(Instrumentation test, SettingsActivity settings, SharedPreferences prefs) {
        int previousScale = Prefs.uiScale(settings);
        String previousCity = prefs.getString("city", null), previousMethod = prefs.getString("method", null), previousSchool = prefs.getString("madhab", null);
        for (int scale : new int[] {80, 100, 150}) {
            onMain(test, () -> {
                prefs.edit().putString("city", "cairo").putString("method", "EGYPTIAN").apply();
                Prefs.setUiScale(settings, scale);
                settings.loadSettings(null);
                settings.build();
            });
            key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
            key(test, settings, KeyEvent.KEYCODE_DPAD_DOWN);
            SettingsActivity.Row method = (SettingsActivity.Row) settings.getCurrentFocus().getTag();
            check(method.contract.getId().equals("prayer.method"), "Remote focuses the calculation method");
            key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
            checkMethodOption(test, settings, "EGYPTIAN", settings.t.methodName(PrayerMethod.EGYPTIAN));
            methodPickerKey(test, KeyEvent.KEYCODE_DPAD_UP);
            checkMethodOption(test, settings, "city-default", settings.t.cityDefaultMethod());
            methodPickerKey(test, KeyEvent.KEYCODE_BACK);
            check(method.tile.isFocused() && "EGYPTIAN".equals(prefs.getString("method", null)), "Back preserves a legacy explicit method");
            key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
            methodPickerKey(test, KeyEvent.KEYCODE_DPAD_UP);
            methodPickerKey(test, KeyEvent.KEYCODE_DPAD_CENTER);
            check(method.tile.isFocused() && method.value().equals(settings.t.cityDefaultMethod()) && !prefs.contains("method"),
                "City default saves immediately and returns focus");
            ContentValues location = new ContentValues();
            location.put("name", "city");
            location.put("value", "makkah");
            Uri setup = Uri.parse("content://tv.miqat.home.setup/settings");
            check(setup.equals(settings.getContentResolver().insert(setup, location)) && Prefs.city(settings).id.equals("makkah")
                && !prefs.contains("method") && Prefs.method(settings) == PrayerMethod.UMM_AL_QURA, "Setup city changes preserve City default");
            java.util.Date now = new java.util.Date();
            PrayerDay expected = new PrayerDay(now, Prefs.where(settings), PrayerMethod.UMM_AL_QURA, Prefs.madhab(settings),
                Prefs.hijriOffset(settings), Prefs.prayerOffsets(settings), Prefs.zoneOverride(settings));
            check(java.util.Arrays.equals(new PrayerDay(settings, now).times, expected.times), "All six prayers use the new city's method");
            key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
            checkMethodOption(test, settings, "city-default", settings.t.cityDefaultMethod());
            methodPickerKey(test, KeyEvent.KEYCODE_DPAD_DOWN);
            methodPickerKey(test, KeyEvent.KEYCODE_DPAD_DOWN);
            checkMethodOption(test, settings, "UMM_AL_QURA", settings.t.methodName(PrayerMethod.UMM_AL_QURA));
            methodPickerKey(test, KeyEvent.KEYCODE_DPAD_CENTER);
            check(method.tile.isFocused() && "UMM_AL_QURA".equals(prefs.getString("method", null)),
                "Choosing the recommended method by name stores an explicit selection");
            key(test, settings, KeyEvent.KEYCODE_BACK);
            Bundle progress = new Bundle();
            progress.putString("stream", "PASS: city-default method " + (settings.t.ar ? "ar " : "en ") + scale + "%\n");
            test.sendStatus(0, progress);
        }
        onMain(test, () -> {
            prefs.edit().putString("city", previousCity).putString("method", previousMethod).putString("madhab", previousSchool).apply();
            Prefs.setUiScale(settings, previousScale);
            settings.loadSettings(null);
            settings.build();
        });
        test.waitForIdleSync();
    }

    private static void methodPickerKey(Instrumentation test, int key) {
        test.sendKeyDownUpSync(key);
        test.waitForIdleSync();
    }

    private static void checkMethodOption(Instrumentation test, SettingsActivity settings, String id, String label) {
        onMain(test, () -> {
            View focused = settings.getCurrentFocus();
            check(focused != null && focused.getTag() instanceof String[]
                && java.util.Arrays.equals((String[]) focused.getTag(), new String[] {"prayer.method", id})
                && label.equals(firstText(focused)), "Focused calculation method: " + label);
            RectF bounds = inWindow(focused, false);
            android.graphics.Rect visible = new android.graphics.Rect();
            check(focused.getGlobalVisibleRect(visible) && visible.width() >= bounds.width() - 2
                && visible.height() >= bounds.height() - 2, "Focused calculation method is fully visible: " + label);
        });
    }

    private static void checkRadioPlayback(Instrumentation test, SettingsActivity settings, SharedPreferences prefs) throws Exception {
        boolean hadScale = prefs.contains("ui_scale");
        int savedScale = Prefs.uiScale(settings);
        java.lang.reflect.Field wanted = Radio.class.getDeclaredField("wanted");
        wanted.setAccessible(true);
        check(!wanted.getBoolean(null), "Radio fixture starts with no listening session");
        try {
            for (int scale : new int[] {80, 100, 150}) {
                Prefs.setUiScale(settings, scale);
                onMain(test, () -> {
                    settings.loadSettings(null);
                    settings.build();
                    ((FocusTile[]) field(settings, "nav"))[2].requestFocus();
                });
                key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
                key(test, settings, KeyEvent.KEYCODE_DPAD_DOWN);
                onMain(test, () -> {
                    SettingsActivity.Row radio = appearanceRow(settings, 1);
                    check(radio.contract.getId().equals("radio.playback") && radio.tile.isFocused()
                        && !radio.on() && settings.t.sectionRadio().contentEquals(radio.label.getText()),
                        "Localized Radio switch starts off and is reachable at " + scale + "%");
                    RectF viewport = inWindow((ScrollView) field(settings, "rowScroll"), false);
                    check(viewport.intersect(inWindow(settings.findViewById(android.R.id.content), false)), "Radio viewport is visible");
                    viewport.inset(-1f, -1f);
                    check(viewport.contains(inWindow(radio.tile, true)), "Radio switch fits at " + scale + "%");
                });
                wanted.setBoolean(null, true);
                key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
                check(!Radio.on(), "Switching off clears the current request without persisting a setting");
                onMain(test, () -> check(appearanceRow(settings, 1).tile.isFocused(), "Radio switch keeps focus"));
                key(test, settings, KeyEvent.KEYCODE_BACK);
            }
        } finally {
            wanted.setBoolean(null, false);
            SharedPreferences.Editor restore = prefs.edit();
            if (hadScale) restore.putInt("ui_scale", savedScale); else restore.remove("ui_scale");
            check(restore.commit(), "Restore Radio test size");
            onMain(test, () -> { settings.loadSettings(null); settings.build(); });
        }
    }

    private static void checkClockScreen(Instrumentation test, SettingsActivity settings, SharedPreferences prefs) {
        boolean hadScale = prefs.contains("ui_scale");
        int savedScale = Prefs.uiScale(settings);
        try {
            for (int scale : new int[] {80, 100, 150}) {
                Prefs.setUiScale(settings, scale);
                onMain(test, () -> {
                    settings.loadSettings(null);
                    settings.build();
                    ((FocusTile[]) field(settings, "nav"))[4].requestFocus();
                });
                key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
                int last = ((List<?>) field(settings, "rows")).size() - 1;
                for (int index = 0; index < last; index++) key(test, settings, KeyEvent.KEYCODE_DPAD_DOWN);
                onMain(test, () -> {
                    SettingsActivity.Row clock = appearanceRow(settings, last);
                    check(clock.contract.getId().equals("display.open-clock") && clock.tile.isFocused()
                        && settings.t.clockScreen().contentEquals(clock.label.getText()), "Clock screen is reachable at " + scale + "%");
                });
                Instrumentation.ActivityMonitor monitor = test.addMonitor(ClockActivity.class.getName(), null, false);
                ClockActivity clock;
                try {
                    key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
                    clock = (ClockActivity) test.waitForMonitorWithTimeout(monitor, 5000);
                } finally { test.removeMonitor(monitor); }
                check(clock != null, "Display & controls opens the clock screen");
                waitFocus(clock);
                onMain(test, () -> {
                    MiqatClockFace face = clock.root.findViewWithTag("clock.face");
                    TextView time = face.findViewWithTag("clock.time");
                    RectF viewport = inWindow(clock.findViewById(android.R.id.content), false);
                    check(time.length() > 0 && face.getLayoutDirection() == settings.root.getLayoutDirection()
                        && viewport.contains(inWindow(face, false)), "Clock contents fit and follow layout direction at " + scale + "%");
                    if (scale == 100) checkClockZones(clock, face, prefs);
                });
                test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
                waitFocus(settings);
                onMain(test, () -> check(appearanceRow(settings, last).tile.isFocused(), "Back restores focus to Clock screen"));
                key(test, settings, KeyEvent.KEYCODE_BACK);
            }
        } finally {
            SharedPreferences.Editor restore = prefs.edit();
            if (hadScale) restore.putInt("ui_scale", savedScale); else restore.remove("ui_scale");
            check(restore.commit(), "Restore clock screen fixture size");
            onMain(test, () -> { settings.loadSettings(null); settings.build(); });
        }
    }

    private static void checkClockZones(ClockActivity clock, MiqatClockFace face, SharedPreferences prefs) {
        String savedZone = prefs.getString(Prefs.PRAYER_ZONE, null);
        String savedClock = prefs.getString("clock", null);
        Date instant = Date.from(Instant.parse("2026-11-13T06:00:00Z"));
        TextView time = face.findViewWithTag("clock.time");
        TextView date = face.findViewWithTag("clock.date");
        TextView next = face.findViewWithTag("clock.next");
        try {
            for (String offset : List.of("-720", "840")) {
                prefs.edit().putString(Prefs.PRAYER_ZONE, offset).putString("clock", "24").apply();
                face.reset();
                face.update(instant);
                PrayerDay day = face.prayerDay();
                boolean thursday = "-720".equals(offset);
                String weekday = thursday ? (clock.t.ar ? "الخميس" : "Thursday") : (clock.t.ar ? "الجمعة" : "Friday");
                String nextPrayer = clock.t.prayerNamesFor(day.friday)[day.upcomingIndex] + " "
                    + Screen.clock(clock.t, day.upcomingTime, true, 1f, Prefs.zone(clock));
                check(clock.t.d(thursday ? "18:00" : "20:00").contentEquals(time.getText())
                    && date.getText().toString().startsWith(weekday) && nextPrayer.contentEquals(next.getContentDescription()),
                    "Clock time, weekday and next prayer follow the selected zone " + offset);
            }
        } finally {
            prefs.edit().putString(Prefs.PRAYER_ZONE, savedZone).putString("clock", savedClock).apply();
            face.reset();
            clock.onTick();
        }
    }

    private static void checkPrayerZone(Instrumentation test, SettingsActivity settings, SharedPreferences prefs) {
        int previousScale = Prefs.uiScale(settings);
        String previousZone = prefs.getString(Prefs.PRAYER_ZONE, null);
        java.util.TimeZone system = java.util.TimeZone.getDefault();
        java.util.Date instant = java.util.Date.from(java.time.Instant.parse("2026-11-13T06:00:00Z"));
        for (int scale : new int[] {80, 100, 150}) {
            onMain(test, () -> {
                prefs.edit().remove(Prefs.PRAYER_ZONE).apply();
                Prefs.setUiScale(settings, scale);
                settings.loadSettings(null);
                settings.build();
            });
            key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
            List<?> rows = (List<?>) field(settings, "rows");
            for (Object item : rows) {
                if (((SettingsActivity.Row) item).contract.getId().equals("prayer.zone")) break;
                key(test, settings, KeyEvent.KEYCODE_DPAD_DOWN);
            }
            SettingsActivity.Row row = (SettingsActivity.Row) settings.getCurrentFocus().getTag();
            check(row.contract.getId().equals("prayer.zone") && row.value().equals(settings.t.systemTimeZone()) && Prefs.zone(settings).equals(system),
                "Default uses the TV's zone");
            key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
            zoneOption(test, settings, "system", settings.t.systemTimeZone());
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
            test.waitForIdleSync();
            zoneOption(test, settings, "-720", settings.t.d("UTC−12:00"));
            key(test, settings, KeyEvent.KEYCODE_BACK);
            check(!prefs.contains(Prefs.PRAYER_ZONE) && row.tile.isFocused(), "Back cancels and restores focus");
            key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
            test.waitForIdleSync();
            check(row.tile.isFocused() && prefs.getString(Prefs.PRAYER_ZONE, "").equals("-720")
                && java.util.TimeZone.getDefault().equals(system), "Time zone saves immediately and the TV clock stays unchanged");
            PrayerDay day = new PrayerDay(settings, instant);
            check(!day.friday && Screen.clock(settings.t, instant, true, 1f, day.zone).toString().equals(settings.t.d("18:00"))
                && settings.time(instant, 1f).toString().equals(Screen.clock(settings.t, instant, settings.h24, 1f, day.zone).toString())
                && settings.gregorian(instant).contains(settings.t.ar ? "الخميس" : "Thursday")
                && OnlinePrayer.current(settings, instant).date.equals(java.time.LocalDate.of(2026, 11, 12)),
                "Prayer clock, weekday and online request agree on Thursday evening");
            key(test, settings, KeyEvent.KEYCODE_DPAD_CENTER);
            zoneOption(test, settings, "-720", settings.t.d("UTC−12:00"));
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP);
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
            test.waitForIdleSync();
            check(row.tile.isFocused() && Prefs.zone(settings).equals(system), "Re-selecting TV time zone follows the system");
            key(test, settings, KeyEvent.KEYCODE_BACK);
            Bundle progress = new Bundle();
            progress.putString("stream", "PASS: prayer time zone " + (settings.t.ar ? "ar " : "en ") + scale + "%\n");
            test.sendStatus(0, progress);
        }
        onMain(test, () -> {
            prefs.edit().putString(Prefs.PRAYER_ZONE, previousZone).apply();
            Prefs.setUiScale(settings, previousScale);
            settings.loadSettings(null);
            settings.build();
        });
        test.waitForIdleSync();
    }

    private static void zoneOption(Instrumentation test, SettingsActivity settings, String key, String label) {
        onMain(test, () -> {
            View option = settings.getCurrentFocus();
            check(option != null && option.getTag() instanceof String[]
                && java.util.Arrays.equals((String[]) option.getTag(), new String[] {"prayer.zone", key})
                && label.equals(firstText(option)), "Focused time zone " + label);
            RectF bounds = inWindow(option, false);
            android.graphics.Rect visible = new android.graphics.Rect();
            check(option.getGlobalVisibleRect(visible) && visible.width() >= bounds.width() - 2 && visible.height() >= bounds.height() - 2,
                "Time-zone choice fits in the viewport");
        });
    }

    private static void checkAbout(Instrumentation test, SettingsActivity settings, Set<String> bound, JSONObject layout) throws Exception {
        Instrumentation.ActivityMonitor monitor = test.addMonitor(AboutActivity.class.getName(), null, false);
        AboutActivity about = null;
        try {
            onMain(test, () -> {
                for (Object item : (Iterable<?>) field(settings, "rows")) {
                    SettingsActivity.Row row = (SettingsActivity.Row) item;
                    if (row.contract.getId().equals("device.about")) {
                        row.tile.performClick();
                        return;
                    }
                }
                throw new AssertionError("Device settings must contain an About row");
            });
            about = (AboutActivity) test.waitForMonitorWithTimeout(monitor, 5000);
            check(about != null, "Device settings opens About");
            AboutActivity opened = about;
            waitFocus(opened);
            test.waitForIdleSync();
            String version = settings.getPackageManager().getPackageInfo(settings.getPackageName(), 0).versionName;
            onMain(test, () -> {
                List<String> controls = controls(opened.root);
                checkOrder("about", controls, layout);
                bound.addAll(controls);
                for (String id : controls)
                    if (opened.root.findViewWithTag(id) instanceof Switch toggle) check(String.valueOf(toggle.isChecked()).equals(layout.optJSONObject(id).optString("default")),
                            "Wrong fresh About default: " + id);
                TextView name = opened.root.findViewWithTag("about.version");
                check(name.getText().toString().contains(version), "About must show the installed TV version");
                check(opened.root.findViewWithTag("about.github") != null, "About shows the GitHub feedback QR");
                check(opened.root.findViewWithTag("about.check-updates").isFocusable(), "Sideloaded TV has a manual update check");
                check(opened.root.findViewWithTag("about.changelog").isFocusable(), "TV About offers a changelog");
                check(opened.root.findViewWithTag("about.credits").isFocusable(), "TV About offers credits");
                check(!opened.root.findViewWithTag("about.email").isEnabled(), "Email feedback must be disabled");
            });
            atInterfaceScales(Prefs.of(opened), scale -> {
                onMain(test, () -> { opened.loadSettings(null); opened.build(); });
                test.waitForIdleSync();
                onMain(test, () -> aboutFits(opened, scale));
                aboutPages(test, opened, scale);
            });
            checkDailyUpdate(test, opened);
        } finally {
            if (about != null) onMain(test, about::finish);
            test.removeMonitor(monitor);
        }
        waitFocus(settings);
        aboutAfterUpdate(test, settings);
        waitFocus(settings);
    }

    static void checkDailyStartup(Instrumentation test) {
        Context context = test.getTargetContext();
        JobScheduler jobs = context.getSystemService(JobScheduler.class);
        JobInfo original = jobs.getPendingJob(UpdateJob.DAILY);
        SharedPreferences prefs = Prefs.of(context);
        boolean present = prefs.contains(AboutActivity.AUTO_UPDATES);
        boolean enabled = prefs.getBoolean(AboutActivity.AUTO_UPDATES, false);
        Activity home = null;
        try {
            check(prefs.edit().putBoolean(AboutActivity.AUTO_UPDATES, false).commit(), "Save TV update opt-out");
            JobInfo stale = new JobInfo.Builder(UpdateJob.DAILY, new android.content.ComponentName(context, UpdateJob.class))
                    .setPersisted(true).setMinimumLatency(86_400_000).build();
            check(jobs.schedule(stale) == JobScheduler.RESULT_SUCCESS, "Queue a stale TV daily job");
            home = test.startActivitySync(new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            check(jobs.getPendingJob(UpdateJob.DAILY) == null, "Starting Home removes a stale job with automatic updates off");
        } finally {
            if (home != null) onMain(test, home::finish);
            SharedPreferences.Editor restore = prefs.edit();
            if (present) restore.putBoolean(AboutActivity.AUTO_UPDATES, enabled);
            else restore.remove(AboutActivity.AUTO_UPDATES);
            check(restore.commit(), "Restore saved TV update preference");
            if (original == null) jobs.cancel(UpdateJob.DAILY);
            else check(jobs.schedule(original) == JobScheduler.RESULT_SUCCESS, "Restore original TV daily job");
        }
    }

    private static void checkDailyUpdate(Instrumentation test, AboutActivity about) {
        JobScheduler scheduler = about.getSystemService(JobScheduler.class);
        JobInfo previous = scheduler.getPendingJob(UpdateJob.DAILY);
        SharedPreferences prefs = Prefs.of(about);
        boolean hadSetting = prefs.contains(AboutActivity.AUTO_UPDATES);
        boolean wasEnabled = prefs.getBoolean(AboutActivity.AUTO_UPDATES, false);
        AboutActivity reopened = null;
        try {
            onMain(test, () -> {
                Switch toggle = about.root.findViewWithTag("about.auto-updates");
                check(toggle != null && toggle.isFocusable() && toggle.isChecked() == wasEnabled,
                        "About shows the current automatic update setting");
                if (toggle.isChecked()) toggle.performClick();
                toggle.performClick();
                JobInfo scheduled = scheduler.getPendingJob(UpdateJob.DAILY);
                check(scheduled != null && !scheduled.isPeriodic() && scheduled.isPersisted()
                                && scheduled.getMinLatencyMillis() == 21_600_000L
                                && scheduled.getExtras().getLong("interval") == 21_600_000L,
                        "Automatic updates schedule one check six hours after enabling");
            });
            key(test, about, KeyEvent.KEYCODE_BACK);
            // Predictive Back can complete after the instrumentation queue becomes idle.
            long deadline = SystemClock.uptimeMillis() + 5000;
            while (!about.isDestroyed() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(25);
            check(about.isFinishing() && scheduler.getPendingJob(UpdateJob.DAILY) != null,
                    "Automatic updates stay scheduled after Back");
            reopened = (AboutActivity) test.startActivitySync(new Intent(test.getTargetContext(), AboutActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            AboutActivity visible = reopened;
            onMain(test, () -> {
                Switch toggle = visible.root.findViewWithTag("about.auto-updates");
                check(toggle.isChecked(), "Reopening About keeps automatic updates enabled");
                toggle.performClick();
                check(!toggle.isChecked() && scheduler.getPendingJob(UpdateJob.DAILY) == null,
                        "Turning off automatic updates cancels the scheduled check");
            });
        } finally {
            if (reopened != null) onMain(test, reopened::finish);
            if (previous == null) scheduler.cancel(UpdateJob.DAILY);
            else check(scheduler.schedule(previous) == JobScheduler.RESULT_SUCCESS, "Restore automatic update schedule");
            SharedPreferences.Editor restore = prefs.edit();
            if (hadSetting) restore.putBoolean(AboutActivity.AUTO_UPDATES, wasEnabled);
            else restore.remove(AboutActivity.AUTO_UPDATES);
            check(restore.commit(), "Restore automatic update setting");
        }
    }

    private static void atInterfaceScales(SharedPreferences prefs, IntConsumer verify) {
        boolean hadScale = prefs.contains("ui_scale");
        int savedScale = prefs.getInt("ui_scale", 100);
        try {
            for (int scale : new int[] {80, 100, 150}) {
                check(prefs.edit().putInt("ui_scale", scale).commit(), "Set interface size fixture");
                verify.accept(scale);
            }
        } finally {
            SharedPreferences.Editor restore = prefs.edit();
            if (hadScale) restore.putInt("ui_scale", savedScale); else restore.remove("ui_scale");
            check(restore.commit(), "Restore interface size fixture");
        }
    }

    private static void aboutAfterUpdate(Instrumentation test, SettingsActivity settings) {
        Instrumentation.ActivityMonitor monitor = test.addMonitor(AboutActivity.class.getName(), null, false);
        try {
            onMain(test, () -> settings.startActivity(new Intent(settings, AboutActivity.class).putExtra(AboutActivity.PAGE, AboutActivity.CHANGELOG)));
            AboutActivity about = (AboutActivity) test.waitForMonitorWithTimeout(monitor, 5000);
            check(about != null, "The changelog after an update opens About");
            waitFocus(about);
            for (String when : new String[] {"opens", "rebuilds"}) {
                waitForAboutText(test, about, "changelog after update (" + when + ")");
                onMain(test, () -> {
                    View focused = about.getCurrentFocus();
                    check(focused != null && "about.text".equals(focused.getTag()), "The changelog after an update " + when + " on its text");
                    View screen = about.getWindow().getDecorView();
                    RectF visible = inWindow(about.root, false);
                    check(visible.intersect(0, 0, screen.getWidth(), screen.getHeight())
                            && visible.contains(inWindow((View) focused.getParent().getParent(), false)), "The changelog after an update is fully visible");
                });
                onMain(test, about::build);
            }
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            test.waitForIdleSync();
            onMain(test, () -> check(about.isFinishing() || about.isDestroyed(), "Back closes the changelog after an update and its About"));
        } finally {
            test.removeMonitor(monitor);
        }
    }

    private static void waitForAboutText(Instrumentation test, AboutActivity about, String page) {
        boolean[] laidOut = new boolean[1];
        long deadline = SystemClock.uptimeMillis() + 5000;
        do {
            onMain(test, () -> {
                View focus = about.getCurrentFocus();
                laidOut[0] = focus instanceof ScrollView scroll && scroll.getChildAt(0) instanceof TextView body
                        && body.isLaidOut() && body.getLayout() != null;
            });
            if (!laidOut[0]) SystemClock.sleep(25);
        } while (!laidOut[0] && SystemClock.uptimeMillis() < deadline);
        check(laidOut[0], "TV " + page + " text lays out with focus");
    }

    private static void aboutPages(Instrumentation test, AboutActivity about, int scale) {
        for (String id : new String[] {"changelog", "credits"}) {
            onMain(test, () -> about.root.findViewWithTag("about." + id).requestFocus());
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
            waitForAboutText(test, about, id + " at " + scale + "%");
            boolean[] more = new boolean[1];
            onMain(test, () -> {
                View focused = about.getCurrentFocus();
                check(focused instanceof ScrollView && "about.text".equals(focused.getTag()), "TV " + id + " opens on its text at " + scale + "%");
                TextView body = (TextView) ((ScrollView) focused).getChildAt(0);
                int direction = about.rtl ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR;
                check(body.getTextDirection() == direction, "TV " + id + " uses the selected language's text direction at " + scale
                        + "%: " + body.getTextDirection() + " instead of " + direction);
                Spanned text = (Spanned) body.getText();
                String contents = text.toString();
                boolean credits = id.equals("credits");
                if (!credits) check(!contents.contains("\n\n"), "TV changelog shows a single release");
                String heading = credits ? about.rtl ? "الخطوط" : "Fonts" : contents.split("\n", 2)[0];
                String firstItem = credits ? about.rtl ? "Amiri من خالد حسني" : "Amiri by Khaled Hosny" : "";
                int start = contents.indexOf(heading + "\n• " + firstItem);
                check(start >= 0 && (credits || heading.startsWith(about.rtl ? "ميقات " : "Miqat ")),
                        "TV must show the localized " + id + " heading followed by its items");
                int end = start + heading.length();
                check(java.util.Arrays.stream(text.getSpans(start, end, StyleSpan.class))
                        .anyMatch(span -> span.getStyle() == Typeface.BOLD && text.getSpanStart(span) == start
                                && text.getSpanEnd(span) == end), "TV must show a bold " + id + " heading");
                check(((ViewGroup) focused.getParent()).getClipChildren(), "TV " + id + " text is clipped to its area");
                View screen = about.getWindow().getDecorView();
                RectF visible = inWindow(about.root, false);
                check(visible.intersect(0, 0, screen.getWidth(), screen.getHeight()), "TV About is on screen at " + scale + "%");
                RectF card = inWindow((View) focused.getParent().getParent(), false);
                check(visible.contains(card), "TV " + id + " popup is fully visible at " + scale + "%");
                RectF back = inWindow(about.root.findViewWithTag("about.text-back"), false);
                check(back.top >= card.top && back.bottom <= card.bottom, "TV " + id + " Back is inside the popup at " + scale + "%");
                more[0] = focused.canScrollVertically(1);
            });
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP);
            onMain(test, () -> check("about.text".equals(about.getCurrentFocus().getTag()), "Up keeps focus in the TV " + id + " popup"));
            if (id.equals("credits")) check(more[0], "TV credits exercise remote scrolling at " + scale + "%");
            for (int i = 0; i < 300 && more[0]; i++) {
                test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
                SystemClock.sleep(40);
                onMain(test, () -> more[0] = about.getCurrentFocus() instanceof ScrollView && about.getCurrentFocus().canScrollVertically(1));
            }
            onMain(test, () -> check(about.getCurrentFocus() instanceof ScrollView && !about.getCurrentFocus().canScrollVertically(1),
                    "D-pad Down reaches the end of the TV " + id + " at " + scale + "%"));
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
            onMain(test, () -> check(about.getCurrentFocus() == about.root.findViewWithTag("about.text-back"), "Down after the last " + id + " line reaches Back"));
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            test.waitForIdleSync();
            onMain(test, () -> check(about.getCurrentFocus() == about.root.findViewWithTag("about." + id), "Back returns to About " + id));
        }
    }

    private static void aboutFits(AboutActivity about, int scale) {
        List<View> parts = new ArrayList<>();
        aboutParts(about.root, parts);
        check(parts.size() >= 10, "About lays out its text, QR and actions at " + scale);
        RectF window = inWindow(about.findViewById(android.R.id.content), false);
        List<RectF> shown = new ArrayList<>();
        for (View part : parts) {
            RectF reached = inWindow(part, true);
            check(reached.left >= window.left - 1 && reached.top >= window.top - 1 && reached.right <= window.right + 1
                    && reached.bottom <= window.bottom + 1, "About is fully visible at " + scale + ": " + part + " " + reached);
            RectF body = inWindow(part, false);
            if (part instanceof FocusTile) {
                float reach = Ui.px(FocusTile.REACH) * body.width() / part.getWidth();
                body.inset(reach, reach);
            }
            for (RectF other : shown)
                check(!RectF.intersects(body, other), "About parts do not overlap at " + scale + ": " + part);
            shown.add(body);
        }
        if (scale != 100) return;
        RectF page = inWindow(about.root, false);
        String[] tags = {"about.version", "about.email", "about.github"};
        float[] tops = {214, 655, 328};
        for (int i = 0; i < tags.length; i++) {
            float top = inWindow(about.root.findViewWithTag(tags[i]), false).top - page.top;
            check(Math.abs(top - Ui.ipx(tops[i])) <= 1, "About keeps its design position at 100%: " + tags[i] + " at " + top);
        }
        float actions = page.bottom - inWindow(about.root.findViewWithTag("about.changelog"), false).top;
        check(Math.abs(actions - Ui.ipx(1080 - 795 + FocusTile.REACH)) <= 1, "About keeps its actions above the bottom edge at 100%: " + actions);
    }

    static RectF inWindow(View part, boolean focused) {
        float grow = focused && part instanceof FocusTile ? (((FocusTile) part).focusedScale() - 1) / 2 : 0;
        RectF box = new RectF(-part.getWidth() * grow, -part.getHeight() * grow, part.getWidth() * (1 + grow), part.getHeight() * (1 + grow));
        for (View view = part; ; view = (View) view.getParent()) {
            if (view != part) view.getMatrix().mapRect(box);
            box.offset(view.getLeft(), view.getTop());
            if (!(view.getParent() instanceof View)) return box;
            View parent = (View) view.getParent();
            box.offset(-parent.getScrollX(), -parent.getScrollY());
        }
    }

    private static void aboutParts(View view, List<View> parts) {
        if (view instanceof FocusTile || view instanceof ImageView || view instanceof TextView) {
            if (view.getVisibility() == View.VISIBLE && view.getWidth() > 0) parts.add(view);
        } else if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) aboutParts(group.getChildAt(i), parts);
        }
    }

    static void key(Instrumentation test, Activity settings, int key) {
        onMain(test, () -> {
            settings.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
            settings.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
        });
        test.waitForIdleSync();
    }

    /** Try a look on the whole page, cancel it, apply it, and make custom colours, all by remote. */
    private static void checkAppearance(Instrumentation test, SettingsActivity settings, SharedPreferences prefs,
            Set<String> bound, JSONObject layout, int towardStart, int towardEnd) {
        int down = KeyEvent.KEYCODE_DPAD_DOWN, up = KeyEvent.KEYCODE_DPAD_UP, ok = KeyEvent.KEYCODE_DPAD_CENTER;
        focused(test, settings, "appearance.mode", "Light or dark comes first");
        int dark = Palette.LAPIS_900;
        key(test, settings, towardEnd);
        check(prefs.getString(Appearance.MODE, "").equals("light") && Palette.LAPIS_900 != dark
                && tv.miqat.core.LightPalette.INSTANCE.isLight(Palette.LAPIS_900), "Light saves and shows at once");
        focused(test, settings, "appearance.mode", "Changing the mode keeps focus");
        key(test, settings, towardStart);
        check(prefs.getString(Appearance.MODE, "").equals("dark") && Palette.LAPIS_900 == dark, "Dark returns");

        key(test, settings, down);
        focused(test, settings, "appearance.presets", "Themes follow the mode");
        onMain(test, () -> {
            verifyLeadingCards(row(settings, "appearance.presets"));
            check(!row(settings, "appearance.apply").tile.isShown(), "Nothing to apply yet");
        });
        collect(test, settings, bound, "appearance", layout);
        key(test, settings, towardEnd);
        key(test, settings, towardEnd);
        settle(test, settings);
        focused(test, settings, "appearance.presets", "Trying a theme keeps focus on its card");
        onMain(test, () -> check(Palette.LAPIS_900 != dark && prefs.getString("theme", "").equals("mihrab")
                && row(settings, "appearance.apply").tile.isShown() && row(settings, "appearance.cancel").tile.isShown(),
                "The page wears the browsed theme before it is saved"));
        key(test, settings, ok);
        focused(test, settings, "appearance.apply", "OK on a theme goes to Apply");
        key(test, settings, towardStart);
        focused(test, settings, "appearance.cancel", "Cancel is beside Apply");
        key(test, settings, down);
        focused(test, settings, "appearance.presets", "Down returns to the theme");
        key(test, settings, ok);
        key(test, settings, towardStart);
        key(test, settings, ok);
        settle(test, settings);
        focused(test, settings, "appearance.presets", "Cancel returns to the themes");
        check(Palette.LAPIS_900 == dark && prefs.getString("theme", "").equals("mihrab"), "Cancel restores the saved look");

        key(test, settings, towardEnd);
        settle(test, settings);
        key(test, settings, KeyEvent.KEYCODE_BACK);
        settle(test, settings);
        onMain(test, () -> check((boolean) field(settings, "onNav") && Palette.LAPIS_900 == dark
                && prefs.getString("theme", "").equals("mihrab"), "Back discards the unconfirmed theme"));

        key(test, settings, ok);
        key(test, settings, down);
        key(test, settings, down);
        focused(test, settings, "appearance.advanced", "Customize follows Themes");
        key(test, settings, ok);
        key(test, settings, down);
        focused(test, settings, "appearance.theme", "Customize unfolds the colours");
        onMain(test, () -> verifyLeadingCards(row(settings, "appearance.theme")));
        key(test, settings, towardEnd);
        settle(test, settings);
        onMain(test, () -> {
            SettingsActivity.Row theme = row(settings, "appearance.theme");
            check(theme.selected() == 1 && theme.control.getChildAt(1).isSelected() && !theme.control.getChildAt(0).isSelected()
                    && !theme.control.getChildAt(2).isSelected(), "Only the centered theme card is selected");
            check("solid".equals(UiContract.INSTANCE.choices("appearance.background")[(int) field(settings, "backgroundChoice")])
                    && (int) field(settings, "lightChoice") == 80, "Theme preserves background and lighting");
        });
        key(test, settings, ok);
        key(test, settings, ok);
        settle(test, settings);
        check(prefs.getString("theme", "").equals("aurora") && prefs.getString("background", "").equals("solid")
                && prefs.getInt("lighting", -1) == 80, "Apply saves the theme with its own background and lighting");
        focused(test, settings, "appearance.theme", "Apply returns to the row");

        key(test, settings, down);
        focused(test, settings, "appearance.background", "Background follows the colours");
        key(test, settings, down);
        focused(test, settings, "appearance.palette", "Make your own follows Background");
        key(test, settings, ok);
        settle(test, settings);
        focused(test, settings, "appearance.palette", "Opening the colours keeps focus");
        key(test, settings, down);
        int accent = Palette.GOLD_400;
        key(test, settings, towardEnd);
        key(test, settings, towardEnd);
        settle(test, settings);
        focused(test, settings, "palette.accent", "Accent swatches come first");
        check(Palette.GOLD_400 != accent && prefs.getString("theme", "").equals("aurora"), "A swatch recolours the page as a draft");
        key(test, settings, down);
        int swatch = Palette.GOLD_400;
        for (int i = 0; i < 6; i++) key(test, settings, towardEnd);
        settle(test, settings);
        focused(test, settings, "palette.accent-hue", "The hue bar keeps focus");
        check(Palette.GOLD_400 != swatch, "The hue bar recolours the page");
        key(test, settings, down);
        int page = Palette.LAPIS_900;
        key(test, settings, towardEnd);
        key(test, settings, towardEnd);
        settle(test, settings);
        focused(test, settings, "palette.page", "Page swatches follow");
        check(Palette.LAPIS_900 != page, "A page swatch recolours the page");
        key(test, settings, ok);
        key(test, settings, ok);
        settle(test, settings);
        check(prefs.getString("theme", "").equals("custom") && prefs.getString("theme_json", "").contains("gold-400"),
                "Apply saves the custom colours");

        for (int mode = 0; mode < 3; mode++) {
            int wanted = mode;
            check(prefs.edit().putInt("home_countdown", wanted).commit(), "Set countdown mode");
            onMain(test, () -> { settings.loadSettings(null); settings.build(); });
            test.waitForIdleSync();
            onMain(test, () -> check(Prefs.homeCountdown(settings) == wanted && row(settings, "appearance.countdown").selected() == wanted,
                    "Visit countdown mode " + wanted));
            collect(test, settings, bound, "appearance", layout);
        }
        onMain(test, () -> {
            View countdown = row(settings, "appearance.countdown").tile;
            ViewGroup parent = (ViewGroup) countdown.getParent();
            check(settings.t.homeLayout().contentEquals(((android.widget.TextView)
                    parent.getChildAt(parent.indexOfChild(countdown) - 1)).getText()), "Home layout starts a separate section");
        });
    }

    /** Waits until the page has taken the colours of the last choice. */
    private static void settle(Instrumentation test, SettingsActivity settings) {
        SystemClock.sleep(260);
        test.waitForIdleSync();
        onMain(test, () -> { });
    }

    private static void focused(Instrumentation test, SettingsActivity settings, String id, String message) {
        onMain(test, () -> {
            View view = settings.getCurrentFocus();
            String at = view != null && view.getTag() instanceof SettingsActivity.Row found ? found.contract.getId() : "elsewhere";
            check(at.equals(id), message + " (focus on " + at + ")");
        });
    }

    private static SettingsActivity.Row appearanceRow(SettingsActivity settings, int index) {
        return (SettingsActivity.Row) ((List<?>) field(settings, "rows")).get(index);
    }

    private static void verifyLeadingCards(SettingsActivity.Row row) {
        String[] labels = row.segs();
        check(row.control.getChildCount() == 3, "Three cards fit in " + row.contract.getId());
        for (int i = 0; i < 3; i++) {
            check(labels[i].equals(row.control.getChildAt(i).getContentDescription()),
                    "Carousel starts with three actual cards in order: " + row.contract.getId());
        }
    }

    private static void checkSectionPress(Instrumentation test, SettingsActivity settings, int key, int expected) {
        long downTime = SystemClock.uptimeMillis();
        try {
            onMain(test, () -> settings.dispatchKeyEvent(new KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, key, 0)));
            test.waitForIdleSync();
            onMain(test, () -> check((int) field(settings, "section") == expected,
                    "The first arrow moved to Home & appearance"));
            onMain(test, () -> settings.dispatchKeyEvent(new KeyEvent(downTime, SystemClock.uptimeMillis(),
                    KeyEvent.ACTION_DOWN, key, 1)));
            test.waitForIdleSync();
            onMain(test, () -> check((int) field(settings, "section") == expected
                    && ((FocusTile[]) field(settings, "nav"))[expected].isFocused(),
                    "One held arrow skipped past Home & appearance"));
        } finally {
            onMain(test, () -> settings.dispatchKeyEvent(new KeyEvent(downTime, SystemClock.uptimeMillis(),
                    KeyEvent.ACTION_UP, key, 0)));
        }
    }

    private static void focusGlowFollowsLighting(Instrumentation test, SharedPreferences prefs) {
        check(prefs.edit().putString("theme", "carbon").remove("lighting").commit(), "Set focus lighting fixture");
        String pkg = test.getTargetContext().getPackageName();
        onMain(test, () -> {
            FocusGlow glow = new FocusGlow(test.getTargetContext());
            glow.show(pkg);
            check(android.graphics.Color.alpha((int) field(glow, "target")) == 35 * 70 / 100,
                "Focus lighting uses the default lighting on a flat theme when none is chosen");
            check(prefs.edit().putString("theme", "neon").commit(), "Set lit theme");
            glow.show(null);
            glow.show(pkg);
            check(android.graphics.Color.alpha((int) field(glow, "target")) == 14 * 70 / 100,
                "Focus lighting follows the theme's lighting when none is chosen");
            check(prefs.edit().putInt("lighting", 60).commit(), "Set chosen lighting");
            glow.show(null);
            glow.show(pkg);
            check(android.graphics.Color.alpha((int) field(glow, "target")) == 60 * 70 / 100,
                "Focus lighting follows the chosen lighting");
            check(prefs.edit().putString("theme", "carbon").putInt("lighting", 0).commit(), "Set chosen dark lighting");
            glow.show(null);
            glow.show(pkg);
            check(android.graphics.Color.alpha((int) field(glow, "target")) == 0,
                "Focus lighting stays off when lighting is set to 0");
            glow.stop();
        });
    }

    private static void radioMeterRestartsForEachStation(Instrumentation test) {
        try {
            java.lang.reflect.Field peakField = Radio.class.getDeclaredField("peak"), floorField = Radio.class.getDeclaredField("floor");
            peakField.setAccessible(true); floorField.setAccessible(true);
            float[] peak = (float[]) peakField.get(null), floor = (float[]) floorField.get(null);
            java.util.Arrays.fill(peak, 40f); java.util.Arrays.fill(floor, 30f);
            java.lang.reflect.Method stop = Radio.class.getDeclaredMethod("stopVisualizer");
            stop.setAccessible(true);
            onMain(test, () -> {
                try { stop.invoke(null); } catch (ReflectiveOperationException e) { throw new AssertionError("Radio meter reset unavailable", e); }
            });
            for (int b = 0; b < peak.length; b++)
                check(peak[b] == 0f && floor[b] == 0f, "The radio meter learns each station's level afresh");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Radio meter state unavailable", e);
        }
    }

    static void onMain(Instrumentation test, Runnable action) {
        Throwable[] failure = new Throwable[1];
        test.runOnMainSync(() -> { try { action.run(); } catch (Throwable error) { failure[0] = error; } });
        if (failure[0] != null) throw new AssertionError("Native UI interaction", failure[0]);
    }

    static void waitFocus(Activity activity) {
        long until = SystemClock.uptimeMillis() + 5000;
        while (!activity.hasWindowFocus() && SystemClock.uptimeMillis() < until) SystemClock.sleep(25);
        check(activity.hasWindowFocus(), "Activity has window focus");
    }

    static Object field(Object target, String name) {
        try {
            Class<?> type = target instanceof Class<?> ? (Class<?>) target : target.getClass();
            java.lang.reflect.Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private static void checkDefaults(Instrumentation test, SharedPreferences prefs, JSONObject layout) {
        Map<String, ?> before = prefs.getAll();
        SettingsActivity activity = null;
        try {
            check(prefs.edit().clear().commit(), "Start the fresh-settings fixture");
            activity = (SettingsActivity) test.startActivitySync(new Intent(test.getTargetContext(), SettingsActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            SettingsActivity settings = activity;
            waitFocus(settings);
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
            test.waitForIdleSync();
            FocusTile[] nav = (FocusTile[]) field(settings, "nav");
            for (int index = 0; index < nav.length; index++) {
                FocusTile section = nav[index];
                onMain(test, () -> check(section.requestFocus(), "Focus default settings section"));
                test.waitForIdleSync();
                check((int) field(settings, "section") == index, "Visit default settings section " + index);
                onMain(test, () -> {
                    List<?> rows = (List<?>) field(settings, "rows");
                    for (Object item : rows) checkDefault(settings, (SettingsActivity.Row) item, layout);
                });
                if (index == 1) {
                    for (String page : new String[] {"prayer.offsets", "reminders.screen", "tests.open"}) {
                        onMain(test, () -> row(settings, page).open());
                        onMain(test, () -> {
                            for (Object item : (List<?>) field(settings, "rows")) checkDefault(settings, (SettingsActivity.Row) item, layout);
                        });
                        key(test, settings, KeyEvent.KEYCODE_BACK);
                    }
                }
                if (index == 3) {
                    onMain(test, () -> {
                        row(settings, "appearance.advanced").open();
                        checkDefault(settings, row(settings, "appearance.theme"), layout);
                        checkDefault(settings, row(settings, "appearance.background"), layout);
                    });
                    collect(test, settings, new LinkedHashSet<>(), "appearance", layout);
                    onMain(test, () -> {
                        row(settings, "appearance.countdown").select(HomeLayout.COMPACT);
                        checkDefault(settings, row(settings, "appearance.position"), layout);
                    });
                }
            }
        } finally {
            if (activity != null) onMain(test, activity::finish);
            UiScaleDeviceCheck.restore(prefs, before);
        }
    }

    private static void checkDefault(SettingsActivity settings, SettingsActivity.Row row, JSONObject layout) {
        String id = row.contract.getId();
        JSONObject expected = modeRow(java.util.Objects.requireNonNull(layout.optJSONObject(id), id), settings);
        if (expected.has("defaultSource")) {
            boolean matches = switch (expected.optString("defaultSource")) {
                case "unset-bearing" -> settings.t.notSet().equals(row.value());
                case "live-playback" -> row.on() == Radio.on();
                case "active-preset-lighting" -> row.amount() == Appearance.style(settings, new Appearance.Look(
                        layout.optJSONObject("appearance.theme").optString("default"),
                        layout.optJSONObject("appearance.background").optString("default"), "", false), -1).lighting;
                default -> false;
            };
            check(matches, "Wrong fresh default source for " + id);
        }
        if (!expected.has("default")) return;
        String value = switch (id) {
            case "prayer.location" -> Prefs.city(settings).id;
            case "prayer.method" -> Prefs.methodChoice(settings);
            case "prayer.zone" -> Prefs.zoneChoice(settings);
            case "radio.station" -> Radio.station(settings).id;
            case "reminders.voice", "reminders.fajr-voice" -> Prefs.voice(settings, id.equals("reminders.fajr-voice"));
            case "tests.prayer" -> String.valueOf(Prefs.testPrayer(settings));
            default -> switch (row.contract.getKind()) {
                case "number" -> String.valueOf(row.amount());
                case "toggle" -> String.valueOf(row.on());
                case "choice" -> row.keys()[row.selected()];
                default -> throw new AssertionError("Unexpected default for " + id);
            };
        };
        // TVs with little memory start with Reduce motion on.
        String fresh = id.equals("appearance.reduce-motion") && tv.miqat.ui.LightGraphics.on(settings)
                ? "true" : expected.optString("default");
        check(value.equals(fresh), "Wrong fresh default for " + id + ": " + value);
    }

    static JSONObject layout(Instrumentation test) throws Exception {
        try (InputStream input = test.getContext().getAssets().open("tv-layout.json");
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096]; int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return new JSONObject(output.toString("UTF-8"));
        }
    }

    static List<String> controls(View root) {
        ArrayList<View> shown = new ArrayList<>();
        root.addFocusables(shown, View.FOCUS_DOWN, View.FOCUSABLES_ALL);
        shown.removeIf(view -> !view.isEnabled() || view.getTag() == null);
        check(root.getWidth() > 0, "Controls are laid out");
        shown.sort(java.util.Comparator.<View>comparingDouble(view -> inWindow(view, false).top)
                .thenComparingDouble(view -> root.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -inWindow(view, false).right : inWindow(view, false).left));
        return shown.stream().map(view -> view.getTag() instanceof UiControl control ? control.getId() : view.getTag().toString())
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
    }

    static void checkOrder(String surface, Iterable<String> ids, JSONObject layout) {
        int last = -1;
        for (String id : ids) {
            JSONObject expected = layout.optJSONObject(id);
            check(expected != null && surface.equals(expected.optString("surface")), "Unexpected " + surface + " row: " + id);
            check(expected.optInt("index", -1) > last, "Wrong row order on " + surface + ": " + id);
            last = expected.optInt("index");
        }
    }

    private static String[] strings(JSONArray values) {
        String[] result = new String[values.length()];
        for (int i = 0; i < result.length; i++) result[i] = values.optString(i);
        return result;
    }

    private static SettingsActivity.Row row(SettingsActivity settings, String id) {
        for (Object item : (List<?>) field(settings, "rows")) {
            SettingsActivity.Row row = (SettingsActivity.Row) item;
            if (id.equals(row.contract.getId())) return row;
        }
        throw new AssertionError("Missing rendered row: " + id);
    }

    private static JSONObject modeRow(JSONObject expected, SettingsActivity settings) {
        if (!expected.has("by")) return expected;
        SettingsActivity.Row selector = row(settings, expected.optString("by"));
        return java.util.Objects.requireNonNull(expected.optJSONObject("cases").optJSONObject(selector.keys()[selector.selected()]));
    }

    private static void collect(Instrumentation test, SettingsActivity settings, Set<String> all, String section, JSONObject layout) {
        onMain(test, () -> {
            Set<String> found = new LinkedHashSet<>();
            ViewGroup list = (ViewGroup) field(settings, "rowList");
            List<View> editors = new ArrayList<>();
            collectEditors(settings.root, list, editors);
            List<?> order = (List<?>) field(settings, "rows");
            editors.sort(java.util.Comparator.comparingInt(view -> order.indexOf(view.getTag())));
            boolean draft = (boolean) field(settings, "appearanceDirty");
            for (View view : editors) {
                boolean bar = view.getParent() == field(settings, "appearanceBar");
                check(bar || view.getParent() == list, "Misplaced editor on " + section);
                check(view.getTag() instanceof SettingsActivity.Row, "Untagged editor on " + section);
                SettingsActivity.Row row = (SettingsActivity.Row) view.getTag();
                String id = row.contract.getId();
                check(found.add(id), "Duplicate real binding: " + id);
                checkOrder(section, found, layout);
                JSONObject expected = layout.optJSONObject(id);
                boolean visible = !bar || draft;
                if (id.equals("appearance.position")) {
                    visible = row(settings, "appearance.countdown").selected() != HomeLayout.HIDDEN;
                } else if (id.equals("appearance.mihrab-opacity")) {
                    Appearance.Style style = (Appearance.Style) field(settings, "previewStyle");
                    visible = row(settings, "appearance.countdown").selected() == HomeLayout.MIHRAB
                            && (!"miqat_signature".equals(style.mode) || Ui.factor(settings) > 1.1f);
                }
                check(view.isAttachedToWindow() && view.isShown() == visible && view.isFocusable(),
                        "Expected " + id + (visible ? " to be visible and focusable" : " to be hidden"));
                if (row.contract.getKind().equals("choice")) {
                    JSONObject branch = modeRow(expected, settings);
                    List<String> choices = new ArrayList<>();
                    if (branch.has("inactive")) {
                        check("placeholder".equals(branch.optString("inactive")) && row.control.getChildAt(0) instanceof ViewGroup track
                                && track.getChildCount() == 1 && "—".equals(firstText(track)),
                                "Expected an inactive placeholder: " + id);
                    } else {
                        choices.addAll(Arrays.asList(strings(branch.optJSONArray("choices"))));
                    }
                    UiContract.INSTANCE.validatePresentedChoices(id, row.keys(), choices.toArray(new String[0]));
                }
                checkLabel(view, settings.t, row.contract);
            }
            List<String> expectedIds = new ArrayList<>();
            layout.keys().forEachRemaining(id -> {
                JSONObject expected = layout.optJSONObject(id);
                if (section.equals(expected.optString("surface")) &&
                        (!"customize".equals(expected.optString("screen")) || (boolean) field(settings, "appearanceAdvanced")) &&
                        !"omitted".equals(modeRow(expected, settings).optString("inactive"))) expectedIds.add(id);
            });
            UiContract.INSTANCE.validatePresented(found.toArray(new String[0]), expectedIds.toArray(new String[0]));
            all.addAll(found);
        });
    }

    private static void collectEditors(View view, ViewGroup list, List<View> editors) {
        if (view.getTag() instanceof SettingsActivity.Row || (view.getParent() == list && view.isFocusable())) editors.add(view);
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) collectEditors(group.getChildAt(i), list, editors);
        }
    }

    private static void checkLabel(View view, Text text, UiControl control) {
        try {
            if (!control.getId().equals("radio.playback")) {
                String[] key = control.getLabelKey().split(":");
                java.lang.reflect.Method label = Text.class.getDeclaredMethod(key[0]);
                label.setAccessible(true);
                Object value = label.invoke(text);
                String expected = key.length == 1 ? (String) value : ((String[]) value)[Integer.parseInt(key[1])];
                check(expected.equals(firstText(view)), "Canonical label: " + control.getId());
            }
        } catch (ReflectiveOperationException error) { throw new AssertionError(control.getId(), error); }
    }

    private static String firstText(View view) {
        // PrayerIcon's replacement span occupies one object-replacement character before the label.
        if (view instanceof TextView) return ((TextView) view).getText().toString().replace("\uFFFC", "");
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                String value = firstText(group.getChildAt(i));
                if (value != null) return value;
            }
        }
        return null;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
