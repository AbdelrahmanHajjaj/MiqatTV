package tv.miqat.companion.about;

import android.app.Instrumentation;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.os.ParcelFileDescriptor;
import android.os.PersistableBundle;
import android.os.SystemClock;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.Certificate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

public final class UpdateOptOutCheck extends URLStreamHandler {
    private final byte[] metadata;
    private final Path apk;
    private volatile Gate gate;
    private volatile int downloads;

    private UpdateOptOutCheck(Context context) throws Exception {
        apk = context.getCacheDir().toPath().resolve("update-fixture.apk");
        PackageInfo next = context.getPackageManager().getPackageArchiveInfo(apk.toString(), 0);
        if (next == null || AboutUpdates.code(next) <= AboutUpdates.code(AboutMiqat.packageInfo(context)))
            throw new AssertionError("Supply a newer same-signed APK as update-fixture.apk");
        JSONObject app = new JSONObject().put("versionCode", AboutUpdates.code(next)).put("versionName", next.versionName);
        metadata = new JSONObject().put("tag", "v1.0.0").put("android", new JSONObject().put(context.getPackageName(), app))
                .toString().getBytes(StandardCharsets.UTF_8);
    }

    public static void run(Instrumentation test, android.app.Activity activity, Consumer<Runnable> onMain, Runnable toggle,
                           Runnable saveOff, Runnable reconcileOff) throws Exception {
        Context context = test.getTargetContext();
        UpdateOptOutCheck release = new UpdateOptOutCheck(context);
        URL.setURLStreamHandlerFactory(protocol -> "https".equals(protocol) ? release : null);
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        if (!installer.getMySessions().isEmpty()) throw new AssertionError("Expected a clean installer before opt-out checks");
        release.checkStagingRecovery(test, installer);
        for (int scenario = 0; scenario < 3; scenario++) {
            int previousDownloads = release.downloads;
            boolean staging = scenario > 0;
            boolean savedOnly = scenario == 2;
            Gate gate = new Gate(staging);
            release.gate = gate;
            var prior = UpdateMetadataCheck.previousRelease(context);
            if (staging) UpdateConfirmation.failedOffer(context, prior);
            if (savedOnly) UpdateNotifications.failed(context);
            try {
                onMain.accept(toggle);
                UpdateMetadataCheck.startDailyLookup(context);
                if (!gate.entered.await(30, TimeUnit.SECONDS)) throw new AssertionError("Automatic update missed its fixture request");
                onMain.accept(() -> {
                    if (staging) {
                        gate.finishWorker();
                        var sessions = installer.getMySessions();
                        if (sessions.size() != 1 || sessions.get(0).isSealed())
                            throw new AssertionError("Expected one verified, uncommitted installer session");
                        UpdateMetadataCheck.seeFailure(activity, prior);
                        if (savedOnly && !UpdateNotifications.takeFailure(context))
                            throw new AssertionError("A new transfer erased the unreported metadata error");
                    }
                    if (savedOnly) {
                        saveOff.run();
                        UpdateMetadataCheck.daily(context, true);
                    } else {
                        toggle.run();
                        UpdateMetadataCheck.daily(context, false);
                    }
                });
                gate.finishWorker();
            } finally {
                gate.release.countDown();
            }
            long deadline = SystemClock.elapsedRealtime() + 5_000;
            JobScheduler jobs = context.getSystemService(JobScheduler.class);
            while (SystemClock.elapsedRealtime() < deadline &&
                    (jobs.getPendingJob(UpdateJob.MANUAL) != null || !installer.getMySessions().isEmpty())) SystemClock.sleep(25);
            if (jobs.getPendingJob(UpdateJob.MANUAL) != null || !installer.getMySessions().isEmpty()
                    || release.downloads - previousDownloads != (staging ? 1 : 0) || UpdateNotifications.takeFailure(context))
                throw new AssertionError("Disabling automatic updates left work, an installer session, or a failure");
            awaitCleared(context);
            if (savedOnly) {
                onMain.accept(reconcileOff);
                UpdateMetadataCheck.daily(context, false);
            }
        }
        onMain.accept(toggle);
        release.gate = new Gate(true);
        UpdateMetadataCheck.startDailyLookup(context);
        if (!release.gate.entered.await(30, TimeUnit.SECONDS)) throw new AssertionError("Missing foreground update download");
        UpdateJob.AutomaticNotifications labels = (UpdateJob.AutomaticNotifications) context.getApplicationContext();
        String version = UpdateApprovalCheck.fixtureOffer(context, release.apk).version();
        UpdateMetadataCheck.awaitProgress(context, android.app.Notification.EXTRA_TITLE, labels.updateStatus(version, false), 0, true);
        release.gate.finishWorker();
        test.waitForIdleSync();
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        JobInfo deferred = scheduler.getPendingJob(UpdateJob.MANUAL);
        if (deferred == null || !deferred.isRequireDeviceIdle() || !deferred.getExtras().getBoolean("deferred") || !deferred.isPersisted()
                || !installer.getMySessions().isEmpty() || !activity.hasWindowFocus())
            throw new AssertionError("A scheduled update must defer installation while Miqat is visible");
        awaitCleared(context);
        scheduler.cancel(UpdateJob.MANUAL);
        release.checkScheduling(test, onMain, saveOff);
        onMain.accept(reconcileOff);
    }

    private static void awaitCleared(Context context) {
        var manager = context.getSystemService(android.app.NotificationManager.class);
        long deadline = SystemClock.elapsedRealtime() + 5_000;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (java.util.Arrays.stream(manager.getActiveNotifications())
                    .noneMatch(item -> "tv.miqat.updates".equals(item.getNotification().getChannelId()))) return;
            SystemClock.sleep(50);
        }
        throw new AssertionError("A stopped update left a notification");
    }

    private void checkStagingRecovery(Instrumentation test, PackageInstaller installer) throws Exception {
        Context context = test.getTargetContext();
        var params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(context.getPackageName());
        var sessions = new java.util.ArrayList<Integer>();
        Path cache = context.getCacheDir().toPath();
        Path leftover = Files.createTempFile(cache, "miqat-update-", ".apk");
        Path live = null;
        try {
            int orphan = installer.createSession(params);
            sessions.add(orphan);
            try (var session = installer.openSession(orphan); var output = session.openWrite("base.apk", 0, 1024)) {
                output.write(new byte[1024]);
                session.fsync(output);
            }
            params.setAppPackageName(test.getContext().getPackageName());
            int other = installer.createSession(params);
            sessions.add(other);
            gate = new Gate(true);
            gate.release.countDown();
            AboutUpdates.Result update = AboutUpdates.read(new String(metadata, StandardCharsets.UTF_8), context.getPackageName());
            int staged = UpdatePackage.stage(context, update, percent -> {});
            sessions.add(staged);
            if (installer.getSessionInfo(orphan) != null || installer.getSessionInfo(other) == null || Files.exists(leftover))
                throw new AssertionError("First update staging must reclaim only interrupted self-update files and sessions");
            live = Files.createTempFile(cache, "miqat-update-", ".apk");
            sessions.add(UpdatePackage.stage(context, update, percent -> {}));
            if (installer.getSessionInfo(staged) == null || installer.getSessionInfo(other) == null || !Files.exists(live))
                throw new AssertionError("A second transfer discarded a live unsealed session or download");
        } finally {
            for (int id : sessions) if (installer.getSessionInfo(id) != null) installer.abandonSession(id);
            Files.deleteIfExists(leftover);
            if (live != null) Files.deleteIfExists(live);
        }
    }

    private void checkScheduling(Instrumentation test, Consumer<Runnable> onMain, Runnable saveOff) throws Exception {
        Context context = test.getTargetContext();
        JobScheduler jobs = context.getSystemService(JobScheduler.class);
        JobInfo nightly = jobs.getPendingJob(UpdateJob.DAILY);
        PersistableBundle extras = new PersistableBundle(nightly.getExtras());
        extras.putLong("due", System.currentTimeMillis() - 300_000);
        if (jobs.schedule(new JobInfo.Builder(UpdateJob.DAILY, nightly.getService()).setExtras(extras)
                .setMinimumLatency(86_400_000).build()) != JobScheduler.RESULT_SUCCESS)
            throw new AssertionError("Could not schedule an overdue old-zone job");
        new UpdateJob.ClockChanged().onReceive(context, new android.content.Intent(android.content.Intent.ACTION_TIMEZONE_CHANGED));
        UpdateMetadataCheck.daily(context, true);
        if (jobs.getPendingJob(UpdateJob.DAILY).getExtras().getLong("due") <= System.currentTimeMillis())
            throw new AssertionError("An old-zone deadline made the next local day run early");

        PersistableBundle legacy = new PersistableBundle(extras);
        legacy.remove("slot");
        legacy.remove("interval");
        long now = System.currentTimeMillis();
        legacy.putLong("due", now + 86_400_000L);
        if (jobs.schedule(new JobInfo.Builder(UpdateJob.DAILY, nightly.getService()).setExtras(legacy)
                .setMinimumLatency(86_400_000).build()) != JobScheduler.RESULT_SUCCESS)
            throw new AssertionError("Could not restore a legacy daily job");
        new UpdateJob.ClockChanged().onReceive(context, new android.content.Intent(android.content.Intent.ACTION_TIME_CHANGED));
        long migrated = jobs.getPendingJob(UpdateJob.DAILY).getExtras().getLong("slot");
        if (Math.abs(migrated - now - 21_600_000L) > 10_000L)
            throw new AssertionError("A legacy deadline must migrate to six hours");

        if (jobs.schedule(new JobInfo.Builder(UpdateJob.DAILY, nightly.getService()).setExtras(extras)
                .setOverrideDeadline(0).build()) != JobScheduler.RESULT_SUCCESS)
            throw new AssertionError("Could not deliver a premature nightly callback");
        awaitDaily(jobs);
        if (jobs.getPendingJob(UpdateJob.MANUAL) != null)
            throw new AssertionError("A stale daily callback dispatched before its six-hour deadline");
        if (jobs.schedule(new JobInfo.Builder(UpdateJob.MANUAL, nightly.getService()).setExtras(extras)
                .setOverrideDeadline(0).build()) != JobScheduler.RESULT_SUCCESS)
            throw new AssertionError("Could not deliver a premature automatic transfer");
        long wait = SystemClock.elapsedRealtime() + 5_000;
        while (SystemClock.elapsedRealtime() < wait) {
            JobInfo transfer = jobs.getPendingJob(UpdateJob.MANUAL);
            if (transfer != null && transfer.getMinLatencyMillis() > 0 && transfer.isPersisted()) break;
            SystemClock.sleep(25);
        }
        JobInfo delayed = jobs.getPendingJob(UpdateJob.MANUAL);
        if (delayed == null || delayed.getMinLatencyMillis() <= 0 || !delayed.isPersisted())
            throw new AssertionError("A dispatched automatic transfer lost its future slot after a clock change");
        jobs.cancel(UpdateJob.MANUAL);
        extras.putLong("slot", System.currentTimeMillis() - 1);
        gate = new Gate(false);
        var state = context.getSharedPreferences("update-offer", Context.MODE_PRIVATE);
        String last = state.getString("last-check", null);
        state.edit().remove("last-check").commit();
        try {
            if (jobs.schedule(new JobInfo.Builder(UpdateJob.DAILY, nightly.getService()).setExtras(extras)
                    .setOverrideDeadline(0).build()) != JobScheduler.RESULT_SUCCESS)
                throw new AssertionError("Could not dispatch today's automatic job");
            long deadline = SystemClock.elapsedRealtime() + 10_000;
            while (jobs.getPendingJob(UpdateJob.MANUAL) == null && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(25);
            JobInfo transfer = jobs.getPendingJob(UpdateJob.MANUAL);
            if (transfer == null || !transfer.isPersisted() || !transfer.isRequireDeviceIdle() || transfer.getExtras().containsKey("code"))
                throw new AssertionError("Today's automatic transfer did not survive reboot after dispatch");
            shell(test, "run -f", UpdateJob.MANUAL);
            if (!gate.entered.await(10, TimeUnit.SECONDS)) throw new AssertionError("The automatic transfer did not start");
            shell(test, "timeout", UpdateJob.MANUAL);
            gate.worker.join(10_000);
            if (gate.worker.isAlive() || jobs.getPendingJob(UpdateJob.MANUAL) == null || UpdateNotifications.takeFailure(context))
                throw new AssertionError("An OS interruption discarded the automatic transfer or showed a failure");

            onMain.accept(saveOff);
            gate = new Gate(false);
            gate.release.countDown();
            shell(test, "run -f", UpdateJob.MANUAL);
            deadline = SystemClock.elapsedRealtime() + 10_000;
            while (jobs.getPendingJob(UpdateJob.MANUAL) != null && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(25);
            if (gate.entered.getCount() == 0 || jobs.getPendingJob(UpdateJob.MANUAL) != null)
                throw new AssertionError("A stale automatic transfer ignored the saved opt-out");
            shell(test, "run -f", UpdateJob.DAILY);
            deadline = SystemClock.elapsedRealtime() + 10_000;
            while (jobs.getPendingJob(UpdateJob.DAILY) != null && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(25);
            UpdateMetadataCheck.daily(context, false);
        } finally {
            gate.release.countDown();
            state.edit().putString("last-check", last).commit();
        }
    }

    private static void awaitDaily(JobScheduler jobs) {
        long deadline = SystemClock.elapsedRealtime() + 5_000;
        while (SystemClock.elapsedRealtime() < deadline) {
            JobInfo job = jobs.getPendingJob(UpdateJob.DAILY);
            if (job != null && job.getMinLatencyMillis() > 0) return;
            SystemClock.sleep(25);
        }
        throw new AssertionError("The premature daily callback did not reschedule");
    }

    private static void shell(Instrumentation test, String action, int jobId) throws IOException {
        String command = "cmd jobscheduler " + action + " " + test.getTargetContext().getPackageName() + " " + jobId;
        try (InputStream output = new ParcelFileDescriptor.AutoCloseInputStream(test.getUiAutomation().executeShellCommand(command))) {
            while (output.read() != -1) { }
        }
    }

    @Override protected URLConnection openConnection(URL url) throws IOException {
        boolean download = url.getPath().endsWith("/miqat-phone.apk");
        if (!download && !url.getPath().endsWith("/updates.json")) throw new IOException("Unexpected fixture URL");
        if (download) downloads++;
        Gate current = gate;
        if (current.download == download) current.waitForRelease();
        return new HttpsURLConnection(url) {
            @Override public int getResponseCode() { return 200; }
            @Override public InputStream getInputStream() throws IOException {
                return download ? Files.newInputStream(apk) : new ByteArrayInputStream(metadata);
            }
            @Override public long getContentLengthLong() { return -1; }
            @Override public void disconnect() {}
            @Override public boolean usingProxy() { return false; }
            @Override public void connect() {}
            @Override public String getCipherSuite() { return "fixture"; }
            @Override public Certificate[] getLocalCertificates() { return null; }
            @Override public Certificate[] getServerCertificates() { return new Certificate[0]; }
        };
    }

    private static final class Gate {
        final boolean download;
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        Thread worker;

        Gate(boolean download) { this.download = download; }

        void waitForRelease() throws IOException {
            worker = Thread.currentThread();
            entered.countDown();
            try {
                if (!release.await(30, TimeUnit.SECONDS)) throw new IOException("Timed out waiting for the About switch");
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
                throw new IOException("Fixture request cancelled", cancelled);
            }
        }

        void finishWorker() {
            release.countDown();
            try {
                worker.join(10_000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
            if (worker.isAlive()) throw new AssertionError("Update worker did not finish before the installer callback");
        }
    }
}
