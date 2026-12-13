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

    private static int presentedSession = -1;
    private static int awaitingTerminal = -1;

    static void startVisit() {
        awaitingTerminal = -1;
        AlertDialog dialog = approvalOffer.get();
        presentedSession = dialog != null && dialog.isShowing() ? offeredSession : -1;
    }

    static void onResume(Activity activity) {
        foreground = new WeakReference<>(activity);
    }

    static void onPause(Activity activity) {
        AboutUpdates.onPause(activity);
        if (foreground.get() == activity) foreground.clear();
    }

    static void trackOffer(int session, AlertDialog dialog) {
        approvalOffer = new WeakReference<>(dialog);
        offeredSession = session;
        presentedSession = session;
    }

    static boolean pending(Context context) {
        return pendingSession(context) != -1;
    }

    static int unpresentedSession(Context context) {
        int session = pendingSession(context);
        return session == presentedSession ? -1 : session;
    }

    private static SharedPreferences store(Context context) {
        return context.getSharedPreferences(APPROVAL, Context.MODE_PRIVATE);
    }

    static void recordCommit(Context context, int id, AboutUpdates.Result update) throws java.io.IOException {
        if (!store(context).edit().clear().putInt("session", id).putLong("code", update.code())
                .putString("version", update.version()).putString("url", update.url()).commit())
            throw new java.io.IOException("Could not save the self-update before committing session " + id);
    }

    private static synchronized int pendingSession(Context context) {
        SharedPreferences pending = store(context);
        int id = pending.getInt("session", -1);
        if (id == -1) return -1;
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionInfo session = installer.getSessionInfo(id);
        if (session != null && session.isSealed() && ours(context, session))
            return reusable(context, installer, session) && pending.contains("intent") ? id : -1;
        AboutUpdates.Result update = candidate(context);
        if (session == null && update != null && update.code() <= AboutUpdates.code(AboutMiqat.packageInfo(context))) {
            finish(context, id, false);
            return -1;
        }
        if (session == null && UpdatePackage.hasCallback(context, id)) {
            if (awaitingTerminal == id) return -1;
            if (!pending.getBoolean("waiting", false)) {
                if (!pending.edit().putBoolean("waiting", true).commit()) Log.w("MiqatUpdate", "Could not record pending installer result");
                awaitingTerminal = id;
                return -1;
            }
        }
        interrupted(context, id);
        if (session != null && ours(context, session)) abandon(installer, id);
        return -1;
    }

    private static boolean ours(Context context, PackageInstaller.SessionInfo session) {
        String name = context.getPackageName();
        return name.equals(session.getInstallerPackageName()) && name.equals(session.getAppPackageName());
    }

    static synchronized boolean reusable(Context context, PackageInstaller installer, PackageInstaller.SessionInfo session) {
        if (!session.isSealed() || !ours(context, session)) return false;
        int id = session.getSessionId();
        if (id == store(context).getInt("session", -1)) {
            if (UpdatePackage.hasCallback(context, id)) return true;
            interrupted(context, id);
        }
        abandon(installer, id);
        return false;
    }

    private static void abandon(PackageInstaller installer, int id) {
        try {
            installer.abandonSession(id);
        } catch (SecurityException unavailable) {
            Log.w("MiqatUpdate", "Could not abandon interrupted self-update session " + id, unavailable);
        }
    }

    private static AboutUpdates.Result candidate(Context context) {
        SharedPreferences state = store(context);
        return state.contains("code") ? new AboutUpdates.Result(state.getLong("code", 0),
                state.getString("version", ""), state.getString("url", "")) : UpdateJob.lastOffer(context);
    }

    private static void interrupted(Context context, int id) {
        AboutUpdates.Result update = candidate(context);
        finish(context, id, update != null && update.code() > AboutUpdates.code(AboutMiqat.packageInfo(context)));
    }

    private static boolean finish(Context context, int id, boolean failed) {
        SharedPreferences state = store(context);
        if (id == -1 || state.getInt("session", -1) != id) return false;
        SharedPreferences.Editor change = state.edit();
        if (failed) change.remove("session").remove("intent").putBoolean("failed", true);
        else change.clear();
        if (!change.commit()) Log.w("MiqatUpdate", "Could not save the result for installer session " + id);
        UpdateNotifications.clear(context);
        return true;
    }

    static synchronized AboutUpdates.Result takeFailure(Context context) {
        SharedPreferences state = store(context);
        if (!state.getBoolean("failed", false)) return null;
        AboutUpdates.Result update = candidate(context);
        if (!state.edit().clear().commit()) Log.w("MiqatUpdate", "Could not clear the installer retry");
        return update != null && update.code() > AboutUpdates.code(AboutMiqat.packageInfo(context)) ? update : null;
    }

    static synchronized AboutUpdates.Result installing(Context context) {
        int id = store(context).getInt("session", -1);
        if (id == -1) return null;
        PackageInstaller.SessionInfo session = context.getPackageManager().getPackageInstaller().getSessionInfo(id);
        return session != null && session.isSealed() && ours(context, session) && UpdatePackage.hasCallback(context, id)
                ? candidate(context) : null;
    }

    static boolean hasApproval(Context context, int id) {
        SharedPreferences pending = context.getSharedPreferences(APPROVAL, Context.MODE_PRIVATE);
        return pending.getInt("session", -1) == id && pending.contains("intent");
    }

    static boolean resume(Activity activity) {
        return resume(activity, -1);
    }

    private static synchronized boolean resume(Activity activity, int expected) {
        int id = pendingSession(activity);
        if (id == -1 || expected != -1 && expected != id) return false;
        SharedPreferences pending = store(activity);
        try {
            Intent confirm = Intent.parseUri(pending.getString("intent", ""), Intent.URI_INTENT_SCHEME);
            confirm.setFlags(confirm.getFlags() & ~Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(confirm);
            if (!pending.edit().putBoolean("presented", true).commit())
                Log.w("MiqatUpdate", "Could not save the presented installer approval for session " + id);
            presentedSession = id;
            return true;
        } catch (URISyntaxException | ActivityNotFoundException | SecurityException unavailable) {
            Log.w("MiqatUpdate", "Could not resume the installer confirmation", unavailable);
            finish(activity, id, true);
            abandon(activity.getPackageManager().getPackageInstaller(), id);
        }
        return false;
    }

    public static final class OpenApproval extends Activity {
        @Override protected void onCreate(android.os.Bundle state) {
            super.onCreate(state);
            int id = getIntent().getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
            if (id != -1) resume(this, id);
            finish();
        }
    }

    static synchronized void commitFailed(Context context, int id) {
        if (finish(context, id, true)) {
            if (AboutUpdates.showFailure()) takeFailure(context);
        } else {
            UpdateNotifications.failed(context);
        }
    }

    @Override public void onReceive(Context context, Intent result) {
        receive(context, result);
    }

    @SuppressWarnings("deprecation")
    private static synchronized void receive(Context context, Intent result) {
        int id = result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
        SharedPreferences pending = store(context);
        if (id == -1 || pending.getInt("session", -1) != id) return;
        int status = result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        String title = result.getStringExtra(TITLE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = Build.VERSION.SDK_INT >= 33 ? result.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                    : result.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.setFlags(confirm.getFlags() & ~Intent.FLAG_ACTIVITY_NEW_TASK);
                if (!pending.edit().putString("intent", confirm.toUri(Intent.URI_INTENT_SCHEME)).commit()) {
                    Log.w("MiqatUpdate", "Could not save the installer approval for session " + id);
                    commitFailed(context, id);
                    abandon(context.getPackageManager().getPackageInstaller(), id);
                    return;
                }
                Intent action = new Intent(context, OpenApproval.class).putExtra(PackageInstaller.EXTRA_SESSION_ID, id)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                PendingIntent open = PendingIntent.getActivity(context, id, action,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                UpdateNotifications.approval(context, title, result.getStringExtra(INSTALL), open);
                Activity host = foreground.get();
                if (host != null && !host.isFinishing() && !host.isDestroyed() && !resume(host, id)) {
                    if (AboutUpdates.showFailure()) takeFailure(context);
                    return;
                }
                AboutUpdates.dismissProgress();
                return;
            }
            commitFailed(context, id);
            abandon(context.getPackageManager().getPackageInstaller(), id);
            return;
        }
        if (offeredSession == id) {
            AlertDialog dialog = approvalOffer.get();
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
            approvalOffer.clear();
            offeredSession = -1;
        }
        if (status == PackageInstaller.STATUS_SUCCESS || status == PackageInstaller.STATUS_FAILURE_ABORTED && pending.getBoolean("presented", false)) {
            finish(context, id, false);
            AboutUpdates.dismissProgress();
        } else {
            Log.w("MiqatUpdate", "Installer returned status " + status + " for update session " + id);
            commitFailed(context, id);
        }
    }
}
