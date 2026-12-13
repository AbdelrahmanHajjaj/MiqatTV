package tv.miqat.companion;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Collections;
import tv.miqat.companion.lan.TlsIdentity;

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
            PhoneUiCheck.capture(test, installer, language + "-setup", ((CompanionCheck) test).captures);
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
            unavailableManageVerification(test, phone);
            test.runOnMainSync(phone::finish);
            test.waitForIdleSync();
        } finally {
            android.content.SharedPreferences.Editor restore = prefs.edit();
            if (original == null) restore.remove("settings");
            else restore.putString("settings", original);
            CompanionCheck.check(restore.commit(), "Cannot restore installer palette fixture");
        }
    }

    private static void unavailableManageVerification(Instrumentation test, MainActivity phone) throws Exception {
        String host = "127.0.0.2";
        TlsIdentity identity = new TlsIdentity();
        Phones.Phone paired = new Phones.Phone("https://" + host + ":45761", identity.pin, identity.encodedCertificate(),
                "i".repeat(43), "s".repeat(43), "Offline Manage fixture", "android", false);
        android.content.SharedPreferences ports = phone.getSharedPreferences("android-tv-installation", Activity.MODE_PRIVATE);
        String portKey = "port-" + host;
        CompanionCheck.check(!ports.contains(portKey), "Manage fixture needs an unused debugging endpoint");
        File adbKey = new File(phone.getFilesDir(), "adb.key");
        boolean hadKey = adbKey.exists();
        LanTv target = new LanTv(phone, phone.phones, paired, phone.catalog);
        PhoneUiCheck.on(test, () -> phone.lanTvs.add(target));
        Phones.Phone replacement = new Phones.Phone(paired.url, paired.pin, paired.certificate, paired.id,
                "x".repeat(43), paired.name, paired.profile, false);
        try {
            for (boolean rememberedPort : new boolean[]{true, false}) {
                phone.phones.put(paired);
                if (rememberedPort)
                    CompanionCheck.check(ports.edit().putInt(portKey, 5555).commit(), "Cannot stage remembered Manage port");
                else
                    CompanionCheck.check(ports.edit().remove(portKey).commit(), "Cannot clear fixture Manage port");
                SetupActivity current = openManage(test, phone, paired);
                try {
                    String retry = current.getString(tv.miqat.installer.R.string.try_again);
                    for (int attempt = 0; attempt < 2; attempt++) {
                        LiveUiCheck.untilUi(test, () -> {
                            View root = current.getWindow().getDecorView();
                            View instruction = find(root, phone.t("tv_adb_paired_continue"));
                            View button = find(root, retry);
                            return current.hasWindowFocus() && !current.isFinishing() && find(root, phone.t("disconnected")) != null
                                    && instruction != null && instruction.isShown() && button != null && button.isEnabled();
                        });
                        if (attempt == 0) PhoneUiCheck.on(test, () -> find(current.getWindow().getDecorView(), retry).performClick());
                    }
                    CompanionCheck.check(adbKey.exists() == hadKey
                            && phone.phones.read().stream().anyMatch(record -> record.credential().equals(paired.credential())),
                            "A connection failure must keep the selected TV in Manage without starting debugging");
                    if (rememberedPort) phone.phones.remove(paired);
                    else phone.phones.put(replacement);
                    PhoneUiCheck.on(test, () -> find(current.getWindow().getDecorView(), retry).performClick());
                    LiveUiCheck.untilUi(test, () -> current.isDestroyed() && phone.hasWindowFocus() && phone.page.equals("pair")
                            && phone.getWindow().getDecorView().findViewWithTag("pair.scan") != null);
                    CompanionCheck.check(find(phone.getWindow().getDecorView(), phone.t("tv_adb_paired_continue")) == null
                            && adbKey.exists() == hadKey, "A changed grant must show QR repair without debugging instructions");
                } finally {
                    if (!current.isDestroyed()) test.runOnMainSync(current::finish);
                }
            }
        } finally {
            for (Phones.Phone record : phone.phones.read()) if (record.pin.equals(paired.pin)) phone.phones.remove(record);
            CompanionCheck.check(ports.edit().remove(portKey).commit(), "Cannot remove fixture Manage port");
        }
    }

    private static SetupActivity openManage(Instrumentation test, MainActivity phone, Phones.Phone paired) {
        return openSetup(test, phone, () -> {
            phone.selected = 2;
            CompanionCheck.check(phone.real() != null && paired.pin.equals(phone.real().phone.pin),
                    "Manage must open for the selected fixture TV");
            phone.navigate("overview");
            View row = phone.body.findViewWithTag("tv.cleanup");
            CompanionCheck.check(row != null && row.isEnabled() && row.performClick(), "Manage TV Apps row did not open");
        });
    }

    static void changedWirelessGrant(Instrumentation test, Phones.Phone paired) throws Exception {
        Phones vault = new Phones(test.getTargetContext());
        CompanionCheck.check(vault.read().isEmpty(), "Wireless handoff requires an unused phone vault");
        String host = java.net.URI.create(paired.url).getHost();
        Phones.Phone replacement = new Phones.Phone(paired.url, paired.pin, paired.certificate, paired.id,
                "x".repeat(43), paired.name, paired.profile, false);
        for (boolean replace : new boolean[]{false, true}) {
            vault.put(paired);
            MainActivity phone = null;
            SetupActivity installer = null;
            try (var endpoint = java.nio.channels.ServerSocketChannel.open()) {
                endpoint.configureBlocking(false);
                endpoint.bind(new java.net.InetSocketAddress(host, 0));
                int port = endpoint.socket().getLocalPort();
                phone = LiveUiCheck.launch(test);
                MainActivity caller = phone;
                installer = openManage(test, caller, paired);
                SetupActivity current = installer;
                LiveUiCheck.untilUi(test, () -> find(current.getWindow().getDecorView(),
                        current.getString(tv.miqat.installer.R.string.cleanup_manage)) != null
                        || find(current.getWindow().getDecorView(), current.getString(tv.miqat.installer.R.string.not_wifi_title)) != null);
                Object authorization = current.verifyPairedTarget(host);
                PhoneUiCheck.on(test, () -> showWirelessCode(current, host, authorization));
                if (replace) vault.put(replacement);
                else vault.remove(paired);
                PhoneUiCheck.on(test, () -> {
                    View submit = enterWirelessCode(current, Integer.toString(port));
                    CompanionCheck.check(submit.isEnabled() && submit.performClick(), "Wireless code did not submit");
                });
                LiveUiCheck.untilUi(test, () -> current.isDestroyed() && caller.hasWindowFocus()
                        && caller.page.equals("pair") && caller.getWindow().getDecorView().findViewWithTag("pair.scan") != null);
                try (var attempted = endpoint.accept()) {
                    CompanionCheck.check(attempted == null, "Changed grant opened an OS pairing connection");
                }
                var records = vault.read();
                CompanionCheck.check(replace ? records.size() == 1 && records.get(0).credential().equals(replacement.credential())
                        : records.isEmpty(), "QR repair must preserve the current pairing state");
            } finally {
                if (installer != null && !installer.isDestroyed()) test.runOnMainSync(installer::finish);
                if (phone != null) test.runOnMainSync(phone::finish);
                for (Phones.Phone record : vault.read()) if (record.pin.equals(paired.pin)) vault.remove(record);
            }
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
            LiveUiCheck.untilUi(test, () -> phone.hasWindowFocus() && phone.body.findViewWithTag("tv.update.save") != null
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
            interruptedExport(test, current, output, candidate);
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

    private static void interruptedExport(Instrumentation test, MainActivity phone, Uri output, File candidate) throws Exception {
        byte[] original = "Existing document".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try (var document = phone.getContentResolver().openOutputStream(output, "wt")) {
            CompanionCheck.check(document != null, "Could not prepare the existing export destination");
            document.write(original);
        }
        Intent destination = new Intent().setData(output);
        Instrumentation.ActivityMonitor choose = new Instrumentation.ActivityMonitor() {
            @Override public Instrumentation.ActivityResult onStartActivity(Intent intent) {
                return Intent.ACTION_CREATE_DOCUMENT.equals(intent.getAction())
                        ? new Instrumentation.ActivityResult(Activity.RESULT_OK, destination) : null;
            }
        };
        test.addMonitor(choose);
        Instrumentation.ActivityMonitor recreated = null;
        MainActivity replacement = null;
        try {
            synchronized (tv.miqat.installer.ManualUpdatePackage.class) {
                startSave(test, phone);
                LiveUiCheck.returnFromSettings(test, phone);
                checkSaveAvailable(test, phone);
                startSave(test, phone);
                recreated = test.addMonitor(MainActivity.class.getName(), null, false);
                test.runOnMainSync(phone::recreate);
                replacement = (MainActivity) recreated.waitForActivityWithTimeout(10000);
                CompanionCheck.check(replacement != null && replacement != phone, "Exporting activity was not recreated");
                checkSaveAvailable(test, replacement);
            }
            CompanionCheck.check(phone.io.awaitTermination(25, java.util.concurrent.TimeUnit.SECONDS),
                    "Interrupted export worker did not finish");
            try (InputStream document = replacement.getContentResolver().openInputStream(output)) {
                CompanionCheck.check(document != null && java.util.Arrays.equals(digest(document),
                                java.security.MessageDigest.getInstance("SHA-256").digest(original)),
                        "A cancelled Save touched the existing document before the user retried");
            }
            LiveUiCheck.click(test, replacement, "tv.update.save");
            MainActivity current = replacement;
            LiveUiCheck.untilUi(test, () -> find(current.body, current.t("tv_manual_update_saved")) != null);
            CompanionCheck.check(choose.getHits() == 3, "Each explicit Save must open one destination picker");
            checkSavedApk(current, output, candidate);
            CompanionCheck.check(android.provider.DocumentsContract.deleteDocument(current.getContentResolver(), output),
                    "Could not remove the export fixture document");
        } finally {
            if (recreated != null) test.removeMonitor(recreated);
            test.removeMonitor(choose);
            if (replacement != null) test.runOnMainSync(replacement::finish);
        }
    }

    private static void startSave(Instrumentation test, MainActivity phone) throws Exception {
        LiveUiCheck.click(test, phone, "tv.update.save");
        LiveUiCheck.untilUi(test, () -> phone.networkBusy && "tv_manual_update_save".equals(phone.networkMessage));
        LiveUiCheck.until(() -> {
            for (var entry : Thread.getAllStackTraces().entrySet()) {
                Thread worker = entry.getKey();
                if (worker.isInterrupted() || worker.getState() != Thread.State.BLOCKED) continue;
                for (StackTraceElement frame : entry.getValue())
                    if (tv.miqat.installer.ManualUpdatePackage.class.getName().equals(frame.getClassName())) return true;
            }
            return false;
        }, () -> "The current Save worker did not reach the held APK export lock");
    }

    private static void checkSaveAvailable(Instrumentation test, MainActivity phone) throws Exception {
        LiveUiCheck.untilUi(test, () -> phone.phoneForeground && phone.hasWindowFocus());
        test.waitForIdleSync();
        PhoneUiCheck.on(test, () -> {
            View save = phone.body.findViewWithTag("tv.update.save");
            CompanionCheck.check(!phone.networkBusy && save != null && save.isEnabled(),
                    "Returning to Updates must preserve the selected APK without restarting an export");
        });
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

    private static void showWirelessCode(Activity installer, String host, Object authorization) {
        try {
            java.lang.reflect.Method pair = tv.miqat.installer.MainActivity.class.getDeclaredMethod(
                    "showPair", String.class, int.class,
                    Class.forName("tv.miqat.installer.MainActivity$WirelessCodeAuthorization"));
            pair.setAccessible(true);
            pair.invoke(installer, host, 0, authorization);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static View enterWirelessCode(Activity installer, String portNumber) {
        View root = installer.getWindow().getDecorView();
        String hint = installer.getString(tv.miqat.installer.R.string.pair_port_hint);
        android.widget.EditText port = null, code = null;
        for (android.widget.EditText field : fields(root, new java.util.ArrayList<>())) {
            if (field.getHint() != null && hint.contentEquals(field.getHint())) port = field;
            else code = field;
        }
        CompanionCheck.check(port != null && code != null, "Pairing fields are missing");
        code.setText("123456");
        port.setText(portNumber);
        View submit = find(root, installer.getString(tv.miqat.installer.R.string.pair_button));
        CompanionCheck.check(submit != null, "Pair button is missing");
        return submit;
    }

    private static void rejectsOutOfRangePairingPort(Instrumentation test, Activity installer) {
        PhoneUiCheck.on(test, () -> {
            showWirelessCode(installer, "192.0.2.1", null);
            View submit = enterWirelessCode(installer, "99999999999");
            CompanionCheck.check(!submit.isEnabled(), "An out-of-range pairing port must keep Pair disabled");
            submit.performClick();
        });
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
        return openSetup(test, phone, () -> {
            phone.tvSetup.open();
            phone.body.findViewWithTag("setup.platform.android").performClick();
            CompanionCheck.check(phone.body.findViewWithTag("setup.channel.production").isSelected(),
                    "Production must be the default");
            phone.getWindow().getDecorView().findViewWithTag("setup.continue").performClick();
        });
    }

    private static SetupActivity openSetup(Instrumentation test, MainActivity phone, Runnable launch) {
        await(test, phone::hasWindowFocus, "Caller not resumed before opening setup");
        Instrumentation.ActivityMonitor monitor =
                test.addMonitor(SetupActivity.class.getName(), null, false);
        try {
            test.runOnMainSync(launch);
            SetupActivity installer = (SetupActivity) monitor.waitForActivityWithTimeout(5000);
            CompanionCheck.check(installer != null, "Setup did not launch inside companion");
            await(test, installer::hasWindowFocus, "Setup did not receive window focus");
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
