package tv.miqat.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

/** Draws the call Mihrab on the viewport, open at the bottom and clear outside its silhouette. */
final class CallFrame extends Drawable {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outline = new Path();
    private final float width;
    private float left, top;

    CallFrame(Context context) {
        width = Ui.px(720) * Ui.factor(context);
        fill.setColor(Appearance.surface().fill(Palette.LAPIS_800));
        fill.setAlpha(255);
        edge.setColor(Palette.GOLD_200);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeJoin(Paint.Join.ROUND);
        edge.setStrokeWidth(Ui.px(Tokens.BORDER_ARCH_REST_WIDTH));
    }

    @Override protected void onBoundsChange(Rect bounds) {
        float frameWidth = Math.min(width, bounds.width());
        float height = frameWidth * Tokens.ARCH_H / Tokens.ARCH_W;
        left = bounds.exactCenterX() - frameWidth / 2;
        // Keep the canonical proportions and extend the closed end past the visible viewport.
        top = bounds.top + Math.max(Ui.px(Tokens.SPACE_8), bounds.height() - height + Ui.px(Tokens.SPACE_5));
        MiqatShape.set(outline, frameWidth, height, false);
    }

    @Override public void draw(Canvas canvas) {
        int saved = canvas.save();
        canvas.clipRect(getBounds());
        canvas.translate(left, top);
        canvas.drawPath(outline, fill);
        canvas.drawPath(outline, edge);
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
