package tv.miqat.companion;

import android.app.Application;
import android.util.Log;
import java.io.IOException;
import org.json.JSONException;
import tv.miqat.companion.about.UpdateJob;

public final class PhoneApplication extends Application implements UpdateJob.Preferences {
    @Override public void onCreate() {
        super.onCreate();
        LgGuidePackage.clearAbandoned(getCacheDir());
        registerActivityLifecycleCallbacks(new tv.miqat.companion.about.UpdateVisits());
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
