package tv.miqat.installer;

import android.content.Context;

import java.io.File;
import java.nio.file.Files;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** Uses a disposable TV AVD with the optional and input fixtures installed. */
public final class AndroidTVCleanupCheck {
    private static final String OPTIONAL = "org.miqat.fixture.optional";
    private static final String INPUT = "org.miqat.fixture.input";

    private AndroidTVCleanupCheck() {}

    public static void run(Context context) throws Exception {
        File backup = Files.createTempDirectory(context.getCacheDir().toPath(), "tv-cleanup-").toFile();
        Adb adb = new Adb(context);
        adb.setTimeout(15, TimeUnit.SECONDS);
        try {
            check(adb.connect("127.0.0.1", 15555), "Connect the TV emulator using the phone's ADB reverse bridge");
            check(adb.shell("getprop ro.kernel.qemu").out.equals("1")
                && adb.shell("getprop ro.build.version.sdk").out.equals("26")
                && adb.shell("pm list features").out.contains("feature:android.software.leanback"),
                "Expected the Android 8 TV emulator");
            Tv tv = new Tv(adb);
            Tv.Inventory original = tv.inventory();
            check(original.state(OPTIONAL) == Tv.AppState.ON && original.state(INPUT) == Tv.AppState.ON
                && original.history().isEmpty(), "Start with a fresh TV emulator and both fixtures enabled");
            Setup.Catalogue catalogue = CleanupUi.catalogue(context, tv.cleanupFirmware());
            check(catalogue.available && !catalogue.matched && catalogue.apps.stream().noneMatch(app -> app.suggested),
                "The bundled catalogue must offer no exact recommendations on the generic TV image");
            tv.recovery = new Recovery(adb, backup, "emulator-tv", tv);
            tv.recovery.beginCleanup();
            try {
                check(tv.disable(INPUT) == Tv.Outcome.PROTECTED, "A registered TV input must stay on");
                check(tv.disable(OPTIONAL) == Tv.Outcome.OFF, "Confirm the optional app was disabled");
            } finally {
                tv.recovery.endCleanup();
            }
            Tv.Inventory cleaned = tv.inventory();
            check(cleaned.state(OPTIONAL) == Tv.AppState.OFF && cleaned.history().equals(Set.of(OPTIONAL))
                && cleaned.state(INPUT) == Tv.AppState.ON, "Refresh must distinguish cleanup from the protected app");
            tv.recovery = new Recovery(adb, backup, "emulator-tv", tv);
            check(tv.recovery.lastCleanup().equals(Set.of(OPTIONAL)), "Latest cleanup must survive reopening");
            check(tv.restoreCleaned(OPTIONAL) == Tv.Outcome.ON, "Confirm the selected app was restored");
            check(tv.inventory().history().isEmpty() && tv.recovery.lastCleanup().isEmpty(), "Clear completed recovery");
        } finally {
            adb.disconnect();
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
