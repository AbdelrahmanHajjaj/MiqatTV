package tv.miqat.companion;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** The widgets people can choose, each with the size Android first gives it and stored as a layout and format pair. */
enum WidgetType {
    NEXT("next", "auto", "widget_next", 1, 1),
    WIDE("next", "wide", "widget_wide", 4, 1),
    PAIR("next", "pair", "widget_pair", 4, 1),
    CIRCLE("circle", "auto", "widget_circle", 2, 2),
    STRIP("strip", "auto", "widget_compact", 5, 2),
    DAY("day", "auto", "widget_day", 4, 4);

    final String layout, format, label;
    final int columns, rows;

    WidgetType(String layout, String format, String label, int columns, int rows) {
        this.layout = layout;
        this.format = format;
        this.label = label;
        this.columns = columns;
        this.rows = rows;
    }

    static WidgetType of(WidgetOptions options) {
        for (WidgetType type : values())
            if (type.layout.equals(options.layout) && type.format.equals(options.format)) return type;
        // "One cell" is Next prayer with its layout fixed. Other layouts ignore the format.
        for (WidgetType type : values()) if (type.layout.equals(options.layout)) return type;
        return DAY;
    }

    String tag() {
        return layout.equals("next") && columns > 1 ? "widget.format." + format : "widget.layout." + layout;
    }

    /** A small outline of the widget: its proportions and where its text sits. */
    View sketch(Context context, int ink, int accent) {
        return new Sketch(context, this, ink, accent);
    }

    private static final class Sketch extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private final WidgetType type;
        private final int ink, accent;
        private final float dp;

        Sketch(Context context, WidgetType type, int ink, int accent) {
            super(context);
            this.type = type;
            this.ink = ink;
            this.accent = accent;
            dp = context.getResources().getDisplayMetrics().density;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            canvas.save();
            if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) canvas.scale(-1, 1, getWidth() / 2f, 0);
            float width = Math.min(getWidth() - 2 * dp, (type.columns == 1 ? 26 : type.columns == 2 ? 40 : 72) * dp);
            float height = Math.min(getHeight() - 2 * dp, (type.rows == 1 ? 24 : type == STRIP ? 28 : 42) * dp);
            canvas.translate((getWidth() - width) / 2, (getHeight() - height) / 2);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f * dp);
            paint.setColor(ink);
            box.set(0, 0, width, height);
            canvas.drawRoundRect(box, 7 * dp, 7 * dp, paint);
            switch (type) {
                case NEXT:
                    bar(canvas, .25f, .3f, .5f, width, height, ink);
                    bar(canvas, .2f, .62f, .6f, width, height, accent);
                    break;
                case WIDE:
                    bar(canvas, .1f, .35f, .25f, width, height, ink);
                    bar(canvas, .1f, .65f, .35f, width, height, accent);
                    bar(canvas, .65f, .5f, .25f, width, height, accent);
                    break;
                case PAIR:
                    for (int i = 0; i < 2; i++) {
                        bar(canvas, .1f + .47f * i, .35f, .2f, width, height, ink);
                        bar(canvas, .1f + .47f * i, .65f, .33f, width, height, i == 0 ? accent : ink);
                    }
                    break;
                case CIRCLE:
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(3 * dp);
                    paint.setColor(accent);
                    float inset = 7 * dp;
                    box.set(inset, inset, width - inset, height - inset);
                    canvas.drawArc(box, -90, 250, false, paint);
                    bar(canvas, .36f, .5f, .28f, width, height, ink);
                    break;
                case STRIP:
                    for (int i = 0; i < 6; i++) {
                        bar(canvas, .07f + .148f * i, .36f, .09f, width, height, i == 2 ? accent : ink);
                        bar(canvas, .07f + .148f * i, .66f, .09f, width, height, i == 2 ? accent : ink);
                    }
                    break;
                default:
                    for (int i = 0; i < 5; i++) {
                        float y = .16f + .17f * i;
                        bar(canvas, .1f, y, .3f, width, height, i == 1 ? accent : ink);
                        bar(canvas, .68f, y, .22f, width, height, i == 1 ? accent : ink);
                    }
            }
            canvas.restore();
        }

        private void bar(Canvas canvas, float x, float y, float length, float width, float height, int color) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            box.set(x * width, y * height - 1.5f * dp, (x + length) * width, y * height + 1.5f * dp);
            canvas.drawRoundRect(box, 1.5f * dp, 1.5f * dp, paint);
        }
    }
}
