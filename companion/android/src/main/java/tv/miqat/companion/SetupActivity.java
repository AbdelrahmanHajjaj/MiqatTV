package tv.miqat.companion;

import android.os.SystemClock;
import android.util.Log;
import tv.miqat.companion.lan.LanClient;
import tv.miqat.companion.core.WirelessCodeHandoff;
import tv.miqat.companion.lan.LanConfig;
import tv.miqat.companion.lan.Pairing;

/** Host the shared installer with the companion's selected language. */
public final class SetupActivity extends tv.miqat.installer.MainActivity {
    private static final String TAG = "MiqatSetupActivity";
    static final int REQUEST_SETUP = 72;
    static final int RESULT_REPAIR_PAIRING = RESULT_FIRST_USER;

    private volatile Object foregroundSession = new Object();
    private volatile PairRequest.Confirmed selected;

    @Override protected void onStart() {
        super.onStart();
        if (foregroundSession == null) foregroundSession = new Object();
    }

    @Override protected void onStop() {
        foregroundSession = null;
        super.onStop();
    }

    @Override protected WirelessCodeAuthorization verifyPairedTarget(String host) throws Exception {
        Object session = foregroundSession;
        try {
            Phones store = new Phones(this);
            String pin = getIntent().getStringExtra(EXTRA_PAIRED_PIN);
            PairRequest.Confirmed confirmed = LanTv.verifySetupTarget(this, store, pin, host, "android");
            Phones.Phone verified = confirmed.phone();
            if (selected != null && !Pairing.equal(selected.phone().credential(), verified.credential()))
                throw new LanClient.PairingRejected("Selected TV grant changed");
            selected = confirmed;
            WirelessCodeHandoff handoff = new WirelessCodeHandoff(SystemClock.elapsedRealtime(), new LanConfig(this).pairWindowMillis);
            return () -> {
                try {
                    Phones.Phone current = LanTv.savedSetupTarget(store, pin, host, "android");
                    if (!Pairing.equal(verified.credential(), current.credential()))
                        throw new LanClient.PairingRejected("Selected TV grant changed");
                } catch (LanClient.PairingRejected rejected) {
                    Log.w(TAG, "Saved TV pairing changed before code submission", rejected);
                    returnToPairing();
                    return false;
                }
                return handoff.consume(SystemClock.elapsedRealtime(), session != null && session == foregroundSession);
            };
        } catch (java.io.IOException | java.security.GeneralSecurityException | java.net.URISyntaxException
                | org.json.JSONException | IllegalStateException | IllegalArgumentException failure) {
            Log.w(TAG, "Saved TV identity could not be verified for setup", failure);
            if (LanTv.isPairingRejected(failure)) {
                returnToPairing();
                throw failure;
            }
            String key = LanTv.protocolUpdateMessage(failure, "disconnected");
            throw new VerificationUnavailable(PhoneData.get(this).text(key, PhoneAlarms.arabic(this)), failure);
        }
    }

    private void returnToPairing() {
        runOnUiThread(() -> {
            setResult(RESULT_REPAIR_PAIRING, new android.content.Intent().putExtra(EXTRA_PAIRED_PIN,
                    getIntent().getStringExtra(EXTRA_PAIRED_PIN)));
            finish();
        });
    }

    @Override protected String pairedConnectInstruction() throws Exception {
        return PhoneData.get(this).text("tv_adb_reopen_miqat", PhoneAlarms.arabic(this));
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
