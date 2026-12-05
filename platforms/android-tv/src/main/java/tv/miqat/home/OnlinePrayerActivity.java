package tv.miqat.home;

import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Date;

/** A manual advisory snapshot, with no schedule/settings editor. */
public class OnlinePrayerActivity extends Screen {
    private FocusTile back, retry;
    private TextView metadata, status;
    private ScrollView report;
    private LinearLayout table;
    private OnlinePrayer request;
    private OnlinePrayer.Result result;
    private boolean requested, resumed, failed;

    @Override protected void onCreate(Bundle state) {
        requested = state != null;
        failed = requested;
        super.onCreate(state);
    }

    @Override protected void onResume() {
        super.onResume(); resumed = true;
        if (!requested) { requested = true; checkOnline(); }
        else renderReport();
    }

    @Override protected void onPause() {
        resumed = false; cancelRequest(); super.onPause();
    }

    @Override void build() {
        newRoot();
        float scale = Math.max(1, Ui.factor(this));
        LinearLayout page = new LinearLayout(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = Math.round(MeasureSpec.getSize(widthSpec) / scale) - 2 * Ui.ipx(96 / scale);
                int height = Math.round(MeasureSpec.getSize(heightSpec) / scale) - 2 * Ui.ipx(56 / scale);
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
            }
        };
        page.setOrientation(LinearLayout.VERTICAL);
        page.setClipChildren(false);

        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setClipChildren(false);
        back = new FocusTile(this, 36);
        back.setRest(Palette.LAPIS_800, Palette.LINE_SOFT, 2);
        Icon arrow = new Icon(this, Icon.BACK, 2f);
        back.addView(arrow, new FrameLayout.LayoutParams(Ui.ipx(32), Ui.ipx(32), Gravity.CENTER));
        back.setLook(f -> arrow.setColor(f ? Palette.LAPIS_900 : Palette.PLASTER_100));
        back.setContentDescription(t.back()); back.setOnClickListener(v -> finish());
        int actionHeight = Ui.ipx(72 + 2 * FocusTile.REACH);
        heading.addView(back, new LinearLayout.LayoutParams(actionHeight, actionHeight));
        TextView title = text(displayBold, 52, Palette.PLASTER_100);
        title.setText(t.checkOnline());
        LinearLayout.LayoutParams titleSize = new LinearLayout.LayoutParams(0, -2, 1);
        titleSize.setMarginStart(Ui.ipx(20));
        heading.addView(title, titleSize);
        page.addView(heading, new LinearLayout.LayoutParams(-1, -2));

        report = new ScrollView(this);
        report.setFocusable(false);
        report.setVerticalScrollBarEnabled(true);
        report.setScrollbarFadingEnabled(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        metadata = text(ui400, 24, Palette.MIST_400);
        content.addView(metadata, new LinearLayout.LayoutParams(-1, -2));
        status = text(ui400, 32, Palette.PLASTER_100);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        content.addView(status, new LinearLayout.LayoutParams(-1, -2));
        table = new LinearLayout(this); table.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tableSize = new LinearLayout.LayoutParams(-1, -2);
        tableSize.topMargin = Ui.ipx(20);
        content.addView(table, tableSize);
        TextView note = text(ui400, 24, Palette.MIST_400);
        note.setText(t.onlineAdvisory());
        LinearLayout.LayoutParams noteSize = new LinearLayout.LayoutParams(-1, -2);
        noteSize.topMargin = Ui.ipx(24);
        content.addView(note, noteSize);
        report.addView(content, new FrameLayout.LayoutParams(-1, -2));
        FrameLayout clip = new FrameLayout(this);
        clip.addView(report, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams reportSize = new LinearLayout.LayoutParams(-1, 0, 1);
        reportSize.topMargin = Ui.ipx(24);
        page.addView(clip, reportSize);

        retry = new FocusTile(this, 16);
        retry.setRest(Palette.LAPIS_800, Palette.LINE_SOFT, 2);
        TextView label = text(ui500, 28, Palette.PLASTER_100);
        label.setGravity(Gravity.CENTER); label.setText(t.checkOnline());
        retry.addView(label, new FrameLayout.LayoutParams(-1, -1));
        retry.setLook(f -> label.setTextColor(f ? Palette.LAPIS_900 : Palette.PLASTER_100));
        retry.setContentDescription(t.checkOnline()); retry.setOnClickListener(v -> checkOnline());
        LinearLayout.LayoutParams retrySize = new LinearLayout.LayoutParams(Ui.ipx(580 + 2 * FocusTile.REACH), actionHeight);
        retrySize.topMargin = Ui.ipx(16);
        page.addView(retry, retrySize);

        root.addView(page, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        renderReport(); setContentView(root); back.requestFocus();
    }

    private void checkOnline() {
        cancelRequest(); result = null; failed = false;
        report.scrollTo(0, 0);
        OnlinePrayer started = OnlinePrayer.current(this, new Date());
        request = started; renderReport(); back.requestFocus();
        new Thread(() -> {
            OnlinePrayer.Result value;
            try { value = started.load(); } catch (Exception error) { Log.w("MiqatOnlinePrayer", "Online prayer times could not be loaded", error); value = null; }
            OnlinePrayer.Result completed = value;
            tick.post(() -> complete(started, completed));
        }, "prayer-check").start();
    }

    private void cancelRequest() {
        OnlinePrayer previous = request; request = null;
        if (previous != null) { previous.cancel(); failed = true; }
    }

    private void complete(OnlinePrayer completed, OnlinePrayer.Result value) {
        if (request != completed || !resumed || isFinishing() || isDestroyed()) return;
        request = null; result = value; failed = value == null; renderReport();
    }

    private void renderReport() {
        if (table == null) return;
        readClockFormat();
        table.removeAllViews();
        status.setVisibility(result == null ? View.VISIBLE : View.GONE);
        status.setText(failed ? t.onlineUnavailable() : t.onlineLoading());
        table.setVisibility(result == null ? View.GONE : View.VISIBLE);
        metadata.setVisibility(result == null ? View.GONE : View.VISIBLE);
        retry.setVisibility(request == null && (failed || result != null) ? View.VISIBLE : View.GONE);
        if (result == null) return;
        OnlinePrayer source = result.source;
        metadata.setText(t.onlineContext(t.ar ? source.city.ar : source.city.en, source.method, source.school, source.day(), source.displayZone.getID()));
        reportRow(true, new String[] {"", t.onlineCalculated(), t.onlineReference(), t.onlineDifference()});
        for (int i = 0; i < 6; i++) {
            int delta = result.differences[i];
            reportRow(false, new String[] {t.prayerNames()[i], comparisonClock(result.calculated[i], source),
                comparisonClock(result.reference[i], source), t.d((delta > 0 ? "+" : "") + delta)});
        }
    }

    private String comparisonClock(double epoch, OnlinePrayer source) {
        Date instant = new Date((long) epoch);
        String time = clock(t, instant, h24, 1f, source.displayZone).toString();
        if (PrayerDay.civilDate(instant, source.displayZone).equals(source.date)) return time;
        return time + "\n" + gregorian(instant, source.displayZone);
    }

    private void reportRow(boolean heading, String[] values) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        if (!heading) row.setBackgroundColor(Palette.LAPIS_800);
        int[] weights = {300, 400, 400, 628};
        row.setMinimumHeight(Ui.ipx(66));
        for (int i = 0; i < values.length; i++) {
            TextView value = text(heading ? ui400 : ui500, heading ? 24 : 32, heading ? Palette.MIST_400 : Palette.PLASTER_100);
            value.setGravity(Gravity.CENTER); value.setText(values[i]);
            value.setPadding(Ui.ipx(10), Ui.ipx(8), Ui.ipx(10), Ui.ipx(8));
            if (!heading && i > 0) value.setTextDirection(View.TEXT_DIRECTION_LTR);
            row.addView(value, new LinearLayout.LayoutParams(0, -2, weights[i]));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.ipx(4); table.addView(row, lp);
    }

    @Override void onTick() {}

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (key == KeyEvent.KEYCODE_BACK) { if (event.getAction() == KeyEvent.ACTION_UP) finish(); return true; }
        if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                int direction = key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1;
                if (retry.isFocused() && direction < 0) back.requestFocus();
                else if (report.canScrollVertically(direction)) report.scrollBy(0, direction * report.getHeight() / 2);
                else if (direction > 0 && retry.getVisibility() == View.VISIBLE) retry.requestFocus();
            }
            return true;
        }
        if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) return true;
        return super.dispatchKeyEvent(event);
    }
}
