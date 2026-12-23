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
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.lang.ref.WeakReference;
import java.net.URISyntaxException;

/** Opens Android's installer confirmation when an update needs one. */
public final class UpdateConfirmation extends BroadcastReceiver {
    static final String TITLE = "tv.miqat.update.title";
    static final String INSTALL = "tv.miqat.update.install";
    private static final String APPROVAL = "tv.miqat.update.approval";
    private static final String FAILED_VERSION = "failed-version-";
    private static final String FAILED_URL = "failed-url-";
    private static final String TERMINAL = "terminal/";
    static final long CALLBACK_GRACE = 2 * 60_000L;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static Runnable deadline;
    private static WeakReference<Activity> foreground = new WeakReference<>(null);
    private static WeakReference<AlertDialog> approvalOffer = new WeakReference<>(null);
    private static int offeredSession = -1;

    private static int presentedSession = -1;
    private static int awaitingTerminal = -1;
    /** The session a paired phone is following, and how far it was when Android asked for approval. */
    private static int phoneSession = -1;
    private static float askedAt;
    private static final long ANSWER_WAIT = 3_000;

    static void startVisit() {
        awaitingTerminal = -1;
        AlertDialog dialog = approvalOffer.get();
        presentedSession = dialog != null && dialog.isShowing() ? offeredSession : -1;
    }

    static void onResume(Activity activity) {
        foreground = new WeakReference<>(activity);
    }

    static synchronized void onReturn(Activity activity) {
        SharedPreferences state = store(activity);
        if (!state.getBoolean("presented", false) || state.contains("returned")) return;
        // Android 8 closes its installer when the person goes to allow installs from Miqat.
        if (state.getBoolean("blocked", false) && activity.getPackageManager().canRequestPackageInstalls()
                && askAgain(activity)) return;
        returned(activity, state);
    }

    private static void returned(Context context, SharedPreferences state) {
        if (!state.edit().putBoolean("returned", true).putLong("observed", SystemClock.elapsedRealtime()).commit())
            Log.w("MiqatUpdate", "Could not save the return from installer approval");
        int id = state.getInt("session", -1);
        watch(context, id, CALLBACK_GRACE);
        if (id != -1 && id == phoneSession) {
            Context app = context.getApplicationContext();
            main.postDelayed(() -> answered(app, id), ANSWER_WAIT);
        }
    }

    static void follow(int session) {
        phoneSession = session;
    }

    /** Some Android versions close the approval without a result, and the phone would wait for it forever. */
    private static synchronized void answered(Context context, int id) {
        SharedPreferences state = store(context);
        if (state.getInt("session", -1) != id || !state.contains("returned")) return;
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionInfo session = installer.getSessionInfo(id);
        if (session == null || session.getProgress() > askedAt) {
            UpdateStatus.set(UpdateStatus.State.INSTALLING);
            return;
        }
        finish(context, id, false);
        abandon(installer, id);
        UpdateStatus.set(UpdateStatus.State.CANCELLED);
    }

    /** Shows an approval that is still open once more. */
    static synchronized boolean askAgain(Activity activity) {
        if (installing(activity) == null || !store(activity).contains("intent")) return false;
        if (!store(activity).edit().remove("presented").remove("returned").commit())
            Log.w("MiqatUpdate", "Could not reopen the installer approval");
        UpdateStatus.set(UpdateStatus.State.APPROVAL);
        return resume(activity);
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
        return session == presentedSession || store(context).getBoolean("quiet", false) ? -1 : session;
    }

    static synchronized boolean waitForQuietResult(Context context, long code) {
        if (Build.VERSION.SDK_INT >= 30) return false;
        SharedPreferences state = store(context);
        int id = state.getInt("session", -1);
        if (id == -1 || !state.getBoolean("quiet", false) || state.getLong("code", -1) != code
                || !UpdatePackage.hasCallback(context, id)) return false;
        long now = SystemClock.elapsedRealtime();
        long since = state.getLong("quiet-result-since", now);
        if (now < since || now - since >= CALLBACK_GRACE) return false;
        if (!state.contains("quiet-result-since") && !state.edit().putLong("quiet-result-since", since).commit())
            Log.w("MiqatUpdate", "Could not record the start of the quiet installer wait for " + id);
        watch(context, id, CALLBACK_GRACE - (now - since));
        return true;
    }

    static boolean quietUpgrade(Context context, long code) {
        SharedPreferences state = store(context);
        if (state.getLong("quiet-version", -1) == code)
            return state.getLong("quiet-installed-at", -1) == AboutMiqat.packageInfo(context).lastUpdateTime;
        if (Build.VERSION.SDK_INT < 30 || !state.getBoolean("quiet", false) || state.getLong("code", -1) != code)
            return false;
        String name = context.getPackageName();
        try {
            return name.equals(context.getPackageManager().getInstallSourceInfo(name).getInitiatingPackageName());
        } catch (android.content.pm.PackageManager.NameNotFoundException | IllegalArgumentException unavailable) {
            Log.w("MiqatUpdate", "Could not verify the source of the installed update", unavailable);
            return false;
        }
    }

    private static SharedPreferences store(Context context) {
        return context.getSharedPreferences(APPROVAL, Context.MODE_PRIVATE);
    }

    static void recordCommit(Context context, int id, AboutUpdates.Result update) throws java.io.IOException {
        recordCommit(context, id, update, false);
    }

    static synchronized void recordCommit(Context context, int id, AboutUpdates.Result update, boolean quiet) throws java.io.IOException {
        SharedPreferences state = store(context);
        SharedPreferences.Editor edit = state.edit();
        int previous = state.getInt("session", -1);
        if (previous != -1 && previous != id) {
            PackageInstaller installer = context.getPackageManager().getPackageInstaller();
            if (installer.getSessionInfo(previous) != null) throw new java.io.IOException("Previous update session is still open");
            AboutUpdates.Result prior = candidate(context);
            long installed = AboutUpdates.code(AboutMiqat.packageInfo(context));
            if (prior != null && prior.code() <= installed) resolveSuccess(context, state, installed);
            else if (prior != null) retainTerminal(edit, state, previous, prior, SystemClock.elapsedRealtime());
        }
        if (state.getBoolean("failed", false)) saveFailure(edit, candidate(context));
        if (!clearSession(edit).putInt("session", id).putLong("observed", SystemClock.elapsedRealtime())
                .putBoolean("quiet", quiet)
                .putLong("code", update.code())
                .putString("version", update.version()).putString("url", update.url()).commit())
            throw new java.io.IOException("Could not save the self-update before committing session " + id);
        watch(context, id, CALLBACK_GRACE);
    }

    private static SharedPreferences.Editor clearSession(SharedPreferences.Editor edit) {
        return edit.remove("session").remove("intent").remove("code").remove("version").remove("url").remove("quiet").remove("quiet-result-since")
                .remove("waiting").remove("presented").remove("blocked").remove("returned").remove("failed").remove("observed").remove("progress");
    }

    private static void watch(Context context, int id, long delay) {
        if (deadline != null) main.removeCallbacks(deadline);
        Context app = context.getApplicationContext();
        deadline = () -> {
            synchronized (UpdateConfirmation.class) {
                if (store(app).getInt("session", -1) != id) return;
                if (awaitingTerminal == id) awaitingTerminal = -1;
                pendingSession(app);
                if (store(app).getInt("session", -1) == id) return;
                AboutUpdates.recoverProgress(app);
            }
        };
        main.postDelayed(deadline, delay);
    }

    private static boolean awaitingCallback(Context context, PackageInstaller.SessionInfo session) {
        int id = session.getSessionId();
        if (!UpdatePackage.hasCallback(context, id)) return false;
        SharedPreferences state = store(context);
        long now = SystemClock.elapsedRealtime();
        if (state.contains("intent")) {
            if (!state.getBoolean("presented", false)) return true;
            if (!state.contains("returned")) {
                Activity host = foreground.get();
                if (host == null || !host.hasWindowFocus() || now - state.getLong("observed", now) < CALLBACK_GRACE) return true;
                returned(context, state);
            }
        }
        long observed = state.getLong("observed", -1);
        float progress = session.getProgress();
        if (!state.contains("observed") || now < observed || session.isActive() && progress > state.getFloat("progress", 0)) {
            if (!state.edit().putFloat("progress", progress).putLong("observed", now).commit())
                Log.w("MiqatUpdate", "Could not save installer progress for session " + id);
            observed = now;
        }
        long remaining = CALLBACK_GRACE - (now - observed);
        if (remaining <= 0) return false;
        watch(context, id, remaining);
        return true;
    }

    private static synchronized int pendingSession(Context context) {
        SharedPreferences pending = store(context);
        int id = pending.getInt("session", -1);
        if (id == -1) return -1;
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionInfo session = installer.getSessionInfo(id);
        if (session != null && session.isSealed() && ours(context, session))
            return reusable(context, installer, session) && pending.contains("intent") && !pending.getBoolean("presented", false) ? id : -1;
        AboutUpdates.Result update = candidate(context);
        long installed = AboutUpdates.code(AboutMiqat.packageInfo(context));
        if (session == null && update != null && update.code() <= installed) {
            if (waitForQuietResult(context, installed)) return -1;
            resolveSuccess(context, pending, installed);
            finish(context, id, false);
            return -1;
        }
        if (session == null && UpdatePackage.hasCallback(context, id)) {
            if (awaitingTerminal == id) return -1;
            if (!pending.getBoolean("waiting", false)) {
                if (!pending.edit().putBoolean("waiting", true).commit()) Log.w("MiqatUpdate", "Could not record pending installer result");
                awaitingTerminal = id;
                watch(context, id, CALLBACK_GRACE);
                return -1;
            }
            if (update != null) {
                SharedPreferences.Editor change = clearSession(pending.edit());
                retainTerminal(change, pending, id, update, SystemClock.elapsedRealtime() - CALLBACK_GRACE);
                if (!change.commit()) Log.w("MiqatUpdate", "Could not retain the missing session " + id);
                UpdateNotifications.clear(context);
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
            if (awaitingCallback(context, session)) return true;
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
        Context app = context.getApplicationContext();
        main.post(() -> AboutUpdates.recoverProgress(app));
    }

    private static boolean finish(Context context, int id, boolean failed) {
        return finish(context, id, failed, false);
    }

    private static boolean finish(Context context, int id, boolean failed, boolean confirmed) {
        SharedPreferences state = store(context);
        if (id == -1 || state.getInt("session", -1) != id) return false;
        long code = state.getLong("code", -1);
        var installed = AboutMiqat.packageInfo(context);
        boolean updated = !failed && state.getBoolean("quiet", false)
                && code == AboutUpdates.code(installed) && (confirmed || quietUpgrade(context, code));
        SharedPreferences.Editor change = clearSession(state.edit());
        if (failed && !state.getBoolean("quiet", false)) saveFailure(change, candidate(context));
        if (updated) change.putLong("quiet-version", code).putLong("quiet-installed-at", installed.lastUpdateTime);
        if (!change.commit()) Log.w("MiqatUpdate", "Could not save the result for installer session " + id);
        UpdateStatus.ended(failed ? UpdateStatus.State.FAILED : UpdateStatus.State.IDLE);
        if (deadline != null) {
            main.removeCallbacks(deadline);
            deadline = null;
        }
        if (updated && context.getApplicationContext() instanceof UpdateJob.AutomaticNotifications)
            UpdateNotifications.automatic(context, AboutMiqat.version(context), true);
        else UpdateNotifications.clear(context);
        return true;
    }

    private static void saveFailure(SharedPreferences.Editor edit, AboutUpdates.Result update) {
        if (update != null) edit.putString(FAILED_VERSION + update.code(), update.version())
                .putString(FAILED_URL + update.code(), update.url());
    }

    private static void resolveSuccess(Context context, SharedPreferences state, long code) {
        unresolvedFailure(state, code);
        UpdateNotifications.clearOlderFailure(context, code, true);
    }

    private static void retainTerminal(SharedPreferences.Editor edit, SharedPreferences state, int id, AboutUpdates.Result update, long since) {
        if (state.getBoolean("quiet", false)) return;
        edit.putLong(TERMINAL + id, update.code()).putString("terminal-version/" + id, update.version())
                .putString("terminal-url/" + id, update.url()).putLong("terminal-time/" + id, since)
                .putBoolean("terminal-presented/" + id, state.getBoolean("presented", false));
    }

    private static java.util.Set<Integer> terminalIds(SharedPreferences state) {
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        for (String key : state.getAll().keySet())
            if (key.startsWith(TERMINAL)) ids.add(Integer.parseInt(key.substring(TERMINAL.length())));
        return ids;
    }

    private static boolean terminalExpired(Context context, SharedPreferences state, int id) {
        long since = state.getLong("terminal-time/" + id, 0);
        long now = SystemClock.elapsedRealtime();
        return now < since || now - since >= CALLBACK_GRACE || !UpdatePackage.hasCallback(context, id);
    }

    private static AboutUpdates.Result terminalOffer(SharedPreferences state, int id) {
        return new AboutUpdates.Result(state.getLong(TERMINAL + id, 0), state.getString("terminal-version/" + id, ""),
                state.getString("terminal-url/" + id, ""));
    }

    private static SharedPreferences.Editor clearTerminal(SharedPreferences.Editor edit, int id) {
        return edit.remove(TERMINAL + id).remove("terminal-version/" + id).remove("terminal-url/" + id)
                .remove("terminal-time/" + id).remove("terminal-presented/" + id);
    }

    private static void terminal(Context context, SharedPreferences state, int id, int status, long installed) {
        long code = state.getLong(TERMINAL + id, -1);
        if (code == -1 || status == PackageInstaller.STATUS_PENDING_USER_ACTION) return;
        boolean cancelled = status == PackageInstaller.STATUS_FAILURE_ABORTED && state.getBoolean("terminal-presented/" + id, false);
        SharedPreferences.Editor edit = state.edit();
        if (status == PackageInstaller.STATUS_SUCCESS || installed >= code)
            resolveSuccess(context, state, Math.max(code, installed));
        else if (!cancelled) saveFailure(edit, terminalOffer(state, id));
        if (!clearTerminal(edit, id).commit())
            Log.w("MiqatUpdate", "Could not save the late installer result for session " + id);
    }

    static synchronized void failedOffer(Context context, AboutUpdates.Result update) {
        SharedPreferences.Editor change = store(context).edit();
        saveFailure(change, update);
        if (!change.commit()) Log.w("MiqatUpdate", "Could not save the failed update " + update.version());
        UpdateStatus.ended(UpdateStatus.State.FAILED);
        presentFailure(context, update);
    }

    private static void presentFailure(Context context, AboutUpdates.Result update) {
        if (update != null && AboutUpdates.showFailure(update)) acknowledge(context, update);
    }

    static synchronized void acknowledge(Context context, AboutUpdates.Result update) {
        SharedPreferences state = store(context);
        SharedPreferences.Editor edit = state.edit().remove(FAILED_VERSION + update.code()).remove(FAILED_URL + update.code());
        for (int id : terminalIds(state))
            if (terminalOffer(state, id).equals(update) && terminalExpired(context, state, id)) clearTerminal(edit, id);
        if (!edit.commit())
            Log.w("MiqatUpdate", "Could not clear the reported update " + update.version());
    }

    static synchronized boolean hasFailure(Context context, AboutUpdates.Result update) {
        if (update.code() <= AboutUpdates.code(AboutMiqat.packageInfo(context))) return false;
        SharedPreferences state = store(context);
        if (state.contains(FAILED_VERSION + update.code())) return true;
        for (int id : terminalIds(state))
            if (terminalOffer(state, id).equals(update) && terminalExpired(context, state, id)) return true;
        return false;
    }

    static synchronized AboutUpdates.Result nextFailure(Context context) {
        SharedPreferences state = store(context);
        long installed = AboutUpdates.code(AboutMiqat.packageInfo(context));
        if (state.getBoolean("failed", false)) {
            SharedPreferences.Editor change = clearSession(state.edit());
            saveFailure(change, candidate(context));
            if (!change.commit()) Log.w("MiqatUpdate", "Could not preserve the previous installer error");
        }
        UpdateNotifications.clearOlderFailure(context, installed, false);
        AboutUpdates.Result next = unresolvedFailure(state, installed);
        for (int id : terminalIds(state)) {
            AboutUpdates.Result prior = terminalOffer(state, id);
            if (installed >= prior.code()) terminal(context, state, id, PackageInstaller.STATUS_SUCCESS, installed);
            else if ((next == null || prior.code() > next.code()) && terminalExpired(context, state, id)) next = prior;
        }
        return next;
    }

    private static AboutUpdates.Result unresolvedFailure(SharedPreferences state, long installed) {
        SharedPreferences.Editor change = state.edit();
        AboutUpdates.Result next = null;
        for (String key : state.getAll().keySet()) {
            if (!key.startsWith(FAILED_VERSION)) continue;
            long code = Long.parseLong(key.substring(FAILED_VERSION.length()));
            if (code <= installed) change.remove(key).remove(FAILED_URL + code);
            else if (next == null || code > next.code())
                next = new AboutUpdates.Result(code, state.getString(key, ""), state.getString(FAILED_URL + code, ""));
        }
        if (!change.commit()) Log.w("MiqatUpdate", "Could not clear obsolete installer errors");
        return next;
    }

    static synchronized AboutUpdates.Result installing(Context context) {
        int id = store(context).getInt("session", -1);
        if (id == -1) return null;
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionInfo session = installer.getSessionInfo(id);
        return session != null && reusable(context, installer, session)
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
            if (pending.getBoolean("quiet", false))
                UpdateNotifications.automatic(activity, pending.getString("version", ""), false);
            if (!pending.edit().putBoolean("presented", true).remove("returned")
                    .putBoolean("blocked", !activity.getPackageManager().canRequestPackageInstalls())
                    .putLong("observed", SystemClock.elapsedRealtime()).commit())
                Log.w("MiqatUpdate", "Could not save the presented installer approval for session " + id);
            watch(activity, id, CALLBACK_GRACE);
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

    static synchronized void commitFailed(Context context, int id, AboutUpdates.Result update, boolean quiet) {
        if (quiet) {
            if (!finish(context, id, true) && !store(context).contains("session")) UpdateNotifications.clear(context);
            return;
        }
        if (finish(context, id, true)) {
            presentFailure(context, update);
        } else if (update != null) {
            failedOffer(context, update);
        } else {
            UpdateNotifications.failed(context);
        }
    }

    @Override public void onReceive(Context context, Intent result) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(result.getAction())) replaced(context);
        else if (result.getAction() == null) receive(context, result);
    }

    private static synchronized void replaced(Context context) {
        if (Build.VERSION.SDK_INT < 30) return;
        SharedPreferences pending = store(context);
        long installed = AboutUpdates.code(AboutMiqat.packageInfo(context));
        if (pending.getBoolean("quiet", false) && pending.getLong("code", -1) == installed) {
            resolveSuccess(context, pending, installed);
            finish(context, pending.getInt("session", -1), false);
        }
    }

    @SuppressWarnings("deprecation")
    private static synchronized void receive(Context context, Intent result) {
        int id = result.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1);
        SharedPreferences pending = store(context);
        if (id == -1) return;
        if (pending.getInt("session", -1) != id) {
            if (pending.contains(TERMINAL + id))
                terminal(context, pending, id, result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE),
                        AboutUpdates.code(AboutMiqat.packageInfo(context)));
            return;
        }
        AboutUpdates.Result update = candidate(context);
        boolean quiet = pending.getBoolean("quiet", false);
        int status = result.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        String title = result.getStringExtra(TITLE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = Build.VERSION.SDK_INT >= 33 ? result.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                    : result.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.setFlags(confirm.getFlags() & ~Intent.FLAG_ACTIVITY_NEW_TASK);
                if (!quiet) UpdateStatus.set(UpdateStatus.State.APPROVAL);
                PackageInstaller.SessionInfo asked = context.getPackageManager().getPackageInstaller().getSessionInfo(id);
                if (asked != null) askedAt = asked.getProgress();
                if (!pending.edit().putString("intent", confirm.toUri(Intent.URI_INTENT_SCHEME)).commit()) {
                    Log.w("MiqatUpdate", "Could not save the installer approval for session " + id);
                    commitFailed(context, id, update, quiet);
                    abandon(context.getPackageManager().getPackageInstaller(), id);
                    return;
                }
                Intent action = new Intent(context, OpenApproval.class).putExtra(PackageInstaller.EXTRA_SESSION_ID, id)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                PendingIntent open = PendingIntent.getActivity(context, id, action,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                UpdateNotifications.approval(context, title, result.getStringExtra(INSTALL), open,
                        quiet && update != null ? update.version() : null);
                Activity host = foreground.get();
                if (!quiet && host != null && !host.isFinishing() && !host.isDestroyed() && !resume(host, id)) {
                    presentFailure(context, update);
                    return;
                }
                AboutUpdates.dismissProgress();
                return;
            }
            commitFailed(context, id, update, quiet);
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
            if (status == PackageInstaller.STATUS_SUCCESS) {
                resolveSuccess(context, pending, update != null ? update.code() : AboutUpdates.code(AboutMiqat.packageInfo(context)));
            }
            finish(context, id, false, status == PackageInstaller.STATUS_SUCCESS);
            if (status != PackageInstaller.STATUS_SUCCESS && !quiet) UpdateStatus.set(UpdateStatus.State.CANCELLED);
            AboutUpdates.dismissProgress();
        } else {
            Log.w("MiqatUpdate", "Installer returned status " + status + " for update session " + id);
            commitFailed(context, id, update, quiet);
        }
    }
}
