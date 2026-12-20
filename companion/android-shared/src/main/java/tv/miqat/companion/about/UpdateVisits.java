package tv.miqat.companion.about;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import java.lang.ref.WeakReference;

public final class UpdateVisits implements Application.ActivityLifecycleCallbacks {
    public interface Host {
        boolean showUpdateResult();
    }

    private static WeakReference<Activity> returning = new WeakReference<>(null);
    private static int started;

    static boolean visible() {
        return started > 0;
    }

    public static boolean takeFocus(Activity activity) {
        if (returning.get() != activity || !activity.hasWindowFocus()) return false;
        returning.clear();
        UpdateConfirmation.onReturn(activity);
        return true;
    }

    @Override public void onActivityStarted(Activity activity) {
        if (started++ == 0) UpdateConfirmation.startVisit();
    }

    @Override public void onActivityStopped(Activity activity) {
        started--;
    }

    @Override public void onActivityResumed(Activity activity) {
        if (activity instanceof Host host) {
            UpdateConfirmation.onResume(activity);
            returning = new WeakReference<>(activity);
            host.showUpdateResult();
        }
    }

    @Override public void onActivityPaused(Activity activity) {
        if (activity instanceof Host) {
            UpdateConfirmation.onPause(activity);
            if (returning.get() == activity) returning.clear();
        }
    }

    @Override public void onActivityCreated(Activity activity, Bundle state) {}
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
    @Override public void onActivityDestroyed(Activity activity) {}
}
