package tv.miqat.companion;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;

import org.json.JSONObject;
import tv.miqat.core.ThemePalette;

/** Bounded widget background image; foreground text stays native and accessible. */
final class WidgetBackground {
    private WidgetBackground() {}

    static Bitmap create(
            Context context,
            PhoneStore settings,
            WidgetOptions options,
            JSONObject colors,
            String scene,
            ThemePalette.WidgetContrast contrast,
            int width,
            int height,
            int next) throws Exception {
        return create(context, settings, options, colors, scene, contrast, width, height, 0, false, next);
    }

    /** `circle` is the countdown circle's diameter, or 0. `panel` extends it to hold the day beside or below. */
    static Bitmap create(Context context, PhoneStore settings, WidgetOptions options, JSONObject colors, String scene,
            ThemePalette.WidgetContrast contrast, int width, int height, int circle, boolean panel, int next)
            throws Exception {
        width = Math.max(1, Math.min(1200, width));
        height = Math.max(1, Math.min(1200, height));
        float scale = Math.min(2f, 384f / Math.max(width, height));
        Bitmap image =
                Bitmap.createBitmap(
                        Math.max(1, Math.round(width * scale)),
                        Math.max(1, Math.round(height * scale)),
                        Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.scale(scale, scale);
        int dimension =
                options.shape.equals("square")
                        ? R.dimen.widget_corner_square
                        : options.shape.equals("soft")
                                ? R.dimen.widget_corner_soft
                                : R.dimen.widget_corner_rounded;
        float radius =
                context.getResources().getDimension(dimension)
                        / context.getResources().getDisplayMetrics().density;
        radius = Math.min(radius, Math.min(width, height) / 4f);
        Path outline = new Path();
        if (circle > 0 && !panel) outline.addCircle(width / 2f, height / 2f,
                Math.min(width, height) / 2f, Path.Direction.CW);
        else outline.addRoundRect(0, 0, width, height, radius, radius, Path.Direction.CW);
        canvas.clipPath(outline);
        canvas.drawColor(Color.parseColor(colors.getString("lapis-800")));
        if ("dial".equals(options.treatment) && circle == 0) {
            android.graphics.Paint line = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            line.setStyle(android.graphics.Paint.Style.STROKE);
            line.setColor(Color.parseColor(colors.getString("gold-400")));
            line.setAlpha(56);
            line.setStrokeWidth(Math.max(1, width / 300f));
            float r = Math.min(width, height) * .46f;
            canvas.drawCircle(width / 2f, height / 2f, r, line);
            line.setAlpha(24);
            canvas.drawCircle(width / 2f, height / 2f, r * .91f, line);
        }
        if (!scene.equals("plain")) {
            int ground = Color.parseColor(colors.getString("lapis-900"));
            int artworkShade = contrast == null ? 153 : contrast.getShade();
            try {
                android.graphics.drawable.Drawable backdrop =
                        "miqat_signature".equals(scene) && contrast == null && next >= 0
                                ? new tv.miqat.ui.Stillwater(ground, Color.parseColor(colors.getString("lapis-700")),
                                        Color.parseColor(colors.getString("gold-200")), next)
                                : PhoneBackdrop.selected(context, settings, scene, options.artworkTheme(settings));
                backdrop.setBounds(0, 0, width, height);
                backdrop.draw(canvas);
                GradientDrawable shade =
                        new GradientDrawable(
                                GradientDrawable.Orientation.TOP_BOTTOM,
                                new int[] {
                                    (ground & 0xffffff) | (artworkShade << 24),
                                    (ground & 0xffffff) | (Math.max(229, artworkShade) << 24)
                                });
                shade.setBounds(0, 0, width, height);
                shade.draw(canvas);
            } catch (java.io.IOException unavailable) {
                android.util.Log.w("MiqatWidget", "Widget background unavailable", unavailable);
                if (contrast != null) canvas.drawColor(ground);
            }
        }
        return image;
    }
}
