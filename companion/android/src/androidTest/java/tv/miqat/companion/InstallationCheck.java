package tv.miqat.companion;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import tv.miqat.installer.PairedAndroidUpdate;
import tv.miqat.installer.PublicReleaseCheck;
import tv.miqat.companion.lan.LanConfig;
import tv.miqat.companion.lan.TlsIdentity;
import tv.miqat.companion.lan.TlsServer;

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
        try {
            SetupActivity manual = openPaired(test, phone, host, pin);
            checkManualUpdateGuide(test, phone, manual);
            await(test, () -> manual.isDestroyed() && phone.hasWindowFocus(), "Cancelled manual update did not return");
            CompanionCheck.check(phone.page.equals("tv-setup") && !links.contains(portKey) && !links.contains(serialKey)
                            && !links.contains(hostKey) && !links.contains("serial-" + host)
                            && java.util.Objects.equals(firstInstallHost, wizard.getString("last_tv", null))
                            && adbKey.exists() == hadKey,
                    "Cancelling a manual update changed pairing or first-install state");
            SetupActivity paired = openPaired(test, phone, host, pin);
            PublicReleaseCheck.verifyPairedConnection(test, paired, port, pin, serial);
            await(test, () -> paired.isDestroyed() && phone.hasWindowFocus(), "Paired connection did not return");
            CompanionCheck.check(links.getInt(portKey, -1) == port && serial.equals(links.getString(serialKey, null))
                            && host.equals(links.getString(hostKey, null)) && !links.contains("serial-" + host)
                            && java.util.Objects.equals(firstInstallHost, wizard.getString("last_tv", null))
                            && adbKey.exists() == hadKey && phone.page.equals("pair"),
                    "Paired setup must record only the verified connection and reject a changed selected TV");
        } finally {
            CompanionCheck.check(links.edit().remove(portKey).remove(serialKey).remove(hostKey).commit(), "Cannot clear the test connection");
        }
    }

    private static SetupActivity openPaired(Instrumentation test, MainActivity phone, String host, String pin) {
        return openSetup(test, phone, () -> phone.startActivityForResult(new Intent(phone, SetupActivity.class)
                .putExtra("prepared", true).putExtra(SetupActivity.EXTRA_SETUP_HOST, host)
                .putExtra(SetupActivity.EXTRA_PAIRED_PIN, pin).putExtra("release-channel", "staging"),
                SetupActivity.REQUEST_SETUP));
    }

    static void recreatedManualExport(Instrumentation test) throws Exception {
        android.content.Context context = test.getTargetContext();
        TlsIdentity identity = new TlsIdentity();
        LanConfig config = new LanConfig(context);
        Phones vault = new Phones(context);
        CompanionCheck.check(vault.read().isEmpty(), "Manual update check requires an unused phone vault");
        Phones.Phone saved = new Phones.Phone("https://127.0.0.1:" + config.port, identity.pin, identity.encodedCertificate(),
                "i".repeat(43), "s".repeat(43), "Manual update fixture", "android", false);
        vault.put(saved);
        try {
            recreatedManualExport(test, saved, identity, config);
        } finally {
            vault.remove(saved);
        }
    }

    private static void recreatedManualExport(Instrumentation test, Phones.Phone saved, TlsIdentity identity, LanConfig config)
            throws Exception {
        MainActivity phone = LiveUiCheck.launch(test);
        test.runOnMainSync(() -> {
            phone.selected = 2;
            CompanionCheck.check(phone.real() != null && phone.real().phone.pin.equals(saved.pin), "Fixture TV was not selected");
        });
        SetupActivity original = openPaired(test, phone, "127.0.0.1", saved.pin);
        File candidate = new File(phone.getCacheDir(), "manual-update-fixture.apk");
        String name = "Miqat-fixture-" + java.util.UUID.randomUUID() + ".apk";
        String provider = "com.android.externalstorage.documents";
        Uri folder = android.provider.DocumentsContract.buildDocumentUri(provider, "primary:Download");
        Uri output = android.provider.DocumentsContract.buildDocumentUri(provider, "primary:Download/" + name);
        Instrumentation.ActivityMonitor picker = new Instrumentation.ActivityMonitor() {
            @Override public Instrumentation.ActivityResult onStartActivity(Intent intent) {
                if (Intent.ACTION_CREATE_DOCUMENT.equals(intent.getAction())) {
                    intent.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, folder);
                    intent.putExtra(Intent.EXTRA_TITLE, name);
                }
                return null;
            }
        };
        Instrumentation.ActivityMonitor recreated = null;
        SetupActivity restored = null;
        android.app.UiAutomation automation = test.getUiAutomation();
        android.accessibilityservice.AccessibilityServiceInfo service = automation.getServiceInfo();
        int originalFlags = service.flags;
        service.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        automation.setServiceInfo(service);
        TlsServer server = null;
        boolean deleted = false;
        try {
            PublicReleaseCheck.openManualExport(test, original, candidate, saved.grantFingerprint());
            checkManualRetry(test, original);
            AtomicInteger status = new AtomicInteger(503);
            AtomicInteger served = new AtomicInteger();
            AtomicReference<String> acceptedGrant = new AtomicReference<>(saved.credential());
            String info = new org.json.JSONObject().put("protocol", tv.miqat.core.CompanionProtocol.LEGACY_VERSION)
                    .put("profile", "android").put("name", saved.name).toString();
            server = new TlsServer(identity, config, request -> {
                if (!request.method.equals("GET") || !request.path.equals("/v1/info")
                        || !("Bearer " + acceptedGrant.get()).equals(request.headers.get("authorization")))
                    return new TlsServer.Response(404, "{}");
                int reply = status.get();
                served.set(reply);
                return new TlsServer.Response(reply, reply == 200 ? info : "{}");
            }, true);
            checkManualRetry(test, original);
            CompanionCheck.check(served.get() == 503, "The TV starting up did not return the temporary failure");
            test.addMonitor(picker);
            test.runOnMainSync(() -> CompanionCheck.check(original.getWindow().getDecorView()
                    .findViewWithTag("manual.update.save").performClick(), "Could not open DocumentsUI"));
            LiveUiCheck.until(() -> {
                var root = automation.getRootInActiveWindow();
                return root != null && String.valueOf(root.getPackageName()).endsWith(".documentsui")
                        && !root.findAccessibilityNodeInfosByText(name).isEmpty();
            }, () -> "The system document picker did not open");
            recreated = test.addMonitor(SetupActivity.class.getName(), null, false);
            test.runOnMainSync(original::recreate);
            LiveUiCheck.untilUi(test, original::isDestroyed);
            LiveUiCheck.until(() -> {
                var root = automation.getRootInActiveWindow();
                if (root == null || !String.valueOf(root.getPackageName()).endsWith(".documentsui")
                        || root.findAccessibilityNodeInfosByText(name).isEmpty()) return false;
                for (var save : root.findAccessibilityNodeInfosByViewId("android:id/button1"))
                    if (save.isVisibleToUser() && save.isEnabled()
                            && save.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)) return true;
                return false;
            }, () -> "Could not save the selected document in the system picker");
            restored = (SetupActivity) recreated.waitForActivityWithTimeout(10000);
            CompanionCheck.check(restored != null && restored != original, "System result did not return to a recreated installer");
            SetupActivity guide = restored;
            LiveUiCheck.untilUi(test, () -> find(guide.getWindow().getDecorView(),
                    guide.getString(tv.miqat.installer.R.string.manual_update_saved)) != null);
            try (InputStream actual = phone.getContentResolver().openInputStream(output);
                    InputStream expected = Files.newInputStream(candidate.toPath())) {
                CompanionCheck.check(actual != null && java.util.Arrays.equals(digest(actual), digest(expected)),
                        "Recreated installer exported different bytes from the selected TV APK");
            }
            CompanionCheck.check(android.provider.DocumentsContract.deleteDocument(phone.getContentResolver(), output),
                    "Could not remove the manual export fixture document");
            deleted = true;
            status.set(200);
            guide.verifyPairedTarget("127.0.0.1");
            CompanionCheck.check(served.get() == 200, "The recreated selection must accept the original authenticated grant");
            status.set(403);
            clickManualCheck(test, guide);
            LiveUiCheck.untilUi(test, () -> guide.isDestroyed() && phone.hasWindowFocus()
                    && phone.page.equals("pair") && saved.pin.equals(phone.pairingUi.repairPin)
                    && phone.getWindow().getDecorView().findViewWithTag("pair.scan") != null);
            CompanionCheck.check(served.get() == 403, "The selected TV did not reject the pairing");
            status.set(200);
            changedGrantAfterRecreation(test, phone, saved, candidate, acceptedGrant, served);
        } finally {
            if (server != null) server.close();
            service.flags = originalFlags;
            automation.setServiceInfo(service);
            if (recreated != null) test.removeMonitor(recreated);
            test.removeMonitor(picker);
            if (!deleted && phone.checkUriPermission(output, android.os.Process.myPid(), android.os.Process.myUid(),
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                CompanionCheck.check(android.provider.DocumentsContract.deleteDocument(phone.getContentResolver(), output),
                        "Could not remove the manual export fixture document");
            if (restored != null) test.runOnMainSync(restored::finish);
            if (!original.isDestroyed()) test.runOnMainSync(original::finish);
            test.runOnMainSync(phone::finish);
        }
    }

    private static void changedGrantAfterRecreation(Instrumentation test, MainActivity phone, Phones.Phone saved, File candidate,
            AtomicReference<String> acceptedGrant, AtomicInteger served) throws Exception {
        String host = java.net.URI.create(saved.url).getHost();
        SetupActivity original = openPaired(test, phone, host, saved.pin);
        SetupActivity restored = null;
        Phones vault = new Phones(phone);
        Instrumentation.ActivityMonitor monitor = test.addMonitor(SetupActivity.class.getName(), null, false);
        try {
            original.verifyPairedTarget(host);
            PublicReleaseCheck.openManualExport(test, original, candidate, original.verifiedGrantFingerprint(host));
            test.runOnMainSync(original::recreate);
            restored = (SetupActivity) monitor.waitForActivityWithTimeout(10000);
            CompanionCheck.check(restored != null && restored != original, "The manual update guide did not recreate");
            SetupActivity guide = restored;
            LiveUiCheck.untilUi(test, () -> guide.getWindow().getDecorView().findViewWithTag("manual.update.check") != null);
            Phones.Phone replacement = new Phones.Phone(saved.url, saved.pin, saved.certificate, saved.id, "r".repeat(43),
                    saved.name, saved.profile, false);
            vault.put(replacement);
            acceptedGrant.set(replacement.credential());
            served.set(0);
            android.content.SharedPreferences records = phone.getSharedPreferences("android-tv-installation", 0);
            java.util.Map<String, ?> before = records.getAll();
            clickManualCheck(test, guide);
            LiveUiCheck.untilUi(test, () -> guide.isDestroyed() && phone.hasWindowFocus() && phone.page.equals("pair")
                    && saved.pin.equals(phone.pairingUi.repairPin) && phone.getWindow().getDecorView().findViewWithTag("pair.scan") != null);
            CompanionCheck.check(served.get() == 200 && before.equals(records.getAll()),
                    "A replacement grant authenticated by the same TV must return to pairing and preserve the installation");
        } finally {
            acceptedGrant.set(saved.credential());
            vault.put(saved);
            test.removeMonitor(monitor);
            if (restored != null) test.runOnMainSync(restored::finish);
            if (!original.isDestroyed()) test.runOnMainSync(original::finish);
        }
    }

    private static void clickManualCheck(Instrumentation test, SetupActivity guide) {
        test.runOnMainSync(() -> CompanionCheck.check(guide.getWindow().getDecorView()
                .findViewWithTag("manual.update.check").performClick(), "Could not check the manual update"));
    }

    private static void checkManualRetry(Instrumentation test, SetupActivity guide) throws Exception {
        clickManualCheck(test, guide);
        LiveUiCheck.untilUi(test, () -> guide.hasWindowFocus() && find(guide.getWindow().getDecorView(),
                guide.getString(tv.miqat.installer.R.string.manual_update_check_failed)) != null
                && guide.getWindow().getDecorView().findViewWithTag("manual.update.save").isEnabled());
    }

    private static byte[] digest(InputStream input) throws java.io.IOException, java.security.NoSuchAlgorithmException {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        try (var stream = new java.security.DigestInputStream(input, digest)) {
            byte[] buffer = new byte[8192];
            while (stream.read(buffer) != -1) {}
        }
        return digest.digest();
    }

    private static void checkManualUpdateGuide(Instrumentation test, MainActivity phone, SetupActivity installer)
            throws Exception {
        PairedAndroidUpdate.Version candidate = new PairedAndroidUpdate.Version("0.8.0", 800);
        String instruction = installer.manualUpdateInstruction(false, candidate.name());
        CompanionCheck.check(instruction.equals(phone.t("tv_manual_update_apk").replace("{version}", candidate.name()))
                        && installer.manualUpdateInstruction(true, candidate.name())
                                .equals(phone.t("tv_manual_update_stable").replace("{version}", candidate.name())),
                "Manual update directions must use the current language, selected source and version");
        AtomicInteger checks = new AtomicInteger();
        AtomicReference<Intent> created = new AtomicReference<>();
        Instrumentation.ActivityMonitor picker = new Instrumentation.ActivityMonitor() {
            @Override public Instrumentation.ActivityResult onStartActivity(Intent intent) {
                if (!Intent.ACTION_CREATE_DOCUMENT.equals(intent.getAction())) return null;
                created.set(intent);
                return new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null);
            }
        };
        test.addMonitor(picker);
        try {
            test.runOnMainSync(() -> {
                PublicReleaseCheck.showManualUpdate(installer, instruction, candidate, checks::incrementAndGet);
                View screen = installer.getWindow().getDecorView();
                View save = screen.findViewWithTag("manual.update.save");
                CompanionCheck.check(find(screen, instruction) != null && instruction.contains(candidate.name())
                                && save != null && save == find(screen, installer.getString(tv.miqat.installer.R.string.manual_update_save))
                                && created.get() == null && checks.get() == 0,
                        "The manual guide must show the selected version and wait for an action");
            });
            PhoneUiCheck.capture(test, installer, (phone.ar ? "ar" : "en") + "-manual-update",
                    ((CompanionCheck) test).captures);
            test.runOnMainSync(() -> CompanionCheck.check(
                    installer.getWindow().getDecorView().findViewWithTag("manual.update.save").performClick(),
                    "Could not open the update export picker"));
            await(test, () -> created.get() != null && installer.hasWindowFocus(), "Cancelled export did not return to the guide");
            Intent export = created.get();
            CompanionCheck.check(export.hasCategory(Intent.CATEGORY_OPENABLE) && export.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY, false)
                            && "application/vnd.android.package-archive".equals(export.getType())
                            && ("Miqat-Android-TV-" + candidate.code() + ".apk").equals(export.getStringExtra(Intent.EXTRA_TITLE)),
                    "Save must offer a local APK document for the selected TV version");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                checkExportedBytes(installer);
            test.runOnMainSync(() -> {
                View screen = installer.getWindow().getDecorView();
                View check = screen.findViewWithTag("manual.update.check"), cancel = screen.findViewWithTag("manual.update.cancel");
                CompanionCheck.check(check != null && check == find(screen, installer.getString(tv.miqat.installer.R.string.manual_update_check))
                                && checks.get() == 0 && check.performClick() && checks.get() == 1,
                        "Cancelling Save must leave the installed-version check under user control");
                CompanionCheck.check(cancel != null && cancel.performClick(), "Could not leave the manual update guide");
            });
        } finally {
            test.removeMonitor(picker);
        }
    }

    @android.annotation.TargetApi(Build.VERSION_CODES.Q)
    private static void checkExportedBytes(SetupActivity installer) throws Exception {
        byte[] expected = "Selected TV package fixture".getBytes(StandardCharsets.UTF_8);
        Path apk = Files.createTempFile(installer.getCacheDir().toPath(), "manual-update-", ".apk");
        try {
            Files.write(apk, expected);
            ContentResolver resolver = installer.getContentResolver();
            ContentValues item = new ContentValues();
            item.put(MediaStore.MediaColumns.DISPLAY_NAME, apk.getFileName().toString());
            item.put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive");
            item.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri document = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), item);
            CompanionCheck.check(document != null, "Could not create the test's pending Downloads entry");
            try {
                PublicReleaseCheck.writeManualUpdate(installer, document, apk.toFile());
                try (InputStream input = resolver.openInputStream(document)) {
                    CompanionCheck.check(input != null, "Could not read the exported TV update");
                    for (byte value : expected)
                        CompanionCheck.check(input.read() == (value & 0xff), "Exported APK bytes differ from the selected file");
                    CompanionCheck.check(input.read() == -1, "Exported APK contains trailing bytes");
                }
            } finally {
                CompanionCheck.check(resolver.delete(document, null, null) == 1, "Could not remove the test's export");
            }
        } finally {
            Files.delete(apk);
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
