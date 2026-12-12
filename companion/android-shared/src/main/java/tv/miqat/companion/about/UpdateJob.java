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
import java.time.Instant;
import java.time.LocalDate;
import java.util.TimeZone;
import org.json.JSONException;

public final class UpdateJob extends JobService {
    public static final int DAILY = 41704;
    public static final int MANUAL = 41705;
    private static final String TAG = "MiqatUpdate";
    private final Handler main = new Handler(Looper.getMainLooper());
    private Thread running;

    public interface Preferences {
        boolean automaticUpdatesEnabled();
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
        TimeZone zone = TimeZone.getDefault();
        LocalDate slot = current == null ? date(now, zone).plusDays(1) : slot(current.getExtras(), now, zone);
        long due = midnight(slot, zone);
        if (current != null && current.getExtras().containsKey("slot") && due == current.getExtras().getLong("due")
                && labels.title().equals(current.getExtras().getString("title"))) return true;
        return scheduleDaily(context, pack(labels.notification()), now, slot, zone);
    }

    private static void cancelAutomatic(JobScheduler scheduler) {
        if (scheduler.getPendingJob(DAILY) != null) scheduler.cancel(DAILY);
        JobInfo transfer = scheduler.getPendingJob(MANUAL);
        if (transfer != null && !transfer.getExtras().containsKey("code")) scheduler.cancel(MANUAL);
    }

    private static LocalDate date(long time, TimeZone zone) {
        return Instant.ofEpochMilli(time).atZone(zone.toZoneId()).toLocalDate();
    }

    static long midnight(LocalDate day, TimeZone zone) {
        return day.atStartOfDay(zone.toZoneId()).toInstant().toEpochMilli();
    }

    private static LocalDate slot(PersistableBundle extras, long now, TimeZone zone) {
        LocalDate today = date(now, zone);
        long tomorrow = today.plusDays(1).toEpochDay();
        long day = extras.getLong("slot", tomorrow);
        if (!extras.containsKey("slot") && extras.containsKey("due")) {
            long oldDue = extras.getLong("due");
            LocalDate local = date(oldDue, zone);
            day = (oldDue == midnight(local, zone) ? local : local.plusDays(1)).toEpochDay();
        }
        return LocalDate.ofEpochDay(Math.min(tomorrow, Math.max(today.toEpochDay(), day)));
    }

    private static boolean scheduleDaily(Context context, PersistableBundle extras, long now, LocalDate slot, TimeZone zone) {
        long due = midnight(slot, zone);
        extras.putLong("slot", slot.toEpochDay());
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
            TimeZone zone = TimeZone.getDefault();
            JobInfo transfer = scheduler.getPendingJob(MANUAL);
            if (transfer != null && !transfer.getExtras().containsKey("code")) {
                PersistableBundle extras = transfer.getExtras();
                if (waitingForSlot(extras, now, zone) || extras.getBoolean("delayed"))
                    scheduleTransferAtSlot(context, extras, now, zone);
            }
            JobInfo job = scheduler.getPendingJob(DAILY);
            if (job == null) return;
            PersistableBundle extras = new PersistableBundle(job.getExtras());
            if (!scheduleDaily(context, extras, now, slot(extras, now, zone), zone)) UpdateNotifications.failed(context);
        }
    }

    private static SharedPreferences offerStore(Context context) {
        return context.getSharedPreferences("update-offer", MODE_PRIVATE);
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

    static boolean install(Context context, AboutUpdates.Result update, UpdateNotifications.Labels labels) {
        PersistableBundle extras = pack(labels);
        extras.putLong("code", update.code());
        extras.putString("version", update.version());
        extras.putString("url", update.url());
        if (startWork(context, extras)) return true;
        rememberOffer(context, update);
        UpdateNotifications.failed(context);
        return false;
    }

    private static void rememberOffer(Context context, AboutUpdates.Result update) {
        offerStore(context).edit().putLong("code", update.code()).putString("version", update.version())
                .putString("url", update.url()).apply();
    }

    private static boolean startWork(Context context, PersistableBundle extras) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        JobInfo queued = scheduler.getPendingJob(MANUAL);
        if (committed(context)) return true;
        if (queued != null && (!extras.containsKey("code") || sameCandidate(queued.getExtras(), extras))) return true;
        JobInfo.Builder request = builder(context, MANUAL, extras);
        if (Build.VERSION.SDK_INT >= 31 && schedule(scheduler, request.setExpedited(true).build())) return true;
        return schedule(scheduler, builder(context, MANUAL, extras).setMinimumLatency(0).build());
    }

    private static boolean waitingForSlot(PersistableBundle extras, long now, TimeZone zone) {
        return !extras.containsKey("code") && extras.getLong("slot", Long.MIN_VALUE) > date(now, zone).toEpochDay();
    }

    private static void scheduleTransferAtSlot(Context context, PersistableBundle previous, long now, TimeZone zone) {
        PersistableBundle extras = new PersistableBundle(previous);
        LocalDate pending = slot(extras, now, zone);
        long delay = Math.max(0, midnight(pending, zone) - now);
        extras.putLong("slot", pending.toEpochDay());
        extras.putBoolean("delayed", delay > 0);
        if (!schedule(context.getSystemService(JobScheduler.class), builder(context, MANUAL, extras)
                .setMinimumLatency(delay).build())) UpdateNotifications.failed(context);
    }

    private static boolean sameCandidate(PersistableBundle first, PersistableBundle second) {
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
                && (params.getExtras().containsKey("code") || optedIn(this)
                    && !waitingForSlot(params.getExtras(), System.currentTimeMillis(), TimeZone.getDefault()));
    }

    private static JobInfo.Builder builder(Context context, int id, PersistableBundle extras) {
        return new JobInfo.Builder(id, new ComponentName(context, UpdateJob.class))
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
            if (!context.getPackageName().equals(session.getAppPackageName()) || !session.isSealed()) continue;
            int id = session.getSessionId();
            if (UpdateConfirmation.hasApproval(context, id) || UpdatePackage.hasCallback(context, id)) return true;
            try {
                installer.abandonSession(id);
            } catch (SecurityException unavailable) {
                Log.w(TAG, "Could not abandon interrupted self-update session " + id, unavailable);
            }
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
        UpdateNotifications.Labels labels = new UpdateNotifications.Labels(extras.getString("title"),
                extras.getString("install"), extras.getString("downloading"), extras.getString("verifying"));
        Thread thread = new Thread(() -> {
            Thread worker = Thread.currentThread();
            try {
                AboutUpdates.Result update = candidate(extras);
                if (update == null) {
                    if (!requested(params)) {
                        main.post(() -> finish(params, worker));
                        return;
                    }
                    offerStore(this).edit().remove("code").remove("version").remove("url").apply();
                    update = AboutUpdates.latest(getPackageName());
                }
                if (requested(params)) {
                    if (update.code() <= AboutUpdates.code(AboutMiqat.packageInfo(this))) {
                        if (extras.containsKey("code")) main.post(() -> {
                            if (running == worker && requested(params)) AboutUpdates.dismissProgress();
                        });
                    } else if (!committed(this)) {
                        rememberOffer(this, update);
                        stage(params, worker, update, labels);
                        return;
                    }
                }
            } catch (IOException | JSONException | PackageManager.NameNotFoundException | RuntimeException failure) {
                Log.w(TAG, "Update job failed", failure);
                main.post(() -> {
                    if (running == worker && requested(params)) UpdateNotifications.failed(this);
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
        TimeZone zone = TimeZone.getDefault();
        LocalDate today = date(now, zone);
        LocalDate pending = slot(extras, now, zone);
        if (!pending.isAfter(today)) {
            SharedPreferences state = offerStore(this);
            if (!today.toString().equals(state.getString("last-check", ""))) {
                PersistableBundle transfer = new PersistableBundle(extras);
                transfer.putLong("slot", today.toEpochDay());
                if (!startWork(this, transfer)) UpdateNotifications.failed(this);
                state.edit().putString("last-check", today.toString()).apply();
            }
            pending = today.plusDays(1);
        }
        if (!scheduleDaily(this, new PersistableBundle(extras), now, pending, zone)) UpdateNotifications.failed(this);
    }

    private void stage(JobParameters params, Thread worker, AboutUpdates.Result update, UpdateNotifications.Labels labels)
            throws IOException, PackageManager.NameNotFoundException {
        main.post(() -> {
            if (running == worker) UpdateNotifications.progress(this, labels, UpdatePackage.INDETERMINATE);
        });
        int session = UpdatePackage.stage(this, update, percent -> main.post(() -> {
            if (running == worker) UpdateNotifications.progress(this, labels, percent);
        }));
        main.post(() -> {
            PackageInstaller installer = getPackageManager().getPackageInstaller();
            if (running != worker || !requested(params)) {
                installer.abandonSession(session);
                if (running == worker) UpdateNotifications.clear(this);
                finish(params, worker);
                return;
            }
            try {
                UpdatePackage.confirm(this, session, labels);
            } catch (IOException | RuntimeException failure) {
                Log.w(TAG, "Could not commit Miqat update", failure);
                installer.abandonSession(session);
                UpdateNotifications.failed(this);
            }
            finish(params, worker);
        });
    }

    private void deferPremature(JobParameters params) {
        PersistableBundle extras = params.getExtras();
        long now = System.currentTimeMillis();
        TimeZone zone = TimeZone.getDefault();
        if (waitingForSlot(extras, now, zone) && optedIn(this)) {
            JobInfo transfer = getSystemService(JobScheduler.class).getPendingJob(MANUAL);
            if (transfer != null && sameCandidate(transfer.getExtras(), extras)) scheduleTransferAtSlot(this, extras, now, zone);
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
        return !superseded(params) && (params.getExtras().containsKey("code") || optedIn(this));
    }
}
