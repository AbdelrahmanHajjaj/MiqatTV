package tv.miqat.companion.about;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

final class UpdateNotifications {
    private static final String CHANNEL = "tv.miqat.updates";
    private static final int ID = 41705;
    private static long lastProgress;

    record Labels(String title, String install, String downloading, String verifying) {}

    private UpdateNotifications() {}

    static void automatic(Context context, String version, boolean installed) {
        if (!(context.getApplicationContext() instanceof UpdateJob.AutomaticNotifications labels)) return;
        Notification.Builder notice = builder(context, labels.updateStatus(version, installed), null);
        if (!installed) notice.setOngoing(true).setProgress(0, 0, true);
        post(context, labels.updateChannelName(), notice);
    }

    static void progress(Context context, Labels labels, int percent) {
        long now = SystemClock.elapsedRealtime();
        if (percent > 0 && percent < 100 && now - lastProgress < 1000) return;
        lastProgress = now;
        UpdateStatus.progress(percent);
        AboutUpdates.progress(percent);
        String text = percent == UpdatePackage.VERIFYING ? labels.verifying() : labels.downloading();
        post(context, labels.title(), builder(context, labels.title(), text)
                .setOngoing(true).setProgress(100, Math.max(0, percent), percent < 0));
    }

    static synchronized void failed(Context context) {
        clear(context);
        if (!context.getSharedPreferences(CHANNEL, Context.MODE_PRIVATE).edit().putBoolean("failed", true)
                .putLong("installed", AboutUpdates.code(AboutMiqat.packageInfo(context))).commit())
            Log.w("MiqatUpdate", "Could not save the failed update for the next visit");
    }

    static boolean hasFailure(Context context) {
        return context.getSharedPreferences(CHANNEL, Context.MODE_PRIVATE).getBoolean("failed", false);
    }

    static synchronized void clearOlderFailure(Context context, long code, boolean confirmed) {
        SharedPreferences state = context.getSharedPreferences(CHANNEL, Context.MODE_PRIVATE);
        if (state.getBoolean("failed", false) && (confirmed || state.contains("installed")) && state.getLong("installed", -1) < code)
            takeFailure(context);
    }

    static synchronized boolean takeFailure(Context context) {
        SharedPreferences state = context.getSharedPreferences(CHANNEL, Context.MODE_PRIVATE);
        if (!state.getBoolean("failed", false)) return false;
        if (!state.edit().remove("failed").remove("installed").commit())
            Log.w("MiqatUpdate", "Could not clear the saved update failure");
        return true;
    }

    static void approval(Context context, String title, String install, PendingIntent open, String version) {
        if (version != null && context.getApplicationContext() instanceof UpdateJob.AutomaticNotifications labels) {
            post(context, labels.updateChannelName(), builder(context, labels.updateStatus(version, false), install)
                    .setContentIntent(open).setOngoing(true));
        } else {
            post(context, title, builder(context, title, install).setContentIntent(open).setAutoCancel(true));
        }
    }

    static void clear(Context context) {
        context.getSystemService(NotificationManager.class).cancel(ID);
    }

    private static Notification.Builder builder(Context context, String title, String message) {
        return new Notification.Builder(context, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title).setContentText(message).setOnlyAlertOnce(true);
    }

    private static void post(Context context, String title, Notification.Builder builder) {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled()) return;
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(new NotificationChannel(CHANNEL, title, NotificationManager.IMPORTANCE_LOW));
        }
        manager.notify(ID, builder.build());
    }
}
