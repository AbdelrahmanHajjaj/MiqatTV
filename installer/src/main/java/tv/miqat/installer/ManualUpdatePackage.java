package tv.miqat.installer;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.UUID;

final class ManualUpdatePackage {
    private static final String CAPABILITY = "tv.miqat.home.setup.matchesPairing";
    private static final int BUFFER_SIZE = 64 * 1024;
    final PairedAndroidUpdate.Version version;
    final String digest;
    final String token;
    final boolean stable;
    private final Path file;

    static final class Unsupported extends IOException {
        private static final long serialVersionUID = 1L;

        Unsupported() {
            super("The selected Miqat build cannot confirm this TV installation");
        }
    }

    private ManualUpdatePackage(Path directory, String token, String digest, PairedAndroidUpdate.Version version, boolean stable) {
        this.token = token;
        this.file = directory.resolve("selected-" + token + ".apk");
        this.digest = digest;
        this.version = version;
        this.stable = stable;
    }

    private static Path directory(Activity activity) {
        return activity.getCacheDir().toPath().resolve("manual-tv-update").resolve(Integer.toString(activity.getTaskId()));
    }

    static synchronized ManualUpdatePackage freeze(Activity activity, File local, PublicRelease.Asset release,
            PairedAndroidUpdate.Version expected) throws IOException {
        if ((local == null) == (release == null)) throw new IOException("Select one Miqat update package");
        Path directory = Files.createDirectories(directory(activity));
        try (var partials = Files.newDirectoryStream(directory, "miqat-download-*.part")) {
            for (Path partial : partials) Files.deleteIfExists(partial);
        }
        Path candidate = directory.resolve(release == null ? "local.apk" : release.name);
        try {
            if (release == null) Files.copy(local.toPath(), candidate, StandardCopyOption.REPLACE_EXISTING);
            else release.download(directory.toFile(), (done, total) -> {});
            verifyArchive(activity, candidate, expected);
            String digest = digest(candidate);
            ManualUpdatePackage selected = new ManualUpdatePackage(directory, UUID.randomUUID().toString(), digest,
                    expected, release != null && !release.staging);
            Files.move(candidate, selected.file, StandardCopyOption.ATOMIC_MOVE);
            try (var prior = Files.newDirectoryStream(directory, "selected-*.apk")) {
                for (Path path : prior) if (!path.equals(selected.file)) Files.deleteIfExists(path);
            }
            return selected;
        } finally {
            Files.deleteIfExists(candidate);
        }
    }

    static synchronized ManualUpdatePackage restore(Activity activity, String token, String digest, PairedAndroidUpdate.Version version,
            boolean stable) throws IOException {
        if (token == null || !token.matches("[0-9a-f-]{36}")) throw new IOException("Invalid saved update selection");
        ManualUpdatePackage selected = new ManualUpdatePackage(directory(activity), token, digest, version, stable);
        if (!digest(selected.file).equals(digest)) throw new IOException("The saved TV update package changed");
        verifyArchive(activity, selected.file, version);
        return selected;
    }

    @SuppressWarnings("deprecation")
    private static void verifyArchive(Context context, Path path, PairedAndroidUpdate.Version expected) throws IOException {
        requireSupport(context.getPackageManager().getPackageArchiveInfo(path.toString(), PackageManager.GET_META_DATA), expected);
    }

    static void requireSupport(PackageInfo archive, PairedAndroidUpdate.Version expected) throws IOException {
        if (!PairedAndroidUpdate.archiveVersion(archive).equals(expected))
            throw new IOException("Miqat package disagrees with the selected update");
        if (archive.applicationInfo == null || archive.applicationInfo.metaData == null
                || !archive.applicationInfo.metaData.getBoolean(CAPABILITY))
            throw new Unsupported();
    }

    private static String digest(Path path) throws IOException {
        MessageDigest digest = PublicRelease.sha256();
        try (InputStream input = Files.newInputStream(path)) {
            byte[] buffer = new byte[BUFFER_SIZE];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        return PublicRelease.hex(digest.digest());
    }

    void export(Context context, Uri destination) throws IOException {
        synchronized (ManualUpdatePackage.class) {
            if (!digest(file).equals(digest)) throw new IOException("The selected TV update package changed");
            ManualUpdateExport.write(context, destination, file.toFile());
        }
    }

    void discard() throws IOException {
        synchronized (ManualUpdatePackage.class) {
            Files.deleteIfExists(file);
        }
    }
}
