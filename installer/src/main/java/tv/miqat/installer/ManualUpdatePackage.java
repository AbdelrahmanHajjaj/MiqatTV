package tv.miqat.installer;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.UUID;

public final class ManualUpdatePackage {
    private static final int BUFFER_SIZE = 64 * 1024;
    private final Path file;
    private final String digest;
    private final PairedAndroidUpdate.Version version;

    private ManualUpdatePackage(Path file, String digest, PairedAndroidUpdate.Version version) {
        this.file = file;
        this.digest = digest;
        this.version = version;
    }

    private static Path directory(Activity activity) {
        return activity.getCacheDir().toPath().resolve("tv-apk-exports").resolve(Integer.toString(activity.getTaskId()));
    }

    public static ManualUpdatePackage fromLocal(Activity activity, Uri source) throws IOException {
        if (source == null || !ContentResolver.SCHEME_CONTENT.equals(source.getScheme()))
            throw new IOException("Choose an Android TV APK document");
        Path directory = Files.createDirectories(directory(activity));
        Path selected = directory.resolve(UUID.randomUUID() + ".apk");
        PairedAndroidUpdate.Version[] version = new PairedAndroidUpdate.Version[1];
        boolean ready = false;
        try {
            PackageImport.copy(activity.getContentResolver().openInputStream(source), selected.toFile(),
                    PackageImport.MAX_APK_BYTES, candidate -> version[0] = PairedAndroidUpdate.archiveVersion(activity, candidate));
            ManualUpdatePackage result = new ManualUpdatePackage(selected, digest(selected), version[0]);
            ready = true;
            return result;
        } finally {
            if (!ready) Files.deleteIfExists(selected);
        }
    }

    public static ManualUpdatePackage fromRelease(Activity activity, PublicRelease.Asset release) throws IOException {
        if (release == null) throw new IOException("Choose a Miqat TV release");
        Path directory = Files.createDirectories(directory(activity));
        Path transfer = Files.createTempDirectory(directory, "download-");
        try {
            Path archive = release.download(transfer.toFile(), (done, total) -> {}).toPath();
            try {
                ManualUpdatePackage candidate = checked(activity, archive);
                release.verifyAndroidPackage(candidate.version);
                Path selected = directory.resolve(UUID.randomUUID() + ".apk");
                Files.move(archive, selected, StandardCopyOption.ATOMIC_MOVE);
                return new ManualUpdatePackage(selected, candidate.digest, candidate.version);
            } finally {
                Files.deleteIfExists(archive);
            }
        } finally {
            Files.delete(transfer);
        }
    }

    private static ManualUpdatePackage checked(Activity activity, Path path) throws IOException {
        PairedAndroidUpdate.Version actual = PairedAndroidUpdate.archiveVersion(activity, path.toFile());
        return new ManualUpdatePackage(path, digest(path), actual);
    }

    public PairedAndroidUpdate.Version version() {
        return version;
    }

    public Bundle save() {
        Bundle saved = new Bundle();
        saved.putString("apk", file.getFileName().toString());
        saved.putString("digest", digest);
        saved.putString("name", version.name());
        saved.putLong("code", version.code());
        return saved;
    }

    public static ManualUpdatePackage restore(Activity activity, Bundle saved) throws IOException {
        String name = saved == null ? null : saved.getString("apk");
        if (name == null || !name.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}[.]apk"))
            throw new IOException("Invalid saved APK selection");
        ManualUpdatePackage selected = checked(activity, directory(activity).resolve(name));
        if (!selected.version.equals(new PairedAndroidUpdate.Version(saved.getString("name"), saved.getLong("code")))
                || !selected.digest.equals(saved.getString("digest"))) throw new IOException("The selected APK changed");
        return selected;
    }

    private static String digest(Path path) throws IOException {
        MessageDigest hash = PublicRelease.sha256();
        try (InputStream input = Files.newInputStream(path)) {
            byte[] buffer = new byte[BUFFER_SIZE];
            int count;
            while ((count = input.read(buffer)) != -1) {
                checkCancelled();
                hash.update(buffer, 0, count);
            }
        }
        return PublicRelease.hex(hash.digest());
    }

    public void export(Activity activity, Uri destination) throws IOException {
        if (destination == null || !ContentResolver.SCHEME_CONTENT.equals(destination.getScheme()))
            throw new IOException("Choose a document for the TV update");
        synchronized (ManualUpdatePackage.class) {
            checkCancelled();
            if (!digest.equals(digest(file))) throw new IOException("The selected APK changed");
            checkCancelled();
            try (AssetFileDescriptor document = activity.getContentResolver().openAssetFileDescriptor(destination, "wt")) {
                if (document == null) throw new IOException("Cannot open the selected update destination");
                writeDocument(file, document);
            }
        }
    }

    static void writeDocument(Path source, AssetFileDescriptor document) throws IOException {
        try (OutputStream output = document.createOutputStream()) {
            try (InputStream input = Files.newInputStream(source)) {
                byte[] buffer = new byte[BUFFER_SIZE];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    checkCancelled();
                    output.write(buffer, 0, count);
                }
                checkCancelled();
                output.flush();
            } catch (IOException failure) {
                ParcelFileDescriptor descriptor = document.getParcelFileDescriptor();
                if (descriptor.canDetectErrors()) {
                    try {
                        descriptor.closeWithError("Incomplete Miqat APK");
                    } catch (IOException notificationFailure) {
                        failure.addSuppressed(notificationFailure);
                        Log.w("MiqatUpdateFiles", "Could not report an incomplete APK to the document provider", notificationFailure);
                    }
                }
                throw failure;
            }
        }
    }

    private static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Update APK operation cancelled");
    }

    public void discard() throws IOException {
        synchronized (ManualUpdatePackage.class) {
            Files.deleteIfExists(file);
        }
    }
}
