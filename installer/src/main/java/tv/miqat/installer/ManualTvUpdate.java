package tv.miqat.installer;

import android.os.Bundle;
import java.io.IOException;
import tv.miqat.companion.core.AndroidPackageUpdate;

final class ManualTvUpdate {
    private static final int LEGACY_SETUP_API = 2;
    final PairedAndroidUpdate.MissingLegacyComparison previous;
    final String grantFingerprint;
    final PairedAndroidUpdate.Version version;
    final ManualUpdatePackage candidate;
    final String instruction;
    final int port;
    private final PairedAndroidUpdate.Version installed;

    static boolean supportsManualUpdate(org.json.JSONObject info, PairedAndroidUpdate.Version installed) {
        return info != null && info.opt("api") instanceof Integer api && api == LEGACY_SETUP_API
                && installed.name().equals(info.opt("version"));
    }

    ManualTvUpdate(PairedAndroidUpdate.MissingLegacyComparison previous, String grantFingerprint, PairedAndroidUpdate.Version installed,
            ManualUpdatePackage candidate, String instruction, int port)
            throws IOException {
        if (!AndroidPackageUpdate.INSTANCE.available(installed.code(), candidate.version.code()))
            throw new IOException("A newer selected Miqat Android TV package is required");
        if (grantFingerprint == null || !grantFingerprint.matches("[0-9a-f]{64}"))
            throw new IOException("Missing verified grant for manual TV update");
        this.grantFingerprint = grantFingerprint;
        this.previous = previous;
        this.installed = installed;
        this.version = candidate.version;
        this.candidate = candidate;
        this.instruction = instruction;
        this.port = port;
    }

    Bundle save() {
        Bundle state = new Bundle();
        state.putBundle("comparison", previous.save());
        state.putString("grantFingerprint", grantFingerprint);
        state.putString("installedName", installed.name());
        state.putLong("installedCode", installed.code());
        state.putString("name", version.name());
        state.putLong("code", version.code());
        state.putString("digest", candidate.digest);
        state.putString("token", candidate.token);
        state.putBoolean("stable", candidate.stable);
        state.putInt("port", port);
        return state;
    }

    static ManualTvUpdate restore(MainActivity activity, Bundle state, String host, String pin) throws IOException, org.json.JSONException {
        PairedAndroidUpdate.MissingLegacyComparison previous = PairedAndroidUpdate.MissingLegacyComparison.restore(
                state.getBundle("comparison"), host, pin, PairedAndroidUpdate.settings(activity));
        PairedAndroidUpdate.Version installed = new PairedAndroidUpdate.Version(state.getString("installedName"), state.getLong("installedCode"));
        PairedAndroidUpdate.Version version = new PairedAndroidUpdate.Version(state.getString("name"), state.getLong("code"));
        ManualUpdatePackage candidate = ManualUpdatePackage.restore(activity, state.getString("token"),
                state.getString("digest"), version, state.getBoolean("stable"));
        return new ManualTvUpdate(previous, state.getString("grantFingerprint"), installed, candidate,
                activity.manualUpdateInstruction(candidate.stable, version.name()), state.getInt("port"));
    }
}
