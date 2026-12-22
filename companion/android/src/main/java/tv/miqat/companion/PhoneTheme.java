package tv.miqat.companion;

import android.graphics.Color;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import tv.miqat.companion.core.AndroidPhoneChoiceMigrations;
import tv.miqat.core.PhoneBackground;
import tv.miqat.core.ThemeDocument;
import tv.miqat.core.ThemePalette;

final class PhoneTheme {
    static final String STORAGE = "appearance.custom-palette";
    static final ThemePalette RULES = ThemePalette.INSTANCE;

    static int artworkShade(JSONObject colors, int ground, int minimum) throws JSONException {
        int opacity = RULES.artworkOpacity(ground, Color.parseColor(colors.getString("plaster-100")),
                Color.parseColor(colors.getString("mist-400")), Color.parseColor(colors.getString("gold-400")), minimum);
        return (ground & 0xffffff) | (opacity << 24);
    }

    /** Artwork behind text: at least `minimum`, and stronger where the theme needs it to stay readable. */
    static JSONObject light(PhoneData data, String theme, JSONObject authored) throws JSONException {
        JSONObject designed = data.source.getJSONObject("lightColors").optJSONObject(theme);
        if (designed != null) return designed;
        Map<String, String> colors = new LinkedHashMap<>();
        for (Iterator<String> keys = authored.keys(); keys.hasNext();) {
            String role = keys.next();
            colors.put(role, authored.getString(role));
        }
        return new JSONObject(tv.miqat.core.LightPalette.INSTANCE.of(colors));
    }

    static String read(InputStream input) throws IOException {
        if (input == null) throw new IOException("Theme file unavailable");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        for (int count; (count = input.read(buffer)) != -1;) {
            if (bytes.size() + count > RULES.importLimit()) throw new IOException("Theme file too large");
            bytes.write(buffer, 0, count);
        }
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
    }

    static ThemeDocument decode(PhoneData data, String value) throws IOException {
        ThemeDocument theme = parse(value);
        if (!theme.supports(data.themeKeys, data.themeBackgrounds, data.themeSurfaces))
            throw new IOException("Invalid theme document");
        return theme;
    }

    static String migrateBackground(PhoneData data, int savedVersion, String value) throws IOException, JSONException {
        String id = "appearance.background";
        if (data.paletteChoiceMigrations.stream().noneMatch(rule -> rule.getVersion() > savedVersion))
            return value;
        String background = parse(value).getBackground();
        if (background == null) return value;
        String selected = PhoneBackground.INSTANCE.choiceScene(background);
        String migrated = AndroidPhoneChoiceMigrations.INSTANCE.apply(savedVersion, data.version,
                Map.of(id, selected), data.paletteChoiceMigrations).get(id);
        if (selected.equals(migrated)) return value;
        String json = value.startsWith("\uFEFF") ? value.substring(1) : value;
        return new JSONObject(json).put("background", PhoneBackground.INSTANCE.paletteScene(migrated)).toString();
    }

    private static ThemeDocument parse(String value) throws IOException {
        ThemeDocument theme = ThemeDocument.Companion.parse(
                value, RULES.importLimit(), ThemeDocument.IntegerPolicy.EXACT_VALUE, true);
        if (theme == null) throw new IOException("Invalid theme document");
        return theme;
    }

    static JSONObject colors(PhoneData data, ThemeDocument theme) throws IOException, JSONException {
        JSONObject base = data.colors("mihrab");
        Map<String, String> defaults = new LinkedHashMap<>();
        for (Iterator<String> keys = base.keys(); keys.hasNext();) {
            String role = keys.next();
            defaults.put(role, base.getString(role));
        }
        Map<String, String> colors = theme.mergedColors(defaults);
        if (!RULES.readable(colors, theme.getSurface(), data.themeGlassOpacity, true))
            throw new IOException("Insufficient theme contrast");
        return new JSONObject(colors);
    }
}
