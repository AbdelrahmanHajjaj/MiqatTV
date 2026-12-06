package tv.miqat.companion;

import android.util.Log;

/** Host the shared installer with the companion's selected language. */
public final class SetupActivity extends tv.miqat.installer.MainActivity {
    private static final String TAG = "MiqatSetupActivity";
    @Override protected tv.miqat.installer.InstallerPalette createPalette() {
        try {
            PhoneStore preferences = PhoneStore.read(this);
            org.json.JSONObject colors = preferences.colors();
            String accentTextRole = preferences.value("appearance.theme").equals("custom") ? "gold-400" : "gold-200";
            return new tv.miqat.installer.InstallerPalette(
                    color(colors, "lapis-900"), color(colors, "lapis-800"), color(colors, "lapis-700"),
                    color(colors, "gold-400"), color(colors, accentTextRole),
                    color(colors, "plaster-100"), color(colors, "mist-400"));
        } catch (Exception invalidPreferences) {
            Log.w(TAG, "Palette preferences invalid", invalidPreferences);
            return super.createPalette();
        }
    }

    private static int color(org.json.JSONObject colors, String key) throws org.json.JSONException {
        return android.graphics.Color.parseColor(colors.getString(key));
    }

    @Override public boolean motionEnabled(){try{return super.motionEnabled()&&!PhoneStore.read(this).value("display.reduce-motion").equals("true");}catch(Exception unavailable){Log.w(TAG,"Motion preference unavailable",unavailable);return false;}}
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(MainActivity.localized(base));
    }
}
