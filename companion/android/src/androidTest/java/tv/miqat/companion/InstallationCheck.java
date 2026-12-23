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
import java.io.InputStream;
import java.nio.file.Files;
import android.net.Uri;
import tv.miqat.companion.lan.TlsIdentity;
import java.util.Collections;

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
            CompanionCheck.check(
                    phone.pairingUi.pairing == null,
                    "Setup must not automatically approve a phone");
            offlineManagement(test, phone);
            test.runOnMainSync(phone::finish);
            test.waitForIdleSync();
        } finally {
            android.content.SharedPreferences.Editor restore = prefs.edit();
            if (original == null) restore.remove("settings");
            else restore.putString("settings", original);
            CompanionCheck.check(restore.commit(), "Cannot restore installer palette fixture");
        }
    }

    static void recreatedManualExport(Instrumentation test) throws Exception {
        android.content.Context context = test.getTargetContext();
        TlsIdentity identity = new TlsIdentity();
        Phones vault = new Phones(context);
        CompanionCheck.check(vault.read().isEmpty(), "Offline export requires an unused phone vault");
        Phones.Phone saved = new Phones.Phone("https://192.0.2.127:45761", identity.pin, identity.encodedCertificate(),
                "i".repeat(43), "s".repeat(43), "Offline TV", "android", false);
        vault.put(saved);
        try {
            exportFromOfflineTV(test, saved);
        } finally {
            vault.remove(saved);
        }
    }

    private static void exportFromOfflineTV(Instrumentation test, Phones.Phone saved) throws Exception {
        MainActivity phone = LiveUiCheck.launch(test);
        File candidate = new File(phone.getCacheDir(), "manual-update-fixture.apk");
        String sourceName = "miqat-offline-source.apk";
        String name = "Miqat-fixture-" + java.util.UUID.randomUUID() + ".apk";
        String provider = "com.android.externalstorage.documents";
        Uri folder = android.provider.DocumentsContract.buildDocumentUri(provider, "primary:Download");
        Uri output = android.provider.DocumentsContract.buildDocumentUri(provider, "primary:Download/" + name);
        Instrumentation.ActivityMonitor picker = new Instrumentation.ActivityMonitor() {
            @Override public Instrumentation.ActivityResult onStartActivity(Intent intent) {
                if (Intent.ACTION_OPEN_DOCUMENT.equals(intent.getAction()) || Intent.ACTION_CREATE_DOCUMENT.equals(intent.getAction())) {
                    CompanionCheck.check(intent.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false),
                            "Offline APK selection must use local storage");
                    intent.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, folder);
                    if (Intent.ACTION_CREATE_DOCUMENT.equals(intent.getAction())) intent.putExtra(Intent.EXTRA_TITLE, name);
                }
                return null;
            }
        };
        Instrumentation.ActivityMonitor recreated = null;
        MainActivity restored = null;
        android.app.UiAutomation automation = test.getUiAutomation();
        android.accessibilityservice.AccessibilityServiceInfo service = automation.getServiceInfo();
        int originalFlags = service.flags;
        service.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        automation.setServiceInfo(service);
        boolean deleted = false;
        test.addMonitor(picker);
        try {
            PhoneUiCheck.on(test, () -> {
                phone.selected = 2;
                CompanionCheck.check(phone.real() != null && saved.pin.equals(phone.real().phone.pin), "Offline TV missing");
                phone.navigate("overview");
            });
            LiveUiCheck.click(test, phone, "tv.updates");
            LiveUiCheck.click(test, phone, "tv.update.local");
            LiveUiCheck.until(() -> {
                var root = automation.getRootInActiveWindow();
                if (root == null || !String.valueOf(root.getPackageName()).endsWith(".documentsui")) return false;
                for (var label : root.findAccessibilityNodeInfosByText(sourceName)) {
                    if (!sourceName.equals(String.valueOf(label.getText()))) continue;
                    for (var row = label; row != null; row = row.getParent())
                        if (row.isClickable() && row.isEnabled()
                                && row.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)) return true;
                }
                return false;
            }, () -> "The source APK could not be selected in Downloads");
            LiveUiCheck.untilUi(test, () -> phone.hasWindowFocus() && phone.body.findViewWithTag("tv.update.selected") != null
                    && phone.body.findViewWithTag("tv.update.save").isEnabled());
            LiveUiCheck.click(test, phone, "tv.update.save");
            LiveUiCheck.until(() -> {
                var root = automation.getRootInActiveWindow();
                return root != null && String.valueOf(root.getPackageName()).endsWith(".documentsui")
                        && !root.findAccessibilityNodeInfosByText(name).isEmpty();
            }, () -> "The destination picker did not open");
            recreated = test.addMonitor(MainActivity.class.getName(), null, false);
            test.runOnMainSync(phone::recreate);
            LiveUiCheck.untilUi(test, phone::isDestroyed);
            LiveUiCheck.until(() -> {
                var root = automation.getRootInActiveWindow();
                if (root == null || !String.valueOf(root.getPackageName()).endsWith(".documentsui")) return false;
                for (var save : root.findAccessibilityNodeInfosByViewId("android:id/button1"))
                    if (save.isVisibleToUser() && save.isEnabled()
                            && save.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)) return true;
                return false;
            }, () -> "Could not save the APK in the destination picker");
            restored = (MainActivity) recreated.waitForActivityWithTimeout(10000);
            CompanionCheck.check(restored != null && restored != phone, "Save did not return to the recreated phone");
            MainActivity current = restored;
            LiveUiCheck.untilUi(test, () -> find(current.body, current.t("tv_manual_update_saved")) != null);
            checkSavedApk(current, output, candidate);
            cancelAndRetry(test, current, output, candidate);
            CompanionCheck.check(android.provider.DocumentsContract.deleteDocument(current.getContentResolver(), output),
                    "Could not remove the export fixture document");
            deleted = true;
        } finally {
            service.flags = originalFlags;
            automation.setServiceInfo(service);
            if (recreated != null) test.removeMonitor(recreated);
            test.removeMonitor(picker);
            if (!deleted && phone.checkUriPermission(output, android.os.Process.myPid(), android.os.Process.myUid(),
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                CompanionCheck.check(android.provider.DocumentsContract.deleteDocument(phone.getContentResolver(), output),
                        "Could not remove the export fixture document");
            if (restored != null) test.runOnMainSync(restored::finish);
            if (!phone.isDestroyed()) test.runOnMainSync(phone::finish);
        }
    }

    private static void cancelAndRetry(Instrumentation test, MainActivity phone, Uri output, File candidate) throws Exception {
        byte[] original = {4, 5, 6};
        try (var document = phone.getContentResolver().openOutputStream(output, "wt")) {
            CompanionCheck.check(document != null, "Could not prepare the existing export destination");
            document.write(original);
        }
        Intent destination = new Intent().setData(output);
        Instrumentation.ActivityMonitor choose = new Instrumentation.ActivityMonitor() {
            @Override public Instrumentation.ActivityResult onStartActivity(Intent intent) {
                if (!Intent.ACTION_CREATE_DOCUMENT.equals(intent.getAction())) return null;
                int result = getHits() == 0 ? Activity.RESULT_CANCELED : Activity.RESULT_OK;
                return new Instrumentation.ActivityResult(result, destination);
            }
        };
        test.addMonitor(choose);
        try {
            LiveUiCheck.click(test, phone, "tv.update.save");
            LiveUiCheck.untilUi(test, () -> choose.getHits() == 1 && !phone.networkBusy
                    && find(phone.body, phone.t("tv_manual_update_saved")) == null);
            PhoneUiCheck.on(test, () -> phone.tvUpdates.fileResult(AndroidTvUpdateFiles.SAVE_APK, Activity.RESULT_OK, destination));
            CompanionCheck.check(!phone.networkBusy, "Repeated picker result restarted an export");
            var release = new java.util.concurrent.CountDownLatch(1);
            var waiting = new java.util.concurrent.CountDownLatch(2);
            for (int worker = 0; worker < 2; worker++) phone.io.submit(() -> {
                waiting.countDown();
                return release.await(30, java.util.concurrent.TimeUnit.SECONDS);
            });
            try {
                CompanionCheck.check(waiting.await(10, java.util.concurrent.TimeUnit.SECONDS), "Could not pause export");
                LiveUiCheck.click(test, phone, "tv.update.save");
                LiveUiCheck.untilUi(test, () -> phone.networkBusy && "tv_manual_update_saving".equals(phone.networkMessage));
                LiveUiCheck.returnFromSettings(test, phone);
                CompanionCheck.check(!phone.networkBusy && phone.body.findViewWithTag("tv.update.save").isEnabled(),
                        "Returning to Updates must preserve the APK and wait for an explicit retry");
            } finally {
                release.countDown();
            }
            try (InputStream document = phone.getContentResolver().openInputStream(output)) {
                CompanionCheck.check(document != null && java.util.Arrays.equals(digest(document),
                                java.security.MessageDigest.getInstance("SHA-256").digest(original)),
                        "Cancelling the picker changed the existing file");
            }
            LiveUiCheck.click(test, phone, "tv.update.save");
            LiveUiCheck.untilUi(test, () -> find(phone.body, phone.t("tv_manual_update_saved")) != null);
            CompanionCheck.check(choose.getHits() == 3, "Retry must ask for a new destination");
            checkSavedApk(phone, output, candidate);
        } finally {
            test.removeMonitor(choose);
        }
    }

    private static void checkSavedApk(MainActivity current, Uri output, File candidate) throws Exception {
        try (InputStream actual = current.getContentResolver().openInputStream(output);
                InputStream expected = Files.newInputStream(candidate.toPath())) {
            CompanionCheck.check(actual != null && java.util.Arrays.equals(digest(actual), digest(expected)),
                    "The saved document differs from the selected Android TV APK");
        }
    }

    private static byte[] digest(InputStream input) throws java.io.IOException, java.security.NoSuchAlgorithmException {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        try (var stream = new java.security.DigestInputStream(input, digest)) {
            byte[] buffer = new byte[8192];
            while (stream.read(buffer) != -1) {}
        }
        return digest.digest();
    }

    private static void offlineManagement(Instrumentation test, MainActivity phone) throws Exception {
        var identity = new tv.miqat.companion.lan.TlsIdentity();
        var saved = new Phones.Phone("https://127.0.0.2:45761", identity.pin, identity.encodedCertificate(),
                "i".repeat(43), "s".repeat(43), "Offline TV", "android", false);
        var ports = phone.getSharedPreferences("android-tv-installation", 0);
        CompanionCheck.check(phone.phones.read().stream().noneMatch(p -> p.pin.equals(saved.pin))
                && !ports.contains("port-127.0.0.2") && !ports.contains("port-127.0.0.3"), "Fixture in use");
        var target = new LanTv(phone, phone.phones, saved, phone.catalog);
        phone.phones.put(saved);
        try {
            PhoneUiCheck.on(test, () -> {
                phone.lanTvs.add(target);
                phone.selected = phone.lanTvs.indexOf(target) + 2;
                phone.navigate("overview");
            });
            ports.edit().putInt("port-127.0.0.3", 4321).apply();
            for (boolean remembered : new boolean[]{false, true}) {
                if (remembered) ports.edit().putInt("port-127.0.0.2", 5555).apply();
                var before = ports.getAll();
                Activity setup = manage(test, phone);
                View root = setup.getWindow().getDecorView();
                for (int attempt = 0; attempt < 2; attempt++) {
                    await(test, () -> find(root, phone.t("tv_reopen_miqat")) != null, "Missing reopen instruction");
                    if (!remembered && attempt == 0)
                        ((CompanionCheck) test).capture(phone, (phone.ar ? "ar" : "en") + "-manage-retry.png");
                    if (attempt == 0) PhoneUiCheck.on(test, () ->
                            find(root, setup.getString(tv.miqat.installer.R.string.try_again)).performClick());
                }
                test.runOnMainSync(setup::onBackPressed);
                await(test, () -> setup.isDestroyed() && phone.hasWindowFocus(), "Manage did not return");
                CompanionCheck.check(phone.page.equals("overview") && phone.real() == target
                        && phone.phones.read().stream().anyMatch(saved::samePairing)
                        && before.equals(ports.getAll()), "Retry or Back changed the TV or debugging records");
            }
        } finally {
            phone.phones.remove(saved);
            ports.edit().remove("port-127.0.0.2").remove("port-127.0.0.3").commit();
        }
    }

    private static Activity manage(Instrumentation test, MainActivity phone) {
        return open(test, phone, () -> phone.body.findViewWithTag("tv.cleanup").performClick());
    }

    static void changedGrant(Instrumentation test, MainActivity phone, LanCheck.Task replace) throws Exception {
        var ports = phone.getSharedPreferences("android-tv-installation", 0);
        var before = ports.getAll();
        Activity setup = manage(test, phone);
        View root = setup.getWindow().getDecorView();
        await(test, () -> find(root, setup.getString(tv.miqat.installer.R.string.cleanup_reconnect)) != null,
                "Paired discovery did not open");
        rejectsOutOfRangePairingPort(test, setup);
        replace.run();
        PhoneUiCheck.on(test, () -> {
            var inputs = fields(root, new java.util.ArrayList<>());
            inputs.get(1).setText("34567");
            find(root, setup.getString(tv.miqat.installer.R.string.pair_button)).performClick();
        });
        await(test, () -> find(root, phone.t("pairing_rejected")) != null, "Changed grant did not offer QR repair");
        ((CompanionCheck) test).capture(phone, (phone.ar ? "ar" : "en") + "-manage-repair.png");
        PhoneUiCheck.on(test, () -> find(root, phone.t("scan_qr")).performClick());
        await(test, () -> setup.isDestroyed() && phone.getWindow().getDecorView().findViewWithTag("pair.scan") != null,
                "Repair did not return to QR pairing");
        CompanionCheck.check(before.equals(ports.getAll()), "QR repair changed debugging records");
    }

    private static void rejectsOutOfRangePairingPort(Instrumentation test, Activity installer) {
        test.runOnMainSync(() -> {
            try {
                java.lang.reflect.Method pair =
                        tv.miqat.installer.MainActivity.class.getDeclaredMethod(
                                "showPair", String.class, int.class);
                pair.setAccessible(true);
                pair.invoke(installer, installer.getIntent().getStringExtra("manage-tv-apps") == null
                        ? "192.0.2.1" : "127.0.0.1", 0);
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
        return open(test, phone, () -> {
            phone.tvSetup.open();
            phone.body.findViewWithTag("setup.platform.android").performClick();
            CompanionCheck.check(
                    phone.body.findViewWithTag("setup.channel.production").isSelected(),
                    "Production must be the default");
            phone.getWindow().getDecorView().findViewWithTag("setup.continue").performClick();
        });
    }

    private static Activity open(Instrumentation test, MainActivity phone, Runnable launch) {
        await(test, phone::hasWindowFocus, "Caller not resumed before opening setup");
        Instrumentation.ActivityMonitor monitor =
                test.addMonitor(SetupActivity.class.getName(), null, false);
        try {
            test.runOnMainSync(launch);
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
