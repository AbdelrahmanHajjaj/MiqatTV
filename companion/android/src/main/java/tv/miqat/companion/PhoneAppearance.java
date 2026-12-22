package tv.miqat.companion;

import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.widget.*;

import org.json.JSONException;
import org.json.JSONObject;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import tv.miqat.core.AppearanceDraft;
import tv.miqat.core.PhoneBackground;
import tv.miqat.core.ThemeDocument;
import tv.miqat.ui.AndroidUiBinding;
import tv.miqat.ui.AndroidUiBinding.Widget;

/** Shared real artwork composition for the live prayer hero and appearance preview. */
final class PhoneAppearance {
    static final int IMPORT_THEME = 80;
    private final MainActivity a;

    PhoneAppearance(MainActivity activity) {
        a = activity;
    }

    LinearLayout hero(LinearLayout parent, PhoneStore settings) throws Exception {
        return hero(parent, settings, PhoneBackdrop.Size.SCREEN);
    }

    private String heroScene(PhoneStore settings) throws JSONException {
        return a.page.equals("prayers") && settings.value("appearance.home-background").equals("false")
                ? "plain" : settings.background();
    }

    /** Text over a landscape keeps the theme's dark colours, even on a light page. */
    PhoneStore heroTone(PhoneStore settings) throws Exception {
        return heroScene(settings).equals("plain") ? settings : settings.scenic();
    }

    /** True when Home's landscape reaches the edges, so the bar above it joins the sky. */
    boolean openSky(PhoneStore settings) throws Exception {
        return !settings.customTheme() && heroScene(settings).equals("miqat_signature");
    }

    private LinearLayout hero(LinearLayout parent, PhoneStore settings, PhoneBackdrop.Size artworkSize) throws Exception {
        FrameLayout frame = new FrameLayout(a);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.bottomMargin = a.views.dp(16);
        parent.addView(frame, size);
        String id = heroScene(settings);
        settings = heroTone(settings);
        JSONObject palette = settings.colors();
        int ground = Color.parseColor(palette.getString("lapis-900")),
                surface = Color.parseColor(palette.getString("lapis-800"));
        LinearLayout content = a.views.column();
        content.setPadding(a.views.dp(20), a.views.dp(20), a.views.dp(20), a.views.dp(20));
        boolean custom = settings.customTheme();
        if (!custom || !id.equals("plain")) {
            int top = (ground & 0xffffff) | 0x99000000;
            int bottom = (ground & 0xffffff) | 0xe5000000;
            if (custom) {
                top = PhoneTheme.artworkShade(palette, ground, 0x99);
                bottom = (Math.max(top >>> 24, 0xe5) << 24) | (ground & 0xffffff);
            }
            content.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[] {top, bottom}));
        }
        frame.addView(content, new FrameLayout.LayoutParams(-1, -2));
        Drawable shape = a.views.background(surface, 28);
        if (id.equals("miqat_signature") && !custom && !a.page.equals("prayers")) {
            int prayer = signaturePrayer(settings);
            if (prayer >= 0) {
                Drawable sky = new tv.miqat.ui.Stillwater(ground, surface,
                        Color.parseColor(palette.getString("gold-400")), prayer);
                frame.setBackground(new LayerDrawable(new Drawable[] {shape, sky}));
                content.setBackgroundColor((ground & 0xffffff) | 0x38000000);
                frame.setClipToOutline(true);
                return content;
            }
        }
        frame.setBackground(
                id.equals("plain")
                        ? shape
                        : new LayerDrawable(new Drawable[] {shape, PhoneBackdrop.selected(a, settings, id,
                                settings.value("appearance.theme"), artworkSize)}));
        frame.setClipToOutline(true);
        return content;
    }

    void background(LinearLayout shell, PhoneStore settings) {
        background(shell, settings, false, false);
    }

    private static int signaturePrayer(PhoneStore settings) throws Exception {
        long now = System.currentTimeMillis();
        tv.miqat.core.PrayerSelection next = tv.miqat.companion.core.PhonePrayerRules.INSTANCE.nextPrayer(
                settings.day(now, 0).times, settings.day(now, 1).times, now);
        return next == null ? -1 : next.getNext();
    }

    void settingsBackground(LinearLayout shell, PhoneStore settings) {
        background(shell, settings, false, true);
    }

    void homeBackground(LinearLayout shell, PhoneStore settings) {
        background(shell, settings, true, false);
    }

    private void background(LinearLayout shell, PhoneStore settings, boolean home, boolean interior) {
        try {
            boolean showArt = !(home || interior) || settings.value("appearance.home-background").equals("true");
            String id = showArt ? settings.background() : "plain";
            if (id.equals("miqat_signature") && !settings.customTheme()) {
                if (home) shell.setBackgroundColor(a.ground);
                else {
                    int prayer = signaturePrayer(settings);
                    if (prayer >= 0) shell.setBackground(overlay(
                            new tv.miqat.ui.Stillwater(a.ground, a.surface, a.accent, prayer), settings.light
                                    ? PhoneTheme.artworkShade(settings.colors(), a.ground, 0xb3)
                                    : (a.ground & 0xffffff) | 0xb3000000));
                }
                return;
            }
            boolean artwork = !id.equals("plain");
            boolean custom = settings.customTheme() || settings.light;
            Drawable scene = new ColorDrawable(a.ground);
            if (artwork) {
                scene = PhoneBackdrop.selected(a, settings, id, settings.value("appearance.theme"));
                if (!custom) {
                    scene = overlay(scene, (a.ground & 0xffffff) | 0x66000000);
                    if (home || interior) scene = overlay(scene, (a.ground & 0xffffff) | 0xb3000000);
                }
            }
            double ambient = home ? tv.miqat.core.AppearanceLighting.INSTANCE.ambient(settings.number("appearance.lighting"),
                    Integer.parseInt(settings.data.defaults.get("appearance.lighting"))) : 0;
            if (ambient != 0) {
                int tint = (ambient > 0 ? a.accent & 0xffffff : 0) | ((int) Math.round(Math.abs(ambient) * 255) << 24);
                scene = overlay(scene, tint);
            }
            if (custom && (artwork || ambient != 0))
                scene = overlay(scene, PhoneTheme.artworkShade(settings.colors(), a.ground, home || interior ? settings.light ? 0xf0 : 0xd2 : 0x66));
            shell.setBackground(scene);
        } catch (Exception unavailable) {
            android.util.Log.w("MiqatStyle", "Background unavailable", unavailable);
        }
    }

    private static Drawable overlay(Drawable scene, int color) {
        return new LayerDrawable(new Drawable[] {scene, new ColorDrawable(color)});
    }

    void preview(LinearLayout parent, PhoneStore settings) throws Exception {
        LinearLayout content = hero(parent, settings);
        content.setTag("phone.appearance.preview");
        a.phoneUi.home.nextPrayer(content, System.currentTimeMillis(), false);
        JSONObject colors = heroTone(settings).colors();
        for (String[] highlight :
                new String[][] {
                    {"label", "mist-400"}, {"name", "gold-400"},
                    {"time", "plaster-100"}, {"remaining", "gold-400"}
                }) {
            TextView text = content.findViewWithTag("phone.next." + highlight[0]);
            if (text != null) text.setTextColor(Color.parseColor(colors.getString(highlight[1])));
        }
    }

    private AppearanceDraft draft;
    private boolean advanced;
    private String paletteDraft;
    private int importRevision;

    void save(android.os.Bundle state) {
        state.putBoolean("style-advanced", advanced);
        state.putString("style-palette", paletteDraft);
        if (draft != null) state.putStringArray("style-draft",
                new String[] {draft.getPreset(), draft.getTheme(), draft.getBackground()});
    }

    void restore(android.os.Bundle state) {
        advanced = state.getBoolean("style-advanced");
        paletteDraft = state.getString("style-palette");
        String[] values = state.getStringArray("style-draft");
        if (values != null && values.length == 3) draft = new AppearanceDraft(values[0], values[1], values[2]);
    }

    void leaveEditor() {
        advanced = false;
        draft = null;
        paletteDraft = null;
        importRevision++;
    }

    private static String presetBackground(PhoneData data, String theme) throws Exception {
        String id = "appearance.background";
        return PhoneBackground.INSTANCE.presetChoice(data.background("theme", theme, null),
                data.options(data.controls.get(id)).toArray(new String[0]), data.controls.get(id).getString("default"));
    }

    void editor(LinearLayout parent) throws Exception {
        PhoneStore saved = a.phoneUi.settings;
        AppearanceDraft current = selection(saved);
        PhoneStore preview = saved.changed(values(current));
        preview(parent, preview);
        org.json.JSONArray rows = a.phoneUi.data.source.getJSONObject("contract").getJSONArray("appearanceRows");
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            if (!advanced && row.getString("screen").equals("customize")) continue;
            String id = row.getString("id");
            String label = a.t(row.getString("label"));
            AndroidUiBinding binding = PhoneControls.INSTANCE.binding(id);
            switch (id) {
                case "appearance.presets":
                    binding.require(Widget.CAROUSEL);
                    parent.addView(a.views.text(label, 18, a.ink));
                    rail(parent, "appearance.preset", current.getPreset(),
                            current.matchesPreset(presetBackground(saved.data, current.getPreset())), false, preview,
                            (option, background) -> stage(current.pickPreset(option, background)));
                    break;
                case "appearance.advanced":
                    Button customize = a.views.button(parent, label + (advanced ? "  −" : "  +"),
                            () -> { advanced = !advanced; importRevision++; a.render(); });
                    customize.setTag("phone." + binding.require(Widget.DISCLOSURE).getId());
                    break;
                case "appearance.theme":
                    parent.addView(a.views.text(label, 18, a.ink));
                    rail(parent, binding.require(Widget.CAROUSEL).getId(), current.getTheme(), true, false, preview,
                            (option, background) -> {
                                if (option.equals("custom") && preview.value(PhoneTheme.STORAGE).isEmpty())
                                    editPalette(current, preview);
                                else stage(current.pickTheme(option, current.getBackground()));
                            });
                    if (current.getTheme().equals("custom")) {
                        a.views.button(parent, a.t("phone_theme_edit"), () -> editPalette(current, preview))
                                .setTag("phone.theme.edit");
                    }
                    a.views.button(parent, a.t("phone_theme_import"), this::choosePalette)
                            .setTag("phone.theme.import");
                    break;
                case "appearance.background":
                    parent.addView(a.views.text(label, 18, a.ink));
                    rail(parent, binding.require(Widget.CAROUSEL).getId(), current.getBackground(), true, false, preview,
                            (option, background) -> stage(current.pickBackground(option)));
                    break;
                case "appearance.apply":
                    Button apply = a.views.button(parent, label, () -> {
                        if (draft == null) return;
                        importRevision++;
                        AppearanceDraft selected = draft;
                        String selectedPalette = paletteDraft;
                        Map<String, String> changes = values(selected);
                        draft = null;
                        paletteDraft = null;
                        if (!a.phoneUi.save(changes, false)) {
                            draft = selected;
                            paletteDraft = selectedPalette;
                        }
                    });
                    apply.setTag("phone." + binding.require(Widget.BUTTON).getId());
                    apply.setEnabled(draft != null);
                    break;
                default: throw new IllegalArgumentException("Missing appearance row: " + id);
            }
        }
    }

    void layout() throws Exception {
        PhoneUi ui = a.phoneUi;
        PhoneStore saved = ui.settings;
        ui.group(a.t("homeLayout"));
        Map<String, String> defaults = new LinkedHashMap<>();
        for (String id : new String[] {"appearance.countdown", "appearance.prayers"}) {
            a.phoneUi.control(a.phoneUi.data.controls.get(id));
            JSONObject row = ui.data.controls.get(id);
            if (row != null && saved.value(id).equals(saved.data.presentedValue(row, saved.value(id))))
                defaults.put(id, row.getString("default"));
        }
        a.phoneUi.control(a.phoneUi.data.controls.get("appearance.home-background"));
        String home = PhoneControls.id("appearance.home", Widget.BUTTON);
        a.views.navigationRow(a.body, "mihrab", a.t(ui.data.actionLabel(home)), "", () -> a.tab("prayers"))
                .setTag("phone." + home);
        String reset = PhoneControls.id("appearance.reset", Widget.BUTTON);
        a.views.navigationRow(a.body, "refresh", a.t(ui.data.actionLabel(reset)), "", () -> ui.save(defaults, false))
                .setTag("phone." + reset);

        // The sky motion and prayer glow rows follow from the shared contract.
        ui.group(a.t("phone_light_motion"));
        a.phoneUi.control(a.phoneUi.data.controls.get("appearance.lighting"));
        a.phoneUi.control(a.phoneUi.data.controls.get("appearance.cycle"));
    }

    private void stage(AppearanceDraft next) {
        importRevision++;
        draft = next;
        a.render();
    }

    private AppearanceDraft selection(PhoneStore saved) {
        return draft == null ? new AppearanceDraft(saved.value("appearance.preset"),
                saved.value("appearance.theme"), saved.value("appearance.background")) : draft;
    }

    private Map<String, String> values(AppearanceDraft selection) {
        Map<String, String> result = new LinkedHashMap<>();
        result.put("appearance.preset", selection.getPreset());
        result.put("appearance.theme", selection.getTheme());
        result.put("appearance.background", selection.getBackground());
        if (paletteDraft != null) result.put(PhoneTheme.STORAGE, paletteDraft);
        return result;
    }

    private void editPalette(AppearanceDraft selection, PhoneStore preview) {
        importRevision++;
        JSONObject theme;
        JSONObject colors = new JSONObject();
        try {
            String existing = preview.value(PhoneTheme.STORAGE);
            theme = existing.isEmpty() ? new JSONObject().put("version", 1) : ThemeJson.encode(PhoneTheme.decode(preview.data, existing));
            JSONObject source = preview.authoredColors(existing.isEmpty() ? preview.value("appearance.theme") : "custom");
            for (String key : preview.data.themeKeys) colors.put(key, source.getString(key));
            theme.put("colors", colors);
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
                throw new IllegalStateException(invalid);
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
                PhoneTheme.colors(preview.data, PhoneTheme.decode(preview.data, theme.toString()));
            } catch (IOException | JSONException invalid) {
                android.util.Log.w("MiqatStyle", "Custom palette edit invalid", invalid);
                status.setText(a.t("phone_theme_colors_invalid"));
                status.setVisibility(View.VISIBLE);
                scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
                return;
            }
            dialog.dismiss();
            stagePalette(selection, theme.toString());
        });
    }

    @SuppressWarnings("deprecation")
    private void choosePalette() {
        importRevision++;
        try {
            Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                    .putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"application/json", "text/plain", "application/octet-stream"})
                    .addCategory(Intent.CATEGORY_OPENABLE);
            a.startActivityForResult(picker, IMPORT_THEME);
        } catch (ActivityNotFoundException missing) {
            android.util.Log.w("MiqatStyle", "Custom palette picker unavailable", missing);
            a.notice("phone_theme_file_invalid");
        }
    }

    void importPalette(android.net.Uri uri) {
        PhoneStore current = a.phoneUi.settings;
        if (!advanced || uri == null || current == null) return;
        int revision = importRevision;
        a.io.submit(() -> {
            try (InputStream stream = a.getContentResolver().openInputStream(uri)) {
                ThemeDocument theme = PhoneTheme.decode(current.data, PhoneTheme.read(stream));
                PhoneTheme.colors(current.data, theme);
                String payload = ThemeJson.encode(theme).toString();
                a.runOnUiThread(() -> {
                    if (!a.isDestroyed() && revision == importRevision && a.phoneUi.settings != null)
                        stagePalette(selection(a.phoneUi.settings), payload);
                });
            } catch (IOException | JSONException | SecurityException invalid) {
                android.util.Log.w("MiqatStyle", "Custom palette import failed", PhoneFailure.redact(invalid));
                a.runOnUiThread(() -> {
                    if (!a.isDestroyed() && revision == importRevision) a.notice("phone_theme_file_invalid");
                });
            }
        });
    }

    private void stagePalette(AppearanceDraft current, String palette) {
        paletteDraft = palette;
        stage(current.pickTheme("custom", current.getBackground()));
    }

    void rail(
            LinearLayout parent,
            String id,
            String selected,
            boolean matchApp,
            java.util.function.Consumer<String> changed)
            throws Exception {
        rail(parent, id, selected, true, matchApp, a.phoneUi.settings, (option, background) -> changed.accept(option));
    }

    private void rail(LinearLayout parent, String id, String selected, boolean checked, boolean matchApp,
                      PhoneStore base, BiConsumer<String, String> changed) throws Exception {
        java.util.List<String> options =
                new java.util.ArrayList<>(a.phoneUi.data.options(a.phoneUi.data.controls.get(id)));
        if (matchApp && id.equals("appearance.background")) {
            java.util.Set<String> bundled = new java.util.HashSet<>();
            bundled.add("plain");
            org.json.JSONArray scenes = a.phoneUi.data.source.getJSONObject("backgroundArt").getJSONArray("scenes");
            for (int i = 0; i < scenes.length(); i++) bundled.add(scenes.getString(i));
            options.retainAll(bundled);
        }
        if (matchApp) {
            options.remove("custom");
            options.add(0, "app");
        }
        if (!matchApp && !options.contains(selected)) selected = a.phoneUi.data.controls.get(id).getString("default");
        HorizontalScrollView scroll = new HorizontalScrollView(a);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setTag("phone." + id);
        LinearLayout track = new LinearLayout(a);
        track.setPadding(a.views.dp(2), a.views.dp(4), a.views.dp(2), a.views.dp(8));
        scroll.addView(track);
        parent.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        for (String option : options) {
            boolean preset = id.equals("appearance.preset");
            String background = preset ? presetBackground(base.data, option) : null;
            PhoneStore candidate = option.equals("app") || option.equals("custom") && base.value(PhoneTheme.STORAGE).isEmpty()
                    ? base : base.changed(preset
                    ? java.util.Map.of("appearance.preset", option, "appearance.theme", option, "appearance.background", background)
                    : java.util.Collections.singletonMap(id, option));
            LinearLayout tile = a.views.column();
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(a.views.dp(100), -2);
            size.setMarginEnd(a.views.dp(8));
            track.addView(tile, size);
            LinearLayout art = hero(tile, candidate, PhoneBackdrop.Size.TILE);
            art.setMinimumHeight(a.views.dp(id.equals("appearance.theme") ? 42 : 60));
            art.setPadding(a.views.dp(6), a.views.dp(6), a.views.dp(6), a.views.dp(6));
            if (id.equals("appearance.theme")) {
                JSONObject colors = candidate.colors();
                if (candidate.light) {
                    art.setBackgroundColor(Color.parseColor(colors.getString("lapis-900")));
                    ((View) art.getParent()).setBackground(a.views.background(Color.parseColor(colors.getString("lapis-900")), 28));
                }
                LinearLayout swatches = a.views.horizontal(art);
                for (String color : new String[] {"gold-400", "plaster-100", "mist-400"}) {
                    View swatch = new View(a);
                    swatch.setBackground(
                            a.views.background(Color.parseColor(colors.getString(color)), 6));
                    LinearLayout.LayoutParams block =
                            new LinearLayout.LayoutParams(0, a.views.dp(18), 1);
                    block.setMarginEnd(a.views.dp(4));
                    swatches.addView(swatch, block);
                }
            }
            String label =
                    option.equals("app") ? a.t("widget_match_app") : a.phoneUi.value(preset ? "appearance.theme" : id, option);
            TextView name = a.views.text(label, 12, a.ink);
            name.setMaxLines(2);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tile.addView(name);
            tile.setBackground(a.views.background(a.surface, 16));
            tile.setPadding(a.views.dp(4), a.views.dp(4), a.views.dp(4), a.views.dp(6));
            tile.setTag("phone." + id + ".option." + option);
            tile.setContentDescription(label);
            tile.setFocusable(true);
            tile.setSelected(checked && option.equals(selected));
            if (tile.isSelected()) {
                GradientDrawable border = a.views.background(Color.TRANSPARENT, 16);
                border.setStroke(a.views.dp(2), a.accent);
                tile.setForeground(border);
            }
            if (option.equals(selected)) {
                scroll.post(() ->
                        scroll.scrollTo(
                                Math.max(
                                        0,
                                        tile.getLeft() - (scroll.getWidth() - tile.getWidth()) / 2),
                                0));
            }
            tile.setOnClickListener(v -> changed.accept(option, background));
        }
    }
}
