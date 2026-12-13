package tv.miqat.companion;

import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import tv.miqat.companion.core.PublicReleaseVersion;
import tv.miqat.core.WebOsRelease;

final class LgPublicDownload {
    private LgPublicDownload() {}

    interface Transfer { File download(File directory) throws IOException; }
    interface Use<T> { T apply(LgPackage pkg) throws Exception; }
    record Checked<T>(String installed, T value, boolean disconnected) {}

    static <T> Checked<T> withPublicPackage(File cache, String tag, Callable<String> pairedVersion,
            Transfer transfer, Use<T> use, Use<T> retainOnDisconnect) throws Exception {
        String expected = null;
        String installed = null;
        if (pairedVersion != null) {
            expected = PublicReleaseVersion.INSTANCE.fromTag(tag);
            if (expected == null) throw new IOException("Invalid Miqat release version");
            installed = pairedVersion.call();
            if (!WebOsRelease.INSTANCE.canInstallPackage(installed, expected, true)) return new Checked<>(installed, null, false);
        }
        Path directory = Files.createTempDirectory(cache.toPath(), "lg-public-");
        try {
            File file = transfer.download(directory.toFile());
            try {
                LgPackage pkg = LgPackage.read(file);
                if (expected != null && !expected.equals(pkg.version)) throw new IOException("IPK release version mismatch");
                if (pairedVersion != null) {
                    try {
                        installed = pairedVersion.call();
                    } catch (LgInstall.VersionReadFailed disconnected) {
                        if (retainOnDisconnect == null) throw disconnected;
                        Log.w("MiqatLgSetup", "TV disconnected while confirming the downloaded LG update", disconnected);
                        return new Checked<>(null, retainOnDisconnect.apply(pkg), true);
                    }
                    if (!WebOsRelease.INSTANCE.canInstallPackage(installed, expected, true)) return new Checked<>(installed, null, false);
                }
                return new Checked<>(installed, use.apply(pkg), false);
            } finally {
                Files.deleteIfExists(file.toPath());
            }
        } finally {
            Files.delete(directory);
        }
    }
}
