package tv.miqat.companion.about;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import java.lang.ref.WeakReference;

public final class UpdateVisits implements Application.ActivityLifecycleCallbacks {
    public interface Host {
        boolean showUpdateResult();
    }

    private static WeakReference<Activity> resumed = new WeakReference<>(null);
    private static boolean returning;
    private static AboutUpdates.Result pendingOffer;
    private static int started;

    static boolean visible() {
        return started > 0;
    }

    public static boolean takeFocus(Activity activity) {
        if (resumed.get() != activity || !activity.hasWindowFocus()) return false;
        if (!returning) return pendingOffer != null;
        returning = false;
        UpdateConfirmation.onReturn(activity);
        return true;
    }

    // A dialog can briefly own focus without pausing its host. Keep the result for the next focus event.
    static void offer(AboutUpdates.Result update) {
        pendingOffer = update;
        if (resumed.get() instanceof Host host) host.showUpdateResult();
    }

    static AboutUpdates.Result takeOffer() {
        AboutUpdates.Result result = pendingOffer;
        pendingOffer = null;
        return result;
    }

    @Override public void onActivityStarted(Activity activity) {
        if (started++ == 0) {
            UpdateConfirmation.startVisit();
            AboutUpdates.startVisit();
            pendingOffer = null;
        }
    }

    @Override public void onActivityStopped(Activity activity) {
        started--;
    }

    @Override public void onActivityResumed(Activity activity) {
        if (activity instanceof Host host) {
            UpdateConfirmation.onResume(activity);
            resumed = new WeakReference<>(activity);
            returning = true;
            host.showUpdateResult();
        }
    }

    @Override public void onActivityPaused(Activity activity) {
        if (activity instanceof Host) {
            UpdateConfirmation.onPause(activity);
            if (resumed.get() == activity) resumed.clear();
        }
    }

    @Override public void onActivityCreated(Activity activity, Bundle state) {}
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
    @Override public void onActivityDestroyed(Activity activity) {}
}
