package tv.miqat.companion;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;

import org.json.JSONObject;

/** Selected phone scene and canonical arch for the Adhan screen and media sessions. */
final class PhoneMediaArtwork extends LayerDrawable {
    PhoneMediaArtwork(Context context, PhoneStore settings) throws Exception {
        this(context, settings, false, false, -1);
    }

    private PhoneMediaArtwork(Context context, PhoneStore settings, boolean systemShade, boolean screen, int prayer) throws Exception {
        super(layers(context, settings, systemShade, screen, prayer));
    }

    static Bitmap radioCover(Context context, PhoneStore settings) throws Exception {
        return new PhoneMediaArtwork(context, settings, true, false, -1).cover();
    }

    static PhoneMediaArtwork adhanScreen(Context context, PhoneStore settings) throws Exception {
        return adhanScreen(context, settings, -1);
    }

    static PhoneMediaArtwork adhanScreen(Context context, PhoneStore settings, int prayer) throws Exception {
        return new PhoneMediaArtwork(context, settings, false, true, prayer);
    }

    private static Drawable[] layers(Context context, PhoneStore settings, boolean systemShade, boolean screen, int prayer)
            throws Exception {
        settings = settings.scenic();
        JSONObject colors = settings.colors();
        int ground = Color.parseColor(colors.getString("lapis-900"));
        int accent = Color.parseColor(colors.getString("gold-400"));
        Drawable scene = new ColorDrawable(ground);
        try {
            if (!settings.customTheme() && settings.background().equals("miqat_signature")
                    && prayer >= 0 && prayer < 6 && prayer != 1) {
                scene = new tv.miqat.ui.Stillwater(ground, Color.parseColor(colors.getString("lapis-700")), accent, prayer);
            } else {
                scene = PhoneBackdrop.selected(context, settings, settings.background(), settings.value("appearance.theme"));
            }
        } catch (java.io.IOException unavailable) {
            // Artwork failure must not prevent an otherwise valid adhan.
            android.util.Log.w("MiqatArtwork", "Selected background unavailable", unavailable);
        }
        // Android's media card applies its own contrast scrim over this bitmap.
        int topShade = systemShade ? 0x22000000 : 0x55000000;
        int bottomShade = systemShade ? 0x55000000 : 0xbb000000;
        int top = (ground & 0xffffff) | topShade;
        int bottom = (ground & 0xffffff) | bottomShade;
        boolean customScreen = screen && settings.customTheme();
        if (customScreen) {
            top = PhoneTheme.artworkShade(colors, ground, topShade >>> 24);
            bottom = (Math.max(top >>> 24, bottomShade >>> 24) << 24) | (ground & 0xffffff);
        }
        Drawable base = new ColorDrawable(ground);
        Drawable shade = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {top, bottom});
        if (screen) return new Drawable[] {base, scene, shade};
        return new Drawable[] {base, scene, shade, new Arch(ground, accent, false)};
    }

    Bitmap cover() {
        Bitmap cover = Bitmap.createBitmap(512, 288, Bitmap.Config.ARGB_8888);
        setBounds(0, 0, cover.getWidth(), cover.getHeight());
        draw(new Canvas(cover));
        return cover;
    }

    static Drawable frame(int ground, int accent, boolean circle) {
        return new Arch(ground, accent, circle);
    }

    private static final class Arch extends Drawable {
        private final boolean circle;
        private final int ground, accent;
        private final Path outer = new Path(), inner = new Path();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int alpha = 255;

        Arch(int ground, int accent, boolean circle) {
            this.circle = circle;
            this.ground = ground;
            this.accent = accent;
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            float width = Math.min(bounds.width() * .92f, bounds.height() * .94f);
            float height = Math.min(bounds.height() * .96f, width * 1.28f);
            if (circle) {
                outer.reset();
                outer.addCircle(bounds.exactCenterX(), bounds.exactCenterY(), width / 2, Path.Direction.CW);
                paint.setStrokeWidth(Math.max(1f, width * .004f));
                return;
            }
            MiqatShape.set(outer, width, height, false);
            MiqatShape.set(inner, width, height, true);
            outer.offset(bounds.exactCenterX() - width / 2, bounds.exactCenterY() - height / 2);
            inner.offset(bounds.exactCenterX() - width / 2, bounds.exactCenterY() - height / 2);
            paint.setStrokeWidth(Math.max(1f, Math.min(bounds.width(), bounds.height()) * .003f));
        }

        @Override
        public void draw(Canvas canvas) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color(ground, 146));
            canvas.drawPath(outer, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(color(accent, 230));
            canvas.drawPath(outer, paint);
            if (circle) {
                Rect b = getBounds();
                float r = Math.min(b.width() * .92f, b.height() * .94f) / 2;
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(b.exactCenterX() + r * .7071f, b.exactCenterY() - r * .7071f, r * .036f, paint);
            } else {
                paint.setColor(color(accent, 70));
                canvas.drawPath(inner, paint);
            }
        }

        private int color(int rgb, int opacity) {
            return (rgb & 0xffffff) | ((opacity * alpha / 255) << 24);
        }

        @Override
        public void setAlpha(int value) {
            alpha = value;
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
}
