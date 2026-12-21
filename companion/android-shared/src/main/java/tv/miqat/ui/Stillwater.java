package tv.miqat.ui;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.FrameLayout;

/** Theme-tinted vector scene. Geometry and gradients change only at prayer or size boundaries. */
public final class Stillwater extends Drawable {
    private static final int[] SKY = {0xff4a577d, 0, 0xfff9ce61, 0xff33737b, 0xff874862, 0xff182953};
    private static final int[] LIGHT = {0xffffb897, 0, 0xfffff2a0, 0xffedc28c, 0xffff995a, 0xff645687};
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path[] hills = new Path[4];
    private final int[] colors = new int[4];
    private final int ground, hill, gold;
    private LinearGradient gradient;
    private int prayer = -1;

    public Stillwater(int ground, int hill, int gold, int next) {
        this.ground = ground;
        this.hill = hill;
        this.gold = gold;
        for (int layer = 0; layer < hills.length; layer++) {
            Path path = hills[layer] = new Path();
            path.moveTo(0, 720);
            for (int x = 0; x <= 1280; x += 8) {
                double edge = Math.pow(Math.abs(x - 640) / 640.0, 1.55);
                double ripple = 20 * Math.sin(x / 85.0 + layer * 2) + 9 * Math.cos(x / 41.0 - layer)
                        + 3 * Math.cos(x / 16.0);
                path.lineTo(x, (float) (370 + layer * 32 - edge * 95 + ripple * (.4 + edge)));
            }
            path.lineTo(1280, 720);
            path.close();
        }
        setPrayer(next);
    }

    private static int mix(int a, int b, int percent) {
        return Color.rgb((Color.red(a) * (100 - percent) + Color.red(b) * percent) / 100,
                (Color.green(a) * (100 - percent) + Color.green(b) * percent) / 100,
                (Color.blue(a) * (100 - percent) + Color.blue(b) * percent) / 100);
    }

    public void setPrayer(int next) {
        if (next < 0 || next >= SKY.length || next == 1 || next == prayer) return;
        prayer = next;
        boolean noon = next == 2;
        int horizon = mix(LIGHT[next], gold, 16);
        gradient = new LinearGradient(0, 0, 0, 720,
                new int[] {ground, mix(ground, hill, 72), mix(SKY[next], noon ? gold : hill, 28), horizon, ground},
                new float[] {0, .13f, noon ? .34f : .27f, .48f, .72f}, Shader.TileMode.CLAMP);
        colors[0] = mix(hill, horizon, 33);
        colors[1] = mix(hill, horizon, 14);
        colors[2] = mix(hill, ground, 48);
        colors[3] = mix(hill, ground, 83);
        invalidateSelf();
    }

    @Override public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (gradient == null || b.isEmpty()) return;
        int save = canvas.save();
        canvas.clipRect(b);
        canvas.translate(b.left, b.top);
        canvas.scale(b.width() / 1280f, b.height() / 720f);
        brush.setShader(gradient);
        canvas.drawRect(0, 0, 1280, 720, brush);
        brush.setShader(null);
        if (prayer == 0 || prayer == 5) {
            brush.setColor(0x88fff4d3);
            for (int i = 1; i <= (prayer == 0 ? 35 : 110); i++)
                canvas.drawCircle(i * 431 % 1280, i * i * 73 % 245, i % 3 == 0 ? 1.4f : .8f, brush);
        }
        for (int i = 0; i < hills.length; i++) {
            if (i == 2) mosque(canvas);
            brush.setColor(colors[i]);
            canvas.drawPath(hills[i], brush);
        }
        canvas.drawColor((ground & 0xffffff) | 0x3d000000);
        canvas.restoreToCount(save);
    }

    private void mosque(Canvas canvas) {
        brush.setColor(colors[2]);
        canvas.drawCircle(977, 316, 32, brush);
        canvas.drawRect(937, 314, 1017, 470, brush);
        canvas.drawRect(976, 270, 978, 292, brush);
        for (int x = 920; x <= 1034; x += 114) {
            canvas.drawRect(x - 4, 244, x + 4, 470, brush);
            canvas.drawRect(x - 7, 265, x + 7, 270, brush);
            canvas.drawRect(x - 1, 230, x + 1, 250, brush);
        }
        if (prayer == 0 || prayer >= 4) {
            brush.setColor(gold);
            for (int x = 945; x <= 1009; x += 8)
                canvas.drawRoundRect(x, 327, x + 3, 338, 2, 2, brush);
        }
    }

    @Override public void setAlpha(int alpha) { brush.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { brush.setColorFilter(filter); }
    @SuppressWarnings("deprecation")
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

    /** Two tiny alpha layers on the visible host clock, outside the wallpaper display list. */
    public static final class Stars {
        private final View[] dots = new View[2];
        public Stars(FrameLayout host, int diameter) {
            for (int i = 0; i < dots.length; i++) {
                View star = new View(host.getContext());
                GradientDrawable dot = new GradientDrawable();
                dot.setShape(GradientDrawable.OVAL);
                dot.setColor(0xffffefd1);
                star.setBackground(dot);
                star.setAlpha(0);
                star.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                host.addView(star, new FrameLayout.LayoutParams(diameter, diameter));
                dots[i] = star;
            }
            host.addOnLayoutChangeListener((v, left, top, right, bottom, oldL, oldT, oldR, oldB) -> {
                for (int i = 0; i < dots.length; i++) {
                    dots[i].setX(v.getWidth() * (i == 0 ? .13f : .72f));
                    dots[i].setY(v.getHeight() * (i == 0 ? .085f : .17f));
                }
            });
        }

        public void tick(long now, boolean motion, int prayer) {
            boolean night = motion && (prayer == 0 || prayer == 5);
            for (int i = 0; i < dots.length; i++) {
                long period = i == 0 ? 14000L : 19000L;
                dots[i].setAlpha(night ? .43f + .21f * (float) Math.cos((now % period) * 2 * Math.PI / period) : 0);
            }
        }
    }

    /** Draw separately from the static scene so only this area needs a progress update. */
    public static final class Dial extends Drawable {
        private final RectF circle = new RectF();
        private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int tint, accent;
        private int degrees = -1;
        private int glow;
        // Use the host's visible countdown tick. No frame loop, timer or wallpaper invalidation.
        public void tick(long now, boolean motion) {
            int next = motion ? 42 + (int) (22 * Math.cos(now % 16000L * Math.PI / 8000)) : 0;
            if (next == glow) return;
            glow = next;
            invalidateSelf();
        }
        public Dial(int ground, int accent) {
            this.accent = accent;
            tint = (ground & 0xffffff) | 0x99000000;
            pen.setStrokeCap(Paint.Cap.ROUND);
        }
        public void progress(double fraction) {
            int next = (int) Math.round(fraction * 260);
            if (next == degrees) return;
            degrees = next;
            invalidateSelf();
        }
        @Override protected void onBoundsChange(Rect b) {
            float radius = Math.min(b.width(), b.height()) * .48f;
            circle.set(b.exactCenterX() - radius, b.exactCenterY() - radius,
                    b.exactCenterX() + radius, b.exactCenterY() + radius);
            pen.setStrokeWidth(Math.max(1, radius / 48));
        }
        @Override public void draw(Canvas canvas) {
            pen.setStyle(Paint.Style.FILL);
            pen.setColor(tint);
            canvas.drawOval(circle, pen);
            pen.setStyle(Paint.Style.STROKE);
            pen.setColor((accent & 0xffffff) | 0x66000000);
            canvas.drawArc(circle, 140, 260, false, pen);
            if (degrees < 0) return;
            pen.setColor(accent);
            canvas.drawArc(circle, 140, degrees, false, pen);
            double angle = Math.toRadians(140 + degrees);
            float r = circle.width() / 2;
            pen.setStyle(Paint.Style.FILL);
            float x = circle.centerX() + r * (float) Math.cos(angle);
            float y = circle.centerY() + r * (float) Math.sin(angle);
            canvas.drawCircle(x, y, r * .038f, pen);
            if (glow > 0) {
                pen.setAlpha(glow);
                canvas.drawCircle(x, y, r * .078f, pen);
            }
        }
        @Override public void setAlpha(int alpha) { pen.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { pen.setColorFilter(filter); }
        @SuppressWarnings("deprecation")
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
