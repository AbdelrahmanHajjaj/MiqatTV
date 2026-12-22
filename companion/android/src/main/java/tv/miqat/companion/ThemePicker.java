package tv.miqat.companion;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Theme, colour and background tiles for Appearance and widgets. */
final class ThemePicker {
    private static final String PRESET = "appearance.preset", THEME = "appearance.theme";
    private final MainActivity a;

    ThemePicker(MainActivity activity) {
        a = activity;
    }

    /** One row of choices to swipe through, opened at the current one. */
    void row(LinearLayout parent, String id, String selected, boolean checked, PhoneStore base,
             BiConsumer<String, String> changed) throws Exception {
        rail(parent, id, a.phoneUi.data.options(a.phoneUi.data.controls.get(id)), selected, checked, base, changed);
    }

    /** A widget's choices, led by Match Miqat. */
    void widget(LinearLayout parent, String id, String selected, Consumer<String> changed) throws Exception {
        List<String> options = new ArrayList<>(a.phoneUi.data.options(a.phoneUi.data.controls.get(id)));
        if (id.equals("appearance.background")) {
            Set<String> bundled = new HashSet<>(Set.of("plain"));
            JSONArray scenes = a.phoneUi.data.source.getJSONObject("backgroundArt").getJSONArray("scenes");
            for (int i = 0; i < scenes.length(); i++) bundled.add(scenes.getString(i));
            options.retainAll(bundled);
        }
        options.remove("custom");
        options.add(0, "app");
        rail(parent, id, options, selected, true, a.phoneUi.settings, (option, background) -> changed.accept(option));
    }

    private void rail(LinearLayout parent, String id, List<String> options, String selected, boolean checked,
                      PhoneStore base, BiConsumer<String, String> changed) throws Exception {
        HorizontalScrollView scroll = new HorizontalScrollView(a);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setTag("phone." + id);
        LinearLayout track = new LinearLayout(a);
        track.setPadding(a.views.dp(2), a.views.dp(4), a.views.dp(2), a.views.dp(8));
        scroll.addView(track);
        parent.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        for (String option : options) {
            LinearLayout tile = tile(track, id, option, checked && option.equals(selected), base, changed);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(a.views.dp(id.equals(PRESET) ? 132 : 104), -2);
            size.setMarginEnd(a.views.dp(8));
            tile.setLayoutParams(size);
            if (option.equals(selected)) scroll.post(() -> scroll.scrollTo(
                    Math.max(0, tile.getLeft() - (scroll.getWidth() - tile.getWidth()) / 2), 0));
        }
    }

    private LinearLayout tile(ViewGroup parent, String id, String option, boolean selected, PhoneStore base,
                              BiConsumer<String, String> changed) throws Exception {
        boolean preset = id.equals(PRESET);
        String background = preset ? PhoneAppearance.presetBackground(base.data, option) : null;
        boolean unchanged = option.equals("app") || option.equals("custom") && base.value(PhoneTheme.STORAGE).isEmpty();
        PhoneStore candidate = unchanged ? base : base.changed(preset
                ? Map.of(PRESET, option, THEME, option, "appearance.background", background) : Map.of(id, option));
        LinearLayout tile = a.views.column();
        parent.addView(tile);
        LinearLayout art = a.phoneUi.appearance.hero(tile, candidate, PhoneBackdrop.Size.TILE);
        JSONObject colors = candidate.colors();
        if (id.equals(THEME)) {
            // Colours alone: picking them leaves the background as it is.
            art.setBackground(null);
            ((View) art.getParent()).setBackground(a.views.background(Color.parseColor(colors.getString("lapis-900")), 14));
            art.setMinimumHeight(a.views.dp(42));
            art.setPadding(a.views.dp(6), a.views.dp(10), a.views.dp(6), a.views.dp(6));
            swatches(art, colors);
        } else {
            art.setPadding(0, 0, 0, 0);
            // No text sits on a background tile, so its artwork needs no veil.
            if (!preset) art.setBackground(null);
            View picture = preset ? new Miniature(candidate) : new View(a);
            art.addView(picture, new LinearLayout.LayoutParams(-1, a.views.dp(preset ? 98 : 60)));
        }
        String label = option.equals("app") ? a.t("widget_match_app") : a.phoneUi.value(preset ? THEME : id, option);
        TextView name = a.views.text(label, 12, selected ? a.accent : a.ink);
        name.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        name.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        name.setPadding(0, a.views.dp(2), 0, 0);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tile.addView(name);
        tile.setBackground(a.views.background(a.surface, 16));
        tile.setPadding(a.views.dp(4), a.views.dp(4), a.views.dp(4), a.views.dp(6));
        tile.setTag("phone." + id + ".option." + option);
        tile.setContentDescription(label);
        tile.setFocusable(true);
        tile.setSelected(selected);
        if (selected) {
            GradientDrawable border = a.views.background(Color.TRANSPARENT, 16);
            border.setStroke(a.views.dp(3), a.accent);
            tile.setForeground(border);
        }
        tile.setOnClickListener(v -> changed.accept(option, background));
        return tile;
    }

    private void swatches(LinearLayout art, JSONObject colors) throws JSONException {
        LinearLayout row = a.views.horizontal(art);
        for (String color : new String[] {"gold-400", "plaster-100", "mist-400"}) {
            View swatch = new View(a);
            swatch.setBackground(a.views.background(Color.parseColor(colors.getString(color)), 6));
            LinearLayout.LayoutParams block = new LinearLayout.LayoutParams(0, a.views.dp(18), 1);
            block.setMarginEnd(a.views.dp(4));
            row.addView(swatch, block);
        }
    }

    /** Home in small: the countdown ring over the theme's scene, then its prayer list. */
    private final class Miniature extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int ring, page, panel, ink, muted, accent;

        Miniature(PhoneStore settings) throws Exception {
            super(a);
            JSONObject scene = a.phoneUi.appearance.heroTone(settings).colors(), colors = settings.colors();
            ring = Color.parseColor(scene.getString("gold-400"));
            page = Color.parseColor(colors.getString("lapis-900"));
            panel = Color.parseColor(colors.getString("lapis-800"));
            ink = Color.parseColor(colors.getString("plaster-100"));
            muted = Color.parseColor(colors.getString("mist-400"));
            accent = Color.parseColor(colors.getString("gold-400"));
        }

        @Override protected void onDraw(Canvas canvas) {
            float width = getWidth(), height = getHeight(), dp = height / 74;
            float fold = height * .56f, radius = 13 * dp, middle = width / 2, centre = fold / 2;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3 * dp);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor((ring & 0xffffff) | 0x44000000);
            canvas.drawCircle(middle, centre, radius, paint);
            paint.setColor(ring);
            canvas.drawArc(middle - radius, centre - radius, middle + radius, centre + radius, -90, 250, false, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(page);
            canvas.drawRect(0, fold, width, height, paint);
            float inset = 6 * dp;
            paint.setColor(panel);
            canvas.drawRoundRect(inset, fold + 4 * dp, width - inset, height - 4 * dp, 5 * dp, 5 * dp, paint);
            line(canvas, fold + 9 * dp, accent, .34f, dp);
            line(canvas, fold + 15 * dp, ink, .26f, dp);
            line(canvas, fold + 21 * dp, muted, .3f, dp);
        }

        /** A prayer name at the start and its time at the end. */
        private void line(Canvas canvas, float y, int color, float length, float dp) {
            float edge = 12 * dp, space = getWidth() - 2 * edge, name = space * length, time = space * .2f;
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            paint.setColor(color);
            bar(canvas, rtl ? getWidth() - edge - name : edge, y, name, dp);
            bar(canvas, rtl ? edge : getWidth() - edge - time, y, time, dp);
        }

        private void bar(Canvas canvas, float x, float y, float width, float dp) {
            canvas.drawRoundRect(x, y - 1.3f * dp, x + width, y + 1.3f * dp, 1.3f * dp, 1.3f * dp, paint);
        }
    }
}
