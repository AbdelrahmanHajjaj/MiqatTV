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
import android.os.Build;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URL;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.TimeZone;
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
        if (daily != (enabled ? 1 : 0)) throw new AssertionError("Unexpected number of daily update jobs: " + daily);
        if (enabled) {
            JobInfo job = context.getSystemService(JobScheduler.class).getPendingJob(UpdateJob.DAILY);
            long now = System.currentTimeMillis();
            long midnight = UpdateJob.nextMidnight(now, TimeZone.getDefault());
            if (job == null || job.isPeriodic() || !job.isPersisted() || job.getNetworkType() != JobInfo.NETWORK_TYPE_ANY
                    || Math.abs(job.getMinLatencyMillis() - (midnight - now)) > 10_000)
                throw new AssertionError("The next daily update must wait for local midnight and a network");
            checkMidnight("2026-03-29T00:00:00Z", "2026-03-29T23:00:00Z");
            checkMidnight("2026-10-24T23:00:00Z", "2026-10-26T00:00:00Z");
        }
    }

    private static void checkMidnight(String start, String expected) {
        long next = UpdateJob.nextMidnight(Instant.parse(start).toEpochMilli(), TimeZone.getTimeZone("Europe/London"));
        if (next != Instant.parse(expected).toEpochMilli())
            throw new AssertionError("Update missed local midnight across the clock change at " + start);
    }

    public static void automaticOffer(Activity activity, AlertDialog.Builder builder, boolean rtl) {
        AboutUpdates.Labels labels = labels();
        AboutUpdates.Result candidate = new AboutUpdates.Result(Integer.MAX_VALUE, "999.0.0",
                "https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/download/v999.0.0/miqat-phone.apk");
        if (AboutUpdates.showAvailable(activity, builder, rtl, labels, null, 19, () -> true) != null
                || AboutUpdates.showAvailable(activity, builder, rtl, labels, candidate, candidate.code(), () -> true) != null
                || AboutUpdates.showAvailable(activity, builder, rtl, labels, candidate, 19, () -> false) != null)
            throw new AssertionError("Automatic checks must stay silent when unavailable, current or backgrounded");
        AlertDialog dialog = AboutUpdates.showAvailable(activity, builder, rtl, labels, candidate, 19, () -> true);
        if (dialog == null || !dialog.isShowing() || !dialog.getButton(AlertDialog.BUTTON_POSITIVE).isShown())
            throw new AssertionError("An available foreground update must show its installation action");
        if (!dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick())
            throw new AssertionError("Could not accept the update offer");
        if (dialog.isShowing()) dialog.cancel();
        manualPending(activity);
    }

    public static void failureVisit(Activity activity, AlertDialog.Builder builder, boolean rtl) {
        UpdateNotifications.failed(activity);
        AboutUpdates.Labels labels = labels();
        AlertDialog failure = AboutUpdates.onVisit(activity, builder, rtl, labels);
        if (failure == null) throw new AssertionError("The next visit did not show the failed update");
        try {
            AboutUpdates.Result known = UpdateJob.lastOffer(activity);
            String expected = known != null && known.code() > AboutUpdates.code(AboutMiqat.packageInfo(activity))
                    ? labels.installFailed() : labels.failed();
            android.widget.TextView message = failure.findViewById(android.R.id.message);
            if (message == null || !message.getText().toString().startsWith(expected))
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

    public static void queueDailyDownload(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        JobInfo daily = scheduler.getPendingJob(UpdateJob.DAILY);
        if (daily == null) throw new AssertionError("Enable daily updates before queuing the daily download");
        JobInfo request = new JobInfo.Builder(UpdateJob.MANUAL, daily.getService())
                .setExtras(daily.getExtras()).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build();
        if (scheduler.schedule(request) != JobScheduler.RESULT_SUCCESS)
            throw new AssertionError("Could not queue the daily metadata lookup");
    }

    public static void manualPending(Context context) {
        JobInfo manual = context.getSystemService(JobScheduler.class).getPendingJob(UpdateJob.MANUAL);
        if (manual == null || manual.isPeriodic() || manual.getExtras().getLong("code") != Integer.MAX_VALUE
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
            awaitProgress(context, "Downloading", 50, false);
            UpdateNotifications.progress(context, labels, UpdatePackage.VERIFYING);
            awaitProgress(context, "Verifying", 0, true);
        } finally {
            UpdateNotifications.clear(context);
        }
    }

    private static void awaitProgress(Context context, String text, int percent, boolean indeterminate) {
        long deadline = SystemClock.elapsedRealtime() + 5_000;
        while (SystemClock.elapsedRealtime() < deadline) {
            for (var notice : context.getSystemService(NotificationManager.class).getActiveNotifications()) {
                Notification notification = notice.getNotification();
                if (!"tv.miqat.updates".equals(notification.getChannelId())) continue;
                if (text.contentEquals(notification.extras.getCharSequence(Notification.EXTRA_TEXT, ""))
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
        UpdatePackage.confirm(context, session,
                new UpdateNotifications.Labels("Updates", "Install", "Downloading", "Verifying"));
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
