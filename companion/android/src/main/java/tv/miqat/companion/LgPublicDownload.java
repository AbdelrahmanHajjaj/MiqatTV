package tv.miqat.companion;

import android.os.SystemClock;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import tv.miqat.companion.core.PublicReleaseVersion;
import tv.miqat.core.WebOsRelease;
import tv.miqat.installer.PublicRelease;

final class LgPublicDownload {
    private LgPublicDownload() {}

    interface Transfer { File download(File directory) throws IOException; }
    record Checked(String installed, LgGuidePackage value, boolean disconnected) {}

    static String verifyPeer(MainActivity activity, String pin, String host, String grant) throws Exception {
        try {
            return LanTv.verifySetupTarget(activity, activity.phones, pin, host, "lg", grant);
        } catch (IOException failure) {
            if (!Thread.currentThread().isInterrupted() && !LanTv.isPairingRejected(failure) && LgInstall.connectionLost(failure))
                throw new LgInstall.VersionReadFailed(failure);
            throw failure;
        }
    }

    static Checked stage(File cache, String tag, Callable<String> pairedVersion, Transfer transfer) throws Exception {
        String expected = null;
        String installed = null;
        if (pairedVersion != null) {
            expected = PublicReleaseVersion.INSTANCE.fromTag(tag);
            if (expected == null) throw new IOException("Invalid Miqat release version");
            installed = pairedVersion.call();
            if (!WebOsRelease.INSTANCE.canInstallPackage(installed, expected, true)) return new Checked(installed, null, false);
        }
        Path storage = Files.createDirectories(LgGuidePackage.directory(cache));
        Path directory = Files.createTempDirectory(storage, "lg-public-");
        try {
            File file = transfer.download(directory.toFile());
            try {
                LgPackage pkg = LgPackage.read(file);
                if (expected != null && !expected.equals(pkg.version)) throw new IOException("IPK release version mismatch");
                String digest = PublicRelease.fileDigest(file.toPath());
                long verifiedAt = SystemClock.elapsedRealtime();
                boolean disconnected = false;
                if (pairedVersion != null) {
                    try {
                        installed = pairedVersion.call();
                    } catch (LgInstall.VersionReadFailed lost) {
                        Log.w("MiqatLgSetup", "TV disconnected while confirming the downloaded LG update", lost);
                        disconnected = true;
                        installed = null;
                    }
                    if (!disconnected && !WebOsRelease.INSTANCE.canInstallPackage(installed, expected, true)) return new Checked(installed, null, false);
                }
                return new Checked(installed, LgGuidePackage.retain(pkg, storage, digest, verifiedAt), disconnected);
            } finally {
                Files.deleteIfExists(file.toPath());
            }
        } finally {
            Files.delete(directory);
        }
    }
}
