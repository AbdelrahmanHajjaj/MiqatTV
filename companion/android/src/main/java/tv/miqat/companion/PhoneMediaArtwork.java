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
        Drawable arch = new Arch(ground, accent);
        Drawable shade = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {top, bottom});
        return customScreen ? new Drawable[] {base, scene, arch, shade} : new Drawable[] {base, scene, shade, arch};
    }

    Bitmap cover() {
        Bitmap cover = Bitmap.createBitmap(512, 288, Bitmap.Config.ARGB_8888);
        setBounds(0, 0, cover.getWidth(), cover.getHeight());
        draw(new Canvas(cover));
        return cover;
    }

    private static final class Arch extends Drawable {
        private final int ground, accent;
        private final Path outer = new Path(), inner = new Path();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int alpha = 255;

        Arch(int ground, int accent) {
            this.ground = ground;
            this.accent = accent;
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            float width = bounds.width() * .90f, height = bounds.height() * .90f;
            MiqatShape.set(outer, width, height, false);
            MiqatShape.set(inner, width, height, true);
            outer.offset(bounds.left + bounds.width() * .05f, bounds.top + bounds.height() * .05f);
            inner.offset(bounds.left + bounds.width() * .05f, bounds.top + bounds.height() * .05f);
            paint.setStrokeWidth(Math.max(1f, Math.min(bounds.width(), bounds.height()) * .003f));
        }

        @Override
        public void draw(Canvas canvas) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color(ground, 70));
            canvas.drawPath(outer, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(color(accent, 230));
            canvas.drawPath(outer, paint);
            paint.setColor(color(accent, 110));
            canvas.drawPath(inner, paint);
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
