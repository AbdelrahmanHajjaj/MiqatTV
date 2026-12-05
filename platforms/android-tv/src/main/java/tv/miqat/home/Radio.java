package tv.miqat.home;

import android.app.Application;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.audiofx.Visualizer;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Quran radio, streamed live: Cairo's إذاعة القرآن الكريم (98.2 FM) by default, or another station from
 * {@link #STATIONS} (Settings → Radio). One player for the whole app: Home's pill and card start and stop it, the
 * screensaver shows it, and it keeps playing while Miqat is in the background.
 *
 * <p>Sound: it takes the audio focus, so another app playing sound stops it; the call to prayer takes the focus
 * for a while, which pauses it, and it comes back afterwards (Settings → Radio). A dropped stream reconnects.
 *
 * <p>Standby: while it plays, the TV's "put to sleep" timer is turned off, so the screensaver can run (and dim
 * the screen) without the TV switching itself off mid-recitation; the timer is put back when the radio stops.
 */
final class Radio {
    static final class Station {
        final String id, ar, en, whereAr, whereEn, url;
        /** A reciter's around-the-clock channel rather than a broadcast station. */
        final boolean reciter;

        Station(String id, String ar, String en, String whereAr, String whereEn, String url, boolean reciter) {
            this.id = id;
            this.ar = ar;
            this.en = en;
            this.whereAr = whereAr;
            this.whereEn = whereEn;
            this.url = url;
            this.reciter = reciter;
        }
    }

    static final Station[] STATIONS = RadioCatalog.STATIONS;

    static int stationIndex(Context c) {
        String id = Prefs.of(c).getString("station", "cairo");
        for (int i = 0; i < STATIONS.length; i++) if (STATIONS[i].id.equals(id)) return i;
        return 0;
    }

    static Station station(Context c) {
        return STATIONS[stationIndex(c)];
    }

    /** Picks another station; if the radio is on, it moves there at once (after the adhan, if paused for it). */
    static void switchTo(Context c, int index) {
        Prefs.of(c).edit().putString("station", STATIONS[index].id).apply();
        if (wanted && state != PAUSED) {
            failures = 0;
            connect();
        }
    }

    static final int OFF = 0, CONNECTING = 1, PLAYING = 2, RETRYING = 3, PAUSED = 4;
    static final int BANDS = 5;

    interface Listener {
        void onRadio(int state);
    }

    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static final List<Listener> listeners = new ArrayList<>();
    private static Application app;
    private static MediaPlayer player;
    private static Visualizer visualizer;
    private static AudioFocusRequest focus;
    private static WifiManager.WifiLock wifiLock;
    private static int state = OFF, failures;
    /** The listener asked for it; stays true through reconnects and the adhan's pause. */
    private static boolean wanted;

    /** Loudness per band, 0..1, from the stream itself; empty when the visualizer isn't allowed. */
    static final float[] levels = new float[BANDS];
    static volatile boolean measured;

    private static final Runnable reconnect = Radio::connect;

    private Radio() {}

    static int state() {
        return state;
    }

    /** On as far as the listener is concerned: playing, connecting, retrying or paused for the adhan. */
    static boolean on() {
        return wanted;
    }

    static void toggle(Context c) {
        if (wanted) stop();
        else start(c);
    }

    static void start(Context c) {
        app = (Application) c.getApplicationContext();
        if (wanted) return;
        wanted = true;
        failures = 0;
        keepAwake(true);
        AudioManager am = app.getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes())
            .setOnAudioFocusChangeListener(Radio::onFocus, handler)
            .build();
        if (am != null && am.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            stop();
            return;
        }
        connect();
    }

    static void stop() {
        wanted = false;
        release();
        if (app != null) {
            AudioManager am = app.getSystemService(AudioManager.class);
            if (am != null && focus != null) am.abandonAudioFocusRequest(focus);
            keepAwake(false);
        }
        focus = null;
        set(OFF);
    }

    static void listen(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    static void unlisten(Listener l) {
        listeners.remove(l);
    }

    // ---------------------------------------------------------------- playing

    private static void connect() {
        handler.removeCallbacks(reconnect);
        if (!wanted || app == null) return;
        release();
        set(failures == 0 ? CONNECTING : RETRYING);
        MediaPlayer mp = new MediaPlayer();
        player = mp;
        mp.setAudioAttributes(attributes());
        mp.setWakeMode(app, PowerManager.PARTIAL_WAKE_LOCK);
        mp.setOnPreparedListener(p -> {
            if (p != player) return;
            failures = 0;
            p.start();
            startVisualizer(p);
            // It has failed to attach once right after start; one more try a moment later.
            if (!measured) handler.postDelayed(() -> { if (p == player && !measured) startVisualizer(p); }, 2000);
            set(PLAYING);
        });
        mp.setOnErrorListener((p, what, extra) -> {
            if (p == player) retry();
            return true;
        });
        // A live stream never completes; if it does, the connection dropped.
        mp.setOnCompletionListener(p -> { if (p == player) retry(); });
        try {
            mp.setDataSource(station(app).url);
            mp.prepareAsync();
        } catch (Exception failure) {
            Log.w("MiqatRadio", "Radio station could not be opened", failure);
            retry();
        }
    }

    /** Waits a little longer each time (3 s, 6 s … up to 30 s) and tries again, for as long as it is wanted. */
    private static void retry() {
        release();
        if (!wanted) return;
        failures++;
        set(RETRYING);
        handler.postDelayed(reconnect, Math.min(30_000L, 3_000L * failures));
    }

    private static void release() {
        handler.removeCallbacks(reconnect);
        stopVisualizer();
        if (player != null) {
            MediaPlayer p = player;
            player = null;
            // reset() waits for a stream that is still connecting, up to several seconds, so it runs off the main
            // thread. Its callbacks are ignored: they check p == player.
            new Thread(() -> {
                try {
                    p.reset();
                    p.release();
                } catch (RuntimeException failure) {
                    Log.w("MiqatRadio", "Radio player was already released", failure);
                }
            }, "radio-release").start();
        }
    }

    private static AudioAttributes attributes() {
        return new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build();
    }

    private static void onFocus(int change) {
        switch (change) {
            case AudioManager.AUDIOFOCUS_LOSS:
                // Another app is playing sound now (a video, music): the radio steps aside for good.
                stop();
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                // The call to prayer. A live stream can't pause, so drop it and reconnect afterwards.
                if (wanted) {
                    release();
                    set(PAUSED);
                }
                break;
            case AudioManager.AUDIOFOCUS_GAIN:
                if (state == PAUSED) {
                    if (Prefs.radioResume(app)) {
                        failures = 0;
                        connect();
                    } else {
                        stop();
                    }
                }
                break;
            default:
                break;
        }
    }

    private static void set(int s) {
        state = s;
        if (s != PLAYING) Arrays.fill(levels, 0f);
        for (Listener l : new ArrayList<>(listeners)) l.onRadio(s);
    }

    // ---------------------------------------------------------------- keeping the TV on

    /**
     * While the radio plays, the TV must not switch itself off: the "put to sleep" timer (secure sleep_timeout)
     * is set to never, and put back afterwards. The screensaver still starts as usual. Also keeps Wi-Fi awake.
     */
    @SuppressWarnings("deprecation")
    private static void keepAwake(boolean on) {
        if (app == null) return;
        try {
            if (on) {
                int now = Settings.Secure.getInt(app.getContentResolver(), "sleep_timeout", -1);
                if (now != -1) {
                    Prefs.of(app).edit().putInt("sleep_saved", now).apply();
                    Settings.Secure.putInt(app.getContentResolver(), "sleep_timeout", -1);
                }
            } else {
                restoreSleep(app);
            }
        } catch (SecurityException failure) {
            Log.w("MiqatRadio", "TV sleep timer could not be changed", failure);
        }
        WifiManager wm = app.getSystemService(WifiManager.class);
        if (on && wm != null && wifiLock == null) {
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "miqat:radio");
            wifiLock.setReferenceCounted(false);
            wifiLock.acquire();
        } else if (!on && wifiLock != null) {
            wifiLock.release();
            wifiLock = null;
        }
    }

    /** Puts the TV's sleep timer back if the radio left it off (also on start, after a crash or reboot). */
    static void restoreSleep(Context c) {
        if (wanted) return;
        int saved = Prefs.of(c).getInt("sleep_saved", Integer.MIN_VALUE);
        if (saved == Integer.MIN_VALUE) return;
        try {
            Settings.Secure.putInt(c.getContentResolver(), "sleep_timeout", saved);
            Prefs.of(c).edit().remove("sleep_saved").apply();
        } catch (SecurityException failure) {
            Log.w("MiqatRadio", "TV sleep timer could not be restored", failure);
        }
    }

    // ---------------------------------------------------------------- the bars

    /** The live loudness for the bars. Needs RECORD_AUDIO (granted at install); without it the bars just breathe. */
    private static void startVisualizer(MediaPlayer p) {
        stopVisualizer();
        try {
            Visualizer v = new Visualizer(p.getAudioSessionId());
            int[] range = Visualizer.getCaptureSizeRange();
            v.setCaptureSize(Math.max(range[0], Math.min(256, range[1])));
            v.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override
                public void onWaveFormDataCapture(Visualizer vis, byte[] wave, int rate) {
                }

                @Override
                public void onFftDataCapture(Visualizer vis, byte[] fft, int rate) {
                    if (vis == visualizer) bands(fft);
                }
            }, Math.min(Visualizer.getMaxCaptureRate(), 20_000), false, true);
            int enabled = v.setEnabled(true);
            visualizer = v;
            measured = enabled == Visualizer.SUCCESS;
            Prefs.of(app).edit().putString("radio_viz", "session " + p.getAudioSessionId() + " enabled " + enabled).apply();
        } catch (RuntimeException e) {
            Log.w("MiqatRadio", "Audio visualizer is unavailable", e);
            visualizer = null;
            measured = false;
            // Kept for diagnosis: why the bars fell back to breathing.
            Prefs.of(app).edit().putString("radio_viz", String.valueOf(e)).apply();
        }
    }

    private static void stopVisualizer() {
        if (visualizer != null) {
            try {
                visualizer.setEnabled(false);
                visualizer.release();
            } catch (RuntimeException failure) {
                Log.w("MiqatRadio", "Audio visualizer was already released", failure);
            }
            visualizer = null;
        }
        measured = false;
        Arrays.fill(peak, 0f);
        Arrays.fill(floor, 0f);
    }

    /** FFT bins (about 170 Hz each at 256) grouped where a voice lives, roughly 170 Hz to 7 kHz, log-spaced. */
    private static final int[][] BINS = {{1, 2}, {3, 4}, {5, 8}, {9, 16}, {17, 40}};

    private static final float[] peak = new float[BANDS], floor = new float[BANDS];

    private static void bands(byte[] fft) {
        int n = fft.length / 2;
        for (int b = 0; b < BANDS; b++) {
            float sum = 0;
            int count = 0;
            for (int k = BINS[b][0]; k <= BINS[b][1] && k < n; k++) {
                float re = fft[2 * k], im = fft[2 * k + 1];
                sum += (float) Math.hypot(re, im);
                count++;
            }
            float mag = count == 0 ? 0 : sum / count;
            float db = (float) (20 * Math.log10(1 + mag));
            // Each band tracks its own loud and quiet points (fast to widen, slow to narrow), so the bars use their
            // whole height whatever the station's level or the voice's range.
            if (peak[b] == 0 && floor[b] == 0) { peak[b] = db + 1; floor[b] = db - 1; }
            peak[b] = Math.max(db, peak[b] - 0.06f);
            floor[b] = Math.min(db, floor[b] + 0.03f);
            float level = Math.max(0f, Math.min(1f, (db - floor[b]) / Math.max(8f, peak[b] - floor[b])));
            // Rise at once, fall slowly, so the bars move like a meter rather than flicker.
            levels[b] = Math.max(level, levels[b] * 0.82f);
        }
    }
}
