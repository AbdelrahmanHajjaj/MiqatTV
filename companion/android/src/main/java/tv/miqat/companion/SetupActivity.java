package tv.miqat.companion;

import android.os.SystemClock;
import android.util.Log;
import tv.miqat.companion.lan.LanClient;
import tv.miqat.companion.core.WirelessCodeHandoff;
import tv.miqat.companion.lan.LanConfig;
import tv.miqat.companion.lan.Pairing;
import tv.miqat.core.CompanionProtocol;
import tv.miqat.installer.PairedAndroidUpdate;
import tv.miqat.installer.PublicRelease;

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
            String expectedGrant = manualUpdateGrant();
            if (expectedGrant != null && !Pairing.equal(expectedGrant, verified.grantFingerprint()))
                throw new LanClient.PairingRejected("Selected TV grant changed during manual update");
            if (selected != null && !Pairing.equal(selected.phone().credential(), verified.credential()))
                throw new LanClient.PairingRejected("Selected TV grant changed");
            selected = confirmed;
            WirelessCodeHandoff handoff = new WirelessCodeHandoff(SystemClock.elapsedRealtime(), new LanConfig(this).pairWindowMillis);
            return () -> {
                Phones.Phone current = LanTv.savedSetupTarget(store, pin, host, "android");
                if (!Pairing.equal(verified.credential(), current.credential())) throw new LanClient.PairingRejected("Selected TV grant changed");
                return handoff.consume(SystemClock.elapsedRealtime(), session != null && session == foregroundSession);
            };
        } catch (java.io.IOException | java.security.GeneralSecurityException | java.net.URISyntaxException
                | org.json.JSONException | IllegalStateException | IllegalArgumentException failure) {
            Log.w(TAG, "Saved TV identity could not be verified for setup", failure);
            if (!checkingManualUpdate() || pairingRejected(failure)) returnToPairing();
            throw failure;
        }
    }

    private static boolean pairingRejected(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause())
            if (cause instanceof LanClient.PairingRejected || cause instanceof java.security.cert.CertificateException
                    || cause instanceof javax.net.ssl.SSLPeerUnverifiedException) return true;
        return false;
    }

    private void returnToPairing() {
        runOnUiThread(() -> {
            setResult(RESULT_REPAIR_PAIRING, new android.content.Intent().putExtra(EXTRA_PAIRED_PIN,
                    getIntent().getStringExtra(EXTRA_PAIRED_PIN)));
            finish();
        });
    }

    private PairRequest.Confirmed selectedTarget(String host) throws java.io.IOException {
        PairRequest.Confirmed confirmed = selected;
        Phones.Phone verified = confirmed == null ? null : confirmed.phone();
        if (verified == null || !host.equals(java.net.URI.create(verified.url).getHost())
                || !verified.pin.equals(getIntent().getStringExtra(EXTRA_PAIRED_PIN)))
            throw new java.io.IOException("No verified pairing for the selected TV");
        return confirmed;
    }

    @Override protected String verifiedPairingPin(String host) throws java.io.IOException {
        return selectedTarget(host).phone().pin;
    }

    @Override protected String verifiedGrantFingerprint(String host) throws java.io.IOException {
        return selectedTarget(host).phone().grantFingerprint();
    }

    @Override protected boolean verifiedLegacyPairing(String host) throws java.io.IOException, org.json.JSONException {
        int peer = selectedTarget(host).version();
        int local = new LanConfig(this).version;
        if (CompanionProtocol.INSTANCE.remoteVersion(local, peer) == CompanionProtocol.NO_VERSION)
            throw new java.io.IOException("Unsupported protocol for manual TV update");
        return peer == CompanionProtocol.LEGACY_VERSION;
    }

    @Override protected PairedAndroidUpdate.Version publicUpdateVersion(PublicRelease.Asset asset) throws Exception {
        return new PairedAndroidUpdate.Version(asset.version(), TvUpdates.androidVersionCode(asset));
    }

    @Override protected String manualUpdateInstruction(boolean stable, String version) throws java.io.IOException, org.json.JSONException {
        return PhoneData.get(this).text(stable ? "tv_manual_update_stable" : "tv_manual_update_apk",
                PhoneAlarms.arabic(this)).replace("{version}", version);
    }

    @Override protected void repairPairedInstallation(String host, tv.miqat.installer.PairedAndroidUpdate.MatchedInstallation match)
            throws Exception {
        WirelessCodeAuthorization authorization = verifyPairedTarget(host);
        try {
            if (!authorization.consume()) throw new java.io.IOException("TV installation repair was interrupted");
            new Phones(this).repairInstallation(selected.phone(), match);
        } catch (LanClient.PairingRejected changed) {
            Log.w(TAG, "Saved pairing changed before installation repair", changed);
            returnToPairing();
            throw changed;
        }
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
