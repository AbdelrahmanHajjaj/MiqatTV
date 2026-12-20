package tv.miqat.installer;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.TextView;

import java.io.File;
import java.nio.file.Files;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import tv.miqat.companion.SetupActivity;
import tv.miqat.companion.core.TvServiceUse;

/** Uses a disposable TV AVD with the optional and input fixtures installed. */
public final class AndroidTVCleanupCheck {
    private static final String OPTIONAL = "org.miqat.fixture.optional";
    private static final String INPUT = "org.miqat.fixture.input";

    private AndroidTVCleanupCheck() {}

    public static void run(Instrumentation test) throws Exception {
        Context context = test.getTargetContext();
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
            reviewManualChoices(test, tv, catalogue);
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

    private static void reviewManualChoices(Instrumentation test, Tv tv, Setup.Catalogue catalogue) throws Exception {
        Tv.Inventory inventory = tv.inventory();
        Set<String> protectedApps = tv.wantedApps();
        TvServiceUse services = tv.serviceUse();
        Setup.Bloat sample = catalogue.apps.stream()
            .filter(app -> app.guidance != null && inventory.state(app.pkg) == Tv.AppState.ON
                && !protectedApps.contains(app.pkg) && !services.protectedApp(app.pkg))
            .findFirst().orElseThrow(() -> new AssertionError("Expected an enabled app with reviewed guidance"));
        Intent intent = new Intent(test.getTargetContext(), SetupActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        MainActivity activity = (MainActivity) test.startActivitySync(intent);
        try {
            test.runOnMainSync(() -> activity.openCleanup(tv, false, activity::finish));
            String title = activity.getString(R.string.cleanup_other);
            long deadline = SystemClock.elapsedRealtime() + 20000;
            boolean[] reviewed = {false};
            while (!reviewed[0] && SystemClock.elapsedRealtime() < deadline) {
                test.runOnMainSync(() -> {
                    View group = activity.getWindow().getDecorView();
                    TextView disclosure = visibleText(group, title);
                    if (disclosure == null) return;
                    disclosure.performClick();
                    TextView guidance = visibleText(group, sample.guidance.text(Ui.arabic(activity)));
                    check(guidance != null, "Reviewed purpose and impact should be visible before selection");
                    check(visibleText(group, activity.getString(R.string.cleanup_impact_optional)) != null,
                        "Manual apps without an explanation should say their effects are unverified");
                    ViewGroup row = (ViewGroup) guidance.getParent();
                    CheckBox choice = (CheckBox) row.getChildAt(0);
                    check(!choice.isChecked(), "Unknown firmware must leave the reviewed app unselected");
                    choice.performClick();
                    check(choice.isChecked(), "The household can still select the app manually");
                    reviewed[0] = true;
                });
                if (!reviewed[0]) SystemClock.sleep(150);
            }
            check(reviewed[0], "Manual cleanup review did not load");
            check(tv.inventory().state(sample.pkg) == Tv.AppState.ON, "Selection must wait for explicit confirmation");
        } finally {
            test.runOnMainSync(activity::finish);
        }
    }

    private static TextView visibleText(View view, String label) {
        if (!view.isShown()) return null;
        if (view instanceof TextView text && label.contentEquals(text.getText())) return text;
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            TextView match = visibleText(group.getChildAt(i), label);
            if (match != null) return match;
        }
        return null;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
