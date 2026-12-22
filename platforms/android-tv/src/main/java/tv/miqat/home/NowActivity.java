package tv.miqat.home;

import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Date;

import tv.miqat.audio.MediaPause;

/**
 * The call to prayer (design/Home.dc.html, mode "now"): over whatever was on, the arch, حي على الصلاة, the prayer
 * and its time, and the adhan, which starts by itself (Settings → Adhan). The focused button stops or plays it
 * again; Back or Dismiss closes, and so does leaving the screen. It closes by itself 1, 5 or 10 minutes after it
 * opens, or when the adhan ends (Settings → Reminders → Close the adhan screen; 10 minutes by default). It runs in
 * its own task, so closing returns to the app that was playing.
 */
public class NowActivity extends Screen {

    @Override boolean alwaysDark() { return true; }

    static final String SCHEDULED_CALL = "scheduledCall";

    /** A muted TV (or one at 0) still calls the adhan, at this volume on the TV's own 0–100 scale. */
    private static final int MUTED_VOLUME = 13;

    private int prayer;
    private Date time;
    private FocusTile playButton, dismissButton;
    private TextView playLabel;
    private MediaPlayer player;
    private AudioFocusRequest focus;
    /** The volume to put back when the adhan ends, or -1 if the TV wasn't muted and nothing was changed. */
    private int restoreVolume = -1;
    private boolean restoreMute;
    private boolean started;
    boolean isPreview(){return this instanceof AdhanPreviewActivity;}
    String companionPlayback(){try{return player==null?"idle":player.isPlaying()?"playing":"loading";}catch(RuntimeException stopped){Log.w("MiqatNow","Player state is unavailable",stopped);return "idle";}}

    private final Runnable autoClose = this::finish;

    @Override
    @SuppressWarnings("deprecation")
    void build() {
        if (scheduledAlertsOff()) {
            finish();
            return;
        }
        if (!isPreview() && Build.VERSION.SDK_INT < 27) {
            // API 27+ reads turnScreenOn from the manifest before starting this activity.
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }
        prayer = getIntent().getIntExtra("prayer", PrayerDay.DHUHR);
        time = new Date(getIntent().getLongExtra("time", System.currentTimeMillis()));
        readClockFormat();
        newRoot(false);
        android.content.SharedPreferences playerPrefs = getSharedPreferences("adhan-player", MODE_PRIVATE);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setClipChildren(false);

        // At the largest scales reserve room for the crown and both focus rings.
        float textScale = Math.min(1f, 1.18f / Ui.factor(this));
        TextView verse = text(sacred, 60 * textScale, Palette.GOLD_400);
        verse.setText(SacredText.ADHAN_CALL);
        verse.setTextDirection(View.TEXT_DIRECTION_RTL);
        TextView label = caps(text(ui400, 22, Palette.MIST_400));
        label.setText(isPreview() ? (getIntent().getBooleanExtra("full", false) ? t.testAdhanFull() : t.testAdhanShort()) : t.nowLabel());
        String[] names = t.prayerNamesFor(prayer == PrayerDay.DHUHR && new PrayerDay(this, time).friday);
        TextView name = text(displayBold, (rtl ? 94 : 110) * textScale, Palette.PLASTER_100);
        PrayerIcon.set(name, prayer, names[prayer]);
        TextView when = text(display, 54 * textScale, Palette.GOLD_400);
        when.setText(time(time, 0.5f));
        when.setTextDirection(rtl ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        for (TextView v : new TextView[] {verse, label, name, when}) {
            v.setGravity(Gravity.CENTER_HORIZONTAL);
            col.addView(v, new LinearLayout.LayoutParams(-2, -2));
        }
        lineHeight(verse, 1.4f);
        ((LinearLayout.LayoutParams) label.getLayoutParams()).topMargin = Ui.ipx(18);
        lineHeight(name, 1.1f);
        lineHeight(when, 1.2f);

        playButton = pill(Palette.GOLD_400, 0);
        playLabel = (TextView) playButton.getChildAt(0);
        playButton.setOnClickListener(v -> {
            if (player != null) stopAdhan();
            else startAdhan(false);
            // "When the adhan ends": stopped by hand it ends now, so the silent close takes over; played again,
            // its end closes the screen.
            if (!isPreview() && Prefs.callCloseMinutes(this) == 0) scheduleClose();
        });
        dismissButton = pill(0, 2);
        ((TextView) dismissButton.getChildAt(0)).setText(t.dismiss());
        dismissButton.setOnClickListener(v -> finish());
        float r = FocusTile.REACH;
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(Ui.ipx(420 + 2 * r), Ui.ipx(68 + 2 * r));
        plp.topMargin = Ui.ipx(24);
        col.addView(playButton, plp);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.ipx(420 + 2 * r), Ui.ipx(68 + 2 * r));
        dlp.topMargin = Ui.ipx(14);
        col.addView(dismissButton, dlp);

        boolean round = playerPrefs.getBoolean("circle", false);
        boolean full = playerPrefs.getBoolean("background", false);
        root.setBackground(new CallFrame(this, prayer, round, full));
        FrameLayout.LayoutParams content = new FrameLayout.LayoutParams(Ui.ipx(560), ViewGroup.LayoutParams.WRAP_CONTENT,
                round ? Gravity.CENTER : Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        content.topMargin = round ? 0 : Ui.ipx(374);
        float fit = round ? Math.min(1f, 1.18f / Ui.factor(this)) : 1f;
        col.setScaleX(fit);
        col.setScaleY(fit);
        root.addView(col, content);
        setContentView(root);
        updatePlayLabel();
        playButton.requestFocus();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // A third-party dream can stop/resume this activity while waking. Wait until the call is actually
        // visible before starting audio or its close countdown, rather than playing behind the dream.
        if (hasFocus && !started && !isFinishing()) {
            if (scheduledAlertsOff()) {
                finish();
                return;
            }
            started = true;
            boolean preview = isPreview();
            if (preview || Prefs.adhan(this)) startAdhan(!preview && getIntent().getBooleanExtra(SCHEDULED_CALL, false));
            scheduleClose();
        }
    }

    private boolean scheduledAlertsOff() {
        return getIntent().getBooleanExtra(SCHEDULED_CALL, false) && !Prefs.scheduledAlerts(this);
    }

    /**
     * The auto-close from Settings: so many minutes after the screen opened, or as the adhan ends (the player's
     * completion closes it); with no adhan playing then, after {@link Tokens#MOTION_CALL_SILENT_DISMISS_MS}.
     */
    private void scheduleClose() {
        tick.removeCallbacks(autoClose);
        if (isPreview()) {
            if (!getIntent().getBooleanExtra("full", false)) tick.postDelayed(autoClose, tv.miqat.core.ReminderRules.TEST_ADHAN_MS);
            else if (player == null) tick.postDelayed(autoClose, Tokens.MOTION_CALL_SILENT_DISMISS_MS);
            return;
        }
        int minutes = Prefs.callCloseMinutes(this);
        if (minutes > 0) tick.postDelayed(autoClose, minutes * 60_000L);
        else if (player == null) tick.postDelayed(autoClose, Tokens.MOTION_CALL_SILENT_DISMISS_MS);
    }

    /** A 420×68 pill: gold when focused; at rest the given fill, or a soft outline. */
    private FocusTile pill(int restFill, float border) {
        FocusTile b = new FocusTile(this, 34);
        b.setRest(restFill == 0 ? 0 : Palette.LAPIS_800, Palette.LINE_SOFT, border);
        TextView v = text(ui500, restFill == 0 ? 25 : 28, Palette.PLASTER_100);
        v.setGravity(Gravity.CENTER);
        b.addView(v, new FrameLayout.LayoutParams(-1, -1));
        b.setLook(f -> v.setTextColor(f ? Palette.LAPIS_900 : Palette.PLASTER_100));
        return b;
    }

    @Override
    void onTick() {
        // Nothing counts down here; the auto-close is its own timer.
    }

    // ---------------------------------------------------------------- adhan

    private void startAdhan(boolean scheduled) {
        stopAdhan();
        AudioManager am = getSystemService(AudioManager.class);
        player = Adhans.playSelected(this, prayer == PrayerDay.FAJR, () -> {
            // A custom recording can fall back to the bundled one after requesting focus.
            if (am == null || focus != null) return;
            boolean pauseMedia = scheduled && Prefs.pauseMediaForAdhan(this) && Prefs.adhanVolume(this) > 0
                && MediaPause.isPlaying(am);
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .build();
            boolean focusGranted = am.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            if (!isPreview()) unmuteForAdhan(am);
            if (pauseMedia && focusGranted) MediaPause.request(am);
        });
        if (player == null) {
            stopAdhan();
            return;
        }
        // The dream must not restart while the adhan is playing; Android releases this with the window.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        player.setOnCompletionListener(mp -> {
            stopAdhan();
            if (isPreview() || Prefs.callCloseMinutes(this) == 0) finish();
        });
        updatePlayLabel();
    }

    private void stopAdhan() {
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Adhans.stop(player);
        player = null;
        AudioManager am = getSystemService(AudioManager.class);
        if (am != null && focus != null) am.abandonAudioFocusRequest(focus);
        focus = null;
        if (am != null) restoreAfterAdhan(am);
        updatePlayLabel();
    }

    /** Muted or at 0: unmute and set {@link #MUTED_VOLUME}, remembering how it was. Otherwise leave the volume alone. */
    private void unmuteForAdhan(AudioManager am) {
        int stream = AudioManager.STREAM_MUSIC;
        boolean muted = am.isStreamMute(stream);
        int volume = am.getStreamVolume(stream);
        if (!muted && volume > 0) return;
        restoreVolume = volume;
        restoreMute = muted;
        if (muted) am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0);
        am.setStreamVolume(stream, Math.min(MUTED_VOLUME, am.getStreamMaxVolume(stream)), 0);
    }

    /** The adhan ended, was stopped or the screen closed: back to the volume and mute it had. */
    private void restoreAfterAdhan(AudioManager am) {
        if (restoreVolume < 0) return;
        int stream = AudioManager.STREAM_MUSIC;
        am.setStreamVolume(stream, restoreVolume, 0);
        if (restoreMute) am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0);
        restoreVolume = -1;
    }

    private void updatePlayLabel() {
        if (playLabel != null) playLabel.setText(player != null ? t.stop() : t.play());
    }

    // ---------------------------------------------------------------- keys and lifetime

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) finish();
            return true;
        }
        if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) (k == KeyEvent.KEYCODE_DPAD_UP ? playButton : dismissButton).requestFocus();
            return true;
        }
        if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) return true;
        return super.dispatchKeyEvent(e);
    }

    @Override
    protected void onPause() {
        if (isPreview()) {
            stopAdhan();
            finish();
        }
        super.onPause();
    }

    /** Leaving a visible call ends it; an initial dream wake transition is not a user dismissal. */
    @Override
    protected void onStop() {
        super.onStop();
        if (started && !isChangingConfigurations()) finish();
    }

    @Override
    protected void onDestroy() {
        tick.removeCallbacks(autoClose);
        stopAdhan();
        super.onDestroy();
    }
}
