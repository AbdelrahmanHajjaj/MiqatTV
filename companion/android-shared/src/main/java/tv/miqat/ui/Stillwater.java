package tv.miqat.ui;

import android.graphics.Bitmap;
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
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private static final Path DOME = new Path(), TOWER = new Path();
    static {
        SignatureShape.dome(DOME);
        SignatureShape.tower(TOWER);
    }
    private final Path[] hills = new Path[4];
    private final int[] colors = new int[4];
    private final int ground, hill, gold;
    private LinearGradient gradient;
    private final boolean light;
    private int prayer = -1;
    private Bitmap painted;
    /** Opacity and tint of the finished scene. */
    private final Paint finish = new Paint();

    public Stillwater(int ground, int hill, int gold, int next) {
        this.ground = ground;
        this.hill = hill;
        this.gold = gold;
        light = Color.luminance(ground) > .5f;
        for (int layer = 0; layer < hills.length; layer++) {
            Path path = hills[layer] = new Path();
            path.moveTo(0, 720);
            int[] row = SignatureShape.RIDGES[layer];
            for (int x = 0; x < row.length; x++) path.lineTo(x * 4, row[x] / 10f);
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
        // The dawn sky stays until sunrise.
        if (next == 1) next = 0;
        if (next < 0 || next >= SKY.length || next == prayer) return;
        prayer = next;
        painted = null;
        boolean noon = next == 2;
        if (light) {
            // Misty daylight: the prayer tints the sky while text over it stays dark.
            int glow = mix(LIGHT[next], ground, 45);
            gradient = new LinearGradient(0, 0, 0, 720,
                    new int[] {ground, mix(ground, SKY[next], 14), mix(ground, SKY[next], 24), glow, ground},
                    new float[] {0, .13f, .27f, .48f, .72f}, Shader.TileMode.CLAMP);
            colors[0] = mix(mix(ground, gold, 14), glow, 40);
            colors[1] = mix(ground, gold, 18);
            colors[2] = mix(ground, gold, 24);
            colors[3] = mix(ground, gold, 14);
            invalidateSelf();
            return;
        }
        int horizon = mix(LIGHT[next], gold, 16);
        gradient = new LinearGradient(0, 0, 0, 720,
                new int[] {ground, mix(ground, hill, 72), mix(SKY[next], noon ? gold : hill, 28), horizon, ground},
                new float[] {0, .13f, noon ? .34f : .27f, .48f, .72f}, Shader.TileMode.CLAMP);
        colors[0] = mix(hill, horizon, 33);
        colors[1] = mix(hill, horizon, 14);
        colors[2] = mix(hill, ground, 48);
        colors[3] = mix(hill, ground, 94);
        invalidateSelf();
    }

    @Override public void draw(Canvas canvas) {
        Rect b = getBounds();
        if (gradient == null || b.isEmpty()) return;
        if (!canvas.isHardwareAccelerated()) {
            boolean plain = finish.getAlpha() == 255 && finish.getColorFilter() == null;
            int save = plain ? 0 : canvas.saveLayer(new RectF(b), finish);
            paint(canvas, b);
            if (!plain) canvas.restoreToCount(save);
            return;
        }
        // Large outlines are costly to redraw under an animation, so the GPU reuses one finished image.
        if (painted == null || painted.getWidth() != b.width() || painted.getHeight() != b.height()) {
            painted = Bitmap.createBitmap(b.width(), b.height(), LightGraphics.format());
            paint(new Canvas(painted), new Rect(0, 0, b.width(), b.height()));
        }
        canvas.drawBitmap(painted, b.left, b.top, finish);
    }

    private void paint(Canvas canvas, Rect b) {
        int save = canvas.save();
        canvas.clipRect(b);
        canvas.translate(b.left, b.top);
        canvas.scale(b.width() / 1280f, b.height() / 720f);
        brush.setShader(gradient);
        canvas.drawRect(0, 0, 1280, 720, brush);
        brush.setShader(null);
        if (!light && (prayer == 0 || prayer == 5)) {
            brush.setColor(0x88fff4d3);
            for (int i = 1; i <= (prayer == 0 ? 35 : 110); i++)
                canvas.drawCircle(i * 431 % 1280, i * i * 73 % 245, i % 3 == 0 ? 1.4f : .8f, brush);
        }
        for (int i = 0; i < hills.length; i++) {
            if (i == 2) mosque(canvas);
            brush.setColor(colors[i]);
            canvas.drawPath(hills[i], brush);
        }
        canvas.drawColor((ground & 0xffffff) | 0x1c000000);
        canvas.restoreToCount(save);
    }

    private void mosque(Canvas canvas) {
        int saved = canvas.save();
        canvas.translate(985, 352);
        brush.setColor(light ? mix(ground, gold, 34) : mix(hill, ground, 27));
        canvas.drawPath(DOME, brush);
        canvas.drawRect(-1, -93, 1, -72, brush);
        for (float[] tower : SignatureShape.TOWERS) {
            int position = canvas.save();
            canvas.translate(tower[0], tower[1]);
            canvas.scale(tower[2], tower[2]);
            canvas.drawPath(TOWER, brush);
            canvas.restoreToCount(position);
        }
        if (!light && (prayer == 0 || prayer >= 4)) {
            brush.setColor(mix(hill, gold, 74));
            for (int x = -34; x <= 30; x += 8)
                canvas.drawRoundRect(x, -20, x + 3, -11, 1.5f, 1.5f, brush);
        }
        canvas.restoreToCount(saved);
    }

    @Override public void setAlpha(int alpha) { finish.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { finish.setColorFilter(filter); invalidateSelf(); }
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
            boolean night = motion && (prayer <= 1 || prayer == 5);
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
        private final boolean counterclockwise;

        public Dial(int ground, int accent, boolean counterclockwise) {
            this.counterclockwise = counterclockwise;
            this.accent = accent;
            tint = (ground & 0xffffff) | 0x70000000;
            pen.setStrokeCap(Paint.Cap.ROUND);
        }
        /** Drives the light around the dot directly, for a host that animates it. */
        public void glow(int alpha) {
            if (glow == alpha) return;
            glow = alpha;
            invalidateSelf();
        }
        public void remaining(double fraction) {
            int next = (int) Math.round((1 - fraction) * 260);
            if (next == degrees) return;
            degrees = next;
            invalidateSelf();
        }
        @Override protected void onBoundsChange(Rect b) {
            float radius = Math.min(b.width(), b.height()) * .44f;
            circle.set(b.exactCenterX() - radius, b.exactCenterY() - radius,
                    b.exactCenterX() + radius, b.exactCenterY() + radius);
            pen.setStrokeWidth(Math.max(1, radius / 58));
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
            canvas.drawArc(circle, counterclockwise ? 140 : 140 + degrees, 260 - degrees, false, pen);
            double angle = Math.toRadians(counterclockwise ? 400 - degrees : 140 + degrees);
            float r = circle.width() / 2;
            pen.setStyle(Paint.Style.FILL);
            float x = circle.centerX() + r * (float) Math.cos(angle);
            float y = circle.centerY() + r * (float) Math.sin(angle);
            canvas.drawCircle(x, y, r * .043f, pen);
            if (glow > 0) {
                pen.setAlpha(glow);
                canvas.drawCircle(x, y, r * .11f, pen);
            }
        }
        @Override public void setAlpha(int alpha) { pen.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { pen.setColorFilter(filter); }
        @SuppressWarnings("deprecation")
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
