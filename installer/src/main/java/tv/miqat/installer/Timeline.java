package tv.miqat.installer;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.BooleanSupplier;

/**
 * Steps as a list, each with a mark. The three states that matter: WAITING (init: not set on the TV), DONE (set by
 * the installer, not yet confirmed) and CHECKED (confirmed on the TV itself). Plus WORKING, FAILED, and SKIPPED
 * for an optional step this TV has no use for.
 */
public final class Timeline extends LinearLayout {
    public enum State { WAITING, WORKING, DONE, CHECKED, FAILED, SKIPPED }

    private final Mark[] marks;
    private final TextView[] labels, notes;
    private final InstallerPalette palette;

    Timeline(Context c, String... steps) {
        this(c, Ui.palette(c), () -> Ui.motion(c), steps);
    }

    public Timeline(Context c, InstallerPalette palette, BooleanSupplier motion, String... steps) {
        super(c);
        this.palette = palette;
        Ui.init(c);
        setOrientation(VERTICAL);
        android.graphics.drawable.GradientDrawable bg = Ui.round(palette.surface, 18, c);
        bg.setStroke(Ui.dp(c, 1), palette.lineSoft);
        setBackground(bg);
        int pad = Ui.dp(c, 18);
        setPadding(pad, pad, pad, pad);
        marks = new Mark[steps.length];
        labels = new TextView[steps.length];
        notes = new TextView[steps.length];
        for (int i = 0; i < steps.length; i++) {
            LinearLayout row = Ui.row(c);
            row.setGravity(Gravity.TOP);
            row.setPadding(0, Ui.dp(c, i == 0 ? 0 : 6), 0, Ui.dp(c, 6));
            marks[i] = new Mark(c, palette, motion);
            int s = Ui.dp(c, 22);
            LayoutParams mp = new LayoutParams(s, s);
            mp.setMarginEnd(Ui.dp(c, 14));
            row.addView(marks[i], mp);
            LinearLayout words = Ui.column(c);
            labels[i] = Ui.text(c, steps[i], palette.muted, 15, Ui.medium());
            labels[i].setPadding(0, Ui.dp(c, 2), 0, 0);
            words.addView(labels[i]);
            notes[i] = Ui.small(c, "");
            notes[i].setTextColor(palette.muted);
            notes[i].setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            notes[i].setVisibility(GONE);
            words.addView(notes[i], Ui.wide(c, 4));
            row.addView(words, Ui.fill(c));
            addView(row, Ui.wide(c, 0));
        }
    }

    public void set(int i, State s) {
        marks[i].set(s);
        labels[i].setTextColor(s == State.WAITING || s == State.SKIPPED ? palette.muted : s == State.FAILED ? Ui.CORAL : palette.ink);
        if (s != State.WORKING) note(i, null);
    }

    public void progress(int i, int percent) {
        marks[i].progress(Math.max(0, Math.min(100, percent)));
    }

    /** A lone spinning mark, for "waiting for…" lines. */
    static View spinner(Context c) {
        return mark(c, State.WORKING);
    }

    /** A standalone mark, for rows that aren't in a Timeline (remote buttons); change it with {@link #setMark}. */
    static View mark(Context c, State s) {
        Mark m = new Mark(c, Ui.palette(c), () -> Ui.motion(c));
        m.set(s);
        return m;
    }

    static void setMark(View mark, State s) {
        if (mark instanceof Mark) ((Mark) mark).set(s);
    }

    /** "○ Not set · ◉ Set · ✓ Checked on the TV", so the marks read without guessing. */
    static View legend(Context c) {
        LinearLayout row = Ui.row(c);
        row.setGravity(Gravity.CENTER);
        State[] states = {State.WAITING, State.DONE, State.CHECKED};
        int[] names = {R.string.state_init, R.string.state_done, R.string.state_checked};
        for (int i = 0; i < states.length; i++) {
            LayoutParams mp = new LayoutParams(Ui.dp(c, 14), Ui.dp(c, 14));
            mp.setMarginStart(Ui.dp(c, i == 0 ? 0 : 14));
            mp.setMarginEnd(Ui.dp(c, 6));
            row.addView(mark(c, states[i]), mp);
            row.addView(Ui.text(c, c.getString(names[i]), Ui.palette(c).muted, 12, Ui.medium()));
        }
        return row;
    }

    boolean hasNote(int i) {
        return notes[i].getVisibility() == VISIBLE;
    }

    public void note(int i, String text) {
        if (!java.util.Objects.equals(notes[i].getText().toString(), text == null ? "" : text)) {
            notes[i].setText(text);
        }
        notes[i].setVisibility(text == null ? GONE : VISIBLE);
    }

    private static final class Mark extends View {
        private State state = State.WAITING;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path tick = new Path();
        private final ValueAnimator spin = ValueAnimator.ofFloat(0, 360);
        private final InstallerPalette palette;
        private final BooleanSupplier motion;
        private Integer percent;
        private float angle;

        Mark(Context c, InstallerPalette palette, BooleanSupplier motion) {
            super(c);
            this.palette = palette;
            this.motion = motion;
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            spin.setDuration(900);
            spin.setRepeatCount(ValueAnimator.INFINITE);
            spin.setInterpolator(new LinearInterpolator());
            spin.addUpdateListener(a -> {
                angle = (float) a.getAnimatedValue();
                invalidate();
            });
        }

        void set(State s) {
            if (state != s) percent = null;
            state = s;
            if (s == State.WORKING && percent == null && motion.getAsBoolean()) {
                if (!spin.isStarted()) spin.start();
            } else {
                spin.cancel();
            }
            invalidate();
        }

        void progress(int value) {
            percent = value;
            spin.cancel();
            invalidate();
        }

        @Override protected void onDetachedFromWindow() {
            spin.cancel();
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), sw = w * 0.1f;
            r.set(sw, sw, w - sw, h - sw);
            p.setStrokeWidth(sw);
            switch (state) {
                case WAITING:
                    p.setStyle(Paint.Style.STROKE);
                    p.setColor(Ui.alpha(palette.muted, 0x66));
                    c.drawOval(r, p);
                    break;
                case WORKING:
                    p.setStyle(Paint.Style.STROKE);
                    p.setColor(palette.raised);
                    c.drawOval(r, p);
                    p.setColor(palette.accent);
                    if (percent == null) c.drawArc(r, angle - 90, 100, false, p);
                    else c.drawArc(r, -90, 3.6f * percent, false, p);
                    break;
                case DONE:
                    // Set, not yet confirmed: a gold ring with a dot.
                    p.setStyle(Paint.Style.STROKE);
                    p.setColor(palette.accent);
                    c.drawOval(r, p);
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(w / 2f, h / 2f, w * 0.17f, p);
                    break;
                case CHECKED:
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(palette.accent);
                    c.drawOval(r, p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setColor(palette.ground);
                    p.setStrokeWidth(w * 0.12f);
                    tick.reset();
                    tick.moveTo(w * 0.3f, h * 0.52f);
                    tick.lineTo(w * 0.45f, h * 0.66f);
                    tick.lineTo(w * 0.71f, h * 0.38f);
                    c.drawPath(tick, p);
                    break;
                case FAILED:
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(Ui.CORAL);
                    c.drawOval(r, p);
                    p.setStyle(Paint.Style.STROKE);
                    p.setColor(palette.ground);
                    p.setStrokeWidth(w * 0.12f);
                    c.drawLine(w * 0.36f, h * 0.36f, w * 0.64f, h * 0.64f, p);
                    c.drawLine(w * 0.64f, h * 0.36f, w * 0.36f, h * 0.64f, p);
                    break;
                case SKIPPED:
                    p.setStyle(Paint.Style.STROKE);
                    p.setColor(palette.muted);
                    c.drawOval(r, p);
                    c.drawLine(w * 0.34f, h * 0.5f, w * 0.66f, h * 0.5f, p);
                    break;
            }
        }
    }
}
