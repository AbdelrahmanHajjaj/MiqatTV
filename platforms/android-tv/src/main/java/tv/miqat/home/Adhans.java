package tv.miqat.home;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.util.Log;

import java.io.IOException;

/**
 * Approved shared/media recordings packaged in assets/adhan, with their source notices.
 * Settings selects the recording, with a separate choice for Fajr.
 */
final class Adhans {
    private Adhans() {}

    /** id (assets/adhan/&lt;id&gt;.mp3), Arabic name, English name. */
    static final String[][] VOICES = VoiceCatalog.VOICES;

    static int index(String id) {
        for (int i = 0; i < VOICES.length; i++) if (VOICES[i][0].equals(id)) return i;
        return 0;
    }

    static String name(Text t, String id) {
        String[] v = VOICES[index(id)];
        return t.ar ? v[1] : v[2];
    }

    /** Starts a recording at once; null if it can't be read. The caller releases it. */
    static MediaPlayer play(Context c, String id) {
        return play(c, id, null, null);
    }

    static MediaPlayer playSelected(Context c, boolean fajr, Runnable beforeStart) {
        String id = Prefs.voice(c, fajr);
        if (CustomAdhan.active(c, fajr)) {
            MediaPlayer custom = play(c, id, CustomAdhan.file(c, fajr), beforeStart);
            if (custom != null) return custom;
        }
        return play(c, id, null, beforeStart);
    }

    private static MediaPlayer play(Context c, String id, java.io.File custom, Runnable beforeStart) {
        MediaPlayer mp = new MediaPlayer();
        try {
            mp.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build());
            if (custom != null) mp.setDataSource(custom.getPath());
            else try (AssetFileDescriptor fd = c.getAssets().openFd("adhan/" + id + ".mp3")) {
                mp.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
            }
            mp.prepare();
            float volume = Prefs.adhanVolume(c) / 100f;
            mp.setVolume(volume, volume);
            if (beforeStart != null) beforeStart.run();
            mp.start();
            return mp;
        } catch (IOException | RuntimeException failure) {
            Log.e("MiqatAdhans", "Adhan could not start", failure);
            mp.release();
            return null;
        }
    }

    static void stop(MediaPlayer mp) {
        if (mp == null) return;
        try {
            mp.stop();
        } catch (IllegalStateException failure) {
            Log.w("MiqatAdhans", "Adhan player was already stopped", failure);
        }
        mp.release();
    }
}
