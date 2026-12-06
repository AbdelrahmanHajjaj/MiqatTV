package tv.miqat.companion;

import android.graphics.Color;
import android.util.JsonReader;
import android.util.JsonToken;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import tv.miqat.core.ThemePalette;
import tv.miqat.core.UiContract;

final class PhoneTheme {
    static final String STORAGE = "appearance.custom-palette";
    static final ThemePalette RULES = ThemePalette.INSTANCE;

    static int artworkShade(JSONObject colors, int ground, int minimum) throws JSONException {
        int opacity = RULES.artworkOpacity(ground, Color.parseColor(colors.getString("plaster-100")),
                Color.parseColor(colors.getString("mist-400")), Color.parseColor(colors.getString("gold-400")), minimum);
        return (ground & 0xffffff) | (opacity << 24);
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

    static JSONObject decode(String value) throws IOException, JSONException {
        if (value.getBytes(StandardCharsets.UTF_8).length > RULES.importLimit())
            throw new IOException("Theme file too large");
        JSONObject theme = new JSONObject();
        try (JsonReader fields = new JsonReader(new StringReader(value))) {
            Set<String> names = new HashSet<>();
            fields.beginObject();
            while (fields.hasNext()) {
                String key = fields.nextName();
                if (!names.add(key)) throw new IOException("Duplicate theme field");
                switch (key) {
                    case "version":
                    case "lighting":
                        if (fields.peek() != JsonToken.NUMBER) throw new IOException("Invalid theme number");
                        theme.put(key, fields.nextInt());
                        break;
                    case "background":
                    case "surface":
                        theme.put(key, string(fields));
                        break;
                    case "colors":
                        JSONObject colors = new JSONObject();
                        fields.beginObject();
                        while (fields.hasNext()) {
                            String role = fields.nextName();
                            if (colors.has(role)) throw new IOException("Duplicate theme colour");
                            colors.put(role, string(fields));
                        }
                        fields.endObject();
                        theme.put(key, colors);
                        break;
                    default: throw new IOException("Unknown theme field");
                }
            }
            fields.endObject();
            if (fields.peek() != JsonToken.END_DOCUMENT || theme.optInt("version") != 1)
                throw new IOException("Invalid theme version or trailing data");
        }
        return theme;
    }

    private static String string(JsonReader reader) throws IOException {
        if (reader.peek() != JsonToken.STRING) throw new IOException("Invalid theme text");
        return reader.nextString();
    }

    static JSONObject colors(PhoneData data, JSONObject theme) throws IOException, JSONException {
        if (theme.has("background") && (theme.optString("background").equals("theme") ||
                !Arrays.asList(UiContract.INSTANCE.choices("appearance.background")).contains(theme.optString("background"))))
            throw new IOException("Unknown theme background");
        String surface = theme.optString("surface", "classic");
        if (!data.themeSurfaces.contains(surface) || theme.optInt("lighting", 0) < 0 || theme.optInt("lighting", 0) > 100)
            throw new IOException("Invalid theme surface or lighting");
        JSONObject base = data.colors("mihrab");
        Map<String, String> colors = new LinkedHashMap<>();
        for (Iterator<String> keys = base.keys(); keys.hasNext();) {
            String role = keys.next();
            colors.put(role, base.getString(role));
        }
        JSONObject overrides = theme.optJSONObject("colors");
        if (overrides != null) for (Iterator<String> keys = overrides.keys(); keys.hasNext();) {
            String role = keys.next();
            String color = overrides.getString(role);
            if (!data.themeKeys.contains(role) || !RULES.validColor(color)) throw new IOException("Invalid theme colour");
            colors.put(role, color);
        }
        if (!RULES.readable(colors, surface, data.themeGlassOpacity)) throw new IOException("Insufficient theme contrast");
        return new JSONObject(colors);
    }
}
