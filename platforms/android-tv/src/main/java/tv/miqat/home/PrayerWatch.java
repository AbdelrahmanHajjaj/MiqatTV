package tv.miqat.home;

import android.accessibilityservice.AccessibilityService;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Date;

/**
 * Watches the clock from the remote buttons service, which the system keeps running whatever app is in front:
 * the reminder before each prayer (Home's own card, or a banner over other apps) and the call screen when the
 * time begins. The banner is an accessibility overlay, so it needs no overlay permission; it never takes focus
 * or touches and hides after 12 s (design/ApproachVideo.dc.html).
 */
final class PrayerWatch {
    private static final long CHECK_MS = 15_000;
    private static final int BANNER_SECONDS = 12;

    private final AccessibilityService service;
    private final Handler handler = new Handler(Looper.getMainLooper());
    /**
     * "prayer index:time" of the last reminder, call and spoken announcement, so each happens once. Saved, because
     * the system restarts this service (low memory, TCL's background manager) and a fresh one would repeat them.
     */
    private String reminded, called, announced;
    private View banner;
    private Runnable pendingTest;
    private boolean testBanner;
    private final Runnable dismissBanner = this::hideBanner;

    private final Runnable check = new Runnable() {
        @Override
        public void run() {
            check();
            handler.postDelayed(this, CHECK_MS);
        }
    };

    PrayerWatch(AccessibilityService service) {
        this.service = service;
        reminded = Prefs.of(service).getString("reminded", "");
        called = Prefs.of(service).getString("called", "");
        announced = Prefs.of(service).getString("announced", "");
    }

    void start() {
        handler.removeCallbacks(check);
        handler.post(check);
    }

    void stop() {
        handler.removeCallbacksAndMessages(null);
        pendingTest = null;
        hideBanner();
    }

    private void check() {
        PowerManager pm = service.getSystemService(PowerManager.class);
        Date now = new Date();
        boolean asleep = pm != null && !pm.isInteractive();
        RemoteKeys.tickDock(now, asleep);
        // Asleep: nothing to show, unless the radio plays with the screen off (TCL Audio Only); then the call
        // still comes, waking the screen.
        if (!Prefs.scheduledAlerts(service) || asleep && !Radio.on()) return;
        PrayerDay day = new PrayerDay(service, now);

        int call = Reminders.dueCall(service, day, now);
        if (call >= 0) {
            String key = call + ":" + day.times[call].getTime();
            // While Miqat's screensaver runs it wakes itself for the call; open the screen once it has gone.
            if (!key.equals(called) && !MiqatDream.running) {
                called = key;
                Prefs.of(service).edit().putString("called", key).apply();
                openCall(call, day.times[call], true);
            }
            return;
        }
        // No call for a prayer whose adhan is off: just say that its time has begun (also with the screen off).
        int quiet = Reminders.dueAnnounce(service, day, now);
        if (quiet >= 0) {
            String key = quiet + ":" + day.times[quiet].getTime();
            if (!key.equals(announced)) {
                announced = key;
                Prefs.of(service).edit().putString("announced", key).apply();
                Announce.now(service, quiet, day.friday);
            }
        }
        if (asleep) return;
        if (Reminders.dueReminder(service, day, now)) {
            String key = day.nextIndex + ":" + day.nextTime.getTime();
            if (key.equals(reminded) || MiqatDream.running) return;
            reminded = key;
            Prefs.of(service).edit().putString("reminded", key).apply();
            if (Reminders.home != null) Reminders.home.showReminder();
            else showBanner(day, now);
            if (Prefs.remindVoice(service)) Announce.before(service, day.nextIndex, day.friday);
        }
    }

    private void openCall(int prayer, Date time, boolean scheduled) {
        if (scheduled) cancelTest();
        RemoteKeys.hideDock();
        hideBanner();
        wakeScreen();
        Intent i = new Intent(service, NowActivity.class)
            .putExtra("prayer", prayer)
            .putExtra("time", time.getTime())
            .putExtra(NowActivity.SCHEDULED_CALL, scheduled)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            service.startActivity(i);
        } catch (RuntimeException failure) {
            Log.w("MiqatPrayerWatch", "Prayer call screen could not be opened", failure);
        }
    }

    /** Wake out of screensavers as well as TCL Audio Only so the call can become visible. */
    private void wakeScreen() {
        PowerManager pm = service.getSystemService(PowerManager.class);
        // Dreaming is still "interactive", so do not skip this bounded fallback in that state.
        // NowActivity also requests turnScreenOn: some TV firmware ignores app wake locks during dreams.
        if (pm == null) return;
        try {
            @SuppressWarnings("deprecation")
            PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE, "miqat:call");
            wl.acquire(5000);
        } catch (RuntimeException failure) {
            Log.w("MiqatPrayerWatch", "Screen wake lock was refused", failure);
        }
    }

    // ---------------------------------------------------------------- banner

    void showBanner(PrayerDay day, Date now) {
        showBanner(day, day.nextIndex, day.nextTime, now, false);
    }

    @SuppressLint("RtlHardcoded")
    private boolean showBanner(PrayerDay day, int prayer, Date time, Date now, boolean preview) {
        hideBanner();
        Appearance.load(service);
        Ui.init(service);
        Text t = Screen.loadText(service);
        boolean h24 = Prefs.clock24(service);
        Typeface ui = service.getResources().getFont(R.font.alexandria_regular);
        Typeface display = service.getResources().getFont(t.ar ? R.font.amiri_bold : R.font.marcellus_regular);

        boolean large = Prefs.of(service).getBoolean("large_reminder_card", false);
        LinearLayout card = new LinearLayout(service);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setLayoutDirection(t.ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        card.setPadding(Ui.ipx(28), Ui.ipx(24), Ui.ipx(28), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColors(new int[]{Palette.LAPIS_800, Palette.LAPIS_950});
        bg.setCornerRadius(Ui.px(34));
        bg.setStroke(Ui.ipx(2), Palette.GOLD_400_60);
        card.setBackground(bg);
        card.setClipToOutline(true);
        card.setClipToPadding(false);

        LinearLayout row = new LinearLayout(service);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout words = new LinearLayout(service);
        words.setOrientation(LinearLayout.VERTICAL);
        String[] names = t.prayerNamesFor(day.friday);
        long minutes = Reminders.minutesLeft(time, now);
        TextView label = text(ui, 20, Palette.MIST_400, t.apLabel());
        if (!t.ar) label.setLetterSpacing(0.2f);
        TextView title = text(display, large ? 60 : 44, Palette.PLASTER_100,
            t.apTitle(names[prayer], minutes, Screen.duration(Screen.secondsUntil(time, now), false)));
        PrayerIcon.set(title, prayer, title.getText());
        TextView sub = text(ui, large ? 30 : 22, Palette.MIST_400, t.apSub(Screen.clock(t, time, h24, 1f, day.zone)));
        words.addView(label);
        words.addView(title);
        words.addView(sub);
        Screen.lineHeight(title, 1.1f);
        ((LinearLayout.LayoutParams) sub.getLayoutParams()).topMargin = Ui.ipx(4);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(0, -2, 1);
        row.addView(words, wlp);
        card.addView(row);

        // The time left before it hides, emptying toward the start side.
        FrameLayout track = new FrameLayout(service);
        track.setBackgroundColor(Palette.BANNER_TRACK);
        View fill = new View(service);
        fill.setBackgroundColor(Palette.GOLD_400);
        track.addView(fill, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, Ui.ipx(6));
        tlp.topMargin = Ui.ipx(18);
        tlp.setMarginStart(-Ui.ipx(28));
        tlp.setMarginEnd(-Ui.ipx(28));
        card.addView(track, tlp);

        View content = Ui.sizedPanel(card);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
            Math.round(Ui.ipx(large ? 880 : 640) * Ui.factor(service)), WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT);
        // Top end: the left in Arabic, the right in English.
        lp.gravity = Gravity.TOP | (t.ar ? Gravity.LEFT : Gravity.RIGHT);
        lp.x = Ui.ipx(96);
        lp.y = Ui.ipx(56);
        WindowManager wm = service.getSystemService(WindowManager.class);
        try {
            wm.addView(content, lp);
        } catch (RuntimeException failure) {
            Log.w("MiqatPrayerWatch", "Prayer banner could not be shown", failure);
            return false;
        }
        banner = content;
        testBanner = preview;
        fill.post(() -> {
            fill.setPivotX(t.ar ? fill.getWidth() : 0);
            fill.animate().scaleX(0f).setDuration(BANNER_SECONDS * 1000L).setInterpolator(null).start();
        });
        handler.postDelayed(dismissBanner, BANNER_SECONDS * 1000L);
        return true;
    }

    void hideBanner() {
        handler.removeCallbacks(dismissBanner);
        testBanner = false;
        if (banner == null) return;
        try {
            service.getSystemService(WindowManager.class).removeView(banner);
        } catch (RuntimeException failure) {
            Log.w("MiqatPrayerWatch", "Prayer banner could not be removed", failure);
        }
        banner = null;
    }

    private TextView text(Typeface tf, float size, int color, CharSequence s) {
        TextView v = new TextView(service);
        v.setTypeface(tf);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.px(size));
        v.setTextColor(color);
        v.setText(s);
        return v;
    }

    // ---------------------------------------------------------------- testing

    boolean previewBanner(int prayer) {
        if (banner != null && !testBanner) return false;
        PrayerDay day = new PrayerDay(service, new Date());
        Date time = day.times[prayer];
        return showBanner(day, prayer, time, Reminders.previewStart(service, time), true);
    }

    void scheduleTest(int prayer) {
        cancelTest();
        pendingTest = () -> {
            pendingTest = null;
            PowerManager power = service.getSystemService(PowerManager.class);
            CompanionApplication app = (CompanionApplication) service.getApplication();
            if (power != null && power.isInteractive() && !(app.activity() instanceof NowActivity)) {
                try {
                    service.startActivity(AdhanPreviewActivity.intent(service, prayer, false).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (android.content.ActivityNotFoundException | SecurityException failure) {
                    Log.w("MiqatPrayerWatch", "Scheduled Adhan preview could not start", failure);
                }
            }
        };
        handler.postDelayed(pendingTest, tv.miqat.core.ReminderRules.TEST_BACKGROUND_DELAY_MS);
    }

    void cancelTest() {
        if (pendingTest != null) handler.removeCallbacks(pendingTest);
        pendingTest = null;
        if (testBanner) hideBanner();
    }

    /**
     * For checking on the TV without waiting for a prayer: the banner (with the spoken reminder, if on), the call
     * screen, or the spoken «حان الآن موعد صلاة …» for the next prayer, after a delay to switch to another app
     * first. From Home: `am start -n tv.miqat.home/.MainActivity --es test banner|call|announce`.
     */
    void test(String kind, long delayMs) {
        handler.postDelayed(() -> {
            Date now = new Date();
            PrayerDay day = new PrayerDay(service, now);
            if ("dock".equals(kind)) { RemoteKeys.toggleDock(); }
            else if ("inputs".equals(kind)) { RemoteKeys.showInputs(); }
            else if ("call".equals(kind)) {
                openCall(day.nextIndex, day.nextTime, false);
            } else if ("announce".equals(kind)) {
                Announce.now(service, day.nextIndex, day.friday);
            } else {
                showBanner(day, now);
                if (Prefs.remindVoice(service)) Announce.before(service, day.nextIndex, day.friday);
            }
        }, delayMs);
    }
}
