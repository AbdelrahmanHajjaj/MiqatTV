package tv.miqat.companion.about;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import java.util.function.ObjLongConsumer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import tv.miqat.core.StagingVersion;

/** Checks public release metadata and offers verified Android updates. */
public final class AboutUpdates {
    private static final String METADATA = "https://abdelrahmanhajjaj.github.io/MiqatTV/updates.json";
    private static final String DOWNLOAD = "https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/download/";
    private static final String RELEASES = "https://api.github.com/repos/AbdelrahmanHajjaj/MiqatTV/releases?per_page=30";
    private static final int MAX_BYTES = 4096;
    private static final int MAX_RELEASES_BYTES = 2 * 1024 * 1024;
    private static final int TIMEOUT_MS = 5000;
    private static final int VISIT_RETRY_MS = 10 * 60_000;
    private static WeakReference<AlertDialog> progressDialog = new WeakReference<>(null);
    private static Labels progressLabels;
    private static Result progressUpdate;
    private static long visitCheckStarted;
    private static WeakReference<Activity> visitor = new WeakReference<>(null);

    public record Labels(String title, String checking, String current, String available,
                         String failed, String install, String downloading, String verifying,
                         String installFailed, String close) {
        UpdateNotifications.Labels notification() {
            return new UpdateNotifications.Labels(title, install, downloading, verifying);
        }
    }
    record Result(long code, String version, String url) {}

    private AboutUpdates() {}

    @SuppressWarnings("deprecation")
    public static boolean available(Context context) {
        PackageManager manager = context.getPackageManager();
        String name = context.getPackageName();
        try {
            String installer;
            if (Build.VERSION.SDK_INT >= 30) {
                InstallSourceInfo source = manager.getInstallSourceInfo(name);
                if (Build.VERSION.SDK_INT >= 33 && source.getPackageSource() == PackageInstaller.PACKAGE_SOURCE_STORE) return false;
                installer = source.getInstallingPackageName();
            } else {
                installer = manager.getInstallerPackageName(name);
            }
            return !"com.android.vending".equals(installer)
                    && !"com.amazon.venezia".equals(installer)
                    && !"com.sec.android.app.samsungapps".equals(installer)
                    && !"com.huawei.appmarket".equals(installer)
                    && !"org.fdroid.fdroid".equals(installer);
        } catch (PackageManager.NameNotFoundException | IllegalArgumentException unavailable) {
            Log.w("MiqatUpdate", "Could not read the install source", unavailable);
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    static long code(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    public static AlertDialog show(Activity activity, AlertDialog.Builder builder, boolean rtl, Labels labels) {
        if (!available(activity)) return null;
        if (UpdateConfirmation.resume(activity)) return null;
        AlertDialog dialog = dialog(builder, rtl, labels, labels.checking());
        if (retry(activity, dialog, UpdateConfirmation.nextFailure(activity), labels)) return dialog;
        Result queued = UpdateJob.manualOffer(activity);
        if (queued == null) queued = UpdateConfirmation.installing(activity);
        if (queued != null) {
            offer(activity, dialog, queued, labels);
            watch(activity, dialog, queued, labels);
            return dialog;
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setVisibility(View.GONE);
        check(activity, false, (found, installed) -> {
            if (!dialog.isShowing()) return;
            if (found == null) dialog.setMessage(labels.failed());
            else if (found.code() <= installed) dialog.setMessage(labels.current());
            else offer(activity, dialog, found, labels);
        });
        return dialog;
    }

    /** Runs the update a paired phone asked for, without another press here. */
    public static AlertDialog update(Activity activity, AlertDialog.Builder builder, boolean rtl, Labels labels, boolean staging) {
        if (!available(activity)) return null;
        if (UpdateConfirmation.askAgain(activity)) return null;
        AlertDialog dialog = dialog(builder, rtl, labels, labels.checking());
        Result queued = UpdateJob.manualOffer(activity);
        if (queued == null) queued = UpdateConfirmation.installing(activity);
        if (queued != null) {
            offer(activity, dialog, queued, labels);
            watch(activity, dialog, queued, labels);
            return dialog;
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setVisibility(View.GONE);
        UpdateStatus.set(UpdateStatus.State.CHECKING);
        check(activity, staging, (found, installed) -> {
            if (!dialog.isShowing()) {
                UpdateStatus.set(UpdateStatus.State.CANCELLED);
            } else if (found == null) {
                UpdateStatus.set(UpdateStatus.State.FAILED);
                dialog.setMessage(labels.failed());
            } else if (found.code() <= installed) {
                UpdateStatus.set(UpdateStatus.State.CURRENT);
                dialog.setMessage(labels.current());
            } else {
                UpdateNotifications.takeFailure(activity);
                UpdateConfirmation.acknowledge(activity, found);
                offer(activity, dialog, found, labels);
                watch(activity, dialog, found, labels);
                UpdateJob.install(activity, found, labels.notification(), true);
            }
        });
        return dialog;
    }

    public static AlertDialog onVisit(Activity activity, AlertDialog.Builder builder, boolean rtl, Labels labels) {
        if (activity.isFinishing() || activity.isDestroyed() || !available(activity)) return null;
        int session = UpdateConfirmation.unpresentedSession(activity);
        Result update = UpdateConfirmation.nextFailure(activity);
        if (update != null || UpdateNotifications.hasFailure(activity)) {
            AlertDialog dialog = dialog(builder, rtl, labels, labels.failed());
            if (retry(activity, dialog, update, labels)) return dialog;
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText(labels.title());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                dialog.dismiss();
                show(activity, builder, rtl, labels);
            });
            if (dialog.isShowing()) UpdateNotifications.takeFailure(activity);
            return dialog;
        }
        if (session != -1) {
            AlertDialog approval = dialog(builder, rtl, labels, labels.available());
            approval.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                if (!UpdateConfirmation.resume(activity) && retry(activity, approval, UpdateConfirmation.nextFailure(activity), labels))
                    return;
                approval.dismiss();
            });
            UpdateConfirmation.trackOffer(session, approval);
            return approval;
        }
        offerOnVisit(activity, builder, rtl, labels);
        return null;
    }

    /** With automatic updates on, opening Miqat also looks for a release, at most once per check interval. */
    private static void offerOnVisit(Activity activity, AlertDialog.Builder builder, boolean rtl, Labels labels) {
        long started = SystemClock.elapsedRealtime();
        Activity last = visitor.get();
        // A page that has closed, as when the phone turns, never hears its answer.
        boolean waiting = last != null && !last.isDestroyed()
                && visitCheckStarted != 0 && started - visitCheckStarted < VISIT_RETRY_MS;
        if (waiting || !UpdateJob.visitCheckDue(activity)) return;
        visitCheckStarted = started;
        visitor = new WeakReference<>(activity);
        check(activity, false, (found, installed) -> {
            if (found == null) return;
            visitCheckStarted = 0;
            // Another window, such as a dialog or the Adhan, is in front. The next visit looks again.
            if (!activity.hasWindowFocus()) return;
            if (found.code() <= installed || UpdateConfirmation.installing(activity) != null) {
                UpdateJob.visitChecked(activity);
                return;
            }
            AlertDialog dialog = dialog(builder, rtl, labels, labels.available());
            // Only an answer counts: turning the phone closes the window without one, and the offer returns.
            dialog.setOnDismissListener(ignored -> UpdateJob.visitChecked(activity));
            offer(activity, dialog, found, labels);
        });
    }

    private static boolean retry(Activity activity, AlertDialog dialog, Result update, Labels labels) {
        if (update == null || update.code() <= code(AboutMiqat.packageInfo(activity))) return false;
        offer(activity, dialog, update, labels);
        dialog.setMessage(labels.installFailed() + " · \u2066" + update.version() + "\u2069");
        if (dialog.isShowing()) UpdateConfirmation.acknowledge(activity, update);
        return true;
    }

    private static AlertDialog dialog(AlertDialog.Builder builder, boolean rtl, Labels labels, String message) {
        AlertDialog dialog = builder.setTitle(labels.title()).setMessage(message)
                .setNegativeButton(labels.close(), null).setPositiveButton(labels.install(), null).show();
        dialog.getWindow().getDecorView().setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        return dialog;
    }

    private static void offer(Activity activity, AlertDialog dialog, Result update, Labels labels) {
        dialog.setMessage(labels.available() + " · \u2066" + update.version() + "\u2069");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setVisibility(View.VISIBLE);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (update.equals(UpdateConfirmation.installing(activity)) && UpdateConfirmation.resume(activity)) {
                dialog.dismiss();
                return;
            }
            watch(activity, dialog, update, labels);
            UpdateJob.install(activity, update, labels.notification(), false);
        });
    }

    private static void watch(Activity activity, AlertDialog dialog, Result update, Labels labels) {
        dialog.setOwnerActivity(activity);
        progressDialog = new WeakReference<>(dialog);
        progressLabels = labels;
        progressUpdate = update;
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setVisibility(View.GONE);
        progress(UpdatePackage.INDETERMINATE);
    }

    static void progress(int percent) {
        AlertDialog dialog = progressDialog.get();
        if (dialog == null || !dialog.isShowing()) return;
        String message = percent == UpdatePackage.VERIFYING ? progressLabels.verifying() : progressLabels.downloading();
        dialog.setMessage(percent < 0 ? message : message + " " + percent + "%");
    }

    static boolean showFailure(Result update) {
        AlertDialog dialog = progressDialog.get();
        if (dialog == null || !dialog.isShowing() || !update.equals(progressUpdate)) return false;
        dialog.setMessage(progressLabels.installFailed());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setVisibility(View.VISIBLE);
        progressDialog.clear();
        return true;
    }

    static void recoverProgress(Context context) {
        if (progressUpdate == null) return;
        if (UpdateConfirmation.hasFailure(context, progressUpdate) && showFailure(progressUpdate))
            UpdateConfirmation.acknowledge(context, progressUpdate);
        else if (progressUpdate.code() <= code(AboutMiqat.packageInfo(context))) dismissProgress();
    }

    static void dismissProgress() {
        AlertDialog dialog = progressDialog.get();
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
        progressDialog.clear();
    }

    static void onPause(Activity activity) {
        AlertDialog dialog = progressDialog.get();
        if (dialog != null && dialog.getOwnerActivity() == activity) dismissProgress();
    }

    private static void check(Activity activity, boolean staging, ObjLongConsumer<Result> finished) {
        PackageInfo installed = AboutMiqat.packageInfo(activity);
        new Thread(() -> {
            Result result;
            try {
                result = staging ? latestStaging(installed.packageName) : latest(installed.packageName);
            } catch (IOException | JSONException invalid) {
                Log.w("MiqatUpdate", "Update check failed", invalid);
                result = null;
            }
            Result found = result;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) UpdateStatus.closed();
                else finished.accept(found, code(installed));
            });
        }, "miqat-update-check").start();
    }

    static Result latest(String packageName) throws IOException, JSONException {
        return read(text(METADATA, MAX_BYTES, TIMEOUT_MS), packageName);
    }

    private static Result latestStaging(String packageName) throws IOException, JSONException {
        return readStaging(text(RELEASES, MAX_RELEASES_BYTES, 4 * TIMEOUT_MS), packageName);
    }

    /** The newest published Staging release that has this app. Its APK is still checked against this install. */
    static Result readStaging(String json, String appId) throws IOException, JSONException {
        String asset = asset(appId), published = "", newest = null;
        JSONArray releases = new JSONArray(json);
        for (int i = 0; i < releases.length(); i++) {
            JSONObject release = releases.getJSONObject(i);
            String tag = release.getString("tag_name"), date = release.optString("published_at", "");
            if (release.getBoolean("draft") || !release.getBoolean("prerelease") || StagingVersion.INSTANCE.code(tag) == 0
                    || date.compareTo(published) <= 0) continue;
            JSONArray files = release.getJSONArray("assets");
            for (int j = 0; j < files.length(); j++) {
                if (!asset.equals(files.getJSONObject(j).getString("name"))) continue;
                newest = tag;
                published = date;
            }
        }
        if (newest == null) throw new IOException("No published Staging release");
        return new Result(StagingVersion.INSTANCE.code(newest), StagingVersion.INSTANCE.name(newest), DOWNLOAD + newest + "/" + asset);
    }

    private static String asset(String appId) throws IOException {
        return switch (appId) {
            case "tv.miqat.companion" -> "miqat-phone.apk";
            case "tv.miqat.home" -> "miqat.apk";
            default -> throw new IOException("Unknown Android update package");
        };
    }

    static Result read(String json, String appId) throws IOException, JSONException {
        JSONObject root = new JSONObject(json);
        String tag = root.getString("tag");
        JSONObject app = root.getJSONObject("android").getJSONObject(appId);
        String version = app.getString("versionName");
        Object value = app.get("versionCode");
        if (!tag.matches("v[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}")
                || !version.matches("[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}")
                || !(value instanceof Integer) || ((Integer) value) < 1) {
            throw new IOException("Invalid stable release metadata");
        }
        return new Result((Integer) value, version, DOWNLOAD + tag + "/" + asset(appId));
    }

    private static String text(String address, int limit, int bodyTimeout) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(TIMEOUT_MS);
        connection.setReadTimeout(TIMEOUT_MS);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Update metadata unavailable");
            long deadline = SystemClock.elapsedRealtime() + bodyTimeout;
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int length; (length = input.read(buffer)) != -1; ) {
                    if (output.size() + length > limit || SystemClock.elapsedRealtime() >= deadline) {
                        throw new IOException("Update metadata exceeded request bounds");
                    }
                    output.write(buffer, 0, length);
                }
                return new String(output.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }
}
