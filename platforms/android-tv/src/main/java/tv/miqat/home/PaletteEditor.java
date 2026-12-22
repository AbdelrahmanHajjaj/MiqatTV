package tv.miqat.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;
import android.widget.LinearLayout;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

import tv.miqat.companion.ThemeJson;
import tv.miqat.core.CustomPalette;

/** "Make your own": accent and page colours by swatch or hue. The shared rules keep every result readable. */
final class PaletteEditor {
    static final String EMPTY = "{\"version\":1}";
    private static final CustomPalette RULES = CustomPalette.INSTANCE;

    enum Part {
        ACCENT("gold-400", RULES.getAccents()), PAGE("lapis-900", RULES.getBackgrounds());

        final String role;
        final List<String> swatches;

        Part(String role, List<String> swatches) {
            this.role = role;
            this.swatches = swatches;
        }

        Map<String, String> change(Map<String, String> colors, String value) {
            return this == ACCENT ? RULES.withAccent(colors, value) : RULES.withBackground(colors, value);
        }

        Map<String, String> pick(Map<String, String> colors, int swatch) { return change(colors, swatches.get(swatch)); }

        int selected(Map<String, String> colors) {
            for (int i = 0; i < swatches.size(); i++)
                if (pick(colors, i).get(role).equalsIgnoreCase(colors.get(role))) return i;
            return -1;
        }

        int hue(Map<String, String> colors) { return RULES.hue(colors.get(role)); }

        Map<String, String> atHue(Map<String, String> colors, int hue) {
            return change(colors, this == ACCENT ? RULES.accentOf(hue) : RULES.backgroundOf(hue));
        }

        /** The colour the page will really show, light or dark. */
        int drawn(Appearance.Look look, Map<String, String> colors) {
            Map<String, String> shown = look.light() ? Appearance.light("custom", colors) : colors;
            // A page colour is easier to tell apart on its raised panel.
            return Color.parseColor(shown.get(this == PAGE ? "lapis-700" : role));
        }
    }

    private PaletteEditor() {}

    static String from(Context c, Appearance.Look look) {
        try {
            return recolour(EMPTY, Appearance.colors(c, look));
        } catch (java.io.IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    /** Keeps an imported theme's other parts, except a surface that is too clear for the new colours. */
    static String recolour(String theme, Map<String, String> colors) {
        try {
            JSONObject result = ThemeJson.encode(ThemeSpec.checked(theme)).put("colors", new JSONObject(colors));
            try {
                ThemeSpec.checked(result.toString());
            } catch (IllegalArgumentException glass) {
                android.util.Log.i("MiqatAppearance", "Theme surface dropped for the new colours", glass);
                result.remove("surface");
                ThemeSpec.checked(result.toString());
            }
            return result.toString();
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static View swatches(Context c, Part part, Appearance.Look look, Map<String, String> colors, String[] names, IntConsumer pick) {
        LinearLayout row = new LinearLayout(c);
        int selected = part.selected(colors);
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            boolean chosen = i == selected;
            int color = part.drawn(look, part.pick(colors, i));
            View swatch = new View(c) {
                private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                @Override protected void onDraw(Canvas canvas) {
                    float x = getWidth() / 2f, y = getHeight() / 2f, radius = Ui.px(22);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(color);
                    canvas.drawCircle(x, y, radius, paint);
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(Ui.px(chosen ? 4 : 1.5f));
                    paint.setColor(chosen ? Palette.PLASTER_100 : Palette.LINE_DASH);
                    canvas.drawCircle(x, y, radius + Ui.px(chosen ? 5 : 0), paint);
                }
            };
            swatch.setContentDescription(names[i]);
            swatch.setSelected(chosen);
            swatch.setFocusable(false);
            swatch.setOnClickListener(v -> pick.accept(index));
            row.addView(swatch, new LinearLayout.LayoutParams(0, -1, 1));
        }
        return row;
    }

    static View spectrum(Context c, Part part, Appearance.Look look, Map<String, String> colors) {
        int[] stops = new int[37];
        Arrays.setAll(stops, i -> part.drawn(look, part.atHue(colors, i * 10 % 360)));
        int hue = part.hue(colors), current = part.drawn(look, colors);
        return new View(c) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
                float inset = Ui.px(20);
                paint.setShader(new LinearGradient(rtl() ? w - inset : inset, 0, rtl() ? inset : w - inset, 0,
                    stops, null, Shader.TileMode.CLAMP));
            }
            private boolean rtl() { return getLayoutDirection() == LAYOUT_DIRECTION_RTL; }
            @Override protected void onDraw(Canvas canvas) {
                float inset = Ui.px(20), middle = getHeight() / 2f, half = Ui.px(7);
                canvas.drawRoundRect(inset, middle - half, getWidth() - inset, middle + half, half, half, paint);
                float along = inset + (getWidth() - 2 * inset) * hue / 360f, x = rtl() ? getWidth() - along : along;
                thumb.setColor(Palette.PLASTER_100);
                canvas.drawCircle(x, middle, Ui.px(18), thumb);
                thumb.setColor(current);
                canvas.drawCircle(x, middle, Ui.px(14), thumb);
            }
        };
    }
}
