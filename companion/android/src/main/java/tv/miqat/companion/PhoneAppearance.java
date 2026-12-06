package tv.miqat.companion;

import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.widget.*;

import org.json.JSONObject;
import tv.miqat.core.AppearanceDraft;
import tv.miqat.ui.AndroidUiBinding;
import tv.miqat.ui.AndroidUiBinding.Widget;

/** Shared real artwork composition for the live prayer hero and appearance preview. */
final class PhoneAppearance {
    private final MainActivity a;

    PhoneAppearance(MainActivity activity) {
        a = activity;
    }

    LinearLayout hero(LinearLayout parent, PhoneStore settings) throws Exception {
        FrameLayout frame = new FrameLayout(a);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.bottomMargin = a.views.dp(16);
        parent.addView(frame, size);
        JSONObject palette =
                a.catalog
                        .data
                        .getJSONObject("themes")
                        .getJSONObject(settings.value("appearance.theme"))
                        .getJSONObject("colors");
        int ground = Color.parseColor(palette.getString("lapis-900")),
                surface = Color.parseColor(palette.getString("lapis-800"));
        String id = settings.data.background(settings.value("appearance.background"), settings.value("appearance.theme"));
        if (a.page.equals("prayers") && settings.value("appearance.home-background").equals("false"))
            id = "plain";
        LinearLayout content = a.views.column();
        content.setPadding(a.views.dp(20), a.views.dp(20), a.views.dp(20), a.views.dp(20));
        content.setBackground(
                new GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[] {
                            (ground & 0xffffff) | 0x99000000, (ground & 0xffffff) | 0xe5000000
                        }));
        frame.addView(content, new FrameLayout.LayoutParams(-1, -2));
        Drawable shape = a.views.background(surface, 28);
        frame.setBackground(
                id.equals("plain")
                        ? shape
                        : new LayerDrawable(new Drawable[] {shape, PhoneBackdrop.selected(a, settings, id, settings.value("appearance.theme"))}));
        frame.setClipToOutline(true);
        return content;
    }

    void background(LinearLayout shell, PhoneStore settings) {
        try {
            String id = settings.data.background(settings.value("appearance.background"), settings.value("appearance.theme"));
            if (id.equals("plain")) {
                shell.setBackgroundColor(a.ground);
                return;
            }
            shell.setBackground(
                    new LayerDrawable(
                            new Drawable[] {
                                PhoneBackdrop.selected(a, settings, id, settings.value("appearance.theme")),
                                new android.graphics.drawable.ColorDrawable(
                                        (a.ground & 0xffffff) | 0x66000000)
                            }));
        } catch (Exception unavailable) {
            android.util.Log.w("MiqatStyle", "Background unavailable", unavailable);
        }
    }

    void homeBackground(LinearLayout shell, PhoneStore settings) {
        boolean artwork = settings.value("appearance.home-background").equals("true");
        if (artwork) background(shell, settings);
        if (artwork && shell.getBackground() instanceof LayerDrawable)
            shell.setBackground(new LayerDrawable(new Drawable[] {
                    shell.getBackground(),
                    new android.graphics.drawable.ColorDrawable((a.ground & 0xffffff) | 0xb3000000)
            }));
        double ambient = tv.miqat.core.AppearanceLighting.INSTANCE.ambient(settings.number("appearance.lighting"),
                Integer.parseInt(settings.data.defaults.get("appearance.lighting")));
        if (ambient != 0) {
            int tint = (ambient > 0 ? a.accent & 0xffffff : 0) | ((int) Math.round(Math.abs(ambient) * 255) << 24);
            shell.setBackground(new LayerDrawable(new Drawable[] {shell.getBackground(), new ColorDrawable(tint)}));
        }
    }

    void preview(LinearLayout parent, PhoneStore settings) throws Exception {
        LinearLayout content = hero(parent, settings);
        content.setTag("phone.appearance.preview");
        a.phoneUi.home.nextPrayer(content, System.currentTimeMillis(), false);
        JSONObject colors =
                a.catalog
                        .data
                        .getJSONObject("themes")
                        .getJSONObject(settings.value("appearance.theme"))
                        .getJSONObject("colors");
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

    void save(android.os.Bundle state) {
        state.putBoolean("style-advanced", advanced);
        if (draft != null) state.putStringArray("style-draft",
                new String[] {draft.getPreset(), draft.getTheme(), draft.getBackground()});
    }

    void restore(android.os.Bundle state) {
        advanced = state.getBoolean("style-advanced");
        String[] values = state.getStringArray("style-draft");
        if (values != null && values.length == 3) draft = new AppearanceDraft(values[0], values[1], values[2]);
    }

    void leaveEditor() {
        advanced = false;
        draft = null;
    }

    private String presetBackground(String theme) {
        JSONObject palette = a.catalog.data.optJSONObject("themes").optJSONObject(theme);
        return tv.miqat.core.PhoneBackground.INSTANCE.resolve("theme", palette == null ? null : palette.optString("background", null),
                a.phoneUi.data.source.optJSONObject("backgroundArt").optString("defaultScene"));
    }

    void editor(LinearLayout parent, boolean guided) throws Exception {
        PhoneStore saved = a.phoneUi.settings;
        AppearanceDraft current = draft == null ? new AppearanceDraft(saved.value("appearance.preset"),
                saved.value("appearance.theme"), saved.value("appearance.background")) : draft;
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
                            current.matchesPreset(presetBackground(current.getPreset())), false, preview,
                            option -> stage(current.pickPreset(option, presetBackground(option))));
                    break;
                case "appearance.advanced":
                    Button customize = a.views.button(parent, label + (advanced ? "  −" : "  +"),
                            () -> { advanced = !advanced; a.render(); });
                    customize.setTag("phone." + binding.require(Widget.DISCLOSURE).getId());
                    break;
                case "appearance.theme":
                    parent.addView(a.views.text(label, 18, a.ink));
                    rail(parent, binding.require(Widget.CAROUSEL).getId(), current.getTheme(), true, false, preview,
                            option -> stage(current.pickTheme(option, current.getBackground())));
                    break;
                case "appearance.background":
                    parent.addView(a.views.text(label, 18, a.ink));
                    rail(parent, binding.require(Widget.CAROUSEL).getId(), current.getBackground(), true, false, preview,
                            option -> stage(current.pickBackground(option)));
                    break;
                case "appearance.apply":
                    Button apply = a.views.button(parent, label, () -> {
                        if (draft == null) return;
                        AppearanceDraft selected = draft;
                        draft = null;
                        if (!a.phoneUi.save(values(selected), false)) draft = selected;
                    });
                    apply.setTag("phone." + binding.require(Widget.BUTTON).getId());
                    apply.setEnabled(draft != null);
                    break;
                default: throw new IllegalArgumentException("Missing appearance row: " + id);
            }
        }
        if (!guided) {
            parent.addView(a.views.text(a.t("homeLayout"), 18, a.ink));
            a.phoneUi.control(a.phoneUi.data.controls.get("appearance.lighting"));
            a.phoneUi.control(a.phoneUi.data.controls.get("appearance.cycle"));
            java.util.Map<String, String> defaults = new java.util.LinkedHashMap<>();
            for (String id : new String[] {"appearance.countdown", "appearance.position", "appearance.prayers", "appearance.mihrab-opacity"}) {
                a.phoneUi.control(a.phoneUi.data.controls.get(id));
                defaults.put(id, a.phoneUi.data.defaults.get(id));
            }
            a.phoneUi.control(a.phoneUi.data.controls.get("appearance.home-background"));
            String reset = PhoneControls.id("appearance.reset", Widget.BUTTON);
            a.views.button(parent, a.t(a.phoneUi.data.actionLabel(reset)), () -> a.phoneUi.save(defaults, false))
                    .setTag("phone." + reset);
            String clock = PhoneControls.id("display.open-clock", Widget.BUTTON);
            a.views.navigationRow(parent, "clock", a.t(a.phoneUi.data.actionLabel(clock)), "",
                    () -> a.phoneUi.open("clock")).setTag("phone." + clock);
            String home = PhoneControls.id("appearance.home", Widget.BUTTON);
            a.views.button(parent, a.t(a.phoneUi.data.actionLabel(home)), () -> a.tab("prayers"))
                    .setTag("phone." + home);
        }
    }

    private void stage(AppearanceDraft next) {
        draft = next;
        a.render();
    }

    private static java.util.Map<String, String> values(AppearanceDraft selection) {
        return java.util.Map.of("appearance.preset", selection.getPreset(),
                "appearance.theme", selection.getTheme(), "appearance.background", selection.getBackground());
    }

    void rail(
            LinearLayout parent,
            String id,
            String selected,
            boolean matchApp,
            java.util.function.Consumer<String> changed)
            throws Exception {
        rail(parent, id, selected, true, matchApp, a.phoneUi.settings, changed);
    }

    private void rail(LinearLayout parent, String id, String selected, boolean checked, boolean matchApp,
                      PhoneStore base, java.util.function.Consumer<String> changed) throws Exception {
        java.util.List<String> options =
                new java.util.ArrayList<>(a.phoneUi.data.options(a.phoneUi.data.controls.get(id)));
        if (matchApp && id.equals("appearance.background")) {
            java.util.Set<String> bundled = new java.util.HashSet<>();
            bundled.add("plain");
            org.json.JSONArray scenes = a.phoneUi.data.source.getJSONObject("backgroundArt").getJSONArray("scenes");
            for (int i = 0; i < scenes.length(); i++) bundled.add(scenes.getString(i));
            options.retainAll(bundled);
        }
        if (matchApp) options.add(0, "app");
        HorizontalScrollView scroll = new HorizontalScrollView(a);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setTag("phone." + id);
        LinearLayout track = new LinearLayout(a);
        track.setPadding(a.views.dp(2), a.views.dp(4), a.views.dp(2), a.views.dp(8));
        scroll.addView(track);
        parent.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        for (String option : options) {
            boolean preset = id.equals("appearance.preset");
            PhoneStore candidate = option.equals("app") ? base : base.changed(preset
                    ? java.util.Map.of("appearance.theme", option, "appearance.background", presetBackground(option))
                    : java.util.Collections.singletonMap(id, option));
            LinearLayout tile = a.views.column();
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(a.views.dp(100), -2);
            size.setMarginEnd(a.views.dp(8));
            track.addView(tile, size);
            LinearLayout art = hero(tile, candidate);
            art.setMinimumHeight(a.views.dp(id.equals("appearance.theme") ? 42 : 60));
            art.setPadding(a.views.dp(6), a.views.dp(6), a.views.dp(6), a.views.dp(6));
            if (id.equals("appearance.theme")) {
                JSONObject colors = a.phoneUi.data.colors(candidate.value(id));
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
            tile.setOnClickListener(v -> changed.accept(option));
        }
    }
}
