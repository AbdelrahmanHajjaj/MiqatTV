package tv.miqat.companion.about;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.util.Log;
import java.io.IOException;
import tv.miqat.core.UpdateCadence;
import org.json.JSONException;

public final class UpdateJob extends JobService {
    public static final int DAILY = 41704;
    public static final int MANUAL = 41705;
    private static final String TAG = "MiqatUpdate";
    private final Handler main = new Handler(Looper.getMainLooper());
    private Thread running;

    public interface Preferences {
        boolean automaticUpdatesEnabled();
        boolean updatePlaybackActive();
        default boolean waitForIdlePhone() { return false; }
        /** Audio that an update asked for from the phone must let finish. */
        default boolean updateAudioActive() { return updatePlaybackActive(); }
    }

    public interface AutomaticNotifications {
        String updateChannelName();
        String updateStatus(String version, boolean installed);
    }

    private static boolean optedIn(Context context) {
        return ((Preferences) context.getApplicationContext()).automaticUpdatesEnabled();
    }

    public static boolean reconcileDaily(Context context, AboutUpdates.Labels labels) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (!optedIn(context) || !AboutUpdates.available(context)) {
            cancelAutomatic(scheduler);
            return true;
        }
        JobInfo current = scheduler.getPendingJob(DAILY);
        long now = System.currentTimeMillis();
        long due = slot(current == null ? new PersistableBundle() : current.getExtras(), now);
        if (current != null && current.getExtras().getLong("interval") == UpdateCadence.INTERVAL
                && due == current.getExtras().getLong("due")
                && labels.title().equals(current.getExtras().getString("title"))) return true;
        return scheduleDaily(context, pack(labels.notification()), now, due);
    }

    private static void cancelAutomatic(JobScheduler scheduler) {
        if (scheduler.getPendingJob(DAILY) != null) scheduler.cancel(DAILY);
        JobInfo transfer = scheduler.getPendingJob(MANUAL);
        if (transfer != null && automatic(transfer.getExtras())) scheduler.cancel(MANUAL);
    }

    private static boolean automatic(PersistableBundle extras) {
        return !extras.containsKey("code");
    }

    // The persisted job ID stays unchanged. Before 0.9, slot was a civil day number.
    private static long slot(PersistableBundle extras, long now) {
        long saved = extras.getLong("interval") == UpdateCadence.INTERVAL
                ? extras.getLong("slot") : extras.getLong("due");
        return UpdateCadence.INSTANCE.deadline(now, saved);
    }

    private static boolean scheduleDaily(Context context, PersistableBundle extras, long now, long due) {
        extras.putLong("interval", UpdateCadence.INTERVAL);
        extras.putLong("slot", due);
        extras.putLong("due", due);
        return schedule(context.getSystemService(JobScheduler.class), builder(context, DAILY, extras)
                .setMinimumLatency(Math.max(0, due - now)).build());
    }

    public static final class ClockChanged extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (!Intent.ACTION_TIME_CHANGED.equals(action) && !Intent.ACTION_TIMEZONE_CHANGED.equals(action)) return;
            JobScheduler scheduler = context.getSystemService(JobScheduler.class);
            if (!optedIn(context)) {
                cancelAutomatic(scheduler);
                return;
            }
            long now = System.currentTimeMillis();
            JobInfo transfer = scheduler.getPendingJob(MANUAL);
            if (transfer != null && automatic(transfer.getExtras())) {
                PersistableBundle extras = transfer.getExtras();
                if (waitingForSlot(extras, now) || extras.getBoolean("delayed"))
                    scheduleTransferAtSlot(context, extras, now);
            }
            JobInfo job = scheduler.getPendingJob(DAILY);
            if (job == null) return;
            PersistableBundle extras = new PersistableBundle(job.getExtras());
            scheduleDaily(context, extras, now, slot(extras, now));
        }
    }

    private static SharedPreferences offerStore(Context context) {
        return context.getSharedPreferences("update-offer", MODE_PRIVATE);
    }

    static boolean visitCheckDue(Context context) {
        if (!optedIn(context)) return false;
        long now = System.currentTimeMillis(), last = offerStore(context).getLong("visit-check", 0);
        return last > now || now - last >= UpdateCadence.INTERVAL;
    }

    static void visitChecked(Context context) {
        offerStore(context).edit().putLong("visit-check", System.currentTimeMillis()).apply();
    }

    static AboutUpdates.Result lastOffer(Context context) {
        SharedPreferences prefs = offerStore(context);
        long code = prefs.getLong("code", 0);
        return code == 0 ? null : new AboutUpdates.Result(code, prefs.getString("version", ""), prefs.getString("url", ""));
    }

    static AboutUpdates.Result manualOffer(Context context) {
        JobInfo job = context.getSystemService(JobScheduler.class).getPendingJob(MANUAL);
        return job == null ? null : candidate(job.getExtras());
    }

    private static AboutUpdates.Result candidate(PersistableBundle extras) {
        return extras.containsKey("code") ? new AboutUpdates.Result(extras.getLong("code"),
                extras.getString("version"), extras.getString("url")) : null;
    }

    static boolean install(Context context, AboutUpdates.Result update, UpdateNotifications.Labels labels, boolean paired) {
        PersistableBundle extras = pack(labels);
        extras.putLong("code", update.code());
        extras.putString("version", update.version());
        extras.putString("url", update.url());
        extras.putBoolean("paired", paired);
        UpdateStatus.progress(UpdatePackage.INDETERMINATE);
        if (startWork(context, extras)) return true;
        UpdateConfirmation.failedOffer(context, update);
        return false;
    }

    private static boolean startWork(Context context, PersistableBundle extras) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        JobInfo queued = scheduler.getPendingJob(MANUAL);
        if (committed(context)) {
            AboutUpdates.Result requested = candidate(extras);
            return requested == null || requested.equals(UpdateConfirmation.installing(context));
        }
        if (queued != null && (!extras.containsKey("code") || sameCandidate(queued.getExtras(), extras))) return true;
        JobInfo.Builder request = builder(context, MANUAL, extras);
        // Expedited jobs cannot carry an idle constraint. Manual installs stay immediate.
        if (idleTransfer(context, MANUAL, extras)) return schedule(scheduler, request.build());
        if (Build.VERSION.SDK_INT >= 31 && schedule(scheduler, request.setExpedited(true).build())) return true;
        return schedule(scheduler, builder(context, MANUAL, extras).setMinimumLatency(0).build());
    }

    private static boolean waitingForSlot(PersistableBundle extras, long now) {
        return !extras.containsKey("code") && extras.containsKey("slot") && slot(extras, now) > now;
    }

    private static void scheduleTransferAtSlot(Context context, PersistableBundle previous, long now) {
        PersistableBundle extras = new PersistableBundle(previous);
        long pending = slot(extras, now);
        long delay = Math.max(0, pending - now);
        extras.putLong("interval", UpdateCadence.INTERVAL);
        extras.putLong("slot", pending);
        extras.putBoolean("delayed", delay > 0);
        schedule(context.getSystemService(JobScheduler.class), builder(context, MANUAL, extras)
                .setMinimumLatency(delay).build());
    }

    private static boolean sameCandidate(PersistableBundle first, PersistableBundle second) {
        if (first.getBoolean("paired") != second.getBoolean("paired")) return false;
        if (!first.containsKey("code") && !second.containsKey("code")) return first.getLong("slot") == second.getLong("slot");
        return first.getLong("code") == second.getLong("code")
                && java.util.Objects.equals(first.getString("version"), second.getString("version"))
                && java.util.Objects.equals(first.getString("url"), second.getString("url"));
    }

    private boolean superseded(JobParameters params) {
        JobInfo queued = getSystemService(JobScheduler.class).getPendingJob(MANUAL);
        return queued != null && !sameCandidate(queued.getExtras(), params.getExtras());
    }

    private boolean requested(JobParameters params) {
        JobInfo queued = getSystemService(JobScheduler.class).getPendingJob(MANUAL);
        return queued != null && sameCandidate(queued.getExtras(), params.getExtras())
                && (!automatic(params.getExtras()) || optedIn(this)
                    && !waitingForSlot(params.getExtras(), System.currentTimeMillis()));
    }

    private static boolean idleTransfer(Context context, int id, PersistableBundle extras) {
        return id == MANUAL && automatic(extras)
                && ((Preferences) context.getApplicationContext()).waitForIdlePhone();
    }

    private static JobInfo.Builder builder(Context context, int id, PersistableBundle extras) {
        return new JobInfo.Builder(id, new ComponentName(context, UpdateJob.class))
                .setRequiresDeviceIdle(idleTransfer(context, id, extras))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setExtras(extras);
    }

    private static boolean schedule(JobScheduler scheduler, JobInfo job) {
        try {
            if (scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS) return true;
        } catch (IllegalStateException | SecurityException unavailable) {
            Log.w(TAG, "Could not schedule update job " + job.getId(), unavailable);
            return false;
        }
        Log.w(TAG, "Android declined update job " + job.getId());
        return false;
    }

    private static boolean committed(Context context) {
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        for (PackageInstaller.SessionInfo session : installer.getMySessions()) {
            if (UpdateConfirmation.reusable(context, installer, session)) return true;
        }
        return false;
    }

    private static PersistableBundle pack(UpdateNotifications.Labels labels) {
        PersistableBundle extras = new PersistableBundle();
        extras.putString("title", labels.title());
        extras.putString("install", labels.install());
        extras.putString("downloading", labels.downloading());
        extras.putString("verifying", labels.verifying());
        return extras;
    }

    @Override public boolean onStartJob(JobParameters params) {
        if (!AboutUpdates.available(this)) return false;
        int id = params.getJobId();
        PersistableBundle extras = params.getExtras();
        if (id == DAILY) {
            dispatchDaily(extras);
            return false;
        }
        if (!requested(params)) {
            deferPremature(params);
            return false;
        }
        boolean quiet = !extras.containsKey("code");
        if (quiet && extras.getBoolean("deferred") && busy()) {
            jobFinished(params, true);
            return true;
        }
        UpdateNotifications.Labels labels = new UpdateNotifications.Labels(extras.getString("title"),
                extras.getString("install"), extras.getString("downloading"), extras.getString("verifying"));
        Thread thread = new Thread(() -> {
            Thread worker = Thread.currentThread();
            AboutUpdates.Result update = candidate(extras);
            try {
                if (update == null) {
                    if (!requested(params)) {
                        main.post(() -> finish(params, worker));
                        return;
                    }
                    update = AboutUpdates.latest(getPackageName());
                }
                if (requested(params)) {
                    if (update.code() <= AboutUpdates.code(AboutMiqat.packageInfo(this))) {
                        if (extras.containsKey("code")) main.post(() -> {
                            if (running == worker && requested(params)) AboutUpdates.dismissProgress();
                        });
                    } else if (!committed(this)) {
                        stage(params, worker, update, labels);
                        return;
                    }
                }
            } catch (IOException | JSONException | PackageManager.NameNotFoundException | RuntimeException failure) {
                Log.w(TAG, "Update job failed", failure);
                AboutUpdates.Result failed = update;
                main.post(() -> {
                    if (running != worker) return;
                    if (failed != null) UpdateNotifications.clear(this);
                    if (!quiet && requested(params)) UpdateConfirmation.failedOffer(this, failed);
                });
            }
            main.post(() -> finish(params, worker));
        }, "miqat-update");
        running = thread;
        thread.start();
        return true;
    }

    private void dispatchDaily(PersistableBundle extras) {
        if (!optedIn(this)) {
            cancelAutomatic(getSystemService(JobScheduler.class));
            return;
        }
        long now = System.currentTimeMillis();
        long pending = slot(extras, now);
        if (pending <= now) {
            SharedPreferences state = offerStore(this);
            String key = Long.toString(pending);
            if (!key.equals(state.getString("last-check", ""))) {
                PersistableBundle transfer = new PersistableBundle(extras);
                transfer.putLong("interval", UpdateCadence.INTERVAL);
                transfer.putLong("slot", pending);
                if (startWork(this, transfer)) state.edit().putString("last-check", key).apply();
            }
            pending = now + UpdateCadence.INTERVAL;
        }
        scheduleDaily(this, new PersistableBundle(extras), now, pending);
    }

    private boolean busy() {
        Preferences app = (Preferences) getApplication();
        // A wake-up can race the scheduler's stop callback while the APK is being verified.
        return UpdateVisits.visible() || app.updatePlaybackActive()
                || app.waitForIdlePhone() && getSystemService(android.os.PowerManager.class).isInteractive();
    }

    private void stage(JobParameters params, Thread worker, AboutUpdates.Result update, UpdateNotifications.Labels labels)
            throws IOException, PackageManager.NameNotFoundException {
        boolean quiet = !params.getExtras().containsKey("code");
        main.post(() -> {
            if (running != worker || !requested(params)) return;
            if (quiet) UpdateNotifications.automatic(this, update.version(), false);
            else UpdateNotifications.progress(this, labels, UpdatePackage.INDETERMINATE);
        });
        int session = UpdatePackage.stage(this, update, percent -> {
            if (!quiet) main.post(() -> {
                if (running == worker) UpdateNotifications.progress(this, labels, percent);
            });
        });
        main.post(() -> commit(params, worker, session, update, labels));
    }

    private void commit(JobParameters params, Thread worker, int session, AboutUpdates.Result update, UpdateNotifications.Labels labels) {
        boolean quiet = !params.getExtras().containsKey("code");
        PackageInstaller installer = getPackageManager().getPackageInstaller();
        if (running != worker || !requested(params)) {
            installer.abandonSession(session);
            if (running == worker) UpdateNotifications.clear(this);
            finish(params, worker);
            return;
        }
        if (params.getExtras().getBoolean("paired") && ((Preferences) getApplication()).updateAudioActive()) {
            UpdateStatus.set(UpdateStatus.State.WAITING);
            main.postDelayed(() -> commit(params, worker, session, update, labels), 5_000);
            return;
        }
        if (quiet && busy()) {
            installer.abandonSession(session);
            UpdateNotifications.clear(this);
            PersistableBundle retry = new PersistableBundle(params.getExtras());
            retry.putBoolean("deferred", true);
            running = null;
            if (!schedule(getSystemService(JobScheduler.class), builder(this, MANUAL, retry).setMinimumLatency(60_000).build()))
                jobFinished(params, true);
            return;
        }
        try {
            if (!quiet) UpdateStatus.set(UpdateStatus.State.INSTALLING);
            if (params.getExtras().getBoolean("paired")) UpdateConfirmation.follow(session);
            UpdatePackage.confirm(this, session, update, labels, quiet);
        } catch (IOException | RuntimeException failure) {
            Log.w(TAG, "Could not commit Miqat update", failure);
            UpdateConfirmation.commitFailed(this, session, update, quiet);
            installer.abandonSession(session);
        }
        finish(params, worker);
    }

    private void deferPremature(JobParameters params) {
        PersistableBundle extras = params.getExtras();
        long now = System.currentTimeMillis();
        if (waitingForSlot(extras, now) && optedIn(this)) {
            JobInfo transfer = getSystemService(JobScheduler.class).getPendingJob(MANUAL);
            if (transfer != null && sameCandidate(transfer.getExtras(), extras)) scheduleTransferAtSlot(this, extras, now);
        }
    }

    private void finish(JobParameters params, Thread worker) {
        if (running == worker) {
            running = null;
            deferPremature(params);
            jobFinished(params, false);
        }
    }

    @Override public boolean onStopJob(JobParameters params) {
        if (params.getJobId() != MANUAL || running == null) return false;
        running.interrupt();
        running = null;
        UpdateNotifications.clear(this);
        return !superseded(params) && (!automatic(params.getExtras()) || optedIn(this));
    }
}
