package tv.miqat.companion;

import android.animation.Animator;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Slow movement above the still landscape: haze, stars, a breathing horizon and the mosque's lamps.
 * Each layer is its own view, so Android moves finished layers and never redraws the landscape.
 */
final class HomeSky {
    /** Horizontal and vertical place, size in dp, and seconds for one fade. */
    private static final float[][] STARS = {
        {.13f, .10f, 13, 3.7f}, {.27f, .22f, 7, 2.9f}, {.07f, .31f, 6, 4.3f}, {.40f, .07f, 6, 3.3f},
        {.62f, .06f, 7, 4.1f}, {.74f, .17f, 12, 4.7f}, {.88f, .09f, 8, 3.1f}, {.93f, .27f, 6, 3.9f},
        {.83f, .36f, 5, 2.7f}};
    /** The lamps' place in the landscape, matching Stillwater's mosque. */
    private static final float LAMP_X = 985 / 1280f, LAMP_Y = 336 / 720f;
    private final List<Animator> animators = new ArrayList<>();

    /** Adds the layers above the landscape at index zero and below the prayer content. */
    void add(FrameLayout frame, int accent, int prayer, boolean motion) {
        boolean night = prayer == 0 || prayer == 5, dusk = prayer == 4;
        float density = frame.getResources().getDisplayMetrics().density;

        View glow = layer(frame, new Glow(accent, .5f, .47f, .62f, .30f));
        breathe(glow, night ? .10f : .16f, night ? .30f : .46f, 7000, motion);

        View haze = layer(frame, new Haze());
        haze.setScaleX(1.5f);
        haze.setAlpha(night ? .13f : .22f);
        if (motion) frame.addOnLayoutChangeListener(
                (view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                    if (right - left == oldRight - oldLeft || right == left) return;
                    float reach = (right - left) * .22f;
                    haze.setTranslationX(-reach);
                    repeat(ObjectAnimator.ofFloat(haze, View.TRANSLATION_X, -reach, reach), 23000);
                });

        if (night || dusk) {
            for (int i = 0; i < STARS.length; i++) {
                float[] star = STARS[i];
                if (dusk && i % 3 != 0) continue;
                View view = new Flat(frame.getContext());
                view.setBackground(new Star());
                view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                int size = Math.round(star[2] * density);
                frame.addView(view, frame.getChildCount() - 1, new FrameLayout.LayoutParams(size, size));
                place(frame, view, star[0], star[1]);
                breathe(view, .18f, dusk ? .6f : .95f, Math.round(star[3] * 1000), motion);
            }
            View lamps = layer(frame, new Glow(0xffffd98a, LAMP_X, LAMP_Y, .16f, .10f));
            breathe(lamps, .28f, .62f, 5200, motion);
        }
    }

    /** Opacity of the light around the countdown's dot. */
    void halo(java.util.function.IntConsumer changed) {
        ValueAnimator halo = ValueAnimator.ofInt(26, 110);
        halo.addUpdateListener(value -> changed.accept((Integer) value.getAnimatedValue()));
        repeat(halo, 3200);
    }

    boolean running() {
        return !animators.isEmpty();
    }

    void stop() {
        for (Animator animator : animators) animator.cancel();
        animators.clear();
    }

    private static View layer(FrameLayout frame, Drawable drawable) {
        View view = new Flat(frame.getContext());
        view.setBackground(drawable);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        frame.addView(view, frame.getChildCount() - 1, new FrameLayout.LayoutParams(-1, -1));
        return view;
    }

    private static void place(FrameLayout frame, View view, float x, float y) {
        frame.addOnLayoutChangeListener(
                (parent, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                    view.setX((right - left) * x);
                    view.setY((bottom - top) * y);
                });
    }

    private void breathe(View view, float low, float high, long duration, boolean motion) {
        view.setAlpha(motion ? low : (low + high) / 2);
        if (motion) repeat(ObjectAnimator.ofFloat(view, View.ALPHA, low, high), duration);
    }

    private void repeat(ValueAnimator animator, long duration) {
        animator.setDuration(duration);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setRepeatMode(ValueAnimator.REVERSE);
        animator.setInterpolator(new AccelerateDecelerateInterpolator());
        animators.add(animator);
        animator.start();
    }

    /** Fades its own paint, so Android needs no screen-sized buffer to blend the layer. */
    private static final class Flat extends View {
        Flat(android.content.Context context) { super(context); }
        @Override public boolean hasOverlappingRendering() { return false; }
    }

    private abstract static class Layer extends Drawable {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @SuppressWarnings("deprecation")
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

        /** One soft oval of light, sized as fractions of the layer. */
        final void light(Canvas canvas, int color, float x, float y, float width, float height) {
            Rect b = getBounds();
            RadialGradient gradient = new RadialGradient(0, 0, 1,
                    new int[] {color, (color & 0xffffff) | (color >>> 25 << 24), color & 0xffffff},
                    new float[] {0, .45f, 1}, Shader.TileMode.CLAMP);
            Matrix shape = new Matrix();
            shape.setScale(b.width() * width, b.height() * height);
            shape.postTranslate(b.width() * x, b.height() * y);
            gradient.setLocalMatrix(shape);
            paint.setShader(gradient);
            canvas.drawRect(b, paint);
        }
    }

    private static final class Glow extends Layer {
        private final int color;
        private final float x, y, width, height;

        Glow(int color, float x, float y, float width, float height) {
            this.color = color;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        @Override public void draw(Canvas canvas) {
            light(canvas, color, x, y, width, height);
        }
    }

    private static final class Haze extends Layer {
        @Override public void draw(Canvas canvas) {
            for (float[] cloud : new float[][] {{.16f, .30f, .30f, .035f}, {.34f, .335f, .26f, .025f},
                    {.62f, .25f, .24f, .03f}, {.80f, .40f, .34f, .04f}, {.48f, .43f, .22f, .025f}})
                light(canvas, 0xffffffff, cloud[0], cloud[1], cloud[2], cloud[3]);
        }
    }

    private static final class Star extends Layer {
        private final Path path = new Path();

        Star() {
            paint.setColor(0xffffefd1);
        }

        @Override protected void onBoundsChange(Rect b) {
            float x = b.exactCenterX(), y = b.exactCenterY(), r = b.width() / 2f, waist = r * .16f;
            path.reset();
            path.moveTo(x, y - r);
            path.quadTo(x + waist, y - waist, x + r, y);
            path.quadTo(x + waist, y + waist, x, y + r);
            path.quadTo(x - waist, y + waist, x - r, y);
            path.quadTo(x - waist, y - waist, x, y - r);
            path.close();
        }

        @Override public void draw(Canvas canvas) {
            canvas.drawPath(path, paint);
        }
    }
}
