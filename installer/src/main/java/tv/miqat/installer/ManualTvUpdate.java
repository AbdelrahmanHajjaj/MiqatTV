package tv.miqat.installer;

import android.content.Context;
import android.net.Uri;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import tv.miqat.companion.core.AndroidPackageUpdate;

final class ManualTvUpdate {
    private static final int LEGACY_SETUP_API = 2;
    final PairedAndroidUpdate.MissingLegacyComparison previous;
    final PairedAndroidUpdate.Version version;
    final String instruction;
    final int port;
    private final File local;
    private final PublicRelease.Asset release;

    static boolean supportsManualUpdate(org.json.JSONObject info, PairedAndroidUpdate.Version installed) {
        return info != null && info.opt("api") instanceof Integer api && api == LEGACY_SETUP_API
                && installed.name().equals(info.opt("version"));
    }

    ManualTvUpdate(PairedAndroidUpdate.MissingLegacyComparison previous, PairedAndroidUpdate.Version installed,
            PairedAndroidUpdate.Version version, String instruction, int port, File local, PublicRelease.Asset release)
            throws IOException {
        if (!AndroidPackageUpdate.INSTANCE.available(installed.code(), version.code()) || (local == null) == (release == null))
            throw new IOException("A newer selected Miqat Android TV package is required");
        this.previous = previous;
        this.version = version;
        this.instruction = instruction;
        this.port = port;
        this.local = local;
        this.release = release;
    }

    void export(Context context, Uri destination) throws IOException {
        if (local != null) {
            write(context, destination, local);
            return;
        }
        synchronized (ManualTvUpdate.class) {
            Path directory = Files.createDirectories(context.getCacheDir().toPath().resolve("manual-tv-update"));
            try (var partial = Files.newDirectoryStream(directory, "miqat-download-*.part")) {
                for (Path abandoned : partial) Files.deleteIfExists(abandoned);
            }
            try {
                File file = release.download(directory.toFile(), (done, total) -> {});
                write(context, destination, file);
            } finally {
                Files.deleteIfExists(directory.resolve(release.name));
            }
        }
    }

    private void write(Context context, Uri destination, File file) throws IOException {
        PairedAndroidUpdate.requireArchiveVersion(context, file, version);
        ManualUpdateExport.write(context, destination, file);
    }
}
