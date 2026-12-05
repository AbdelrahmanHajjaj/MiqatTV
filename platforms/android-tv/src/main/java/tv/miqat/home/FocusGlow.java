package tv.miqat.home;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.util.Log;
import android.view.View;
import java.util.HashMap;
import java.util.Map;
import tv.miqat.core.AppFocusLighting;

/** App colours sampled once per Home build; only a focus change animates the light. */
final class FocusGlow extends View {
    private final Map<String, Integer> colours = new HashMap<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ValueAnimator transition;
    private int colour, target;

    FocusGlow(Context context) { super(context); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }

    void show(String pkg) {
        int next = 0;
        if (pkg != null) {
            Integer sampled = colours.get(pkg);
            if (sampled == null) { sampled = sample(pkg); colours.put(pkg, sampled); }
            int strength = Appearance.focusLighting(getContext());
            next = (AppFocusLighting.INSTANCE.alpha(strength) << 24) | (sampled & 0xffffff);
        }
        if (target == next) return;
        target = next;
        if (transition != null) transition.cancel();
        if (Appearance.reduced(getContext())) { colour = next; shader(); return; }
        transition = ValueAnimator.ofArgb(colour, next);
        transition.setDuration(280);
        transition.addUpdateListener(a -> { colour = (Integer) a.getAnimatedValue(); shader(); });
        transition.start();
    }

    void stop() { if (transition != null) transition.end(); }
    @Override protected void onDetachedFromWindow() { if (transition != null) transition.cancel(); super.onDetachedFromWindow(); }
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) { shader(); }
    private void shader() {
        if (getWidth() <= 0) return;
        float x = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? .25f : .75f;
        paint.setShader(new RadialGradient(getWidth() * x, getHeight() * .5f, getWidth() * .65f,
            new int[] {colour, colour & 0xffffff}, null, Shader.TileMode.CLAMP));
        invalidate();
    }
    @Override protected void onDraw(Canvas canvas) { if (Color.alpha(colour) != 0) canvas.drawRect(0, 0, getWidth(), getHeight(), paint); }

    private int sample(String pkg) {
        Drawable live;
        try {
            live = getContext().getPackageManager().getApplicationBanner(pkg);
            if (live == null) live = Apps.icon(getContext(), pkg);
        } catch (android.content.pm.PackageManager.NameNotFoundException e) { return Palette.GOLD_400; }
        if (live == null) return Palette.GOLD_400;
        Drawable d = live.getConstantState() != null ? live.getConstantState().newDrawable().mutate() : live;
        Rect saved = new Rect(d.getBounds());
        int size = AppFocusLighting.ARTWORK_SIZE;
        Bitmap image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        int[] pixels = new int[size * size];
        try {
            d.setBounds(0, 0, size, size);
            d.draw(new Canvas(image));
            image.getPixels(pixels, 0, size, 0, 0, size, size);
        } catch (RuntimeException failure) { Log.w("MiqatFocusGlow", "Focus glow color could not be sampled", failure); return Palette.GOLD_400; }
        finally { d.setBounds(saved); image.recycle(); }
        Integer best = AppFocusLighting.INSTANCE.sample(pixels);
        if (best == null) return Palette.GOLD_400;
        float[] hsv = new float[3];
        Color.colorToHSV(best, hsv);
        hsv[1] = Math.min(1, hsv[1] * 1.1f);
        hsv[2] = Math.max(.5f, hsv[2]);
        return Color.HSVToColor(hsv);
    }
}
