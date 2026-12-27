package tv.miqat.companion;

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
    final ThemePicker picker;
    private final PaletteEditor palette;

    PhoneAppearance(MainActivity activity) {
        a = activity;
        picker = new ThemePicker(a);
        palette = new PaletteEditor(a, this::stagePalette);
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
        return heroScene(settings).equals("miqat_signature");
    }

    LinearLayout hero(LinearLayout parent, PhoneStore settings, PhoneBackdrop.Size artworkSize) throws Exception {
        FrameLayout frame = new FrameLayout(a);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        boolean tile = artworkSize == PhoneBackdrop.Size.TILE;
        size.bottomMargin = a.views.dp(tile ? 2 : 16);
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
        Drawable shape = a.views.background(surface, tile ? 14 : 28);
        if (id.equals("miqat_signature") && !a.page.equals("prayers")) {
            int prayer = signaturePrayer(settings);
            if (prayer >= 0) {
                Drawable sky = new tv.miqat.ui.Stillwater(ground, surface,
                        Color.parseColor(palette.getString("gold-400")), prayer);
                frame.setBackground(new LayerDrawable(new Drawable[] {shape, sky}));
                // The clock's text sits on the sky itself, which is pale after sunrise.
                int shade = a.section.equals("clock") ? 0x99 : 0x38;
                content.setBackgroundColor(custom ? PhoneTheme.artworkShade(palette, ground, shade)
                        : (ground & 0xffffff) | (shade << 24));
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

    static int signaturePrayer(PhoneStore settings) throws Exception {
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
            if (id.equals("miqat_signature")) {
                if (home) shell.setBackgroundColor(a.ground);
                else {
                    int prayer = signaturePrayer(settings);
                    if (prayer >= 0) shell.setBackground(overlay(
                            new tv.miqat.ui.Stillwater(a.ground, a.surface, a.accent, prayer), settings.light || settings.customTheme()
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

    static String presetBackground(PhoneData data, String theme) throws Exception {
        String id = "appearance.background";
        return PhoneBackground.INSTANCE.presetChoice(data.background("theme", theme, null),
                data.options(data.controls.get(id)).toArray(new String[0]), data.controls.get(id).getString("default"));
    }

    /** The colours and artwork being tried on, or the saved ones. */
    PhoneStore shown(PhoneStore saved) throws Exception {
        return draft == null ? saved : saved.changed(values(draft));
    }

    boolean pending() {
        return draft != null;
    }

    void editor(LinearLayout parent) throws Exception {
        AppearanceDraft current = selection(a.phoneUi.settings);
        PhoneStore preview = shown(a.phoneUi.settings);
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
                    picker.row(parent, "appearance.preset", current.getPreset(),
                            current.matchesPreset(presetBackground(preview.data, current.getPreset())), preview,
                            (option, background) -> stage(current.pickPreset(option, background)));
                    break;
                case "appearance.advanced":
                    Button customize = a.views.button(parent, label + (advanced ? "  −" : "  +"),
                            () -> { advanced = !advanced; importRevision++; a.render(); });
                    customize.setTag("phone." + binding.require(Widget.DISCLOSURE).getId());
                    break;
                case "appearance.theme":
                    parent.addView(a.views.text(label, 18, a.ink));
                    BiConsumer<String, String> pick = (option, background) -> {
                        if (option.equals("custom")) pickCustom(preview);
                        else stage(current.pickTheme(option, current.getBackground()));
                    };
                    picker.row(parent, binding.require(Widget.CAROUSEL).getId(), current.getTheme(), true, preview, pick);
                    break;
                case "appearance.palette":
                    String own = binding.require(Widget.DISCLOSURE).getId();
                    if (current.getTheme().equals("custom")) palette.add(parent, preview);
                    else a.views.button(parent, label, () -> pickCustom(preview)).setTag("phone." + own);
                    a.views.button(parent, a.t("phone_theme_import"), this::choosePalette)
                            .setTag("phone.theme.import");
                    break;
                case "appearance.background":
                    parent.addView(a.views.text(label, 18, a.ink));
                    picker.row(parent, binding.require(Widget.CAROUSEL).getId(), current.getBackground(), true, preview,
                            (option, background) -> stage(current.pickBackground(option)));
                    break;
                case "appearance.cancel":
                case "appearance.apply":
                    binding.require(Widget.BUTTON);
                    break;
                default: throw new IllegalArgumentException("Missing appearance row: " + id);
            }
        }
    }

    private void pickCustom(PhoneStore preview) {
        if (preview.value(PhoneTheme.STORAGE).isEmpty()) startPalette(preview);
        else {
            AppearanceDraft current = selection(a.phoneUi.settings);
            stage(current.pickTheme("custom", current.getBackground()));
        }
    }

    /** Stays in reach under the page while a choice is being tried on. */
    void footer(LinearLayout shell) {
        LinearLayout bar = a.views.actionBar(shell);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        String cancel = PhoneControls.id("appearance.cancel", Widget.BUTTON);
        a.views.secondaryAction(bar, a.t(a.phoneUi.data.actionLabel(cancel)), () -> {
            importRevision++;
            draft = null;
            paletteDraft = null;
            a.render();
        }).setTag("phone." + cancel);
        String apply = PhoneControls.id("appearance.apply", Widget.BUTTON);
        a.views.primaryAction(bar, a.t(a.phoneUi.data.actionLabel(apply)), this::apply).setTag("phone." + apply);
    }

    private void apply() {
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
        String ring = PhoneControls.id("appearance.counterclockwise", Widget.SWITCH);
        LinearLayout ringRow = ui.block();
        ringRow.setTag("phone." + ring);
        a.views.toggle(ringRow, a.t(ui.data.actionLabel(ring)), PhoneStore.counterclockwise(a),
                on -> PhoneStore.preferences(a).edit().putBoolean(ring, on).apply()).setTag("phone." + ring + ".edit");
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

    /** Custom begins as an editable copy of the theme on show. */
    private void startPalette(PhoneStore preview) {
        try {
            stagePalette(PaletteEditor.document(preview).toString());
        } catch (IOException | JSONException invalid) {
            android.util.Log.w("MiqatStyle", "Custom palette unavailable", PhoneFailure.redact(invalid));
            a.notice("phone_theme_file_invalid");
        }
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
                        stagePalette(payload);
                });
            } catch (IOException | JSONException | SecurityException invalid) {
                android.util.Log.w("MiqatStyle", "Custom palette import failed", PhoneFailure.redact(invalid));
                a.runOnUiThread(() -> {
                    if (!a.isDestroyed() && revision == importRevision) a.notice("phone_theme_file_invalid");
                });
            }
        });
    }

    private void stagePalette(String colours) {
        AppearanceDraft current = selection(a.phoneUi.settings);
        paletteDraft = colours;
        stage(current.pickTheme("custom", current.getBackground()));
    }
}
