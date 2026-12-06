package tv.miqat.companion;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.os.*;
import android.util.Log;
import android.view.*;
import android.widget.*;

import java.util.Objects;
import org.json.JSONObject;
import tv.miqat.companion.core.PhonePrayerRules;

/** Optional view of the existing playback session; leaving the view never owns playback. */
public final class PhoneAdhanScreen extends Activity {
    private static final String TAG = "MiqatPhoneAdhanScreen";
    private final Handler clock = new Handler(Looper.getMainLooper());
    private String eventId;
    private int prayer;
    private boolean manual;
    private boolean volumeKeys;
    private int closeMinutes;
    private long closeAt;
    private TextView playbackStatus;
    private int ink, accent, ground;
    LinearLayout content;
    AlertDialog closeDialog;
    private final Runnable session =
            new Runnable() {
                public void run() {
                    boolean playing = current(eventId);
                    String active = PhonePlayback.currentId();
                    if ((!playing && !active.isEmpty()) || PhonePrayerRules.INSTANCE.closeCallScreen(
                            closeAt, SystemClock.elapsedRealtime(), playing)) stopAndClose();
                    else {
                        if (!playing) playbackStatus.setText(PhoneAlarms.text(PhoneAdhanScreen.this, "phone_adhan_finished"));
                        clock.postDelayed(this, 500);
                    }
                }
            };

    static Intent intent(Context c, String id, int prayer) {
        return new Intent(c, PhoneAdhanScreen.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                .putExtra("id", id)
                .putExtra("prayer", prayer)
                .setData(
                        new android.net.Uri.Builder()
                                .scheme("miqat")
                                .authority("adhan")
                                .appendPath(id)
                                .build());
    }

    static PendingIntent pending(Context c, String id, int prayer) {
        return PendingIntent.getActivity(
                c,
                42503,
                intent(c, id, prayer),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(MainActivity.localized(base));
    }

    @Override
    public void onCreate(Bundle saved) {
        super.onCreate(saved);
        eventId = getIntent().getStringExtra("id");
        prayer = getIntent().getIntExtra("prayer", 0);
        manual = getIntent().getBooleanExtra("manual", false);
        if (saved != null) {
            eventId = saved.getString("call-event", eventId);
            prayer = saved.getInt("call-prayer", prayer);
            manual = saved.getBoolean("call-manual", manual);
            closeAt = saved.getLong("call-close-at", 0L);
        }
        if (PhonePlayback.scheduled() || closeAt > SystemClock.elapsedRealtime()) {
            if (Build.VERSION.SDK_INT >= 27) {
                setShowWhenLocked(true);
                setTurnScreenOn(true);
            } else showOverLockScreenLegacy();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String nextEvent = intent.getStringExtra("id");
        if (Objects.equals(eventId, nextEvent)) {
            setIntent(intent);
            manual |= intent.getBooleanExtra("manual", false);
            return;
        }
        if (!current(nextEvent)) return;
        if (closeDialog != null) {
            closeDialog.dismiss();
            closeDialog = null;
        }
        setIntent(intent);
        eventId = nextEvent;
        prayer = intent.getIntExtra("prayer", 0);
        manual = intent.getBooleanExtra("manual", false);
        closeAt = 0L;
        content = null;
    }

    private void render() {
        if (!current(eventId) && (closeAt <= SystemClock.elapsedRealtime() || !PhonePlayback.currentId().isEmpty())) {
            finish();
            return;
        }
        try {
            PhoneStore settings = PhoneStore.read(this);
            setVolumeControlStream(PhonePlayback.attributes(settings).getVolumeControlStream());
            if (!manual && !settings.value("reminders.full-screen").equals("true")) {
                finish();
                return;
            }
            volumeKeys = settings.value("reminders.volume-keys").equals("true");
            closeMinutes = settings.number("reminders.close");
            JSONObject colors = settings.data.colors(settings.value("appearance.theme"));
            ground = Color.parseColor(colors.getString("lapis-900"));
            ink = Color.parseColor(colors.getString("plaster-100"));
            accent = Color.parseColor(colors.getString("gold-400"));
            LinearLayout shell = new LinearLayout(this);
            shell.setOrientation(LinearLayout.VERTICAL);
            shell.setBackground(new PhoneMediaArtwork(this, settings));
            ScrollView scroll = new ScrollView(this);
            scroll.setFillViewport(true);
            shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
            content = new LinearLayout(this);
            content.setTag("adhan.screen");
            content.setOrientation(LinearLayout.VERTICAL);
            content.setGravity(Gravity.CENTER);
            int padding = Math.round(getResources().getDisplayMetrics().density * 24);
            content.setPadding(padding, padding, padding, padding);
            content.setLayoutDirection(
                    PhoneAlarms.arabic(this)
                            ? View.LAYOUT_DIRECTION_RTL
                            : View.LAYOUT_DIRECTION_LTR);
            scroll.addView(content);
            label(
                    content,
                    eventId != null && eventId.startsWith("phone:test:")
                            ? PhoneAlarms.text(this, "phone_test_adhan")
                            : settings.prayerName(prayer, System.currentTimeMillis(), PhoneAlarms.arabic(this)),
                    32,
                    accent);
            playbackStatus = label(content, PhoneAlarms.text(this, "phone_swipe_stop"), 14, ink);
            playbackStatus.setTag("adhan.playback-status");
            LinearLayout footer = new LinearLayout(this);
            footer.setOrientation(LinearLayout.VERTICAL);
            footer.setGravity(Gravity.CENTER_HORIZONTAL);
            footer.setPadding(padding, 0, padding, padding / 2);
            footer.setTag("adhan.actions");
            shell.addView(footer, new LinearLayout.LayoutParams(-1, -2));
            SwipeStop stop =
                    new SwipeStop(
                            this,
                            accent,
                            ground,
                            !settings.value("display.reduce-motion").equals("true"));
            stop.setTag("adhan.stop-close");
            stop.setContentDescription(PhoneAlarms.text(this, "phone_stop_close"));
            stop.setOnClickListener(v -> stopAndClose());
            float density = getResources().getDisplayMetrics().density;
            footer.addView(
                    stop,
                    new LinearLayout.LayoutParams(
                            Math.round(80 * density), Math.round(136 * density)));
            setContentView(shell);
        } catch (Exception unavailable) {
            Log.w(TAG, "Adhan screen unavailable", unavailable);
            finish();
        }
    }

    private TextView label(LinearLayout parent, String value, int size, int color) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        text.setGravity(Gravity.CENTER);
        text.setTypeface(getResources().getFont(R.font.alexandria_regular));
        int padding = Math.round(getResources().getDisplayMetrics().density * 12);
        text.setPadding(0, padding, 0, padding);
        parent.addView(text, new LinearLayout.LayoutParams(-1, -2));
        return text;
    }

    private static boolean current(String id) {
        return id != null
                && id.equals(PhonePlayback.currentId())
                && PhonePlayback.scheduled();
    }

    private void stopAndClose() {
        if (current(eventId)) PhonePlayback.stop(this);
        finish();
    }

    @SuppressWarnings("deprecation")
    private void showOverLockScreenLegacy() {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        closeDialog =
                new AlertDialog.Builder(this)
                        .setMessage(PhoneAlarms.text(this, "phone_stop_close"))
                        .setPositiveButton(
                                PhoneAlarms.text(this, "phone_stop_close"),
                                (dialog, which) -> stopAndClose())
                        .setNegativeButton(PhoneAlarms.text(this, "phone_keep_playing"), null)
                        .show();
        CompanionViews.bottomDialog(closeDialog, ground, accent);
    }

    @Override
    public boolean onKeyDown(int key, KeyEvent event) {
        if (volumeKeys && volumeKey(key)) {
            if (event.getRepeatCount() == 0) stopAndClose();
            return true;
        }
        return super.onKeyDown(key, event);
    }

    @Override
    public boolean onKeyUp(int key, KeyEvent event) {
        return volumeKeys && volumeKey(key) || super.onKeyUp(key, event);
    }

    private boolean volumeKey(int key) {
        return key == KeyEvent.KEYCODE_VOLUME_UP
                || key == KeyEvent.KEYCODE_VOLUME_DOWN
                || key == KeyEvent.KEYCODE_VOLUME_MUTE;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        if (content == null) render();
        if (isFinishing()) return;
        if (closeAt == 0L) closeAt = PhonePrayerRules.INSTANCE.callScreenDeadline(SystemClock.elapsedRealtime(), closeMinutes);
        clock.post(session);
    }

    @Override
    protected void onSaveInstanceState(Bundle saved) {
        super.onSaveInstanceState(saved);
        saved.putString("call-event", eventId);
        saved.putInt("call-prayer", prayer);
        saved.putBoolean("call-manual", manual);
        saved.putLong("call-close-at", closeAt);
    }

    @Override
    protected void onPause() {
        clock.removeCallbacksAndMessages(null);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        clock.removeCallbacksAndMessages(null);
        if (closeDialog != null) closeDialog.dismiss();
        super.onDestroy();
    }
}
