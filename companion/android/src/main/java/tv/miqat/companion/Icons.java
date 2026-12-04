package tv.miqat.companion;

import android.content.Context;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.graphics.drawable.Drawable;
import java.util.HashMap;
import java.util.Map;

/** Generated native vectors share the TV/browser's canonical icon geometry. */
final class Icons {
    private static Map<String, Integer> ids;

    private Icons() {}

    static synchronized int resource(Context context, String name) {
        if (ids == null) ids = load(context.getResources());
        Integer id = ids.get(name);
        if (id == null) throw new IllegalArgumentException("Unknown icon: " + name);
        return id;
    }

    static Drawable get(Context context, String name, int color) {
        Drawable icon = context.getDrawable(resource(context, name)).mutate();
        icon.setTint(color);
        int size = Math.round(24 * context.getResources().getDisplayMetrics().density);
        icon.setBounds(0, 0, size, size);
        return icon;
    }

    private static Map<String, Integer> load(Resources resources) {
        String[] names = resources.getStringArray(R.array.companion_icon_names);
        TypedArray drawables = resources.obtainTypedArray(R.array.companion_icons);
        try {
            Map<String, Integer> result = new HashMap<>();
            for (int i = 0; i < names.length; i++) result.put(names[i], drawables.getResourceId(i, 0));
            return result;
        } finally {
            drawables.recycle();
        }
    }
}
