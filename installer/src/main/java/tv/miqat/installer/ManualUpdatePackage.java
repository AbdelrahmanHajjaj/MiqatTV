package tv.miqat.installer;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import android.util.Log;
import java.io.FileDescriptor;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

public final class ManualUpdatePackage {
    private static final int BUFFER_SIZE = 64 * 1024;
    private final Path file;
    private final String digest;
    private final PairedAndroidUpdate.Version version;

    ManualUpdatePackage(Path file, String digest, PairedAndroidUpdate.Version version) {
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
            ManualUpdatePackage result = new ManualUpdatePackage(selected, PublicRelease.fileDigest(selected), version[0]);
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
        return new ManualUpdatePackage(path, PublicRelease.fileDigest(path), actual);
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

    public void export(Activity activity, Uri destination, CancellationSignal cancellation) throws IOException {
        if (destination == null || !ContentResolver.SCHEME_CONTENT.equals(destination.getScheme()))
            throw new IOException("Choose a document for the TV update");
        export(cancellation, (mode, signal) ->
                activity.getContentResolver().openAssetFileDescriptor(destination, mode, signal));
    }

    void export(CancellationSignal cancellation, Destination destination) throws IOException {
        checkCancelled(cancellation);
        if (!digest.equals(PublicRelease.fileDigest(file))) throw new IOException("The selected APK changed");
        writeDocument(file, cancellation, destination);
    }

    interface Destination {
        AssetFileDescriptor open(String mode, CancellationSignal cancellation) throws FileNotFoundException;
    }

    static void writeDocument(Path source, CancellationSignal cancellation, Destination destination) throws IOException {
        checkCancelled(cancellation);
        AssetFileDescriptor opened;
        try {
            opened = destination.open("rw", cancellation);
        } catch (FileNotFoundException | UnsupportedOperationException | SecurityException unavailable) {
            Log.i("MiqatUpdateFiles", "The APK destination did not open for read/write access", unavailable);
            checkCancelled(cancellation);
            opened = destination.open("wt", cancellation);
        }
        if (opened == null) throw new IOException("Cannot open the selected update destination");
        try (AssetFileDescriptor document = opened) {
            try (InputStream input = Files.newInputStream(source)) {
                checkCancelled(cancellation);
                if (document.getStartOffset() != 0 || document.getDeclaredLength() != AssetFileDescriptor.UNKNOWN_LENGTH)
                    throw new IOException("The provider did not offer a whole document");
                copy(input, document.getFileDescriptor(), cancellation);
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

    private static void copy(InputStream source, FileDescriptor target, CancellationSignal cancellation) throws IOException {
        try {
            boolean regular = OsConstants.S_ISREG(Os.fstat(target).st_mode);
            if (regular) Os.lseek(target, 0, OsConstants.SEEK_SET);
            else if (android.os.Build.VERSION.SDK_INT >= 30) {
                int flags = Os.fcntlInt(target, OsConstants.F_GETFL, 0);
                Os.fcntlInt(target, OsConstants.F_SETFL, flags | OsConstants.O_NONBLOCK);
            }
            StructPollfd poll = new StructPollfd();
            poll.fd = target;
            poll.events = (short) OsConstants.POLLOUT;
            StructPollfd[] descriptors = {poll};
            // Before API 30 fcntl is unavailable. Keep each pipe write within Linux PIPE_BUF after POLLOUT.
            byte[] buffer = new byte[regular ? BUFFER_SIZE : 4096];
            long size = 0;
            int count;
            while ((count = source.read(buffer)) != -1) {
                for (int offset = 0; offset < count;) {
                    checkCancelled(cancellation);
                    if (!regular) {
                        long deadline = SystemClock.elapsedRealtime() + 30_000;
                        while (Os.poll(descriptors, 100) == 0) {
                            checkCancelled(cancellation);
                            if (SystemClock.elapsedRealtime() >= deadline) throw new IOException("APK destination stalled");
                        }
                        if ((poll.revents & OsConstants.POLLOUT) == 0) throw new IOException("APK destination closed");
                        checkCancelled(cancellation);
                    }
                    int written = Os.write(target, buffer, offset, count - offset);
                    if (written <= 0) throw new IOException("Incomplete APK write");
                    offset += written;
                    size += written;
                }
            }
            checkCancelled(cancellation);
            if (regular) {
                Os.ftruncate(target, size);
                Os.fsync(target);
            }
        } catch (ErrnoException failure) {
            throw new IOException("Could not write the TV APK", failure);
        }
    }

    private static void checkCancelled(CancellationSignal cancellation) throws InterruptedIOException {
        if (cancellation.isCanceled() || Thread.currentThread().isInterrupted())
            throw new InterruptedIOException("Update APK operation cancelled");
    }

    public void discard() throws IOException {
        Files.deleteIfExists(file);
    }
}
