package tv.miqat.companion;

import org.json.JSONException;
import org.json.JSONObject;

import tv.miqat.core.ThemeDocument;

public final class ThemeJson {
    private ThemeJson() {}

    public static JSONObject encode(ThemeDocument theme) throws JSONException {
        JSONObject result = new JSONObject().put("version", 1)
                .put("background", theme.getBackground()).put("lighting", theme.getLighting())
                .put("surface", theme.getSurface());
        if (theme.getColors() != null) result.put("colors", new JSONObject(theme.getColors()));
        return result;
    }
}
