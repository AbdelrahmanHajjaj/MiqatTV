package tv.miqat.home;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.util.Log;

import java.io.IOException;

/**
 * Short spoken lines in assets/announce: «اقترب موعد صلاة …» with the reminder (Settings → Reminders → Spoken
 * reminder), and «حان الآن موعد صلاة …» when a prayer's time begins with its adhan off (Announce the time). The
 * clips come from shared/media/announce; a missing one plays nothing. Whatever is playing is lowered for the
 * three seconds, not paused. Nothing plays when Android refuses the audio, for example during a call.
 */
final class Announce {
    private Announce() {}

    /** Clip names by prayer index; Sunrise has none. On Friday, Dhuhr is "jumuah". */
    private static final String[] NAMES = {"fajr", null, "dhuhr", "asr", "maghrib", "isha"};

    private static MediaPlayer player;
    private static AudioFocusRequest focus;
    private static boolean previewing;

    static boolean playing() {
        return player != null;
    }

    /** «اقترب موعد صلاة …»: before_&lt;prayer&gt;.mp3. */
    static void before(Context c, int prayer, boolean friday) {
        play(c, "before_", prayer, friday, false);
    }

    /** «حان الآن موعد صلاة …»: now_&lt;prayer&gt;.mp3. */
    static void now(Context c, int prayer, boolean friday) {
        play(c, "now_", prayer, friday, false);
    }

    static boolean preview(Context c, boolean before, int prayer, boolean friday) {
        if (player != null && !previewing) return false;
        return play(c, before ? "before_" : "now_", prayer, friday, true);
    }

    static void cancelPreview(Context c) {
        if (previewing) stop(c);
    }

    private static boolean play(Context c, String kind, int prayer, boolean friday, boolean preview) {
        if (prayer < 0 || prayer >= NAMES.length || NAMES[prayer] == null) return false;
        String name = friday && prayer == PrayerDay.DHUHR ? "jumuah" : NAMES[prayer];
        Context app = c.getApplicationContext();
        stop(app);
        AudioAttributes attrs = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build();
        MediaPlayer mp = new MediaPlayer();
        try (AssetFileDescriptor fd = app.getAssets().openFd("announce/" + kind + name + ".mp3")) {
            mp.setAudioAttributes(attrs);
            mp.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
            mp.prepare();
        } catch (IOException | RuntimeException failure) {
            Log.w("MiqatAnnounce", "Announcement could not play", failure);
            mp.release();
            return false;
        }
        // May-duck: the video or radio underneath gets quieter for a moment instead of stopping.
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .build();
        AudioManager am = app.getSystemService(AudioManager.class);
        if (am != null && am.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            focus = null;
            mp.release();
            return false;
        }
        mp.setOnCompletionListener(p -> { if (p == player) stop(app); });
        player = mp;
        previewing = preview;
        if (preview) {
            float volume = Prefs.adhanVolume(c) / 100f;
            mp.setVolume(volume, volume);
        }
        mp.start();
        return true;
    }

    /** Ends a line that is still speaking and gives the sound back. */
    static void stop(Context c) {
        previewing = false;
        if (player != null) {
            Adhans.stop(player);
            player = null;
        }
        if (focus != null) {
            AudioManager am = c.getSystemService(AudioManager.class);
            if (am != null) am.abandonAudioFocusRequest(focus);
            focus = null;
        }
    }
}
