package tv.miqat.installer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Optional project APK and clean catalogue downloads. Setup commands are bundled and never fetched for execution.
 */
final class Setup {
    private Setup() {}

    static final String PACKAGE = "tv.miqat.home";
    static final String FIRMWARE_QUERY =
            "getprop ro.product.device && getprop ro.build.id && getprop ro.build.version.incremental";
    private static final String REPO = "AbdelrahmanHajjaj/MiqatTV";
    private static final String RAW = "https://raw.githubusercontent.com/" + REPO + "/";

    /** One setup command (a line of tools/setup-steps.txt) and its check ("?|" line after it), if any. */
    static final class Step {
        final boolean required;
        final String en, ar, command;
        String check;
        Step(boolean required, String en, String ar, String command) {
            this.required = required;
            this.en = en;
            this.ar = ar;
            this.command = command;
        }
        String label(boolean arabic) { return arabic ? ar : en; }
    }

    /** Bundled commands, mirrored in tools/setup-steps.txt. */
    private static final String FALLBACK_STEPS =
            "1|Miqat is the home screen|ميقات هي الشاشة الرئيسية|am start -W -n tv.miqat.home/.MainActivity && cmd package set-home-activity --user 0 tv.miqat.home/.MainActivity\n?|cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -n 1 | grep -q '^tv.miqat.home/'\n0|Quran Radio level bars and sleep timer|مؤشّر صوت إذاعة القرآن ومؤقّت النوم|pm grant tv.miqat.home android.permission.RECORD_AUDIO && pm grant tv.miqat.home android.permission.WRITE_SECURE_SETTINGS\n?|d=$(dumpsys package tv.miqat.home); echo \"$d\" | grep -q 'RECORD_AUDIO: granted=true' && echo \"$d\" | grep -q 'WRITE_SECURE_SETTINGS: granted=true'\n1|Remote buttons and the call to prayer|أزرار جهاز التحكم والأذان|s=$(settings get secure enabled_accessibility_services); case \"$s\" in *tv.miqat.home/.RemoteKeys*|*tv.miqat.home/tv.miqat.home.RemoteKeys*) ;; ''|null) s=tv.miqat.home/.RemoteKeys ;; *) s=\"$s:tv.miqat.home/.RemoteKeys\" ;; esac; settings put secure enabled_accessibility_services \"$s\" && settings put secure accessibility_enabled 1\n?|settings get secure enabled_accessibility_services | grep -Eq 'tv[.]miqat[.]home/(tv[.]miqat[.]home)?[.]RemoteKeys' && [ \"$(settings get secure accessibility_enabled)\" = 1 ]\n0|Starts by itself after a restart|يعمل وحده بعد إعادة التشغيل|appops set tv.miqat.home APP_AUTO_START allow 2>/dev/null; appops set tv.miqat.home APP_ASSOC_START allow 2>/dev/null; true\n?|o=$(appops get tv.miqat.home APP_AUTO_START 2>&1); case \"$o\" in *allow*) true ;; *) false ;; esac\n0|Wi-Fi name in Settings|اسم الواي فاي في الإعدادات|pm grant tv.miqat.home android.permission.ACCESS_FINE_LOCATION\n?|dumpsys package tv.miqat.home | grep -q 'ACCESS_FINE_LOCATION: granted=true'\n";

    static List<Step> steps(String tag) {
        return parseSteps(FALLBACK_STEPS);
    }

    static List<Step> parseSteps(String text) {
        List<Step> out = new ArrayList<>();
        if (text == null) return out;
        for (String line : text.split("\n")) {
            if (line.startsWith("#") || line.trim().isEmpty()) continue;
            if (line.startsWith("?|")) {
                if (!out.isEmpty()) out.get(out.size() - 1).check = line.substring(2);
                continue;
            }
            // The command may hold "|" itself: it is everything after the third one.
            String[] f = line.split("\\|", 4);
            if (f.length == 4 && !f[3].trim().isEmpty()) out.add(new Step("1".equals(f[0].trim()), f[1], f[2], f[3]));
        }
        return out;
    }

    /** One package the cleanup may offer (a line of tools/clean-catalog.tsv). */
    static final class Bloat {
        final String pkg, kind, note;
        final int kept;
        final boolean suggested;
        Bloat(String pkg, int kept, String kind, String note, boolean suggested) {
            this.pkg = pkg;
            this.kept = kept;
            this.kind = kind;
            this.note = note;
            this.suggested = suggested;
        }
    }

    static final class Catalogue {
        final List<Bloat> apps = new ArrayList<>();
        final Set<String> keepEnabled = new HashSet<>();
        boolean available, matched;
    }

    /** The clean catalogue; empty when GitHub can't be reached. */
    static Catalogue catalogue(String firmware) {
        return parseCatalogue(fetch(RAW + "main/tools/clean-catalog.tsv"), firmware);
    }

    static Catalogue parseCatalogue(String text, String firmware) {
        Catalogue out = new Catalogue();
        if (text == null) return out;
        out.available = true;
        String[] lines = text.split("\\r?\\n");
        Map<String, String> profile = new HashMap<>();
        for (String line : lines) {
            if (!line.startsWith("# profile\t")) continue;
            String[] f = line.split("\t", -1);
            if (f.length != 6 || !firmware.equals(f[1] + "\n" + f[2] + "\n" + f[3])
                    || !Safety.packageName(f[5])) continue;
            out.matched = true;
            if (f[4].equals("keep")) out.keepEnabled.add(f[5]);
            else if (f[4].matches("tracking|ads|demo")) profile.put(f[5], f[4]);
        }
        for (String line : lines) {
            if (line.startsWith("#") || line.trim().isEmpty()) continue;
            String[] f = line.split("\t", 5);
            if (f.length < 4 || out.keepEnabled.contains(f[0])) continue;
            try {
                int count = Integer.parseInt(f[1]);
                int kept = Integer.parseInt(f[2]);
                if (count < 0 || kept < 0) continue;
                String specificKind = count > 0 && kept == 0 ? profile.get(f[0]) : null;
                out.apps.add(new Bloat(f[0], kept, specificKind == null ? f[3] : specificKind,
                        f.length > 4 ? f[4] : "", specificKind != null));
            } catch (NumberFormatException ignored) {
                // A line from a future format; skip it.
            }
        }
        return out;
    }

    /** A small text file from GitHub, or null. */
    private static String fetch(String url) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15_000);
            c.setReadTimeout(20_000);
            try {
                if (c.getResponseCode() != 200) return null;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try (InputStream in = c.getInputStream()) {
                    byte[] buf = new byte[16 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            } finally {
                c.disconnect();
            }
        } catch (IOException e) {
            return null;
        }
    }
}
