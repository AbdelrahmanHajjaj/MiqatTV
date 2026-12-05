package tv.miqat.home;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.SharedPreferences;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

final class DeviceTestSettings {
    private final Instrumentation test;
    private final String services;
    private final String enabled;

    DeviceTestSettings(Instrumentation test) {
        this.test = test;
        services = shell(test, "settings get secure enabled_accessibility_services");
        enabled = shell(test, "settings get secure accessibility_enabled");
    }

    RemoteKeys connectPrayerService() {
        if (!RemoteKeys.isRunning()) {
            String own = "tv.miqat.home/tv.miqat.home.RemoteKeys";
            put(test, "enabled_accessibility_services", "null".equals(services) || services.isEmpty() ? own : services + ":" + own);
            put(test, "accessibility_enabled", "1");
        }
        long deadline = SystemClock.uptimeMillis() + 7000;
        RemoteKeys[] running = new RemoteKeys[1];
        do {
            test.runOnMainSync(() -> running[0] = (RemoteKeys) UiContractDeviceCheck.field(RemoteKeys.class, "running"));
            if (running[0] != null) return running[0];
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError("Prayer service connects");
    }

    void restoreAccessibility() {
        put(test, "enabled_accessibility_services", services);
        put(test, "accessibility_enabled", enabled);
    }

    static void quietService(SharedPreferences prefs) {
        prefs.edit().putBoolean("adhan", false).putBoolean("announce", false).putBoolean("remind_voice", false)
            .putInt("remind", 0).putBoolean("remote_enabled", false).apply();
    }

    static String shell(Instrumentation test, String command) {
        try (ParcelFileDescriptor.AutoCloseInputStream input = new ParcelFileDescriptor.AutoCloseInputStream(
                test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).executeShellCommand(command));
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] bytes = new byte[1024];
            int count;
            while ((count = input.read(bytes)) != -1) output.write(bytes, 0, count);
            return output.toString("UTF-8").trim();
        } catch (IOException error) { throw new AssertionError(command, error); }
    }

    static void put(Instrumentation test, String key, String value) {
        if (!value.matches("[A-Za-z0-9_./:]*")) throw new AssertionError("Unexpected settings token for " + key);
        shell(test, "settings " + ("null".equals(value) ? "delete secure " + key : "put secure " + key + " " + value));
    }
}
