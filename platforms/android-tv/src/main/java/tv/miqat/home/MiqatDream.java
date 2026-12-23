package tv.miqat.home;

import android.annotation.SuppressLint;
import android.os.Handler;
import android.os.Looper;
import android.service.dreams.DreamService;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;
import java.util.Date;
import java.util.Random;

public class MiqatDream extends DreamService {
    private static final long DRIFT_MS = 60_000, FADE_MS = 800;
    static boolean running;
    private static WeakReference<MiqatDream> shown = new WeakReference<>(null);

    static void wake() {
        MiqatDream dream = shown.get();
        if (running && dream != null) dream.wakeUp();
    }

    private final Handler tick = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private MiqatClockFace group;
    private long lastDrift, dreamStart;
    private boolean dark;

    private final Runnable everySecond = new Runnable() {
        @Override public void run() {
            render();
            long now = System.currentTimeMillis();
            if (now - lastDrift >= DRIFT_MS) drift(true);
            tick.postDelayed(this, 1000 - (now % 1000) + 5);
        }
    };

    @Override
    @SuppressLint("RtlHardcoded")
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        setScreenBright(false);
        Ui.init(this);
        Text text = Screen.loadText(this);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Tokens.SCREENSAVER_GROUND);
        root.setLayoutDirection(text.ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        root.setClipChildren(false);

        group = new MiqatClockFace(this, text);
        group.setPivotX(0);
        group.setPivotY(0);
        group.setScaleX(Ui.factor(this));
        group.setScaleY(Ui.factor(this));
        // The drift coordinates are physical, so the anchor must stay left in RTL.
        root.addView(group, new FrameLayout.LayoutParams(
            Ui.ipx(MiqatClockFace.WIDTH), Ui.ipx(MiqatClockFace.HEIGHT), Gravity.TOP | Gravity.LEFT));
        setContentView(root);
        place(1140, 250);
        lastDrift = System.currentTimeMillis();
    }

    @Override public void onDreamingStarted() {
        super.onDreamingStarted();
        running = true;
        shown = new WeakReference<>(this);
        ((CompanionApplication) getApplication()).dreaming(true);
        group.reset();
        dreamStart = System.currentTimeMillis();
        tick.removeCallbacks(everySecond);
        everySecond.run();
    }

    @Override public void onDreamingStopped() {
        stop();
        super.onDreamingStopped();
    }

    @Override public void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    private void stop() {
        running = false;
        ((CompanionApplication) getApplication()).dreaming(false);
        setDark(false);
        tick.removeCallbacks(everySecond);
    }

    private void render() {
        Date now = new Date();
        PrayerDay day = group.prayerDay();
        if (day != null && Reminders.dueCall(this, day, now) >= 0) {
            running = false;
            wakeUp();
            return;
        }
        group.update(now);
        int minutes = Prefs.radioScreenOff(this);
        boolean due = Radio.on() && minutes >= 0 && now.getTime() - dreamStart >= minutes * 60_000L;
        if (due != dark) setDark(due);
    }

    private void setDark(boolean on) {
        if (dark == on) return;
        dark = on;
        if (on && ScreenOffActivity.audioOnly(this)) return;
        if (group != null) group.setVisibility(on ? View.INVISIBLE : View.VISIBLE);
        if (getWindow() != null) {
            WindowManager.LayoutParams window = getWindow().getAttributes();
            window.screenBrightness = on ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF
                : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
            getWindow().setAttributes(window);
        }
    }

    private void drift(boolean animate) {
        lastDrift = System.currentTimeMillis();
        float x = 96 + random.nextFloat() * (1920 - 2 * 96 - MiqatClockFace.WIDTH * Ui.factor(this));
        float y = 56 + random.nextFloat() * (1080 - 2 * 56 - MiqatClockFace.HEIGHT * Ui.factor(this));
        if (!animate) {
            place(x, y);
            return;
        }
        group.animate().alpha(0f).setDuration(FADE_MS).withEndAction(() -> {
            place(x, y);
            group.animate().alpha(1f).setDuration(FADE_MS).start();
        }).start();
    }

    private void place(float x, float y) {
        group.setTranslationX(Ui.px(x));
        group.setTranslationY(Ui.px(y));
    }
}
