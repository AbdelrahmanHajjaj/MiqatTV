package tv.miqat.companion.about;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.nio.file.Path;

public final class UpdateApprovalCheck {
    private UpdateApprovalCheck() {}

    public static void run(Instrumentation test, Activity activity, Path apk, AboutUpdates.Labels labels,
                           java.util.concurrent.Callable<Void> returnToApp)
            throws Exception {
        if (returnToApp == null) exercise(test, activity, apk, labels, null, true);
        exercise(test, activity, apk, labels, returnToApp, false);
    }

    private static void exercise(Instrumentation test, Activity activity, Path apk, AboutUpdates.Labels labels,
                                 java.util.concurrent.Callable<Void> returnToApp, boolean quiet) throws Exception {
        if (activity.getSystemService(NotificationManager.class).areNotificationsEnabled())
            throw new AssertionError("Disable notifications for the foreground approval case");
        PackageInstaller installer = activity.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(activity.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
        int id = installer.createSession(params);
        try {
            try (PackageInstaller.Session session = installer.openSession(id);
                 var output = session.openWrite("base.apk", 0, java.nio.file.Files.size(apk))) {
                java.nio.file.Files.copy(apk, output);
                session.fsync(output);
            }
            UpdatePackage.confirm(activity, id, fixtureOffer(activity, apk), labels.notification(), quiet);
            if (quiet || returnToApp != null) {
                long pendingDeadline = SystemClock.elapsedRealtime() + 30_000;
                while (!UpdateConfirmation.pending(activity) && SystemClock.elapsedRealtime() < pendingDeadline)
                    SystemClock.sleep(50);
                if (!UpdateConfirmation.pending(activity))
                    throw new AssertionError("Android did not request approval while Miqat was in the background");
                if (quiet) {
                    test.runOnMainSync(() -> {
                        if (!activity.hasWindowFocus() || AboutUpdates.onVisit(activity,
                                new android.app.AlertDialog.Builder(activity), false, labels) != null)
                            throw new AssertionError("Automatic approval interrupted Miqat");
                        AboutUpdates.show(activity, new android.app.AlertDialog.Builder(activity), false, labels);
                    });
                } else returnToApp.call();
            }
            long deadline = SystemClock.elapsedRealtime() + 30_000;
            boolean cancelled = false;
            while (SystemClock.elapsedRealtime() < deadline) {
                AccessibilityNodeInfo root = test.getUiAutomation().getRootInActiveWindow();
                if (root != null && root.getPackageName() != null && root.getPackageName().toString().contains("packageinstaller")) {
                    for (AccessibilityNodeInfo button : root.findAccessibilityNodeInfosByText("Cancel")) {
                        if (button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) cancelled = true;
                    }
                }
                if (cancelled && installer.getSessionInfo(id) == null
                        && root != null && activity.getPackageName().contentEquals(root.getPackageName())) break;
                SystemClock.sleep(100);
            }
            if (!cancelled || installer.getSessionInfo(id) != null)
                throw new AssertionError("Foreground Android approval did not open and cancel without notifications");
            test.waitForIdleSync();
            if (UpdateConfirmation.pending(activity) || UpdateConfirmation.nextFailure(activity) != null || UpdateNotifications.takeFailure(activity))
                throw new AssertionError("Cancellation left a pending approval or an update failure");
        } finally {
            if (installer.getSessionInfo(id) != null) installer.abandonSession(id);
        }
    }

    static AboutUpdates.Result fixtureOffer(Context context, Path apk) {
        var info = context.getPackageManager().getPackageArchiveInfo(apk.toString(), 0);
        if (info == null) throw new AssertionError("Invalid installer fixture " + apk);
        String asset = context.getPackageName().equals("tv.miqat.home") ? "miqat.apk" : "miqat-phone.apk";
        return new AboutUpdates.Result(AboutUpdates.code(info), info.versionName,
                "https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/download/v" + info.versionName + "/" + asset);
    }

    public static void reject(Context context, AboutUpdates.Labels labels) throws Exception {
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        int id = installer.createSession(new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL));
        var update = new AboutUpdates.Result(Integer.MAX_VALUE, "999.0.0",
                "https://github.com/AbdelrahmanHajjaj/MiqatTV/releases/download/v999.0.0/miqat.apk");
        UpdatePackage.confirm(context, id, update, labels.notification());
        long deadline = SystemClock.elapsedRealtime() + 15_000;
        while (!UpdateConfirmation.hasFailure(context, update)
                && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(50);
        if (installer.getSessionInfo(id) != null) throw new AssertionError("Android retained the invalid installer session");
    }
}
