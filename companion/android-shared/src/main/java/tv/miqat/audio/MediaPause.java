package tv.miqat.audio;

import android.media.AudioManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;

/** Sends an explicit Pause press to Android's current media-key recipient. */
public final class MediaPause {
    private MediaPause() {}

    public static boolean isPlaying(AudioManager audio) {
        try {
            return audio != null && audio.isMusicActive();
        } catch (RuntimeException unavailable) {
            Log.w("MiqatMedia", "Playing media could not be detected", unavailable);
            return false;
        }
    }

    public static void request(AudioManager audio) {
        if (audio == null) return;
        long down = SystemClock.uptimeMillis();
        try {
            audio.dispatchMediaKeyEvent(
                    new KeyEvent(down, down, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
            audio.dispatchMediaKeyEvent(new KeyEvent(down, SystemClock.uptimeMillis(),
                    KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
        } catch (RuntimeException unavailable) {
            Log.w("MiqatMedia", "The media Pause command was unavailable", unavailable);
        }
    }
}
