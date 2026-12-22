package tv.miqat.companion;

import android.app.Application;
import android.util.Log;
import java.io.IOException;
import org.json.JSONException;
import tv.miqat.companion.about.UpdateJob;

public final class PhoneApplication extends Application implements UpdateJob.Preferences, UpdateJob.AutomaticNotifications {
    @Override public void onCreate() {
        super.onCreate();
        LgGuidePackage.clearAbandoned(getCacheDir());
        registerActivityLifecycleCallbacks(new tv.miqat.companion.about.UpdateVisits());
    }

    @Override public boolean waitForIdlePhone() { return true; }

    @Override public boolean updatePlaybackActive() {
        return PhonePlayback.playing() || PhoneRadio.requested();
    }

    @Override public String updateChannelName() {
        return PhoneAlarms.text(this, "aboutCheckUpdates");
    }

    @Override public String updateStatus(String version, boolean installed) {
        return PhoneAlarms.text(this, installed ? "phone_updated" : "phone_updating")
                .replace("%s", "\u2066" + version + "\u2069");
    }

    @Override public boolean automaticUpdatesEnabled() {
        try {
            return PhoneStore.read(this).value("about.auto-updates").equals("true");
        } catch (IOException | JSONException | IllegalArgumentException unavailable) {
            Log.w("MiqatUpdate", "Could not read automatic update setting", unavailable);
            return false;
        }
    }
}
