package tv.miqat.companion;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.util.Collections;

/** Native host navigation only: no TV connection, installation or package changes. */
@SuppressWarnings("deprecation")
final class InstallationCheck {
    static void run(Instrumentation test, String language) throws Exception {
        android.content.SharedPreferences prefs = PhoneStore.preferences(test.getTargetContext());
        String original = prefs.getString("settings", null);
        try {
            PhoneStore.read(test.getTargetContext())
                    .changed(Collections.singletonMap("appearance.theme", "dusk"))
                    .save(test.getTargetContext());
            String host = test.getTargetContext().getPackageName();
            ActivityInfo info =
                    test.getTargetContext()
                            .getPackageManager()
                            .getActivityInfo(
                                    new ComponentName(host, SetupActivity.class.getName()), 0);
            CompanionCheck.check(!info.exported, "Embedded installer must not be exported");
            File key = new File(test.getTargetContext().getFilesDir(), "adb.key");
            boolean hadKey = key.exists();
            MainActivity phone = LiveUiCheck.launch(test);
            test.runOnMainSync(() -> phone.tab("tvs"));
            test.waitForIdleSync();
            Activity installer = open(test, phone);
            CompanionCheck.check(
                    language.equals(
                            installer
                                    .getResources()
                                    .getConfiguration()
                                    .getLocales()
                                    .get(0)
                                    .getLanguage()),
                    "Installer did not follow companion language");
            CompanionCheck.check(
                    installer.getResources().getConfiguration().getLayoutDirection()
                            == (language.equals("ar")
                                    ? View.LAYOUT_DIRECTION_RTL
                                    : View.LAYOUT_DIRECTION_LTR),
                    "Installer direction");
            CompanionCheck.check(
                    find(
                                            installer.getWindow().getDecorView(),
                                            installer.getString(
                                                    tv.miqat.installer.R.string.find_title))
                                    != null
                            || find(
                                            installer.getWindow().getDecorView(),
                                            installer.getString(
                                                    tv.miqat.installer.R.string.not_wifi_title))
                                    != null,
                    "Prepared TV must continue into native connection setup");
            if (((CompanionCheck) test).captures) {
                android.os.SystemClock.sleep(1000);
                android.graphics.Bitmap screenshot = test.getUiAutomation().takeScreenshot();
                CompanionCheck.check(screenshot != null, "Missing setup screenshot");
                try (java.io.FileOutputStream out =
                        new java.io.FileOutputStream(
                                new File(
                                        test.getTargetContext().getExternalFilesDir(null),
                                        language + "-setup.png"))) {
                    screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
                } finally {
                    screenshot.recycle();
                }
            }
            int ground =
                    android.graphics.Color.parseColor(
                            phone.catalog
                                    .data
                                    .getJSONObject("themes")
                                    .getJSONObject("dusk")
                                    .getJSONObject("colors")
                                    .getString("lapis-900"));
            ViewGroup installedContent = installer.findViewById(android.R.id.content);
            CompanionCheck.check(
                    ((android.graphics.drawable.ColorDrawable)
                                            installedContent.getChildAt(0).getBackground())
                                    .getColor()
                            == ground,
                    "Embedded installer must keep the phone's selected palette");
            CompanionCheck.check(
                    key.exists() == hadKey, "Opening setup must not create ADB credentials");
            waitsForPairedConnect(test, (SetupActivity) installer, phone.t("tv_adb_reopen_miqat"));
            rejectsOutOfRangePairingPort(test, installer);
            test.runOnMainSync(installer::onBackPressed);
            test.waitForIdleSync();
            test.runOnMainSync(installer::onBackPressed);
            Activity cancelled = installer;
            await(
                    test,
                    () -> cancelled.isDestroyed() && phone.hasWindowFocus(),
                    "Cancelled setup did not return to its caller");
            CompanionCheck.check(
                    phone.page.equals("tv-setup"),
                    "Cancelling setup must return to source choice without pairing");
            LiveUiCheck.click(test, phone, "navigation.back");
            LiveUiCheck.click(test, phone, "setup.platform.lg");
            LiveUiCheck.click(test, phone, "navigation.back");
            LiveUiCheck.click(test, phone, "setup.platform.android");
            CompanionCheck.check(phone.tvSetup.targetHost == null && phone.page.equals("tv-setup"),
                    "Back from first installation must return to the platform picker");
            // Cancelling Advanced's picker must return to source selection, never a public
            // download.
            Instrumentation.ActivityMonitor picker =
                    test.addMonitor(
                            new android.content.IntentFilter(Intent.ACTION_OPEN_DOCUMENT),
                            new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null),
                            true);
            try {
                test.runOnMainSync(() ->
                        phone.startActivityForResult(
                                new Intent(phone, SetupActivity.class)
                                        .putExtra("prepared", true)
                                        .putExtra("choose-local", true),
                                81));
                await(
                        test,
                        () -> picker.getHits() > 0 && phone.hasWindowFocus(),
                        "Cancelled local package picker did not return to source selection");
                CompanionCheck.check(phone.page.equals("tv-setup"), "Local Cancel started pairing");
            } finally {
                test.removeMonitor(picker);
            }
            pairedConnectionReturnsWithoutSetup(test, phone, key, hadKey);
            installer = open(test, phone);
            showDone(test, installer, false);
            Activity partial = installer;
            test.runOnMainSync(() -> {
                CompanionCheck.check(
                        find(
                                        partial.getWindow().getDecorView(),
                                        partial.getString(tv.miqat.installer.R.string.pair_tv))
                                == null,
                        "Incomplete setup must not claim success");
                find(
                                partial.getWindow().getDecorView(),
                                partial.getString(tv.miqat.installer.R.string.finish))
                        .performClick();
            });
            await(
                    test,
                    () -> partial.isDestroyed() && phone.hasWindowFocus(),
                    "Incomplete setup did not return to its caller");
            CompanionCheck.check(
                    phone.page.equals("tv-setup"), "Incomplete setup must not open pairing");
            installer = open(test, phone);
            showDone(test, installer, true);
            Activity completed = installer;
            test.runOnMainSync(() -> {
                View pair =
                        find(
                                completed.getWindow().getDecorView(),
                                completed.getString(tv.miqat.installer.R.string.pair_tv));
                CompanionCheck.check(pair != null, "Successful embedded setup must offer pairing");
                pair.performClick();
            });
            await(
                    test,
                    () ->
                            completed.isDestroyed()
                                    && phone.page.equals("pair")
                                    && phone.hasWindowFocus(),
                    "Completed setup must open ordinary pairing");
            test.runOnMainSync(() -> {
                View scan = phone.getWindow().getDecorView().findViewWithTag("pair.scan");
                CompanionCheck.check(phone.pairingUi.pairState.isEmpty() && scan != null && scan.isEnabled(),
                        "Setup must not automatically approve a phone");
            });
            test.runOnMainSync(phone::finish);
            test.waitForIdleSync();
        } finally {
            android.content.SharedPreferences.Editor restore = prefs.edit();
            if (original == null) restore.remove("settings");
            else restore.putString("settings", original);
            CompanionCheck.check(restore.commit(), "Cannot restore installer palette fixture");
        }
    }

    private static void pairedConnectionReturnsWithoutSetup(Instrumentation test, MainActivity phone,
            File adbKey, boolean hadKey) throws Exception {
        String host = "192.0.2.127";
        String serial = "MIQAT_TEST_TV";
        int port = 12345;
        android.content.SharedPreferences links = phone.getSharedPreferences("android-tv-installation", 0);
        String pin = "3".repeat(64);
        String portKey = "paired-port-" + pin, serialKey = "paired-serial-" + pin, hostKey = "paired-host-" + pin;
        CompanionCheck.check(!links.contains(portKey) && !links.contains(serialKey) && !links.contains(hostKey)
                && !links.contains("serial-" + host), "Fresh paired update fixture required");
        android.content.SharedPreferences wizard = phone.getSharedPreferences("SetupActivity", 0);
        String firstInstallHost = wizard.getString("last_tv", null);
        Instrumentation.ActivityMonitor monitor = test.addMonitor(SetupActivity.class.getName(), null, false);
        try {
            test.runOnMainSync(() -> phone.startActivityForResult(new Intent(phone, SetupActivity.class)
                    .putExtra("prepared", true).putExtra(SetupActivity.EXTRA_SETUP_HOST, host)
                    .putExtra(SetupActivity.EXTRA_PAIRED_PIN, pin).putExtra("release-channel", "staging"),
                    SetupActivity.REQUEST_SETUP));
            Activity paired = test.waitForMonitorWithTimeout(monitor, 5000);
            CompanionCheck.check(paired != null, "Paired setup activity did not open");
            tv.miqat.installer.PublicReleaseCheck.verifyPairedConnection(test, (SetupActivity) paired, port, pin, serial);
            await(test, () -> paired.isDestroyed() && phone.hasWindowFocus(), "Paired connection did not return");
            CompanionCheck.check(links.getInt(portKey, -1) == port && serial.equals(links.getString(serialKey, null))
                            && host.equals(links.getString(hostKey, null)) && !links.contains("serial-" + host)
                            && java.util.Objects.equals(firstInstallHost, wizard.getString("last_tv", null))
                            && adbKey.exists() == hadKey && phone.page.equals("pair"),
                    "Paired setup must record only the verified connection and reject a changed selected TV");
        } finally {
            test.removeMonitor(monitor);
            CompanionCheck.check(links.edit().remove(portKey).remove(serialKey).remove(hostKey).commit(), "Cannot clear the test connection");
        }
    }

    private static void waitsForPairedConnect(Instrumentation test, SetupActivity installer, String expected) throws Exception {
        String instruction = installer.pairedConnectInstruction();
        CompanionCheck.check(expected.equals(instruction), "Paired setup instruction must use the phone language");
        java.lang.reflect.Method show = tv.miqat.installer.MainActivity.class.getDeclaredMethod(
                "showPairedConnect", String.class, Runnable.class);
        show.setAccessible(true);
        test.runOnMainSync(() -> {
            int[] attempts = {0};
            Runnable connect = () -> attempts[0]++;
            try {
                show.invoke(installer, instruction, connect);
            } catch (ReflectiveOperationException error) {
                throw new AssertionError(error);
            }
            View root = installer.getWindow().getDecorView();
            View button = find(root, installer.getString(tv.miqat.installer.R.string.stage_connect));
            CompanionCheck.check(find(root, expected) != null && button != null && attempts[0] == 0,
                    "Showing the paired setup instruction must wait for Connect");
            CompanionCheck.check(button.performClick() && attempts[0] == 1, "Connect must continue the selected setup once");
        });
    }

    private static void rejectsOutOfRangePairingPort(Instrumentation test, Activity installer) {
        test.runOnMainSync(() -> {
            try {
                java.lang.reflect.Method pair =
                        tv.miqat.installer.MainActivity.class.getDeclaredMethod(
                                "showPair", String.class, int.class,
                                Class.forName("tv.miqat.installer.MainActivity$WirelessCodeAuthorization"));
                pair.setAccessible(true);
                pair.invoke(installer, "192.0.2.1", 0, null);
            } catch (ReflectiveOperationException error) {
                throw new AssertionError(error);
            }
            View root = installer.getWindow().getDecorView();
            String hint = installer.getString(tv.miqat.installer.R.string.pair_port_hint);
            android.widget.EditText port = null, code = null;
            for (android.widget.EditText field : fields(root, new java.util.ArrayList<>())) {
                if (field.getHint() != null && hint.contentEquals(field.getHint())) port = field;
                else code = field;
            }
            CompanionCheck.check(port != null && code != null, "Pairing fields are missing");
            port.setText("99999999999");
            code.setText("123456");
            View button = find(root, installer.getString(tv.miqat.installer.R.string.pair_button));
            CompanionCheck.check(button != null && !button.isEnabled(),
                    "An out-of-range pairing port must keep Pair disabled");
            button.performClick();
        });
        test.waitForIdleSync();
        CompanionCheck.check(!installer.isFinishing(), "An out-of-range pairing port closed setup");
    }

    private static java.util.List<android.widget.EditText> fields(
            View view, java.util.List<android.widget.EditText> found) {
        if (view instanceof android.widget.EditText) found.add((android.widget.EditText) view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) fields(group.getChildAt(i), found);
        }
        return found;
    }

    private static void showDone(Instrumentation test, Activity installer, boolean success) {
        test.runOnMainSync(() -> {
            try {
                java.lang.reflect.Field ok =
                        tv.miqat.installer.MainActivity.class.getDeclaredField("installedOk");
                ok.setAccessible(true);
                ok.setBoolean(installer, success);
                java.lang.reflect.Method done =
                        tv.miqat.installer.MainActivity.class.getDeclaredMethod(
                                "showDone", java.util.List.class, boolean.class);
                done.setAccessible(true);
                done.invoke(installer, Collections.emptyList(), false);
            } catch (ReflectiveOperationException error) {
                throw new AssertionError(error);
            }
        });
    }

    private static Activity open(Instrumentation test, MainActivity phone) {
        await(test, phone::hasWindowFocus, "Caller not resumed before opening setup");
        Instrumentation.ActivityMonitor monitor =
                test.addMonitor(SetupActivity.class.getName(), null, false);
        try {
            test.runOnMainSync(() -> {
                phone.tvSetup.open();
                phone.body.findViewWithTag("setup.platform.android").performClick();
                CompanionCheck.check(
                        phone.body.findViewWithTag("setup.channel.production").isSelected(),
                        "Production must be the default");
                phone.getWindow().getDecorView().findViewWithTag("setup.continue").performClick();
            });
            Activity installer = test.waitForMonitorWithTimeout(monitor, 5000);
            CompanionCheck.check(installer != null, "Setup did not launch inside companion");
            test.waitForIdleSync();
            return installer;
        } finally {
            test.removeMonitor(monitor);
        }
    }

    private static void await(
            Instrumentation test, java.util.function.BooleanSupplier condition, String message) {
        // An idle UI queue can precede ActivityManager's finish/result/resume callbacks.
        long deadline = android.os.SystemClock.uptimeMillis() + 10000;
        boolean[] ready = {false};
        do {
            test.runOnMainSync(() -> ready[0] = condition.getAsBoolean());
            if (ready[0]) return;
            android.os.SystemClock.sleep(50);
        } while (android.os.SystemClock.uptimeMillis() < deadline);
        CompanionCheck.check(false, message);
    }

    private static View find(View view, String text) {
        if (view instanceof TextView && ((TextView) view).getText().toString().equals(text))
            return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i), text);
                if (found != null) return found;
            }
        }
        return null;
    }
}
