package tv.miqat.home;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Bundle;
import android.os.SystemClock;
import java.nio.file.Paths;
import java.util.function.BooleanSupplier;
import tv.miqat.companion.about.UpdateApprovalCheck;
import tv.miqat.companion.about.UpdateConfirmation;

final class UpdateVisitDeviceCheck {
    static void run(Instrumentation test) {
        Bundle result = new Bundle();
        int code = Activity.RESULT_CANCELED;
        MainActivity home = (MainActivity) test.startActivitySync(new Intent(test.getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AboutActivity[] about = new AboutActivity[1];
        try {
            waitFor(home::hasWindowFocus, "TV Home focus");
            cover(test, home);
            UpdateApprovalCheck.run(test, home, Paths.get(home.getApplicationInfo().sourceDir), AboutActivity.updateLabels(home.t), () -> {
                back(test);
                waitFor(() -> activeText(test, home.t.aboutNewUpdate()), "pending approval on resumed Home");
                back(test);
                waitFor(home::hasWindowFocus, "Home after dismissing approval");
                about[0] = openAbout(test, home);
                back(test);
                waitFor(home::hasWindowFocus, "Home after leaving About with approval pending");
                about[0] = openAbout(test, home);
                test.runOnMainSync(() -> about[0].root.findViewWithTag("about.check-updates").performClick());
                return null;
            });
            waitFor(about[0]::hasWindowFocus, "About after cancelling the Android installer");
            cover(test, about[0]);
            test.runOnMainSync(() -> new UpdateConfirmation().onReceive(about[0], new Intent()
                    .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_INVALID)));
            back(test);
            waitFor(() -> activeText(test, home.t.aboutUpdateFailed()) || activeText(test, home.t.aboutInstallUpdateFailed()),
                    "failed update on resumed About");
            back(test);
            waitFor(about[0]::hasWindowFocus, "About after dismissing failure");
            back(test);
            waitFor(home::hasWindowFocus, "Home after dismissing failure and leaving About");
            result.putString("stream", "TV update visits passed on Home and About.\n");
            code = Activity.RESULT_OK;
        } catch (Exception | AssertionError failure) {
            result.putString("stream", android.util.Log.getStackTraceString(failure));
        } finally {
            test.runOnMainSync(() -> {
                if (about[0] != null) about[0].finish();
                home.finish();
            });
        }
        test.finish(code, result);
    }

    private static AboutActivity openAbout(Instrumentation test, MainActivity home) {
        Instrumentation.ActivityMonitor monitor = test.addMonitor(AboutActivity.class.getName(), null, false);
        try {
            test.runOnMainSync(() -> home.startActivity(new Intent(home, AboutActivity.class)));
            AboutActivity activity = (AboutActivity) test.waitForMonitorWithTimeout(monitor, 5000);
            if (activity == null) throw new AssertionError("About did not open");
            waitFor(activity::hasWindowFocus, "About without a duplicate approval");
            return activity;
        } finally {
            test.removeMonitor(monitor);
        }
    }

    private static void cover(Instrumentation test, Activity activity) {
        test.runOnMainSync(() -> activity.startActivity(new Intent().setClassName(test.getContext(), "android.app.Activity")));
        waitFor(() -> {
            var root = test.getUiAutomation().getRootInActiveWindow();
            return root != null && test.getContext().getPackageName().contentEquals(root.getPackageName());
        }, "translucent test activity");
        test.runOnMainSync(() -> {
            CompanionApplication app = (CompanionApplication) activity.getApplication();
            if (app.activity() != null || !app.foreground) throw new AssertionError("Miqat must be paused while still started");
        });
    }

    private static void back(Instrumentation test) {
        DeviceTestSettings.shell(test, "input keyevent KEYCODE_BACK");
        test.waitForIdleSync();
    }

    private static boolean activeText(Instrumentation test, String text) {
        var root = test.getUiAutomation().getRootInActiveWindow();
        return root != null && !root.findAccessibilityNodeInfosByText(text).isEmpty();
    }

    private static void waitFor(BooleanSupplier condition, String description) {
        long until = SystemClock.elapsedRealtime() + 10000;
        while (!condition.getAsBoolean()) {
            if (SystemClock.elapsedRealtime() >= until) throw new AssertionError("Timed out waiting for " + description);
            SystemClock.sleep(50);
        }
    }
}
