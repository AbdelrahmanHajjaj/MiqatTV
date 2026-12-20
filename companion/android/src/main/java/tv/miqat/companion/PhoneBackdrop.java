package tv.miqat.companion;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** A background must not give a wrap-content card the bitmap's intrinsic height. */
final class PhoneBackdrop extends Drawable {
    enum Size {
        SCREEN(2, 1), TILE(8, 8);

        final int landscapeSample, portraitSample;
        Size(int landscapeSample, int portraitSample) {
            this.landscapeSample = landscapeSample;
            this.portraitSample = portraitSample;
        }
    }

    static final class Artwork {
        final Bitmap landscape, portrait;

        Artwork(Bitmap landscape, Bitmap portrait) {
            this.landscape = landscape;
            this.portrait = portrait;
        }
    }

    private final Artwork artwork;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect source = new Rect();
    private final RectF portraitArt = new RectF();
    private final Paint fade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int sky;

    private static final android.util.LruCache<String, Bitmap> images =
            new android.util.LruCache<String, Bitmap>(24 * 1024 * 1024) {
                @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
            };

    static Drawable selected(android.content.Context context, PhoneStore settings, String scene, String theme)
            throws Exception {
        return selected(context, settings, scene, theme, Size.SCREEN);
    }

    static Drawable selected(android.content.Context context, PhoneStore settings, String scene, String theme, Size size)
            throws Exception {
        org.json.JSONObject colors = settings.colors(theme);
        if ("miqat_signature".equals(scene)) {
            int ground = Color.parseColor(colors.getString("lapis-900"));
            if (ground != Color.parseColor(settings.colors("mihrab").getString("lapis-900"))) {
                Artwork relief = new Artwork(decode(context, "signature-relief.png", size.landscapeSample),
                        decode(context, "portrait/signature-relief.png", size.portraitSample));
                return new android.graphics.drawable.LayerDrawable(new Drawable[] {
                    new android.graphics.drawable.ColorDrawable(ground), new PhoneBackdrop(relief)
                });
            }
        }
        if (scene.equals("plain"))
            return new android.graphics.drawable.ColorDrawable(Color.parseColor(colors.getString("lapis-900")));
        org.json.JSONObject art = settings.data.source.getJSONObject("backgroundArt");
        org.json.JSONArray layers = art.getJSONObject("recipes").getJSONObject(settings.recipeTheme(theme)).optJSONArray(scene);
        if (layers == null) return new PhoneBackdrop(read(context, scene, size));
        return new Generated(context, colors, scene, art.getJSONObject("groundRoles").getString(scene), layers,
                art.getJSONArray("daylight"), size);
    }

    private static final class Generated extends Drawable {
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Bitmap[] masks;
        private final Rect crop = new Rect();
        private final ColorFilter[] colors;
        private final float[] opacity;
        private final int base;
        private int daylightLayer = -1;
        private final org.json.JSONArray daylightByMinute;
        private final Runnable refresh = this::invalidateSelf;
        private final Paint composite = new Paint();

        Generated(android.content.Context context, org.json.JSONObject palette, String scene, String groundRole,
                  org.json.JSONArray layers, org.json.JSONArray daylightByMinute, Size size)
                throws org.json.JSONException, java.io.IOException {
            this.daylightByMinute = daylightByMinute;
            base = Color.parseColor(palette.getString(groundRole));
            masks = new Bitmap[layers.length()];
            colors = new ColorFilter[layers.length()];
            opacity = new float[layers.length()];
            for (int i = 0; i < layers.length(); i++) {
                org.json.JSONObject layer = layers.getJSONObject(i);
                String mask = layer.getString("mask");
                if (scene.equals("daylight") && mask.equals("glow")) daylightLayer = i;
                masks[i] = decode(context, "masks/" + mask + ".png", size.landscapeSample);
                colors[i] = new PorterDuffColorFilter(Color.parseColor(palette.getString(layer.getString("role"))),
                        PorterDuff.Mode.SRC_IN);
                opacity[i] = (float) layer.getDouble("opacity");
            }
        }

        @Override protected void onBoundsChange(Rect bounds) {
            if (!bounds.isEmpty()) centerCrop(masks[0], bounds, crop);
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            if (bounds.isEmpty() || composite.getAlpha() == 0) return;
            int saved = composite.getAlpha() < 255 || composite.getColorFilter() != null
                    ? canvas.saveLayer(bounds.left, bounds.top, bounds.right, bounds.bottom, composite) : -1;
            brush.setColor(base);
            brush.setColorFilter(null);
            canvas.drawRect(bounds, brush);
            float factor = 1f;
            if (daylightLayer >= 0) {
                java.time.LocalTime now = java.time.LocalTime.now();
                factor = (float) daylightByMinute.optDouble(now.getHour() * 60 + now.getMinute(), 1);
                unscheduleSelf(refresh);
                scheduleSelf(refresh, android.os.SystemClock.uptimeMillis() + (60 - now.getSecond()) * 1000L);
            }
            for (int i = 0; i < masks.length; i++) {
                brush.setColorFilter(colors[i]);
                brush.setAlpha(Math.round(255 * opacity[i] * (i == daylightLayer ? factor : 1)));
                canvas.drawBitmap(masks[i], crop, bounds, brush);
            }
            if (saved >= 0) canvas.restoreToCount(saved);
        }

        @Override public void setAlpha(int alpha) { composite.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { composite.setColorFilter(filter); invalidateSelf(); }
        @Override @SuppressWarnings("deprecation") public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    static Artwork read(android.content.Context context, String id) throws java.io.IOException {
        return read(context, id, Size.SCREEN);
    }

    private static Artwork read(android.content.Context context, String id, Size size) throws java.io.IOException {
        if (id.equals("plain")) return null;
        Bitmap landscape = decode(context, "backgrounds/" + id + ".jpg", size.landscapeSample);
        Bitmap portrait =
                id.equals("miqat_signature")
                        ? decode(context, "portrait/miqat_signature.png", size.portraitSample)
                        : null;
        return new Artwork(landscape, portrait);
    }

    private static Bitmap decode(android.content.Context context, String path, int sample)
            throws java.io.IOException {
        String key = sample + ":" + path;
        Bitmap existing = images.get(key);
        if (existing != null) return existing;
        try (java.io.InputStream input = context.getAssets().open(path)) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            Bitmap bitmap = BitmapFactory.decodeStream(input, null, options);
            if (bitmap == null) throw new java.io.IOException("Invalid background artwork");
            images.put(key, bitmap);
            return bitmap;
        }
    }

    PhoneBackdrop(Artwork artwork) {
        this.artwork = artwork;
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        if (bounds.isEmpty() || bounds.height() <= bounds.width() || artwork.portrait != null) return;
        Bitmap bitmap = artwork.landscape;
        sky = bitmap.getPixel(bitmap.getWidth() / 2, 0);
        float height = Math.max(bounds.width() * (float) bitmap.getHeight() / bitmap.getWidth(),
                bounds.height() * .6f);
        float width = height * bitmap.getWidth() / bitmap.getHeight();
        portraitArt.set(bounds.exactCenterX() - width / 2, bounds.bottom - height,
                bounds.exactCenterX() + width / 2, bounds.bottom);
        fade.setShader(new LinearGradient(0, portraitArt.top, 0, portraitArt.top + height * .3f,
                sky, sky & 0xffffff, Shader.TileMode.CLAMP));
    }

    @Override
    public void draw(Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty()) return;
        boolean portrait = bounds.height() > bounds.width();
        Bitmap bitmap = portrait && artwork.portrait != null ? artwork.portrait : artwork.landscape;
        if (portrait && artwork.portrait == null) {
            canvas.drawColor(sky);
            int clip = canvas.save();
            canvas.clipRect(bounds);
            canvas.drawBitmap(bitmap, null, portraitArt, paint);
            canvas.drawRect(bounds.left, portraitArt.top, bounds.right,
                    portraitArt.top + portraitArt.height() * .3f, fade);
            canvas.restoreToCount(clip);
            return;
        }
        centerCrop(bitmap, bounds, source);
        canvas.drawBitmap(bitmap, source, bounds, paint);
    }

    private static void centerCrop(Bitmap bitmap, Rect bounds, Rect source) {
        float scale = Math.max((float) bounds.width() / bitmap.getWidth(), (float) bounds.height() / bitmap.getHeight());
        int width = Math.min(bitmap.getWidth(), Math.round(bounds.width() / scale));
        int height = Math.min(bitmap.getHeight(), Math.round(bounds.height() / scale));
        int x = (bitmap.getWidth() - width) / 2, y = (bitmap.getHeight() - height) / 2;
        source.set(x, y, x + width, y + height);
    }

    @Override
    public void setAlpha(int alpha) {
        paint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
        paint.setColorFilter(filter);
        invalidateSelf();
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
