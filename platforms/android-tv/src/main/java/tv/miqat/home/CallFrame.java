package tv.miqat.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** The player can float over the current app or cover it with the selected scene. */
final class CallFrame extends Drawable {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outline = new Path();
    private final tv.miqat.ui.Stillwater scenery;
    private final Drawable backdrop;
    private final float width;
    private final boolean circle;
    private float left, top;

    CallFrame(Context context, int prayer, boolean circle, boolean full) {
        this.circle = circle;
        scenery = Appearance.signature() ? new tv.miqat.ui.Stillwater(
                Palette.LAPIS_950, Palette.LAPIS_700, Palette.GOLD_200, prayer) : null;
        backdrop = full ? (scenery != null ? scenery : Appearance.background(context)) : null;
        width = Ui.px(circle ? 868 : 744) * Math.min(1.18f, Ui.factor(context));
        fill.setColor(Appearance.surface().fill(Palette.LAPIS_800));
        fill.setAlpha(full ? 216 : 255);
        edge.setColor(Palette.GOLD_200);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeJoin(Paint.Join.ROUND);
        edge.setStrokeWidth(Ui.px(Tokens.BORDER_ARCH_REST_WIDTH));
    }

    @Override protected void onBoundsChange(Rect bounds) {
        float frameWidth = Math.min(width, bounds.width());
        float height = Math.min(frameWidth * Tokens.ARCH_H / Tokens.ARCH_W, bounds.height() + Ui.px(68));
        left = bounds.exactCenterX() - frameWidth / 2;
        // Keep the canonical proportions and extend the closed end past the visible viewport.
        top = bounds.top + Math.max(Ui.px(Tokens.SPACE_8), bounds.height() - height + Ui.px(Tokens.SPACE_5));
        if (circle) {
            frameWidth = Math.min(frameWidth, bounds.height() - Ui.px(72));
            height = frameWidth;
            left = bounds.exactCenterX() - frameWidth / 2;
            top = bounds.exactCenterY() - frameWidth / 2;
            outline.reset();
            outline.addCircle(frameWidth / 2, height / 2, frameWidth / 2 - Ui.px(3), Path.Direction.CW);
        } else {
            MiqatShape.set(outline, frameWidth, height, false);
        }
        if (backdrop != null) backdrop.setBounds(bounds);
        else if (scenery != null) scenery.setBounds(0, 0, Math.round(frameWidth), Math.round(height));
    }

    @Override public void draw(Canvas canvas) {
        int saved = canvas.save();
        canvas.clipRect(getBounds());
        if (backdrop != null) {
            canvas.drawColor(Palette.LAPIS_950);
            backdrop.draw(canvas);
            canvas.drawColor(0x38000000);
        }
        canvas.translate(left, top);
        canvas.drawPath(outline, fill);
        if (backdrop == null && scenery != null) {
            int inside = canvas.save();
            canvas.clipPath(outline);
            scenery.draw(canvas);
            canvas.drawColor((Palette.LAPIS_950 & 0xffffff) | 0x88000000);
            canvas.restoreToCount(inside);
        }
        canvas.drawPath(outline, edge);
        if (circle) {
            float radius = (getBounds().exactCenterX() - left) - Ui.px(3);
            float x = radius * 1.7071f + Ui.px(3), y = radius * .2929f + Ui.px(3);
            edge.setStyle(Paint.Style.FILL);
            canvas.drawCircle(x, y, Ui.px(9), edge);
            edge.setStyle(Paint.Style.STROKE);
        }
        canvas.restoreToCount(saved);
    }

    @Override public void setAlpha(int alpha) {
        fill.setAlpha(alpha);
        edge.setAlpha(alpha);
        invalidateSelf();
    }

    @Override public void setColorFilter(ColorFilter filter) {
        fill.setColorFilter(filter);
        edge.setColorFilter(filter);
        invalidateSelf();
    }

    @Deprecated @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
