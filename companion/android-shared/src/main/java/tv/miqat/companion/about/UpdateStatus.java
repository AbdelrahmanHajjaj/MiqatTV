package tv.miqat.companion.about;

import android.content.Context;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;

/** What this device's own update is doing, for a paired phone to follow. */
public final class UpdateStatus {
    public enum State { IDLE, CHECKING, WAITING, DOWNLOADING, VERIFYING, INSTALLING, APPROVAL, CURRENT, CANCELLED, FAILED }

    private record Step(State state, int percent) {}

    private static volatile Step step = new Step(State.IDLE, -1);

    private UpdateStatus() {}

    public static void set(State state) {
        step = new Step(state, -1);
    }

    static void progress(int percent) {
        step = percent == UpdatePackage.VERIFYING ? new Step(State.VERIFYING, -1) : new Step(State.DOWNLOADING, percent);
    }

    /** An update nobody asked for must not leave a result behind. */
    static void ended(State result) {
        if (step.state != State.IDLE) set(result);
    }

    /** Downloading, installing or waiting for an answer, whichever screen is showing. */
    public static boolean running() {
        return switch (step.state) {
            case CHECKING, WAITING, DOWNLOADING, VERIFYING, INSTALLING, APPROVAL -> true;
            case IDLE, CURRENT, CANCELLED, FAILED -> false;
        };
    }

    static void closed() {
        if (step.state == State.CHECKING) set(State.CANCELLED);
    }

    public static JSONObject json(Context context) throws JSONException {
        Step now = step;
        return new JSONObject().put("installed", AboutUpdates.code(AboutMiqat.packageInfo(context)))
                .put("state", now.state.name().toLowerCase(Locale.ROOT)).put("percent", now.percent);
    }
}
