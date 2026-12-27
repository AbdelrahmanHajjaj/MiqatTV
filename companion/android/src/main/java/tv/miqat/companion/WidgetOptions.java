package tv.miqat.companion;

import android.content.Context;

import android.util.Log;
import org.json.JSONObject;

import java.util.Arrays;
import tv.miqat.core.PhoneBackground;

/** Per-instance presentation only; prayer settings always come from PhoneStore. */
final class WidgetOptions {
    private static final String TAG = "MiqatWidgetOptions";
    static final String[] LAYOUTS = {"next", "day", "strip", "circle"};
    static final int CIRCLE_SIZE = 160;
    static final String[] SHAPES = {"rounded", "soft", "square"};
    String layout = "day", theme = "app", scene = "plain", shape = "rounded";
    // Explicit compact formats remain on the Next prayer provider. Older widgets still adapt.
    String format = "auto", treatment = "custom";
    // "app" follows Miqat's own light or dark choice.
    String look = "app";
    boolean date, counterclockwise, hijri = true;
    int size = 100, opacity = 100;

    static WidgetOptions read(Context context, int id) {
        String stored = PhoneStore.preferences(context).getString("widget-" + id, null);
        WidgetOptions options = from(context, stored == null ? "{}" : stored);
        if (stored == null) {
            options.layout = PrayerWidget.initialLayout(context, id);
            if ("next".equals(options.layout)) options.scene = "app";
            if (PrayerWidget.isWide(context, id)) options.format = "wide";
        }
        return options;
    }

    static WidgetOptions from(Context context, String encoded) {
        WidgetOptions options = new WidgetOptions();
        try {
            JSONObject data = new JSONObject(encoded);
            String format = data.optString("format");
            if (Arrays.asList("one", "wide", "pair").contains(format)) options.format = format;
            String treatment = data.optString("treatment");
            if (Arrays.asList("landscape", "paper", "dial").contains(treatment)) options.treatment = treatment;
            String look = data.optString("look");
            if (Arrays.asList("light", "dark").contains(look)) options.look = look;
            String layout = data.optString("layout", "day"), theme = data.optString("theme", "app");
            if (Arrays.asList(LAYOUTS).contains(layout)) options.layout = layout;
            if (theme.equals("app") || new Catalog(context).data.getJSONObject("themes").has(theme))
                options.theme = theme;
            String scene = data.optString("scene", "plain"),
                    shape = data.optString("shape", "rounded");
            JSONObject art = PhoneData.get(context).source.getJSONObject("backgroundArt");
            boolean drawable = art.getJSONObject("groundRoles").has(scene)
                    || PhoneData.texts(art.getJSONArray("scenes")).contains(scene);
            options.scene = PhoneBackground.INSTANCE.widgetChoice(scene, drawable);
            if (Arrays.asList(SHAPES).contains(shape)) options.shape = shape;
            options.opacity =
                    Math.max(
                            0,
                            Math.min(
                                    100,
                                    data.optInt(
                                            "opacity",
                                            data.optBoolean("background", true) ? 100 : 0)));
            options.hijri = data.optBoolean("hijri", true);
            options.date = data.optBoolean("date", false);
            options.counterclockwise = data.optBoolean("counterclockwise", false);
            options.size = data.optInt("size") == 120 ? 120 : 100;
        } catch (Exception invalid) {
            Log.w(TAG, "Widget presentation invalid", invalid); }
        return options;
    }

    String artworkTheme(PhoneStore settings) {
        return scene.equals("app") || theme.equals("app") ? settings.value("appearance.theme") : theme;
    }

    int height() {
        if (layout.equals("circle")) return CIRCLE_SIZE;
        if (layout.equals("next") && (format.equals("pair") || format.equals("wide"))) return 110;
        return layout.equals("day") ? 300 : layout.equals("next") ? 80 : 140;
    }

    String fit(int width, int height, float fontScale) {
        return tv.miqat.companion.core.WidgetFit.INSTANCE.presentation(
                layout, format, width, height, Math.max(1f, fontScale) * size / 100f);
    }

    /** The countdown ring is a picture, so it needs redrawing between prayers. */
    boolean drawsRing() {
        return layout.equals("circle") || layout.equals("next") && format.equals("pair");
    }

    String encode() {
        try {
            return new JSONObject()
                    .put("layout", layout)
                    .put("format", format)
                    .put("treatment", treatment)
                    .put("look", look)
                    .put("theme", theme)
                    .put("scene", scene)
                    .put("shape", shape)
                    .put("opacity", opacity)
                    .put("hijri", hijri)
                    .put("date", date)
                    .put("counterclockwise", counterclockwise)
                    .put("size", size)
                    .toString();
        } catch (org.json.JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    boolean save(Context context, int id) {
        return PhoneStore.preferences(context).edit().putString("widget-" + id, encode()).commit();
    }
}
