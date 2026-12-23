package tv.miqat.companion;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.util.Log;
import android.widget.TextView;
import java.io.IOException;
import java.util.concurrent.Callable;
import tv.miqat.installer.ManualUpdatePackage;
import tv.miqat.installer.PublicRelease;

final class AndroidTvUpdateFiles {
    static final int PICK_APK = 86;
    static final int SAVE_APK = 87;
    private static final String APK = "application/vnd.android.package-archive";
    private final MainActivity a;
    private Bundle selection;
    private ManualUpdatePackage selectedFile;
    private CancellationSignal exportCancellation;
    private String targetPin;
    private int picker;
    private String status = "";

    AndroidTvUpdateFiles(MainActivity activity) { a = activity; }

    void save(Bundle state) {
        state.putBundle("android-update-package", selection);
        state.putString("android-update-target", targetPin);
        state.putInt("android-update-picker", picker);
    }

    void restore(Bundle state) {
        selection = state.getBundle("android-update-package");
        targetPin = state.getString("android-update-target");
        picker = state.getInt("android-update-picker");
    }

    void clear() {
        cancelExport();
        discard(selectedFile, selection);
        selection = null;
        selectedFile = null;
        targetPin = null;
        picker = 0;
        status = "";
    }

    private void discard(ManualUpdatePackage cached, Bundle saved) {
        if (cached == null && saved == null) return;
        new Thread(() -> {
            try {
                ManualUpdatePackage file = cached == null ? ManualUpdatePackage.restore(a, saved) : cached;
                file.discard();
            } catch (IOException failure) {
                Log.w("MiqatUpdateFiles", "Could not remove the previous update selection", failure);
            }
        }).start();
    }

    void render(String channel) {
        a.views.button(a.body, a.t("tv_update_from_phone"), () -> install(channel)).setTag("tv.update.phone");
        a.body.addView(a.views.text(a.t("tv_update_from_phone_info"), 13, a.muted));
        a.body.addView(a.views.groupTitle(a.t("tv_update_other")));
        a.views.button(a.body, a.t("tv_local"), () -> choose(PICK_APK)).setTag("tv.update.local");
        if (selection != null && current()) {
            TextView chosen = a.views.text("Miqat \u2066" + selection.getString("name") + "\u2069", 16, a.ink);
            chosen.setTag("tv.update.selected");
            a.body.addView(chosen);
        }
        a.views.button(a.body, a.t("tv_manual_update_save"), () -> save(channel)).setTag("tv.update.save");
        TextView usb = a.views.text(a.t("tv_manual_update_usb"), 13, a.muted);
        usb.setTag("tv.update.usb");
        a.body.addView(usb);
        if (a.networkBusy || !status.isEmpty()) {
            TextView result = a.views.text(a.t(a.networkBusy ? a.networkMessage : status), 15, a.accent);
            result.setTag("tv.update.file-status");
            a.body.addView(result);
        }
    }

    /** The chosen package, or else the newest release, goes to the TV over its debugging connection. */
    private void install(String channel) {
        LanTv target = a.real();
        if (a.networkBusy || target == null) return;
        Intent setup = TvUpdates.management(a, target).putExtra("update", true).putExtra("release-channel", channel);
        if (selection != null && current()) setup.putExtra("update-package", selection);
        a.startActivityForResult(setup, TvSetup.REQUEST_MANAGE_APPS);
    }

    private void save(String channel) {
        if (selection != null && current()) choose(SAVE_APK);
        else download(channel);
    }

    private boolean current() {
        LanTv tv = a.real();
        return a.page.equals("updates") && tv != null && tv.phone.profile.equals("android") && tv.phone.pin.equals(targetPin);
    }

    private void download(String channel) {
        if (a.networkBusy || a.real() == null) return;
        targetPin = a.real().phone.pin;
        load("tv_public_downloading", "tv_public_failed", () -> {
            PublicRelease.Asset release = PublicRelease.latest(false, channel);
            return ManualUpdatePackage.fromRelease(a, release);
        });
    }

    private void choose(int request) {
        if (a.networkBusy || a.real() == null || picker != 0
                || request == SAVE_APK && (selection == null || !current())) return;
        status = "";
        targetPin = a.real().phone.pin;
        picker = request;
        Intent intent = new Intent(request == SAVE_APK ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(request == SAVE_APK ? APK : "*/*")
                .putExtra(Intent.EXTRA_LOCAL_ONLY, true);
        if (request == SAVE_APK) intent.putExtra(Intent.EXTRA_TITLE, "Miqat-Android-TV-" + selection.getLong("code") + ".apk");
        try {
            a.startActivityForResult(intent, request);
        } catch (ActivityNotFoundException | SecurityException failure) {
            Log.w("MiqatUpdateFiles", "Could not open the APK document picker", failure);
            picker = 0;
            status = request == SAVE_APK ? "tv_manual_update_save_failed" : "tv_local_invalid";
            a.render();
        }
    }

    void result(int request, int result, Intent data) {
        if (request != picker) return;
        picker = 0;
        if (!current()) return;
        if (result != Activity.RESULT_OK) {
            a.render();
            return;
        }
        Uri uri = data == null ? null : data.getData();
        if (uri == null || !"content".equals(uri.getScheme())) {
            status = request == SAVE_APK ? "tv_manual_update_save_failed" : "tv_local_invalid";
            a.render();
        } else if (request == PICK_APK) {
            load("tv_public_verifying", "tv_local_invalid", () -> ManualUpdatePackage.fromLocal(a, uri));
        } else if (selection != null) {
            export(uri);
        }
    }

    private void load(String message, String failed, Callable<ManualUpdatePackage> packageFile) {
        status = "";
        a.networkMessage = message;
        a.network(packageFile, file -> {
            if (!current()) {
                discard(file, null);
                return;
            }
            discard(selectedFile, selection);
            selectedFile = file;
            selection = file.save();
            a.render();
            if (message.equals("tv_public_downloading")) choose(SAVE_APK);
        }, error -> {
            status = error instanceof PublicRelease.Unavailable ? "tv_public_unavailable" : failed;
            a.render();
        }, stale -> discard(stale, null));
    }

    private void export(Uri output) {
        if (a.networkBusy) {
            exportFinished("tv_manual_update_save_failed");
            return;
        }
        Bundle selected = selection;
        ManualUpdatePackage cached = selectedFile;
        CancellationSignal cancellation = new CancellationSignal();
        exportCancellation = cancellation;
        status = "";
        a.networkMessage = "tv_manual_update_saving";
        a.network(() -> {
            ManualUpdatePackage file = cached == null ? ManualUpdatePackage.restore(a, selected) : cached;
            file.export(a, output, cancellation);
            return "tv_manual_update_saved";
        }, this::exportFinished, () -> exportFinished("tv_manual_update_save_failed"));
    }

    private void exportFinished(String message) {
        exportCancellation = null;
        status = message;
        a.render();
    }

    void interrupted() {
        if (exportCancellation != null) status = "tv_manual_update_save_failed";
        cancelExport();
        if ("tv_public_downloading".equals(a.networkMessage)) status = "tv_public_cancelled";
    }

    private void cancelExport() {
        if (exportCancellation != null) {
            exportCancellation.cancel();
            exportCancellation = null;
        }
    }
}
