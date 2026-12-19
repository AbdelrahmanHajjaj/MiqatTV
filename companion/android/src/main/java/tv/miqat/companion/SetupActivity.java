package tv.miqat.companion;

import android.util.Log;
import android.os.SystemClock;
import tv.miqat.companion.lan.Endpoint;
import tv.miqat.companion.lan.LanClient;
import tv.miqat.companion.lan.LanConfig;
import tv.miqat.companion.lan.Pairing;

/** Host the shared installer with the companion's selected language. */
public final class SetupActivity extends tv.miqat.installer.MainActivity {
    private static final String TAG = "MiqatSetupActivity";
    private volatile int session;
    private int codeSession;
    private long codeDeadline;

    @Override protected String managementText(String key) {
        return PhoneAlarms.text(this, key);
    }

    @Override protected void onStop() {
        session++;
        super.onStop();
    }

    private Phones.Phone selected(Phones store, String host) throws Exception {
        String pin = getIntent().getStringExtra("manage-pin");
        String grant = getIntent().getStringExtra("manage-grant");
        for (Phones.Phone phone : store.read()) {
            if (phone.pin.equals(pin) && !phone.pending && phone.profile.equals("android")
                    && host.equals(java.net.URI.create(phone.url).getHost())
                    && Pairing.equal(grant, Pairing.hash("tv-" + pin + phone.credential()))) return phone;
        }
        throw new LanClient.PairingRejected("Selected TV grant changed");
    }

    @Override protected Grant verifyManagement(String host, boolean submittingCode) {
        int current = session;
        long deadline = codeDeadline;
        codeDeadline = 0;
        try {
            Phones store = new Phones(this);
            Phones.Phone phone = selected(store, host);
            if (submittingCode)
                return codeSession == session && SystemClock.elapsedRealtime() < deadline
                        ? Grant.CURRENT : Grant.UNAVAILABLE;
            LanConfig config = new LanConfig(this);
            boolean debug = (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
            Endpoint endpoint = new Endpoint(phone.url, phone.pin, config.port, debug);
            new LanClient(endpoint, config, phone.certificate).pairedVersion(phone.credential(), phone.profile);
            selected(store, host);
            if (session != current) return Grant.UNAVAILABLE;
            codeSession = current;
            codeDeadline = SystemClock.elapsedRealtime() + config.pairWindowMillis;
            return Grant.CURRENT;
        } catch (Exception failure) {
            Log.w(TAG, "Could not verify the selected TV for app management", PhoneFailure.redact(failure));
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof LanClient.PairingRejected || cause instanceof java.security.cert.CertificateException
                        || cause instanceof javax.net.ssl.SSLPeerUnverifiedException) return Grant.REJECTED;
            }
            return Grant.UNAVAILABLE;
        }
    }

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
