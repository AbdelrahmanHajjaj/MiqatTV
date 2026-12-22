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
            PhoneStore settings = PhoneStore.read(this).scenic();
            setVolumeControlStream(PhonePlayback.attributes(settings).getVolumeControlStream());
            if (!manual && !settings.value("reminders.full-screen").equals("true")) {
                finish();
                return;
            }
            volumeKeys = settings.value("reminders.volume-keys").equals("true");
            closeMinutes = settings.number("reminders.close");
            JSONObject colors = settings.colors();
            ground = Color.parseColor(colors.getString("lapis-900"));
            ink = Color.parseColor(colors.getString("plaster-100"));
            accent = Color.parseColor(colors.getString("gold-400"));
            getWindow().setStatusBarColor(ground);
            getWindow().setNavigationBarColor(ground);
            LinearLayout shell = new LinearLayout(this);
            shell.setOrientation(LinearLayout.VERTICAL);
            shell.setBackground(PhoneMediaArtwork.adhanScreen(this, settings, prayer));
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
            boolean arabic = PhoneAlarms.arabic(this);
            double prayerTime = PhonePlayback.currentPrayerTime(eventId);
            TextView title = label(
                    content,
                    eventId != null && eventId.startsWith("phone:test:")
                            ? PhoneAlarms.text(this, "phone_test_adhan")
                            : settings.prayerName(prayer, prayerTime > 0 ? prayerTime : System.currentTimeMillis(), arabic),
                    34,
                    ink);
            title.setTag("adhan.prayer");
            title.setPadding(0, 0, 0, 0);
            if (prayerTime > 0 && !eventId.startsWith("phone:test:")) {
                TextView when = label(content, PhoneTime.at(this, settings, prayerTime, arabic), 20, ink);
                when.setPadding(0, 0, 0, padding / 2);
            }
            TextView call = label(content, settings.data.source.getString("adhanCall"), 28, accent);
            call.setTypeface(getResources().getFont(R.font.amiri_bold));
            call.setTextDirection(View.TEXT_DIRECTION_RTL);
            call.setPadding(0, 0, 0, 0);
            playbackStatus = label(content, PhoneAlarms.text(this, "phone_playing"), 14, ink);
            playbackStatus.setTag("adhan.playback-status");
            LinearLayout footer = new LinearLayout(this);
            footer.setOrientation(LinearLayout.VERTICAL);
            footer.setGravity(Gravity.CENTER_HORIZONTAL);
            footer.setPadding(padding, 0, padding, padding / 2);
            footer.setTag("adhan.actions");
            shell.addView(footer, new LinearLayout.LayoutParams(-1, -2));
            android.content.SharedPreferences player = getSharedPreferences("adhan-player", MODE_PRIVATE);
            TextView shape = label(footer, "", 14, accent);
            shape.setTag("adhan.shape");
            shape.setMinHeight(padding * 2);
            shape.setGravity(Gravity.CENTER);
            shape.setPadding(padding, 0, padding, 0);
            LinearLayout.LayoutParams shapeSize = new LinearLayout.LayoutParams(-2, -2);
            shapeSize.bottomMargin = padding / 2;
            shape.setLayoutParams(shapeSize);
            android.graphics.drawable.GradientDrawable chip = new android.graphics.drawable.GradientDrawable();
            chip.setCornerRadius(padding);
            chip.setColor((ground & 0xffffff) | 0xaa000000);
            chip.setStroke(Math.max(1, padding / 22), (accent & 0xffffff) | 0x66000000);
            shape.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf((accent & 0xffffff) | 0x34000000), chip, null));
            Runnable updateFrame = () -> {
                boolean circle = player.getBoolean("circle", false);
                content.setBackground(PhoneMediaArtwork.frame(ground, accent, circle));
                shape.setText(circle ? (arabic ? "عرض المحراب" : "Show mihrab") : (arabic ? "عرض الدائرة" : "Show circle"));
            };
            shape.setOnClickListener(v -> {
                player.edit().putBoolean("circle", !player.getBoolean("circle", false)).apply();
                updateFrame.run();
            });
            updateFrame.run();
            Button stop = new Button(this);
            stop.setTag("adhan.stop-close");
            stop.setAllCaps(false);
            stop.setText(PhoneAlarms.text(this, "phone_stop_close"));
            stop.setTextColor(ground);
            stop.setTextSize(17);
            stop.setTypeface(getResources().getFont(R.font.alexandria_regular));
            stop.setPadding(padding, padding / 2, padding, padding / 2);
            stop.setMinHeight(Math.round(padding * 2.4f));
            android.graphics.drawable.GradientDrawable pill = new android.graphics.drawable.GradientDrawable();
            pill.setCornerRadius(padding * 2f);
            pill.setColor(accent);
            stop.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf((ground & 0xffffff) | 0x34000000), pill, null));
            stop.setOnClickListener(v -> stopAndClose());
            footer.addView(stop, new LinearLayout.LayoutParams(-1, -2));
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
