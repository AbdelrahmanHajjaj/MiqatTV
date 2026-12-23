package tv.miqat.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Date;
import java.util.Locale;

final class MiqatClockFace extends FrameLayout {
    static final float WIDTH = 440;
    static final float HEIGHT = 640;
    private static final int INK = Tokens.SCREENSAVER_TEXT;
    private static final int DIM = Tokens.SCREENSAVER_TEXT_DIM;
    private static final int NEXT = Tokens.SCREENSAVER_NEXT;
    private static final int LINE = Tokens.SCREENSAVER_ARCH_LINE;

    private final Outline outline;
    private final Text t;
    private final TextView clock, date, next, left, radioText;
    private final LinearLayout radioRow;
    private final RadioBars radioBars;
    private PrayerDay day;
    private long lastMinute = -1;

    MiqatClockFace(Context context, Text text) {
        super(context);
        t = text;
        Typeface ui = getResources().getFont(R.font.alexandria_regular);
        Typeface display = getResources().getFont(t.ar ? R.font.amiri_regular : R.font.marcellus_regular);

        outline = new Outline(context);
        addView(outline, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        clock = label(display, 110, INK);
        clock.setTextDirection(t.ar ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        date = label(ui, 24, DIM);
        View rule = new View(context);
        rule.setBackgroundColor(LINE);
        next = label(ui, 28, NEXT);
        next.setTextDirection(t.ar ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        left = label(ui, 24, DIM);
        col.addView(clock, wrap(0));
        col.addView(date, wrap(10));
        LinearLayout.LayoutParams ruleSize = new LinearLayout.LayoutParams(Ui.ipx(80), Math.max(1, Ui.ipx(1)));
        ruleSize.topMargin = Ui.ipx(28);
        ruleSize.bottomMargin = Ui.ipx(18);
        col.addView(rule, ruleSize);
        col.addView(next, wrap(10));
        col.addView(left, wrap(10));
        radioRow = new LinearLayout(context);
        radioRow.setGravity(Gravity.CENTER_VERTICAL);
        radioBars = new RadioBars(context, 3);
        radioBars.setColor(NEXT);
        radioRow.addView(radioBars, new LinearLayout.LayoutParams(Ui.ipx(22), Ui.ipx(20)));
        radioText = label(ui, 22, DIM);
        LinearLayout.LayoutParams radioSize = new LinearLayout.LayoutParams(-2, -2);
        radioSize.setMarginStart(Ui.ipx(12));
        radioRow.addView(radioText, radioSize);
        col.addView(radioRow, wrap(22));
        Screen.lineHeight(clock, 1f);
        clock.setTag("clock.time");
        date.setTag("clock.date");
        next.setTag("clock.next");
        FrameLayout.LayoutParams contentSize = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        contentSize.leftMargin = Ui.ipx(20);
        contentSize.rightMargin = Ui.ipx(20);
        contentSize.topMargin = Ui.ipx(156);
        addView(col, contentSize);
        setClipChildren(false);
    }

    PrayerDay prayerDay() { return day; }

    void reset() { day = null; }

    void update(Date now) {
        long minute = now.getTime() / 60_000;
        boolean arrived = day != null && Screen.secondsUntil(day.upcomingTime, now) == 0;
        if (day == null || arrived || minute != lastMinute) {
            lastMinute = minute;
            day = new PrayerDay(getContext(), arrived ? new Date(now.getTime() + 1000) : now);
            boolean h24 = Prefs.clock24(getContext());
            clock.setText(Screen.clock(t, now, h24, 0.35f, day.zone));
            Locale locale = t.ar ? Locale.forLanguageTag("ar-EG-u-nu-latn") : Locale.UK;
            String weekday = Screen.format(now, "EEEE", locale, day.zone);
            date.setText(t.d(weekday + t.sep() + day.hijriDay + " " + t.hijriMonths()[day.hijriMonth]));
            String[] names = t.prayerNamesFor(day.friday);
            PrayerIcon.set(next, day.upcomingIndex, names[day.upcomingIndex] + " " + Screen.clock(t, day.upcomingTime, h24, 1f, day.zone));
        }
        if (Double.isFinite(day.intervalStart)) outline.setProgress(
                tv.miqat.core.PrayerRules.INSTANCE.intervalProgress(day.intervalStart, day.upcomingTime.getTime(), now.getTime()));
        long seconds = Screen.secondsUntil(day.upcomingTime, now);
        left.setText(t.inMinutes((seconds + 59) / 60, Screen.duration(seconds, false)));
        boolean on = Radio.on();
        radioRow.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) {
            radioText.setText(t.join(t.station(Radio.station(getContext())), t.radioStatus(Radio.state())));
            radioBars.setLive(Radio.state() == Radio.PLAYING);
        }
    }

    private TextView label(Typeface font, float size, int color) {
        TextView label = new TextView(getContext());
        label.setTypeface(font);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.px(size));
        label.setTextColor(color);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        return label;
    }

    private LinearLayout.LayoutParams wrap(float top) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, -2);
        size.topMargin = Ui.ipx(top);
        return size;
    }

    private static final class Outline extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arc = new RectF();
        private int sweep;
        void setProgress(double progress) {
            int value = (int) Math.round(progress * 260);
            if (value != sweep) {
                sweep = value;
                invalidate();
            }
        }

        Outline(Context context) {
            super(context);
            p.setStyle(Paint.Style.STROKE);
            p.setColor(LINE);
        }

        @Override protected void onDraw(Canvas canvas) {
            float scale = getWidth() / WIDTH;
            p.setStrokeWidth(2 * scale);
            arc.set(6 * scale, 72 * scale, (WIDTH - 6) * scale, (WIDTH + 60) * scale);
            p.setColor(LINE);
            canvas.drawArc(arc, 140, 260, false, p);
            p.setColor(NEXT);
            canvas.drawArc(arc, 140, sweep, false, p);
        }
    }
}
