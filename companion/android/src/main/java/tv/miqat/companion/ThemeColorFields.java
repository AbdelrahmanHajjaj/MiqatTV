package tv.miqat.companion;

import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.json.JSONObject;

final class ThemeColorFields {
    static void add(MainActivity a, LinearLayout parent, Iterable<String> keys, JSONObject colors,
                    java.util.function.BiConsumer<String, String> edit) {
        for (String key : keys) {
            EditText field = new EditText(a);
            field.setImeOptions(field.getImeOptions() | EditorInfo.IME_FLAG_NO_FULLSCREEN);
            field.setId(View.generateViewId());
            field.setTag("theme.colour." + key);
            field.setSingleLine(true);
            field.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            field.setTextDirection(View.TEXT_DIRECTION_LTR);
            field.setText(colors.optString(key));
            android.widget.TextView label = a.views.text(a.t(key), 14, a.muted);
            field.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, label.getTextSize());
            label.setLabelFor(field.getId());
            parent.addView(label);
            parent.addView(field);
            field.addTextChangedListener(MainActivity.watcher(value -> edit.accept(key, value)));
        }
    }
}
