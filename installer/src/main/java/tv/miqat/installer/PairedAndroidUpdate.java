package tv.miqat.installer;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import java.io.File;
import java.io.IOException;

public final class PairedAndroidUpdate {
    private PairedAndroidUpdate() {}

    public record Version(String name, long code) {}

    static void remember(Context context, String host, int port, Adb adb) throws IOException, InterruptedException {
        if (host == null || port <= 0) return;
        String serial = serial(adb);
        settings(context).edit().putInt("port-" + host, port).putString("serial-" + host, serial).apply();
    }

    static int rememberedPort(Context context, String host) {
        return settings(context).getInt("port-" + host, 0);
    }

    static void verifyRemembered(Context context, String host, Adb adb) throws IOException, InterruptedException {
        String expected = settings(context).getString("serial-" + host, "");
        if (!expected.isEmpty() && !expected.equals(serial(adb))) throw new IOException("TV debugging identity changed");
    }

    @SuppressWarnings("deprecation")
    public static Version archiveVersion(Context context, File file) throws IOException {
        return archiveVersion(context.getPackageManager().getPackageArchiveInfo(file.getPath(), 0));
    }

    @SuppressWarnings("deprecation")
    static Version archiveVersion(PackageInfo archive) throws IOException {
        long code = archive == null ? -1 : android.os.Build.VERSION.SDK_INT >= 28
                ? archive.getLongVersionCode() : archive.versionCode;
        if (archive == null || !Setup.PACKAGE.equals(archive.packageName)
                || archive.versionName == null || archive.versionName.isEmpty() || code <= 0)
            throw new IOException("Invalid Miqat Android TV package");
        return new Version(archive.versionName, code);
    }

    private static String serial(Adb adb) throws IOException, InterruptedException {
        String value = adb.shell("getprop ro.serialno").out;
        return value.matches("[A-Za-z0-9_-]{4,80}") && !value.equalsIgnoreCase("unknown") ? value : "";
    }

    private static SharedPreferences settings(Context context) {
        return context.getSharedPreferences("android-tv-installation", Context.MODE_PRIVATE);
    }

}
