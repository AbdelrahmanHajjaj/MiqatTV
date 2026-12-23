package tv.miqat.companion.about;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONException;

public final class UpdateMetadataCheck {
    private UpdateMetadataCheck() {}

    public static void run() throws Exception {
        String stable = "{\"tag\":\"v0.7.6\",\"android\":{"
                + "\"tv.miqat.companion\":{\"versionCode\":38,\"versionName\":\"0.5.22\"},"
                + "\"tv.miqat.home\":{\"versionCode\":15,\"versionName\":\"0.7.4\"}}}";
        AboutUpdates.Result phone = AboutUpdates.read(stable, "tv.miqat.companion");
        AboutUpdates.Result tv = AboutUpdates.read(stable, "tv.miqat.home");
        if (phone.code() != 38 || tv.code() != 15 || !phone.version().equals("0.5.22")
                || !phone.url().equals("https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/download/v0.7.6/miqat-phone.apk")
                || !tv.url().equals("https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/download/v0.7.6/miqat.apk")) {
            throw new AssertionError("One stable release must supply independent Android versions");
        }
        reject(stable.replace("v0.7.6", "v0.7.6-preview.1"), "tv.miqat.companion");
        reject(stable.replace(":38", ":38.5"), "tv.miqat.companion");
        reject(stable, "tv.miqat.webos");
        String releases = "[{\"tag_name\":\"v0.9.2-staging.2\",\"draft\":false,\"prerelease\":true,\"published_at\":\"2026-12-22T10:00:00Z\",\"assets\":[{\"name\":\"miqat.apk\"}]},"
                + "{\"tag_name\":\"v0.9.2-staging.1\",\"draft\":false,\"prerelease\":true,\"published_at\":\"2026-12-21T10:00:00Z\",\"assets\":[{\"name\":\"miqat.apk\"},{\"name\":\"miqat-phone.apk\"}]},"
                + "{\"tag_name\":\"v0.9.3\",\"draft\":false,\"prerelease\":false,\"published_at\":\"2026-12-23T10:00:00Z\",\"assets\":[{\"name\":\"miqat.apk\"}]}]";
        AboutUpdates.Result staging = AboutUpdates.readStaging(releases, "tv.miqat.home");
        if (staging.code() != 9002002 || !staging.version().equals("0.9.2")
                || !staging.url().equals("https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/download/v0.9.2-staging.2/miqat.apk")
                || AboutUpdates.readStaging(releases, "tv.miqat.companion").code() != 9002001)
            throw new AssertionError("Staging must be the newest prerelease that has this app");
        if (!UpdatePackage.trustedHost(new URL("https://release-assets.githubusercontent.com/example"))
                || UpdatePackage.trustedHost(new URL("http://github.com/example"))
                || UpdatePackage.trustedHost(new URL("https://github.com:444/example"))
                || UpdatePackage.trustedHost(new URL("https://github.com.example.org/example"))) {
            throw new AssertionError("APK redirects must stay on trusted HTTPS hosts");
        }
        byte[] payload = new byte[128 * 1024];
        List<Integer> progress = new ArrayList<>();
        ByteArrayOutputStream downloaded = new ByteArrayOutputStream();
        UpdatePackage.copyDownload(new ByteArrayInputStream(payload), downloaded,
                payload.length, Long.MAX_VALUE, progress::add);
        if (!progress.equals(Arrays.asList(0, 50, 100)) || downloaded.size() != payload.length)
            throw new AssertionError("Download progress must follow bytes written");
        progress.clear();
        UpdatePackage.copyDownload(new ByteArrayInputStream(payload), downloaded, -1, Long.MAX_VALUE, progress::add);
        if (!progress.equals(Collections.singletonList(UpdatePackage.INDETERMINATE)))
            throw new AssertionError("An unknown response length must stay indeterminate");
        try {
            UpdatePackage.copyDownload(new ByteArrayInputStream(payload), downloaded,
                    payload.length + 1, Long.MAX_VALUE, progress::add);
            throw new AssertionError("Truncated update accepted");
        } catch (IOException expected) {}
    }

    @SuppressWarnings("deprecation")
    public static void releaseNotes(Context context) {
        String name = "miqat-release-notes-fixture";
        var prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE);
        PackageInfo info = new PackageInfo();
        info.versionCode = 40;
        info.firstInstallTime = info.lastUpdateTime = 10;
        prefs.edit().clear().commit();
        try {
            if (ReleaseNotes.claim(prefs, info)) throw new AssertionError("Fresh install opened release notes");
            info.versionCode++;
            info.lastUpdateTime++;
            if (!ReleaseNotes.claim(prefs, info) || ReleaseNotes.claim(prefs, info))
                throw new AssertionError("An upgrade must open release notes once");
            prefs.edit().clear().commit();
            if (!ReleaseNotes.claim(prefs, info) || ReleaseNotes.claim(prefs, info))
                throw new AssertionError("An existing installation must see its first changelog once");
        } finally {
            context.deleteSharedPreferences(name);
        }
    }

    @SuppressWarnings("deprecation")
    public static void daily(Context context, boolean enabled) {
        List<JobInfo> jobs = context.getSystemService(JobScheduler.class).getAllPendingJobs();
        long daily = jobs.stream().filter(job -> job.getId() != UpdateJob.MANUAL
                && job.getService().getClassName().equals(UpdateJob.class.getName())).count();
        if (daily != (enabled ? 1 : 0)) throw new AssertionError("Unexpected number of automatic update jobs: " + daily);
        if (enabled) {
            JobInfo job = context.getSystemService(JobScheduler.class).getPendingJob(UpdateJob.DAILY);
            long now = System.currentTimeMillis();
            if (job == null || job.isPeriodic() || !job.isPersisted() || job.getNetworkType() != JobInfo.NETWORK_TYPE_ANY
                    || job.getExtras().getLong("interval") != 21_600_000L
                    || job.getExtras().getLong("due") > now + 21_600_000L
                    || job.getMinLatencyMillis() > 21_600_000L)
                throw new AssertionError("Automatic updates require a six-hour deadline and network access");
        }
    }

    public static void automaticOffer(Activity activity, AlertDialog.Builder builder, boolean rtl) {
        acceptedOffer(activity, builder, rtl).cancel();
        manualPending(activity);
    }

    public static AlertDialog acceptedOffer(Activity activity, AlertDialog.Builder builder, boolean rtl) {
        AboutUpdates.Labels labels = labels();
        AboutUpdates.Result candidate = new AboutUpdates.Result(Integer.MAX_VALUE, "999.0.0",
                "https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/download/v999.0.0/miqat-phone.apk");
        UpdateConfirmation.failedOffer(activity, candidate);
        AlertDialog dialog = AboutUpdates.onVisit(activity, builder, rtl, labels);
        if (dialog == null || !dialog.isShowing() || !dialog.getButton(AlertDialog.BUTTON_POSITIVE).isShown())
            throw new AssertionError("An available foreground update must show its installation action");
        if (!dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick())
            throw new AssertionError("Could not accept the update offer");
        if (!dialog.isShowing() || dialog.getButton(AlertDialog.BUTTON_POSITIVE).isShown())
            throw new AssertionError("The accepted update should show its status with a Close action");
        return dialog;
    }

    public static void assertNoFailure(Activity activity, AlertDialog.Builder builder, boolean rtl) {
        if (AboutUpdates.onVisit(activity, builder, rtl, labels()) != null)
            throw new AssertionError("Foreground failure was reported again on return");
    }

    public static void failureVisit(Activity activity, AlertDialog.Builder builder, boolean rtl) {
        UpdateNotifications.failed(activity);
        AboutUpdates.Labels labels = labels();
        AlertDialog failure = AboutUpdates.onVisit(activity, builder, rtl, labels);
        if (failure == null) throw new AssertionError("The next visit did not show the failed update");
        try {
            android.widget.TextView message = failure.findViewById(android.R.id.message);
            if (message == null || !message.getText().toString().equals(labels.failed()))
                throw new AssertionError("The return visit did not show the failed update");
        } finally {
            failure.dismiss();
        }
        if (AboutUpdates.onVisit(activity, builder, rtl, labels) != null)
            throw new AssertionError("A failure was reported more than once");
    }

    private static AboutUpdates.Labels labels() {
        return new AboutUpdates.Labels("Updates", "Checking", "Current", "Available",
                "Failed", "Install", "Downloading", "Verifying", "Install failed", "Close");
    }

    static AboutUpdates.Result previousRelease(Context context) {
        long code = UpdateApprovalCheck.fixtureOffer(context, fixture(context)).code() - 1;
        return new AboutUpdates.Result(code, "0.7.29",
                "https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/download/v0.7.29/miqat-phone.apk");
    }

    static void seeFailure(Activity activity, AboutUpdates.Result expected) {
        var dialog = AboutUpdates.onVisit(activity, new AlertDialog.Builder(activity), false, labels());
        if (dialog == null) throw new AssertionError("A new transfer erased the previous failure");
        try {
            android.widget.TextView message = dialog.findViewById(android.R.id.message);
            if (!message.getText().toString().contains(expected.version()) || UpdateConfirmation.hasFailure(activity, expected))
                throw new AssertionError("Previous failed release was not presented and acknowledged");
        } finally {
            dialog.dismiss();
        }
    }

    public static void queueDailyDownload(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        JobInfo daily = scheduler.getPendingJob(UpdateJob.DAILY);
        if (daily == null) throw new AssertionError("Enable automatic updates before queuing the automatic download");
        JobInfo request = new JobInfo.Builder(UpdateJob.MANUAL, daily.getService())
                .setExtras(daily.getExtras()).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build();
        if (scheduler.schedule(request) != JobScheduler.RESULT_SUCCESS)
            throw new AssertionError("Could not queue the daily metadata lookup");
    }

    public static void acceptDuringDailyLookup(Context context, Runnable accept) throws InterruptedException {
        CountDownLatch reading = new CountDownLatch(1), release = new CountDownLatch(1);
        URL.setURLStreamHandlerFactory(protocol -> !"https".equals(protocol) ? null : new URLStreamHandler() {
            @Override protected URLConnection openConnection(URL url) throws IOException {
                if (!url.getPath().endsWith("/updates.json")) throw new IOException("Unexpected fixture request");
                reading.countDown();
                try {
                    if (!release.await(30, TimeUnit.SECONDS)) throw new IOException("Timed out waiting for the offer");
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Metadata request interrupted", stopped);
                }
                throw new IOException("Fixture metadata unavailable");
            }
        });
        try {
            startDailyLookup(context);
            if (!reading.await(30, TimeUnit.SECONDS))
                throw new AssertionError("The automatic worker did not start reading metadata");
            accept.run();
            manualPending(context);
        } finally {
            release.countDown();
        }
    }

    static void startDailyLookup(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        JobInfo daily = scheduler.getPendingJob(UpdateJob.DAILY);
        var extras = new android.os.PersistableBundle(daily.getExtras());
        extras.putLong("slot", System.currentTimeMillis() - 1);
        JobInfo lookup = new JobInfo.Builder(UpdateJob.MANUAL, daily.getService())
                .setExtras(extras).setOverrideDeadline(0).build();
        if (scheduler.schedule(lookup) != JobScheduler.RESULT_SUCCESS)
            throw new AssertionError("Could not dispatch the automatic update fixture");
    }

    public static void manualPending(Context context) {
        JobInfo manual = context.getSystemService(JobScheduler.class).getPendingJob(UpdateJob.MANUAL);
        if (manual == null || manual.isPeriodic() || !manual.isPersisted() || manual.getExtras().getLong("code") != Integer.MAX_VALUE
                || !manual.getService().getClassName().equals(UpdateJob.class.getName()))
            throw new AssertionError("The manually accepted update did not survive leaving the offer");
    }

    public static void cancelManual(Context context) {
        context.getSystemService(JobScheduler.class).cancel(UpdateJob.MANUAL);
    }

    public static void notifications(Context context) {
        var labels = new UpdateNotifications.Labels("Updates", "Install", "Downloading", "Verifying");
        try {
            UpdateNotifications.progress(context, labels, 50);
            awaitProgress(context, Notification.EXTRA_TEXT, "Downloading", 50, false);
            UpdateNotifications.progress(context, labels, UpdatePackage.VERIFYING);
            awaitProgress(context, Notification.EXTRA_TEXT, "Verifying", 0, true);
        } finally {
            UpdateNotifications.clear(context);
        }
    }

    static void awaitProgress(Context context, String field, String text, int percent, boolean indeterminate) {
        long deadline = SystemClock.elapsedRealtime() + 5_000;
        while (SystemClock.elapsedRealtime() < deadline) {
            for (var notice : context.getSystemService(NotificationManager.class).getActiveNotifications()) {
                Notification notification = notice.getNotification();
                if (!"tv.miqat.updates".equals(notification.getChannelId())) continue;
                if (text.contentEquals(notification.extras.getCharSequence(field, ""))
                        && notification.extras.getInt(Notification.EXTRA_PROGRESS) == percent
                        && notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE) == indeterminate) return;
            }
            SystemClock.sleep(50);
        }
        throw new AssertionError("Missing update notification phase: " + text);
    }

    public static boolean install(Instrumentation test) throws Exception {
        run();
        Context context = test.getTargetContext();
        Path fixture = fixture(context);
        PackageInfo current = AboutMiqat.packageInfo(context);
        PackageInfo candidate = context.getPackageManager().getPackageArchiveInfo(fixture.toString(), 0);
        if (candidate == null || AboutUpdates.code(candidate) <= AboutUpdates.code(current)) {
            throw new AssertionError("Supply a newer same-signed Miqat APK as update-fixture.apk");
        }
        try {
            int wrong = UpdatePackage.stage(context, fixture, new AboutUpdates.Result(AboutUpdates.code(current), current.versionName, ""));
            context.getPackageManager().getPackageInstaller().abandonSession(wrong);
            throw new AssertionError("Accepted APK with the wrong release version");
        } catch (IOException expected) {}
        Activity activity = test.startActivitySync(new Intent(Intent.ACTION_MAIN).setClassName(context, "tv.miqat.companion.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        int session = UpdatePackage.stage(context, fixture, new AboutUpdates.Result(AboutUpdates.code(candidate), candidate.versionName, ""));
        test.runOnMainSync(activity::finish);
        test.waitForIdleSync();
        UpdateConfirmation.failedOffer(context, previousRelease(context));
        UpdateNotifications.failed(context);
        UpdatePackage.confirm(context, session, UpdateApprovalCheck.fixtureOffer(context, fixture),
                new UpdateNotifications.Labels("Updates", "Install", "Downloading", "Verifying"), true);
        if (Build.VERSION.SDK_INT >= 31) return false;
        long deadline = SystemClock.elapsedRealtime() + 15_000;
        boolean tapped = false;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (!tapped) {
                for (var item : context.getSystemService(NotificationManager.class).getActiveNotifications()) {
                    var notice = item.getNotification();
                    if ("tv.miqat.updates".equals(notice.getChannelId()) && notice.contentIntent != null) {
                        notice.contentIntent.send();
                        tapped = true;
                        break;
                    }
                }
            }
            AccessibilityNodeInfo root = test.getUiAutomation().getRootInActiveWindow();
            if (tapped && root != null && root.getPackageName() != null && root.getPackageName().toString().contains("packageinstaller")) return true;
            SystemClock.sleep(100);
        }
        throw new AssertionError("The update notification did not open Android's confirmation screen");
    }

    public static void installed(Context context) throws Exception {
        PackageInfo candidate = context.getPackageManager().getPackageArchiveInfo(fixture(context).toString(), 0);
        if (candidate == null || AboutUpdates.code(AboutMiqat.packageInfo(context)) != AboutUpdates.code(candidate)) {
            throw new AssertionError("The committed update is not installed");
        }
        UpdateJob.AutomaticNotifications labels = (UpdateJob.AutomaticNotifications) context.getApplicationContext();
        awaitProgress(context, Notification.EXTRA_TITLE, labels.updateStatus(candidate.versionName, true), 0, false);
    }

    public static void approval(Instrumentation test, Activity activity, java.util.concurrent.Callable<Void> returnToApp)
            throws Exception {
        UpdateApprovalCheck.run(test, activity, fixture(activity), labels(), returnToApp);
    }

    public static void recovery(Instrumentation test, String suite) throws Exception {
        Context context = test.getTargetContext();
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        var state = context.getSharedPreferences("installer-recovery-test", Context.MODE_PRIVATE);
        var receiver = new android.content.ComponentName(context, UpdateConfirmation.class);
        var packages = context.getPackageManager();
        int boot = android.provider.Settings.Global.getInt(context.getContentResolver(), android.provider.Settings.Global.BOOT_COUNT);
        var candidate = UpdateApprovalCheck.fixtureOffer(context, fixture(context));
        if (suite.equals("update-recovery-overlap")) {
            overlap(test, context, candidate);
            return;
        }
        if (suite.equals("update-recovery-returned")) {
            presentedHandoff(test, context, candidate);
            return;
        }
        if (suite.equals("update-recovery-history-prepare")) {
            UpdateConfirmation.failedOffer(context, previousRelease(context));
            recovery(test, "update-recovery-approved-prepare");
            return;
        }
        if (suite.equals("update-recovery-history")) {
            var prior = previousRelease(context);
            int id = state.getInt("session", -1);
            if (id == -1 || !UpdateConfirmation.hasApproval(context, id) || !UpdateConfirmation.hasFailure(context, prior))
                throw new AssertionError("Prepare the older failure and newer committed approval");
            Activity activity = test.startActivitySync(new Intent().setClassName(context, "tv.miqat.companion.MainActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
            try {
                long limit = SystemClock.elapsedRealtime() + 15_000;
                while (SystemClock.elapsedRealtime() < limit) {
                    var root = test.getUiAutomation().getRootInActiveWindow();
                    if (root != null && !root.findAccessibilityNodeInfosByText(prior.version()).isEmpty()
                            && !root.findAccessibilityNodeInfosByText("Couldn’t download or install").isEmpty()) break;
                    SystemClock.sleep(50);
                }
                if (SystemClock.elapsedRealtime() >= limit || UpdateConfirmation.hasFailure(context, prior)
                        || !UpdateConfirmation.hasApproval(context, id)) throw new AssertionError("A new commit hid the earlier failed release");
            } finally {
                test.runOnMainSync(activity::finish);
                installer.abandonSession(id);
                long stopped = SystemClock.elapsedRealtime() + 5_000;
                while (UpdateConfirmation.hasApproval(context, id) && SystemClock.elapsedRealtime() < stopped) SystemClock.sleep(25);
                UpdateConfirmation.acknowledge(context, candidate);
                state.edit().clear().commit();
            }
            return;
        }
        if (suite.equals("update-recovery-terminal")) {
            terminal(test, context, installer, candidate);
            return;
        }
        if (suite.equals("update-recovery-notification")) {
            int session = state.getInt("session", -1);
            if (session == -1 || !state.getBoolean("saved", false) || state.getInt("boot", -1) != boot)
                throw new AssertionError("Prepare an approval, tap its system notification, then cancel Android's installer");
            if (installer.getSessionInfo(session) != null || UpdateConfirmation.hasApproval(context, session)
                    || candidate.code() <= AboutUpdates.code(AboutMiqat.packageInfo(context))
                    || UpdateConfirmation.nextFailure(context) != null || UpdateNotifications.takeFailure(context))
                throw new AssertionError("Cancelling from the system notification did not end the update cleanly");
            state.edit().clear().commit();
            return;
        }
        if (suite.endsWith("-prepare")) {
            boolean saved = suite.equals("update-recovery-approved-prepare");
            boolean beforeCommit = suite.equals("update-recovery-unsealed-prepare");
            if (!installer.getMySessions().isEmpty()) throw new AssertionError("Expected a clean installer");
            PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(context.getPackageName());
            if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
            int id = installer.createSession(params);
            int enabled = packages.getComponentEnabledSetting(receiver);
            try {
                Path apk = fixture(context);
                try (PackageInstaller.Session session = installer.openSession(id);
                     var output = session.openWrite("base.apk", 0, java.nio.file.Files.size(apk))) {
                    java.nio.file.Files.copy(apk, output);
                    session.fsync(output);
                }
                if (!saved && !beforeCommit) {
                    packages.setComponentEnabledSetting(receiver, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
                }
                if (beforeCommit) {
                    UpdatePackage.statusReceiver(context, id, labels().notification());
                    UpdateConfirmation.recordCommit(context, id, candidate);
                } else {
                    UpdatePackage.confirm(context, id, candidate, labels().notification());
                }
                long deadline = SystemClock.elapsedRealtime() + 30_000;
                while (saved && !UpdateConfirmation.hasApproval(context, id) && SystemClock.elapsedRealtime() < deadline)
                    SystemClock.sleep(50);
                if (saved) test.waitForIdleSync();
                if (installer.getSessionInfo(id).isSealed() == beforeCommit || !UpdatePackage.hasCallback(context, id)
                        || UpdateConfirmation.hasApproval(context, id) != saved) throw new AssertionError("Expected a live, sealed self-update");
                if (!state.edit().putInt("session", id).putInt("boot", boot).putInt("receiver", enabled)
                        .putBoolean("saved", saved).putBoolean("unsealed", beforeCommit).commit())
                    throw new AssertionError("Unable to record recovery setup");
            } catch (Exception | AssertionError failure) {
                packages.setComponentEnabledSetting(receiver, enabled, PackageManager.DONT_KILL_APP);
                installer.abandonSession(id);
                throw failure;
            }
            return;
        }
        int id = state.getInt("session", -1);
        if (id < 0) throw new AssertionError("Prepare the interrupted installer session first");
        boolean rebooted = boot != state.getInt("boot", boot);
        boolean saved = state.getBoolean("saved", false);
        boolean unsealed = state.getBoolean("unsealed", false);
        boolean unavailable = suite.equals("update-recovery-unavailable");
        boolean aborted = suite.equals("update-recovery-aborted");
        boolean lost = suite.equals("update-recovery-lost") || suite.equals("update-recovery-waiting");
        if (rebooted || lost) packages.setComponentEnabledSetting(receiver, state.getInt("receiver", PackageManager.COMPONENT_ENABLED_STATE_DEFAULT),
                PackageManager.DONT_KILL_APP);
        var orphan = installer.getSessionInfo(id);
        if (orphan == null || orphan.isSealed() == unsealed || UpdateConfirmation.hasApproval(context, id) != saved)
            throw new AssertionError("Expected the original sealed session and approval state");
        if (suite.equals("update-recovery-expired")) {
            if (!saved || !rebooted || UpdatePackage.hasCallback(context, id)) throw new AssertionError("Expected a lost approval callback");
            installer.abandonSession(id);
            long deadline = SystemClock.elapsedRealtime() + 5_000;
            while (installer.getSessionInfo(id) != null && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(25);
            if (installer.getSessionInfo(id) != null) throw new AssertionError("Expected the installer session to be gone");
        }
        if (unavailable) {
            if (rebooted || !saved || !UpdatePackage.hasCallback(context, id)) throw new AssertionError("Expected a live approval");
            String uri = new Intent().setClassName(context, "tv.miqat.companion.MissingInstallerActivity").toUri(Intent.URI_INTENT_SCHEME);
            if (!context.getSharedPreferences("tv.miqat.update.approval", 0).edit().putString("intent", uri).commit())
                throw new AssertionError("Could not set the unavailable approval activity");
        }
        if (aborted) {
            if (!saved || rebooted) throw new AssertionError("Expected an unpresented, live approval");
            installer.abandonSession(id);
            long deadline = SystemClock.elapsedRealtime() + 5_000;
            while (!UpdateConfirmation.hasFailure(context, candidate)
                    && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(50);
        }
        if (lost) {
            if (saved || rebooted || unsealed || !UpdatePackage.hasCallback(context, id))
                throw new AssertionError("Prepare a missing first callback on this boot");
            if (suite.equals("update-recovery-waiting")) retryInOpenAbout(test, context);
            else {
                ageCommit(context, 0);
                retryOnVisit(test, context, candidate.version(), false, id);
            }
            test.runOnMainSync(() -> new UpdateConfirmation().onReceive(context, new Intent()
                    .putExtra(PackageInstaller.EXTRA_SESSION_ID, id)
                    .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED)));
        } else if (rebooted || unsealed || unavailable || aborted) {
            retryOnVisit(test, context, candidate.version(), unavailable, id);
        } else if (!UpdateJob.install(context, candidate, labels().notification(), false)) {
            throw new AssertionError("Manual install was rejected");
        }
        if (!rebooted && !unsealed && !unavailable && !aborted && !lost) {
            if (!UpdatePackage.hasCallback(context, id) || installer.getSessionInfo(id) == null || UpdateJob.manualOffer(context) != null
                    || UpdateConfirmation.pending(context) != saved)
                throw new AssertionError("The live installer callback was lost across process restart");
            return;
        }
        try {
            if (!candidate.equals(UpdateJob.manualOffer(context))) throw new AssertionError("Retry did not queue the exact committed release");
            long deadline = SystemClock.elapsedRealtime() + 5_000;
            while (installer.getSessionInfo(id) != null && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(25);
            if (installer.getSessionInfo(id) != null || rebooted && UpdatePackage.hasCallback(context, id)
                    || UpdateConfirmation.hasApproval(context, id) || UpdateConfirmation.nextFailure(context) != null || UpdateNotifications.takeFailure(context))
                throw new AssertionError("The interrupted session survived recovery or acquired a new callback");
        } finally {
            cancelManual(context);
            state.edit().clear().commit();
        }
    }

    private static void ageCommit(Context context, long remaining) {
        long observed = SystemClock.elapsedRealtime() - UpdateConfirmation.CALLBACK_GRACE + remaining;
        if (!context.getSharedPreferences("tv.miqat.update.approval", 0).edit()
                .putLong("observed", observed).putFloat("progress", 1f).commit())
            throw new AssertionError("Could not age the unacknowledged installer commit");
    }

    private static void overlap(Instrumentation test, Context context, AboutUpdates.Result candidate) throws Exception {
        var installer = context.getPackageManager().getPackageInstaller();
        var state = context.getSharedPreferences("tv.miqat.update.approval", 0);
        var prior = previousRelease(context);
        int missing = Integer.MIN_VALUE;
        int[] statuses = {PackageInstaller.STATUS_FAILURE_INVALID, PackageInstaller.STATUS_FAILURE_ABORTED, PackageInstaller.STATUS_SUCCESS, missing};
        for (int status : statuses) {
            var params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(context.getPackageName());
            int old = installer.createSession(params);
            var callback = UpdatePackage.statusReceiver(context, old, labels().notification());
            UpdateConfirmation.recordCommit(context, old, prior);
            if (status == PackageInstaller.STATUS_FAILURE_ABORTED && !state.edit().putBoolean("presented", true).commit())
                throw new AssertionError("Could not mark the prior handoff");
            installer.abandonSession(old);
            long limit = SystemClock.elapsedRealtime() + 5000;
            while (installer.getSessionInfo(old) != null && SystemClock.elapsedRealtime() < limit) SystemClock.sleep(25);
            if (installer.getSessionInfo(old) != null) throw new AssertionError("Prior session is still present");
            recovery(test, "update-recovery-approved-prepare");
            int current = state.getInt("session", -1);
            try {
                UpdateConfirmation.failedOffer(context, candidate);
                if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
                    if (!state.edit().putLong("terminal-time/" + old, SystemClock.elapsedRealtime() - UpdateConfirmation.CALLBACK_GRACE).commit()
                            || !UpdateConfirmation.hasFailure(context, prior)) throw new AssertionError("Late approval has no bounded retry");
                }
                if (status == PackageInstaller.STATUS_SUCCESS) {
                    UpdateConfirmation.failedOffer(context, prior);
                    UpdateNotifications.failed(context);
                }
                if (status == missing) {
                    callback.cancel();
                    UpdateConfirmation.nextFailure(context);
                } else {
                    callback.send(context, 0, new Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, old)
                            .putExtra(PackageInstaller.EXTRA_STATUS, status));
                    limit = SystemClock.elapsedRealtime() + 5000;
                    while (state.contains("terminal/" + old) && SystemClock.elapsedRealtime() < limit) SystemClock.sleep(25);
                }
                boolean failed = status == PackageInstaller.STATUS_FAILURE_INVALID || status == missing;
                if (state.contains("terminal/" + old) != (status == missing)
                        || UpdateConfirmation.hasFailure(context, prior) != failed
                        || !UpdateConfirmation.hasApproval(context, current) || !UpdateConfirmation.hasFailure(context, candidate)
                        || UpdateNotifications.hasFailure(context)) throw new AssertionError("Wrong installer result at overlap: " + status);
            } finally {
                callback.cancel();
                installer.abandonSession(current);
                limit = SystemClock.elapsedRealtime() + 5000;
                while ((UpdateConfirmation.hasApproval(context, current) || installer.getSessionInfo(current) != null)
                        && SystemClock.elapsedRealtime() < limit) SystemClock.sleep(25);
                UpdateConfirmation.acknowledge(context, prior);
                UpdateConfirmation.acknowledge(context, candidate);
            }
        }
    }

    private static void presentedHandoff(Instrumentation test, Context context, AboutUpdates.Result candidate) throws Exception {
        recovery(test, "update-recovery-approved-prepare");
        var installer = context.getPackageManager().getPackageInstaller();
        var state = context.getSharedPreferences("tv.miqat.update.approval", 0);
        int id = state.getInt("session", -1);
        ageCommit(context, 0);
        if (!UpdateConfirmation.pending(context)) throw new AssertionError("Unpresented approval expired");
        Activity activity = test.startActivitySync(new Intent().setClassName(context, "tv.miqat.companion.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
        try {
            long limit = SystemClock.elapsedRealtime() + 20_000;
            while (!state.getBoolean("presented", false) && SystemClock.elapsedRealtime() < limit) {
                var root = test.getUiAutomation().getRootInActiveWindow();
                if (root != null) for (var button : root.findAccessibilityNodeInfosByText("Download and install"))
                    button.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                SystemClock.sleep(50);
            }
            boolean opened = false;
            while (SystemClock.elapsedRealtime() < limit) {
                var root = test.getUiAutomation().getRootInActiveWindow();
                if (root != null && root.getPackageName().toString().contains("packageinstaller")) {
                    opened = true;
                    break;
                }
                SystemClock.sleep(50);
            }
            ageCommit(context, 0);
            if (!opened || !candidate.equals(UpdateConfirmation.installing(context)) || state.getBoolean("returned", false))
                throw new AssertionError("Android's still-open approval was interrupted");
            try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(
                    new android.os.ParcelFileDescriptor.AutoCloseInputStream(test.getUiAutomation().executeShellCommand(
                            "am start -W -a android.intent.action.MAIN -c android.intent.category.HOME")), java.nio.charset.StandardCharsets.UTF_8))) {
                if (reader.lines().noneMatch(line -> line.equals("Status: ok")))
                    throw new AssertionError("Android Home did not replace the installer in the foreground");
            }
            retryInOpenAbout(test, context);
            limit = SystemClock.elapsedRealtime() + 5000;
            while (installer.getSessionInfo(id) != null && SystemClock.elapsedRealtime() < limit) SystemClock.sleep(25);
            if (installer.getSessionInfo(id) != null || !candidate.equals(UpdateJob.manualOffer(context)))
                throw new AssertionError("An abandoned installer handoff did not recover the original update");
        } finally {
            test.runOnMainSync(activity::finishAndRemoveTask);
            cancelManual(context);
            if (installer.getSessionInfo(id) != null) installer.abandonSession(id);
        }
    }

    private static void retryInOpenAbout(Instrumentation test, Context context) {
        Activity activity = test.startActivitySync(new Intent().setClassName(context, "tv.miqat.companion.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
        AlertDialog[] dialog = new AlertDialog[1];
        try {
            var state = context.getSharedPreferences("tv.miqat.update.approval", 0);
            if (state.getBoolean("presented", false)) {
                long limit = SystemClock.elapsedRealtime() + 10_000;
                while (!state.getBoolean("returned", false) && SystemClock.elapsedRealtime() < limit) SystemClock.sleep(50);
                if (!state.getBoolean("returned", false)) throw new AssertionError("Miqat did not regain focus after the handoff");
            }
            test.runOnMainSync(() -> {
                ageCommit(context, 4000);
                dialog[0] = AboutUpdates.show(activity, new AlertDialog.Builder(activity), false, labels());
                if (dialog[0] == null || dialog[0].getButton(AlertDialog.BUTTON_POSITIVE).getVisibility() != android.view.View.GONE)
                    throw new AssertionError("A new commit did not show pending progress");
            });
            long deadline = SystemClock.elapsedRealtime() + 12_000;
            while (SystemClock.elapsedRealtime() < deadline) {
                var window = test.getUiAutomation().getRootInActiveWindow();
                if (window != null && !window.findAccessibilityNodeInfosByText(labels().installFailed()).isEmpty()) {
                    test.runOnMainSync(() -> dialog[0].getButton(AlertDialog.BUTTON_POSITIVE).performClick());
                    return;
                }
                SystemClock.sleep(50);
            }
            throw new AssertionError("Missing callback left the open About dialog stuck");
        } finally {
            test.runOnMainSync(activity::finish);
        }
    }

    private static void terminal(Instrumentation test, Context context, PackageInstaller installer, AboutUpdates.Result candidate)
            throws Exception {
        int id = installer.createSession(new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL));
        installer.abandonSession(id);
        long deadline = SystemClock.elapsedRealtime() + 5_000;
        while (installer.getSessionInfo(id) != null && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(25);
        if (installer.getSessionInfo(id) != null) throw new AssertionError("Expected an expired installer session");
        int flags = Build.VERSION.SDK_INT >= 31 ? android.app.PendingIntent.FLAG_MUTABLE : 0;
        var token = android.app.PendingIntent.getBroadcast(context, id, new Intent(context, UpdateConfirmation.class), flags);
        try {
            var installed = AboutMiqat.packageInfo(context);
            var current = new AboutUpdates.Result(AboutUpdates.code(installed), installed.versionName, candidate.url());
            UpdateConfirmation.recordCommit(context, id, current, true);
            if (UpdateConfirmation.quietUpgrade(context, current.code()))
                throw new AssertionError("An abandoned session claimed the externally installed version");
            new UpdateConfirmation().onReceive(context, new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
            if (UpdateConfirmation.quietUpgrade(context, current.code()))
                throw new AssertionError("An external replacement was recorded as a quiet upgrade");
            if (Build.VERSION.SDK_INT < 30) {
                UpdateConfirmation.pending(context);
                UpdateConfirmation.startVisit();
                UpdateConfirmation.pending(context);
                if (!UpdateConfirmation.waitForQuietResult(context, current.code()) || ReleaseNotes.claimAfterUpdate(context))
                    throw new AssertionError("Release notes did not wait for the pending installer result");
            } else {
                UpdateConfirmation.recordCommit(context, id, current, true);
            }
            new UpdateConfirmation().onReceive(context, new Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, id)
                    .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_SUCCESS));
            UpdateNotifications.clear(context);
            UpdateConfirmation.recordCommit(context, id, candidate, true);
            if (!UpdateConfirmation.quietUpgrade(context, current.code()))
                throw new AssertionError("A later attempt lost the previous quiet install");
            new UpdateConfirmation().onReceive(context, new Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, id)
                    .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED));
            if (!UpdateConfirmation.quietUpgrade(context, current.code()))
                throw new AssertionError("A cancellation lost the previous quiet install");
            UpdateConfirmation.recordCommit(context, id, current);
            UpdateNotifications.failed(context);
            if (!context.getSharedPreferences("tv.miqat.updates", 0).edit().putLong("installed", current.code() - 1).commit())
                throw new AssertionError("Could not set the pre-upgrade metadata failure");
            if (!UpdatePackage.hasCallback(context, id) || UpdateConfirmation.pending(context)
                    || UpdateNotifications.hasFailure(context) || UpdateConfirmation.installing(context) != null
                    || UpdateConfirmation.nextFailure(context) != null
                    || context.getSharedPreferences("tv.miqat.update.approval", 0).contains("session"))
                throw new AssertionError("An already installed release left pending progress or a retry");
            UpdateConfirmation.recordCommit(context, id, current);
            new UpdateConfirmation().onReceive(context, new Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, id)
                    .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_INVALID));
            if (UpdateConfirmation.nextFailure(context) != null) throw new AssertionError("Offered an already installed release");
            UpdateConfirmation.recordCommit(context, id, candidate);
            Activity visit = test.startActivitySync(new Intent().setClassName(context, "tv.miqat.companion.MainActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
            try {
                if (UpdateConfirmation.pending(context) || UpdateConfirmation.installing(context) != null
                        || !context.getSharedPreferences("tv.miqat.update.approval", 0).getBoolean("waiting", false))
                    throw new AssertionError("Missing session with in-flight callback was displayed as installing");
            } finally {
                test.runOnMainSync(visit::finish);
            }
            long stopped = SystemClock.elapsedRealtime() + 5_000;
            while (!visit.isDestroyed() && SystemClock.elapsedRealtime() < stopped) SystemClock.sleep(25);
            retryOnVisit(test, context, candidate.version(), false, id);
            if (!candidate.equals(UpdateJob.manualOffer(context))) throw new AssertionError("A lost terminal callback blocked retry");
        } finally {
            token.cancel();
            cancelManual(context);
            if (!context.getSharedPreferences("tv.miqat.update.approval", 0).edit()
                    .remove("quiet-version").remove("quiet-installed-at").commit())
                throw new AssertionError("Could not clear the test install marker");
        }
    }

    private static void retryOnVisit(Instrumentation test, Context context, String version, boolean approval, int id) {
        Activity activity = test.startActivitySync(new Intent().setClassName(context, "tv.miqat.companion.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
        try {
            long deadline = SystemClock.elapsedRealtime() + 20_000;
            while (SystemClock.elapsedRealtime() < deadline) {
                AccessibilityNodeInfo root = test.getUiAutomation().getRootInActiveWindow();
                if (root != null && approval && !root.findAccessibilityNodeInfosByText("Update available").isEmpty()) {
                    for (AccessibilityNodeInfo button : root.findAccessibilityNodeInfosByText("Download and install")) {
                        if (button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                            approval = false;
                            test.waitForIdleSync();
                            test.runOnMainSync(() -> new UpdateConfirmation().onReceive(context, new Intent()
                                    .putExtra(PackageInstaller.EXTRA_SESSION_ID, id)
                                    .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED)));
                            break;
                        }
                    }
                } else if (root != null && !root.findAccessibilityNodeInfosByText("Couldn’t download or install").isEmpty()
                        && !root.findAccessibilityNodeInfosByText(version).isEmpty()) {
                    for (AccessibilityNodeInfo button : root.findAccessibilityNodeInfosByText("Download and install")) {
                        if (button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                            test.waitForIdleSync();
                            return;
                        }
                    }
                }
                SystemClock.sleep(50);
            }
            throw new AssertionError("Returning to Miqat did not offer a retry for the interrupted approval");
        } finally {
            test.runOnMainSync(activity::finish);
        }
    }

    private static Path fixture(Context context) {
        return context.getCacheDir().toPath().resolve("update-fixture.apk");
    }

    private static void reject(String data, String appId) throws Exception {
        try {
            AboutUpdates.read(data, appId);
        } catch (IOException | JSONException expected) {
            return;
        }
        throw new AssertionError("Accepted invalid stable update metadata");
    }
}
