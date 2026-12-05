package tv.miqat.home;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import java.util.Objects;

/** CleanYourTV's opt-in force-stop recovery pattern. Copyright (c) 2026 Gathin, MIT. */
final class ServiceRepair {
    private static boolean rebinding;

    static void connected(Context c) { Prefs.of(c).edit().putBoolean("service_was_connected", true).apply(); }
    static void disconnected(Context c) { Prefs.of(c).edit().remove("service_was_connected").apply(); }

    private static boolean eligible(Context c) {
        return Prefs.of(c).getBoolean("repair_service", false)
                && Prefs.of(c).getBoolean("service_was_connected", false)
                && c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED;
    }

    /** Called on the main thread when Home resumes. */
    static void restore(Context c) {
        if (rebinding || RemoteKeys.isRunning() || !eligible(c)) return;
        try {
            ContentResolver resolver = c.getContentResolver();
            String list = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            int enabled = Settings.Secure.getInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, -1);
            ComponentName ours = new ComponentName(c, RemoteKeys.class);
            AccessibilityRecovery plan = AccessibilityRecovery.plan(list, ours.flattenToShortString(), ours.flattenToString(), enabled);
            if (plan == null) return;
            if (!Objects.equals(list, Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES))) return;
            if (!plan.rebind) {
                enable(resolver, plan.withService);
                return;
            }
            // Some Hisense firmware leaves the entry listed after a crash in standby.
            // Android needs to observe its removal before it will bind the service again.
            if (!Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, plan.withoutService)) return;
            Context application = c.getApplicationContext();
            rebinding = true;
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                try {
                    if (eligible(application) && !RemoteKeys.isRunning()
                            && plan.withoutService.equals(Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES))) {
                        enable(resolver, plan.withService);
                    }
                } catch (RuntimeException failure) {
                    Log.w("MiqatServiceRepair", "Accessibility service could not be re-enabled", failure);
                } finally {
                    rebinding = false;
                }
            }, 1000);
        } catch (RuntimeException failure) { Log.w("MiqatServiceRepair", "Accessibility service repair could not start", failure); }
    }

    private static void enable(ContentResolver resolver, String list) {
        if (Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list)) {
            Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
        }
    }
}
