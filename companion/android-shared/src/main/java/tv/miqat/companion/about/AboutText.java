package tv.miqat.companion.about;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Bundled About texts as sections: a bold heading over a bulleted list, in the chosen language. */
public final class AboutText {
    private AboutText() {}

    public static CharSequence changelog(Context context, boolean ar) {
        return sections(context, "changelog.json", "releases", "changes", ar);
    }

    public static CharSequence credits(Context context, boolean ar) {
        return sections(context, "credits.json", "sections", "items", ar);
    }

    private static CharSequence sections(Context context, String asset, String list, String items, boolean ar) {
        String language = ar ? "ar" : "en";
        try (InputStream input = context.getAssets().open(asset)) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int read; (read = input.read(buffer)) != -1; ) bytes.write(buffer, 0, read);
            JSONArray sections = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8)).getJSONArray(list);
            SpannableStringBuilder text = new SpannableStringBuilder();
            for (int i = 0; i < sections.length(); i++) {
                JSONObject section = sections.getJSONObject(i);
                if (text.length() > 0) text.append("\n\n");
                int start = text.length();
                text.append(section.getJSONObject("title").getString(language));
                text.setSpan(new StyleSpan(Typeface.BOLD), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                JSONArray lines = section.getJSONArray(items);
                for (int j = 0; j < lines.length(); j++) text.append("\n• ").append(lines.getJSONObject(j).getString(language));
            }
            return text;
        } catch (IOException | JSONException failure) {
            throw new IllegalStateException("Bundled " + asset + " unreadable", failure);
        }
    }
}
