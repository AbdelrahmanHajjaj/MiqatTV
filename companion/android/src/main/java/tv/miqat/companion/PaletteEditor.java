package tv.miqat.companion;

import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.IntUnaryOperator;

import tv.miqat.core.CustomPalette;
import tv.miqat.core.LightPalette;

/** Custom theme colours: swatches and hue sliders that stay readable, and exact colour codes. */
final class PaletteEditor {
    private static final CustomPalette RULES = CustomPalette.INSTANCE;
    private static final String[] ACCENTS = {"gold", "peach", "rose", "lilac", "blue", "teal", "green", "ivory"};
    private static final String[] PAGES = {"teal", "blue", "lilac", "rose", "brown", "green", "grey", "black"};
    private final MainActivity a;
    private final Consumer<String> changed;

    PaletteEditor(MainActivity activity, Consumer<String> changed) {
        a = activity;
        this.changed = changed;
    }

    /** The saved custom theme, or a new one that starts from the colours in {@code preview}. */
    static JSONObject document(PhoneStore preview) throws IOException, JSONException {
        String existing = preview.value(PhoneTheme.STORAGE);
        JSONObject theme = existing.isEmpty() ? new JSONObject().put("version", 1)
                : ThemeJson.encode(PhoneTheme.decode(preview.data, existing));
        JSONObject source = preview.authoredColors(existing.isEmpty() ? preview.value("appearance.theme") : "custom");
        JSONObject colors = new JSONObject();
        for (String key : preview.data.themeKeys) colors.put(key, source.getString(key));
        return theme.put("colors", colors);
    }

    void add(LinearLayout parent, PhoneStore preview) throws Exception {
        Map<String, String> colors = new LinkedHashMap<>();
        JSONObject current = document(preview).getJSONObject("colors");
        for (String key : preview.data.themeKeys) colors.put(key, current.getString(key));
        picker(parent, "accent", "phone_theme_accent", "gold-400", preview, colors, RULES.getAccents(), ACCENTS,
                RULES::accentOf, value -> RULES.withAccent(colors, value));
        picker(parent, "page", "phone_theme_page", "lapis-700", preview, colors, RULES.getBackgrounds(), PAGES,
                RULES::backgroundOf, value -> RULES.withBackground(colors, value));
        a.views.button(parent, a.t("phone_theme_edit"), () -> codes(preview)).setTag("phone.theme.edit");
    }

    private void apply(PhoneStore preview, Map<String, String> colors) {
        try {
            JSONObject theme = document(preview).put("colors", new JSONObject(colors));
            try {
                check(preview, theme);
            } catch (IOException glass) {
                // An imported glass surface can be too clear for the new colours.
                android.util.Log.i("MiqatStyle", "Glass surface dropped", PhoneFailure.redact(glass));
                theme.remove("surface");
                check(preview, theme);
            }
            changed.accept(theme.toString());
        } catch (IOException | JSONException invalid) {
            android.util.Log.w("MiqatStyle", "Custom colour rejected", PhoneFailure.redact(invalid));
            a.notice("phone_theme_colors_invalid");
        }
    }

    private static void check(PhoneStore preview, JSONObject theme) throws IOException, JSONException {
        PhoneTheme.colors(preview.data, PhoneTheme.decode(preview.data, theme.toString()));
    }

    /** Swatches show {@code role} as the page will draw it, light or dark. */
    private void picker(LinearLayout parent, String id, String label, String role, PhoneStore preview,
                        Map<String, String> colors, List<String> choices, String[] names, IntFunction<String> byHue,
                        Function<String, Map<String, String>> change) {
        Consumer<String> pick = value -> apply(preview, change.apply(value));
        Function<Map<String, String>, Integer> drawn = result ->
                Color.parseColor((preview.light ? LightPalette.INSTANCE.of(result) : result).get(role));
        IntUnaryOperator atHue = value -> drawn.apply(change.apply(byHue.apply(value)));
        TextView title = a.views.text(a.t(label), 14, a.ink);
        parent.addView(title);
        TileGrid swatches = new TileGrid(a, a.views.dp(40), a.views.dp(2));
        parent.addView(swatches, new LinearLayout.LayoutParams(-1, -2));
        int hue = RULES.hue(colors.get(role));
        for (int i = 0; i < choices.size(); i++) {
            String value = choices.get(i);
            View swatch = new View(a);
            Map<String, String> result = change.apply(value);
            boolean selected = result.get(role).equalsIgnoreCase(colors.get(role));
            GradientDrawable circle = dot(drawn.apply(result), selected ? a.ink : (a.muted & 0xffffff) | 0x66000000,
                    selected ? 3 : 1);
            LayerDrawable centred = new LayerDrawable(new Drawable[] {circle});
            centred.setLayerGravity(0, Gravity.CENTER);
            centred.setLayerSize(0, a.views.dp(34), a.views.dp(34));
            swatch.setBackground(centred);
            swatch.setMinimumHeight(a.views.dp(48));
            swatch.setTag("theme." + id + "." + names[i]);
            swatch.setContentDescription(a.t(label) + ", " + a.t("colour_" + names[i]));
            swatch.setSelected(selected);
            swatch.setFocusable(true);
            swatch.setOnClickListener(v -> pick.accept(value));
            swatches.addView(swatch);
        }
        SeekBar slider = new SeekBar(a);
        slider.setTag("theme." + id + ".hue");
        slider.setContentDescription(a.t(label));
        slider.setMax(359);
        slider.setSplitTrack(false);
        slider.setProgressDrawable(spectrum(atHue));
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            slider.setMinHeight(a.views.dp(12));
            slider.setMaxHeight(a.views.dp(12));
        }
        GradientDrawable thumb = dot(drawn.apply(colors), a.ink, 3);
        thumb.setSize(a.views.dp(26), a.views.dp(26));
        slider.setThumb(thumb);
        slider.setPadding(a.views.dp(16), 0, a.views.dp(16), 0);
        slider.setProgress(hue);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean dragging;

            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (!fromUser) return;
                thumb.setColor(atHue.applyAsInt(value));
                if (!dragging) choose(value);
            }

            @Override public void onStartTrackingTouch(SeekBar bar) {
                dragging = true;
            }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                choose(bar.getProgress());
            }

            private void choose(int value) {
                boolean focused = slider.isFocused();
                pick.accept(byHue.apply(value));
                View next = focused ? a.body.findViewWithTag(slider.getTag()) : null;
                if (next != null) next.requestFocus();
            }
        });
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, a.views.dp(48));
        size.bottomMargin = a.views.dp(8);
        parent.addView(slider, size);
    }

    private GradientDrawable dot(int fill, int edge, int width) {
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(fill);
        dot.setStroke(a.views.dp(width), edge);
        return dot;
    }

    private Drawable spectrum(IntUnaryOperator atHue) {
        int[] colors = new int[13];
        for (int i = 0; i < colors.length; i++) colors[i] = atHue.applyAsInt(Math.min(359, i * 30));
        GradientDrawable track = new GradientDrawable(a.ar ? GradientDrawable.Orientation.RIGHT_LEFT
                : GradientDrawable.Orientation.LEFT_RIGHT, colors);
        track.setCornerRadius(a.views.dp(6));
        track.setStroke(a.views.dp(1), (a.muted & 0xffffff) | 0x66000000);
        return track;
    }

    private void codes(PhoneStore preview) {
        JSONObject theme;
        JSONObject colors;
        try {
            theme = document(preview);
            colors = theme.getJSONObject("colors");
        } catch (IOException | JSONException invalid) {
            android.util.Log.w("MiqatStyle", "Custom palette editor unavailable", PhoneFailure.redact(invalid));
            a.notice("phone_theme_file_invalid");
            return;
        }
        ScrollView scroll = new ScrollView(a);
        LinearLayout fields = a.views.column();
        fields.setLayoutDirection(a.ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        fields.setPadding(a.views.dp(20), a.views.dp(8), a.views.dp(20), a.views.dp(8));
        scroll.addView(fields);
        ThemeColorFields.add(a, fields, preview.data.themeKeys, colors, (key, value) -> {
            try {
                colors.put(key, value);
            } catch (JSONException invalid) {
                throw new IllegalStateException("Colour not stored", PhoneFailure.redact(invalid));
            }
        });
        TextView status = a.views.text("", 14, a.ink);
        status.setVisibility(View.GONE);
        fields.addView(status);
        AlertDialog dialog = a.views.dialog().setTitle(a.t("phone_theme_edit"))
                .setView(scroll).setNegativeButton(a.t("cancel"), null)
                .setPositiveButton(a.t("done"), null).create();
        a.phoneUi.choiceDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (a.phoneUi.choiceDialog == dialog) a.phoneUi.choiceDialog = null;
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(ignored -> {
            try {
                check(preview, theme);
            } catch (IOException | JSONException invalid) {
                android.util.Log.w("MiqatStyle", "Custom palette edit invalid", PhoneFailure.redact(invalid));
                status.setText(a.t("phone_theme_colors_invalid"));
                status.setVisibility(View.VISIBLE);
                scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
                return;
            }
            dialog.dismiss();
            changed.accept(theme.toString());
        });
    }
}
