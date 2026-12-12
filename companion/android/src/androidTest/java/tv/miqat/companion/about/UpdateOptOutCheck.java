package tv.miqat.companion.about;

import android.app.job.JobScheduler;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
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

    public static void run(Context context, Consumer<Runnable> onMain, Runnable toggle) throws Exception {
        UpdateOptOutCheck release = new UpdateOptOutCheck(context);
        URL.setURLStreamHandlerFactory(protocol -> "https".equals(protocol) ? release : null);
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        if (!installer.getMySessions().isEmpty()) throw new AssertionError("Expected a clean installer before opt-out checks");
        for (boolean staging : new boolean[] {false, true}) {
            Gate gate = new Gate(staging);
            release.gate = gate;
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
                    }
                    toggle.run();
                    UpdateMetadataCheck.daily(context, false);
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
                    || release.downloads != (staging ? 1 : 0) || UpdateNotifications.takeFailure(context))
                throw new AssertionError("Disabling automatic updates left work, an installer session, or a failure");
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
