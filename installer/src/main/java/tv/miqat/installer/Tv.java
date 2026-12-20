package tv.miqat.installer;

import android.util.Log;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tv.miqat.companion.core.TvServiceScan;
import tv.miqat.companion.core.TvServiceUse;

/**
 * What the installer asks of the TV once connected: Miqat’s setup provider (its cities, apps and buttons, so the
 * installer keeps no copies), and packages for the cleanup and its undo file.
 * Worker thread only.
 */
final class Tv {
    private static final String SETUP = "content://tv.miqat.home.setup/";
    /** What the cleanup turned off, one package a line, kept on the TV so any phone can undo it. */
    static final String CLEANED = "/data/local/tmp/miqat-cleaned.txt";

    private final Adb adb;
    Recovery recovery;

    Tv(Adb adb) {
        this.adb = adb;
    }

    // Miqat

    /** Installed Miqat’s version name ("0.5"), or null if it isn't installed. */
    String miqatVersion() throws IOException, InterruptedException {
        Matcher m = Pattern.compile("versionName=(\\S+)")
                .matcher(adb.shell("dumpsys package " + Setup.PACKAGE + " | grep -m1 versionName").out);
        return m.find() ? m.group(1) : null;
    }

    long miqatVersionCode() throws IOException, InterruptedException {
        Matcher m=Pattern.compile("versionCode=([0-9]+)").matcher(adb.shell("dumpsys package "+Setup.PACKAGE+" | grep -m1 versionCode").out);
        try{return m.find()?Long.parseLong(m.group(1)):-1;}catch(NumberFormatException invalid){return -1;}
    }

    /** A query on Miqat’s setup provider (its JSON), or null when this Miqat has none (0.5 and older). */
    String query(String path) throws IOException, InterruptedException {
        Adb.Result r = adb.shell("content query --uri " + SETUP + path);
        int at = r.out.indexOf("json=");
        return at < 0 ? null : r.out.substring(at + 5).trim();
    }

    JSONObject info() throws IOException, InterruptedException {
        try {
            String s = query("info");
            return s == null ? null : new JSONObject(s);
        } catch (JSONException e) {
            Log.w("MiqatInstaller", "Could not parse the launcher info", e);
            return null;
        }
    }

    JSONArray list(String path) throws IOException, InterruptedException {
        try {
            String s = query(path);
            return s == null ? new JSONArray() : new JSONArray(s);
        } catch (JSONException e) {
            Log.w("MiqatInstaller", "Could not parse a launcher list", e);
            return new JSONArray();
        }
    }

    /**
     * Sets settings given as name, value, name, value…, in one shell: each ADB shell costs about a second on a TCL,
     * while the inserts themselves are quick.
     */
    boolean set(String... nameValue) throws IOException, InterruptedException {
        List<String> inserts = new ArrayList<>();
        for (int i = 0; i + 1 < nameValue.length; i += 2) {
            inserts.add("content insert --uri " + SETUP + "settings --bind name:s:" + nameValue[i]
                    + " --bind value:s:" + quote(nameValue[i + 1]));
        }
        Adb.Result result = adb.shell(String.join(" && ", inserts));
        return result.ok() && !result.out.contains("Error while accessing provider")
                && !result.out.contains("Exception");
    }

    /** An app's icon as PNG bytes, or null. */
    byte[] icon(String pkg) throws IOException, InterruptedException {
        byte[] b = adb.bytes("content read --uri " + SETUP + "icon/" + pkg);
        // A PNG starts 0x89 'P' 'N' 'G'; anything else is an error message.
        return b.length > 8 && (b[0] & 0xff) == 0x89 && b[1] == 'P' ? b : null;
    }

    // Cleanup

    String cleanupFirmware() throws InterruptedException {
        try {
            Adb.Result result = adb.shell(Setup.FIRMWARE_QUERY);
            return result.ok() ? result.out.replace("\r\n", "\n") : "";
        } catch (IOException e) {
            Log.w("MiqatInstaller", "Could not read the TV firmware", e);
            return "";
        }
    }

    Set<String> enabledPackages() throws IOException, InterruptedException {
        Adb.Result result = adb.shell("pm list packages -e --user 0");
        if (!result.ok()) throw new IOException("Could not read enabled TV apps");
        Set<String> out = new HashSet<>();
        for (String line : result.out.split("\n")) {
            line = line.trim();
            if (line.startsWith("package:")) out.add(line.substring(8));
        }
        if (out.isEmpty()) throw new IOException("TV returned no enabled apps");
        return out;
    }

    Set<String> disabledPackages() throws IOException, InterruptedException {
        return packages("-d ");
    }

    private Set<String> packages(String flags) throws IOException, InterruptedException {
        Adb.Result result = adb.shell("pm list packages " + flags + "--user 0");
        if (!result.ok()) throw new IOException("Could not read TV apps");
        Set<String> out = new HashSet<>();
        for (String line : result.out.split("\n")) {
            line = line.trim();
            if (line.isEmpty()) continue;
            if (!line.startsWith("package:") || !Safety.packageName(line.substring(8)) && !line.equals("package:android"))
                throw new IOException("Invalid TV app inventory");
            out.add(line.substring(8));
        }
        return out;
    }

    enum AppState { ON, OFF, UNKNOWN }
    record Inventory(Set<String> installed, Set<String> enabled, Set<String> disabled, Set<String> history) {
        AppState state(String pkg) {
            if (!installed.contains(pkg) || enabled.contains(pkg) == disabled.contains(pkg)) return AppState.UNKNOWN;
            return enabled.contains(pkg) ? AppState.ON : AppState.OFF;
        }
    }

    Inventory inventory() throws IOException, InterruptedException {
        Set<String> installed = packages("");
        if (installed.isEmpty()) throw new IOException("Could not read installed TV apps");
        return new Inventory(installed, enabledPackages(), disabledPackages(), history());
    }

    Set<String> history() throws IOException, InterruptedException {
        // Android 8's head supports a line count only.
        Adb.Result result = adb.shell("[ ! -L " + CLEANED + " ] && { if [ -e " + CLEANED
                + " ]; then [ -f " + CLEANED + " ] && dd if=" + CLEANED + " bs=32769 count=1 2>/dev/null; fi; }");
        if (!result.ok() || result.out.length() > 32768) throw new IOException("Could not read cleanup history");
        Set<String> listed = new LinkedHashSet<>();
        for (String line : result.out.split("\n")) {
            String pkg = line.trim();
            if (Safety.packageName(pkg) && !pkg.startsWith("tv.miqat.")) listed.add(pkg);
        }
        return listed;
    }

    enum Outcome { OFF, ON, PROTECTED, NOT_CHANGED, UNKNOWN }

    /** Turns one package off for the TV's user (not uninstalled) and notes it for undo. */
    Outcome disable(String pkg) throws IOException, InterruptedException, JSONException {
        if (Safety.protectedPackage(pkg)) return Outcome.PROTECTED;
        Set<String> enabled = enabledPackages();
        if (!enabled.contains(pkg)) return Outcome.NOT_CHANGED;
        if (enabled.stream().anyMatch(name -> name.startsWith("com.cvte."))) return Outcome.PROTECTED;
        if (recovery == null) throw new IOException("Create the phone backup first");
        requireHome();
        if (pkg.equals(home().split("/")[0]) || wantedApps().contains(pkg)) return Outcome.PROTECTED;
        if (pkg.equals("com.google.android.tungsten.setupwraith")) {
            Adb.Result wifi = adb.shell("dumpsys wifi");
            if (!wifi.ok() || !wifi.out.contains("cname=") || wifi.out.contains("cname=" + pkg)) return Outcome.PROTECTED;
        }
        Adb.Result details = adb.shell("dumpsys package " + pkg);
        Adb.Result inputs = adb.shell(Safety.TV_INPUT_QUERY + pkg);
        if (!details.ok() || !inputs.ok() || !Safety.checkedNoTvInput(pkg, details.out, inputs.out)) return Outcome.PROTECTED;
        if (serviceUse().protectedApp(pkg)) return Outcome.PROTECTED;
        if (!enabledPackages().contains(pkg)) return Outcome.NOT_CHANGED;
        try { recovery.beforeDisable(pkg); } catch (Exception e) { throw new IOException("Backup failed", e); }
        boolean recorded = history().contains(pkg);
        if (!recorded) rememberDisable(pkg);
        adb.shell("pm disable-user --user 0 " + pkg);
        if (disabledPackages().contains(pkg)) return Outcome.OFF;
        if (enabledPackages().contains(pkg)) {
            if (!recorded) {
                forgetCleaned(pkg);
                try { recovery.afterRestore(pkg); } catch (Exception e) { throw new IOException("Backup failed", e); }
            }
            return Outcome.NOT_CHANGED;
        }
        return Outcome.UNKNOWN;
    }

    Set<String> wantedApps() throws IOException, InterruptedException, JSONException {
        Set<String> protectedApps = new HashSet<>();
        JSONArray apps = requiredCleanupList("apps"), keys = requiredCleanupList("keys");
        for (int i = 0; i < apps.length(); i++) {
            JSONObject app = apps.getJSONObject(i);
            if (app.optInt("fav", -1) >= 0) protectedApps.add(app.getString("p"));
        }
        for (int i = 0; i < keys.length(); i++) protectedApps.add(keys.getJSONObject(i).getString("p"));
        return protectedApps;
    }

    private JSONArray requiredCleanupList(String path) throws IOException, InterruptedException, JSONException {
        Adb.Result result = adb.shell("content query --uri " + SETUP + path);
        int marker = result.out.indexOf("json=");
        if (!result.ok() || marker < 0) throw new IOException("Could not verify apps in use");
        return new JSONArray(result.out.substring(marker + 5).trim());
    }

    TvServiceUse serviceUse() throws IOException, InterruptedException {
        Adb.Result result = adb.shell("settings get secure screensaver_components && settings get secure screensaver_default_component"
                + " && { dumpsys activity -a services && echo MIQAT_SERVICES_COMPLETE; }"
                + " | grep -Ei '^ACTIVITY MANAGER SERVICES|^[[:space:]]*binding[[:space:]]*=|DUMP TIMEOUT|DUMP FAILED|failed to .*dumping service|^MIQAT_SERVICES_COMPLETE$'");
        TvServiceUse use = result.ok() ? TvServiceScan.INSTANCE.parse(result.out) : null;
        if (use == null) throw new IOException("Could not verify TV service connections");
        return use;
    }

    private void rememberDisable(String pkg) throws IOException, InterruptedException {
        if (!adb.shell("[ ! -L " + CLEANED + " ] && { [ ! -e " + CLEANED + " ] || [ -f " + CLEANED
                + " ]; } && printf '%s\\n' " + quote(pkg) + " >> " + CLEANED).ok() || !history().contains(pkg))
            throw new IOException("Could not record cleanup recovery");
    }

    Outcome restoreCleaned(String pkg) throws IOException, InterruptedException {
        if (!Safety.packageName(pkg) || !history().contains(pkg)) return Outcome.NOT_CHANGED;
        if (!disabledPackages().contains(pkg)) return Outcome.NOT_CHANGED;
        if (!enable(pkg)) return Outcome.UNKNOWN;
        forgetCleaned(pkg);
        if (recovery != null) {
            try { recovery.afterRestore(pkg); } catch (Exception e) { throw new IOException("Backup failed", e); }
        }
        return Outcome.ON;
    }

    private void forgetCleaned(String pkg) throws IOException, InterruptedException {
        String filter = "grep -vxF -e " + quote(pkg) + " " + CLEANED + " > \"$tmp\"; rc=$?; [ \"$rc\" -le 1 ]";
        if (!adb.shell("[ ! -L " + CLEANED + " ] && tmp=$(mktemp " + CLEANED + ".XXXXXX) && { { "
                + filter + "; } && mv \"$tmp\" " + CLEANED + " || { rm -f \"$tmp\"; false; }; }").ok()
                || history().contains(pkg)) throw new IOException("Could not confirm cleanup history");
    }

    boolean enable(String pkg) throws IOException, InterruptedException {
        if (!Safety.packageName(pkg)) throw new IOException("Invalid package");
        return adb.shell("pm enable --user 0 " + pkg).ok() && enabledPackages().contains(pkg);
    }

    String home() throws IOException, InterruptedException {
        String output = adb.shell("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME").out.trim();
        String[] lines = output.split("\n");
        return lines.length == 0 ? "" : lines[lines.length - 1].trim();
    }

    void startHome(String component) throws IOException, InterruptedException {
        if (!Safety.home(component)) throw new IOException("No safe Home component");
        Adb.Result r = adb.shell("am start -W -a android.intent.action.MAIN -c android.intent.category.HOME -n " + quote(component));
        if (!r.ok() || !r.out.contains("Status: ok") || r.out.contains("Error:")) throw new IOException("Home did not start");
    }

    void requireHome() throws IOException, InterruptedException {
        String component = "tv.miqat.home/.MainActivity";
        if (!Safety.sameHome(component, home())) throw new IOException("Miqat is not the selected Home");
        startHome(component);
        String focus = adb.shell("dumpsys activity activities").out;
        boolean visible = false;
        for (String line : focus.split("\n"))
            if ((line.contains("mResumedActivity") || line.contains("mFocusedApp") || line.contains("topResumedActivity"))
                && line.contains("tv.miqat.home/")) visible = true;
        if (!visible) throw new IOException("Miqat is not visibly in front; cleanup stopped");
    }

    void restoreRemote() throws IOException, InterruptedException {
        Adb.Result r = adb.shell("content call --uri content://tv.miqat.home.setup --method restore_remote");
        if (!r.ok() || !r.out.contains("restored=true")) throw new IOException("Remote mappings could not be restored; keep the backup");
    }


    static String quote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }
}
