package tv.miqat.companion;

import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.UUID;
import tv.miqat.core.WebOsRelease;
import tv.miqat.installer.PublicRelease;

record LgGuidePackage(LgPackage pkg, String digest, long verifiedAt) {
    private static final String TAG = "MiqatLgSetup";

    static Path directory(File cache) {
        return cache.toPath().resolve("lg-guide-packages");
    }

    static LgGuidePackage retain(LgPackage verified, Path directory, long verifiedAt) throws IOException {
        String digest = PublicRelease.fileDigest(verified.file.toPath());
        Path path = directory.resolve(UUID.randomUUID() + ".ipk");
        Files.move(verified.file.toPath(), path, StandardCopyOption.ATOMIC_MOVE);
        return new LgGuidePackage(verified.at(path.toFile()), digest, verifiedAt);
    }

    long remainingMillis(long now) {
        long elapsed = now - verifiedAt;
        return WebOsRelease.INSTANCE.canRetryPackage((double) elapsed) ? WebOsRelease.INSTANCE.getPackageRetryWindowMillis() - elapsed : 0;
    }

    boolean matches() throws IOException {
        return digest.equals(PublicRelease.fileDigest(pkg.file.toPath()));
    }

    void discard() {
        try {
            Files.deleteIfExists(pkg.file.toPath());
        } catch (IOException failure) {
            Log.w(TAG, "Could not remove the staged LG package", failure);
        }
    }

    static void clearAbandoned(File cache) {
        Path root = directory(cache);
        if (!Files.exists(root)) return;
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
                @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override public FileVisitResult postVisitDirectory(Path directory, IOException failure) throws IOException {
                    if (failure != null) throw failure;
                    Files.delete(directory);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException failure) {
            Log.w(TAG, "Could not remove abandoned LG guide packages", failure);
        }
    }
}
