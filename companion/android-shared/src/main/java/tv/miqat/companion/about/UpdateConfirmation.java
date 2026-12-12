package tv.miqat.companion.about;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.util.Log;
import java.lang.ref.WeakReference;
import java.net.URISyntaxException;

/** Opens Android's installer confirmation when an update needs one. */
public final class UpdateConfirmation extends BroadcastReceiver {
    static final String TITLE = "tv.miqat.update.title";
    static final String INSTALL = "tv.miqat.update.install";
    private static final String APPROVAL = "tv.miqat.update.approval";
    private static WeakReference<Activity> foreground = new WeakReference<>(null);
    private static WeakReference<AlertDialog> approvalOffer = new WeakReference<>(null);
    private static int offeredSession = -1;

    public static void onResume(Activity activity) {
        foreground = new WeakReference<>(activity);
    }

    public static void onPause(Activity activity) {
        AboutUpdates.onPause(activity);
        if (foreground.get() == activity) foreground.clear();
    }

    static void trackOffer(Context context, AlertDialog dialog) {
        approvalOffer = new WeakReference<>(dialog);
        offeredSession = context.getSharedPreferences(APPROVAL, Context.MODE_PRIVATE).getInt("session", -1);
    }

    static boolean pending(Context context) {
        SharedPreferences pending = context.getSharedPreferences(APPROVAL, Context.MODE_PRIVATE);
        int id = pending.getInt("session", -1);
        if (id == -1) return false;
        PackageInstaller.SessionInfo session = context.getPackageManager().getPackageInstaller().getSessionInfo(id);
        if (session != null && session.isSealed() && context.getPackageName().equals(session.getAppPackageName())) return true;
        pending.edit().clear().apply();
        UpdateNotifications.clear(context);
        return false;
    }

    static boolean resume(Activity activity) {
        if (!pending(activity)) return false;
        SharedPreferences pending = activity.getSharedPreferences(APPROVAL, Context.MODE_PRIVATE);
        try {
            Intent confirm = Intent.parseUri(pending.getString("intent", ""), Intent.URI_INTENT_SCHEME);
            confirm.setFlags(confirm.getFlags() & ~Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(confirm);
            return true;
        } catch (URISyntaxException | ActivityNotFoundException | SecurityException unavailable) {
            Log.w("MiqatUpdate", "Could not resume the installer confirmation", unavailable);
            activity.getPackageManager().getPackageInstaller().abandonSession(pending.getInt("session", -1));
        }
        pending.edit().clear().apply();
        UpdateNotifications.clear(activity);
        return false;
    }

    @Override @SuppressWarnings("deprecation")
    public void onReceive(Context context, Intent result) {
        int id = result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
        int status = result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        String title = result.getStringExtra(TITLE);
        SharedPreferences pending = context.getSharedPreferences(APPROVAL, Context.MODE_PRIVATE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = Build.VERSION.SDK_INT >= 33 ? result.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                    : result.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.setFlags(confirm.getFlags() & ~Intent.FLAG_ACTIVITY_NEW_TASK);
                pending.edit().putInt("session", id).putString("intent", confirm.toUri(Intent.URI_INTENT_SCHEME)).apply();
                PendingIntent open = PendingIntent.getActivity(context, id, new Intent(confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                UpdateNotifications.approval(context, title, result.getStringExtra(INSTALL), open);
                AboutUpdates.dismissProgress();
                Activity host = foreground.get();
                if (host != null && !host.isFinishing() && !host.isDestroyed()) {
                    try {
                        host.startActivity(confirm);
                    } catch (ActivityNotFoundException | SecurityException unavailable) {
                        Log.w("MiqatUpdate", "Could not open the foreground installer confirmation", unavailable);
                    }
                }
                return;
            }
            if (id != -1) context.getPackageManager().getPackageInstaller().abandonSession(id);
        }
        if (pending.getInt("session", -1) == id) pending.edit().clear().apply();
        if (offeredSession == id) {
            AlertDialog dialog = approvalOffer.get();
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
            approvalOffer.clear();
            offeredSession = -1;
        }
        if (status == PackageInstaller.STATUS_SUCCESS || status == PackageInstaller.STATUS_FAILURE_ABORTED) {
            AboutUpdates.dismissProgress();
            UpdateNotifications.takeFailure(context);
            UpdateNotifications.clear(context);
        } else {
            Log.w("MiqatUpdate", "Installer returned status " + status + " for update session " + id);
            UpdateNotifications.failed(context);
        }
    }
}
