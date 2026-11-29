package tv.miqat.home;

import android.content.Context;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Phone recordings are private to the TV and bounded to its general and Fajr slots. */
final class CustomAdhan {
    private CustomAdhan() {}

    static File file(Context context, boolean fajr) {
        return new File(context.getFilesDir(), fajr ? "custom-fajr.audio" : "custom-adhan.audio");
    }

    static boolean active(Context context, boolean fajr) {
        return file(context, fajr).isFile();
    }

    static void clear(Context context, boolean fajr) throws IOException {
        java.nio.file.Files.deleteIfExists(file(context, fajr).toPath());
    }

    static void receive(File staging, InputStream input, int remaining) throws IOException {
        try (FileOutputStream out = new FileOutputStream(staging)) {
            byte[] buffer = new byte[65536];
            while (remaining > 0) {
                int read = input.read(buffer, 0, Math.min(buffer.length, remaining));
                if (read < 0) throw new IOException("Recording truncated");
                out.write(buffer, 0, read);
                remaining -= read;
            }
            out.getFD().sync();
        }
        MediaMetadataRetriever metadata = new MediaMetadataRetriever();
        try {
            metadata.setDataSource(staging.getPath());
            String duration = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (duration == null || Long.parseLong(duration) < 1 || Long.parseLong(duration) > 600000
                    || !"yes".equals(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
                    || "yes".equals(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO))) {
                throw new IOException("Invalid Adhan recording");
            }
        } finally {
            metadata.release();
        }
        MediaPlayer player = new MediaPlayer();
        try {
            player.setDataSource(staging.getPath());
            player.prepare();
        } finally {
            player.release();
        }
    }
}
