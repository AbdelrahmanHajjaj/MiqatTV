package tv.miqat.home;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.Log;
import java.util.*;
import tv.miqat.companion.ThemeJson;
import tv.miqat.core.AppearanceLighting;
import tv.miqat.core.ThemeDocument;
import tv.miqat.core.ThemePalette;

import static tv.miqat.home.ThemeSpec.BASE;

/** Local themes; one bounded screen-resolution background shares the existing foreground clock tick. */
final class Appearance {
    static final String[] PRESETS = ThemeCatalog.PRESETS;
    static final String MODE = "appearance_mode";
    private static String loaded = "";
    private static final int DEFAULT_LIGHTING = 35;
    private static boolean reduceMotion;
    static long motion(long duration) { return reduceMotion ? 0 : duration; }
    /** What the app is coloured from. {@code custom} is the theme document behind the "custom" theme. */
    record Look(String theme, String background, String custom, boolean light) {
        Look dark() { return new Look(theme, background, custom, false); }
    }
    private static Look trial;
    private static boolean darkScreen;

    static Look saved(Context c) {
        android.content.SharedPreferences prefs = Prefs.of(c);
        return new Look(prefs.getString("theme", "mihrab"), prefs.getString("background", ThemeCatalog.DEFAULT_BACKGROUND),
            prefs.getString("theme_json", ""), light(c));
    }
    static boolean light(Context c) { return "light".equals(Prefs.of(c).getString(MODE, "dark")); }
    private static Look shown(Context c) {
        Look look = trial == null ? saved(c) : trial;
        return darkScreen ? look.dark() : look;
    }
    /** Settings colours the whole app from a look before it is saved; null returns to the saved one. */
    static void tryOn(Look look) { trial = look; }
    /** The clock and the Adhan stay dark in light mode. */
    static void darkScreen(boolean dark) { darkScreen = dark; }

    static final class Style {
        final int[] colors = BASE.clone();
        boolean light;
        String mode = ThemeCatalog.DEFAULT_BACKGROUND;
        int lighting = DEFAULT_LIGHTING;
        ThemeSurface surface = new ThemeSurface("classic", colors);
    }
    private static Style current = new Style();
    static boolean signature() { return "miqat_signature".equals(current.mode); }
    static ThemeSurface surface() { return current.surface; }
    static int focusLighting(Context c) {
        load(c);
        return AppearanceLighting.INSTANCE.focusStrength(Prefs.of(c).getInt("lighting", -1), current.lighting, DEFAULT_LIGHTING);
    }
    static android.graphics.drawable.GradientDrawable panel(int color, float radius) {
        ThemeSurface s = surface();
        android.graphics.drawable.GradientDrawable result = new android.graphics.drawable.GradientDrawable();
        result.setColor(s.fill(color));
        result.setCornerRadius(Ui.px(s.radius(radius)));
        if (s.isPanel(color) && s.stroke > 0) result.setStroke(Ui.ipx(s.stroke), s.edge);
        return result;
    }
    static android.graphics.drawable.GradientDrawable prayerPanel(int color) {
        android.graphics.drawable.GradientDrawable result = panel(color, Tokens.RADIUS_CELL);
        result.setCornerRadius(Ui.px(Math.min(surface().radius(Tokens.RADIUS_CELL), Tokens.SURFACE_PRAYER_RADIUS_MAX)));
        return result;
    }
    private static String bitmapKey = "";
    private static Bitmap bitmap;

    static String key(Context c) {
        return shown(c) + ":" + Prefs.of(c).getInt("lighting", -1) + ":" + Prefs.of(c).getBoolean("focus_lighting", false);
    }
    static int tint(int color, Map<Integer, Integer> colors) {
        return (color & 0xff000000) | (colors.getOrDefault(color | 0xff000000, color) & 0xffffff);
    }
    /** Starts on for TVs with little memory; the viewer's own choice always wins. */
    static boolean reduced(Context c) { return Prefs.of(c).getBoolean("reduce_motion", tv.miqat.ui.LightGraphics.on(c)); }

    static int cycleMinutes(Context c) { return AppearanceCycle.minutes(Prefs.of(c).getInt("appearance_cycle", 0)); }

    /** Called only by unobstructed, foreground Home on its existing tick. Never wakes the TV. */
    static boolean cycleIfDue(Context c) {
        android.content.SharedPreferences prefs = Prefs.of(c);
        int minutes = cycleMinutes(c);
        if (minutes == 0) return false;
        long now = System.currentTimeMillis(), at = prefs.getLong("appearance_cycle_at", 0);
        if (AppearanceCycle.needsStart(now, at, minutes)) {
            prefs.edit().putLong("appearance_cycle_at", AppearanceCycle.next(now, minutes)).apply();
            return false;
        }
        if (!AppearanceCycle.due(now, at, minutes)) return false;
        load(c);
        Random random = new Random();
        var selected = AppearanceCycle.choose(PRESETS, ThemeCatalog.BACKGROUNDS,
            prefs.getString("theme", "mihrab"), current.mode, random);
        prefs.edit().putString("theme", selected.getTheme()).putString("background", selected.getBackground())
            .putLong("appearance_cycle_at", AppearanceCycle.next(now, minutes)).apply();
        return true;
    }

    static void importTheme(Context c, String json) throws Exception {
        String checked = ThemeJson.encode(ThemeSpec.checked(json)).toString();
        if (!Prefs.of(c).edit().putString("theme_json", checked).putString("theme", "custom")
                .remove("background").remove("lighting").commit()) throw new java.io.IOException("Could not save theme");
    }

    private static byte[] read(java.io.InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] bytes = new byte[4096]; int n;
        while ((n = in.read(bytes)) != -1) {
            if (out.size() + n > ThemePalette.INSTANCE.importLimit()) throw new java.io.IOException("Theme too large");
            out.write(bytes, 0, n);
        }
        return out.toByteArray();
    }

    /** Resolves a preview without changing preferences or the active global palette. */
    static Style style(Context c, Look look, int lighting) {
        Style style = new Style();
        style.light = look.light();
        try {
            ThemeDocument theme = document(c, look);
            Map<String, String> colors = theme.mergedColors(ThemeSpec.DEFAULT_COLORS);
            if (look.light()) colors = light(look.theme(), colors);
            for (int i = 0; i < BASE.length; i++) style.colors[i] = Color.parseColor(colors.get(ThemeCatalog.COLORS[i]));
            if (theme.getBackground() != null) style.mode = theme.getBackground();
            if (theme.getLighting() != null) style.lighting = theme.getLighting();
            style.surface = new ThemeSurface(theme.getSurface() == null ? "classic" : theme.getSurface(), style.colors);
        } catch (java.io.IOException | IllegalArgumentException failure) {
            Log.w("MiqatAppearance", "Saved theme is invalid; using the original Mihrab", failure);
        }
        if (Arrays.asList(ThemeCatalog.BACKGROUNDS).contains(look.background())) style.mode = look.background();
        style.lighting = AppearanceLighting.INSTANCE.resolve(lighting, style.lighting);
        return style;
    }

    private static ThemeDocument document(Context c, Look look) throws java.io.IOException {
        if ("custom".equals(look.theme())) return ThemeSpec.checked(look.custom());
        if (!Arrays.asList(PRESETS).contains(look.theme()) || "mihrab".equals(look.theme()))
            return ThemeSpec.checked("{\"version\":1}");
        try (java.io.InputStream in = c.getAssets().open("themes/" + look.theme() + ".json")) {
            return ThemeSpec.checked(new String(read(in), java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    /** A theme's own dark colours, before light mode changes them. */
    static Map<String, String> colors(Context c, Look look) throws java.io.IOException {
        return document(c, look).mergedColors(ThemeSpec.DEFAULT_COLORS);
    }

    static Map<String, String> light(String theme, Map<String, String> colors) {
        if (!"mihrab".equals(theme)) return tv.miqat.core.LightPalette.INSTANCE.of(colors);
        Map<String, String> designed = new HashMap<>();
        for (int i = 0; i < ThemeCatalog.COLORS.length; i++) designed.put(ThemeCatalog.COLORS[i], ThemeCatalog.LIGHT[i]);
        return designed;
    }

    /** The page colour over artwork, at least {@code minimum} and as strong as the text needs. */
    static int shade(Style style, int minimum) {
        int[] colors = style.colors;
        int alpha = ThemePalette.INSTANCE.artworkOpacity(colors[1], colors[6], colors[7], colors[4], minimum);
        return (colors[1] & 0xffffff) | (alpha << 24);
    }

    /** The gold logo, darkened on a light page. */
    static void logo(android.widget.ImageView view) {
        view.setImageResource(R.drawable.miqat_mark);
        if (current.light) view.setColorFilter(0xff808080, android.graphics.PorterDuff.Mode.MULTIPLY);
    }

    static tv.miqat.ui.Stillwater skyline(int prayer) {
        return new tv.miqat.ui.Stillwater(Palette.LAPIS_950, Palette.LAPIS_700, Palette.GOLD_200, prayer);
    }

    /** Built-in themes are drawn for text over the skyline; custom colours may need help. */
    static Drawable readable(Context c, Drawable skyline) {
        load(c);
        if (!"custom".equals(shown(c).theme())) return skyline;
        return new android.graphics.drawable.LayerDrawable(new Drawable[] {skyline,
            new android.graphics.drawable.ColorDrawable(shade(current, 0x28))});
    }

    static void load(Context c) {
        reduceMotion = reduced(c);
        String key = key(c);
        if (key.equals(loaded)) return;
        current = style(c, shown(c), Prefs.of(c).getInt("lighting", -1));
        Map<Integer, Integer> colors = new HashMap<>();
        for (int i = 0; i < BASE.length; i++) colors.put(BASE[i], current.colors[i]);
        Palette.apply(colors);
        loaded = key;
        bitmapKey = "";
    }

    static String backgroundKey(Context c) {
        load(c);
        return loaded + ("daylight".equals(current.mode) ? ":" + System.currentTimeMillis() / 60000 : "");
    }

    static Drawable background(Context c) {
        load(c);
        if ("lattice".equals(current.mode)) return Ui.starLattice(c);
        if ("solid".equals(current.mode)) return new android.graphics.drawable.ColorDrawable(current.colors[1]);
        android.util.DisplayMetrics metrics = c.getResources().getDisplayMetrics();
        BackgroundSize size = new BackgroundSize(metrics.widthPixels, metrics.heightPixels);
        String key = backgroundKey(c) + ":" + size.width + "x" + size.height;
        if (bitmap == null || !key.equals(bitmapKey)) { bitmap = scene(c, current, size.width, size.height); bitmapKey = key; }
        return drawable(c, bitmap);
    }

    static Drawable preview(Context c, Style style) {
        if ("miqat_signature".equals(style.mode))
            return new tv.miqat.ui.Stillwater(style.colors[0], style.colors[3], style.colors[5], 2);
        if ("lattice".equals(style.mode)) return Ui.starLattice(c, style.colors[1], (style.colors[4] & 0xffffff) | 0x17000000, Tokens.BACKGROUND_TILE_SIZE / 4);
        if ("solid".equals(style.mode)) return new android.graphics.drawable.ColorDrawable(style.colors[1]);
        return drawable(c, scene(c, style, Math.round(Tokens.BACKGROUND_PREVIEW_WIDTH), Math.round(Tokens.BACKGROUND_PREVIEW_HEIGHT)));
    }

    private static Drawable drawable(Context c, Bitmap bitmap) {
        BitmapDrawable result = new BitmapDrawable(c.getResources(), bitmap);
        result.setFilterBitmap(true);
        return result;
    }

    private static Bitmap scene(Context c, Style style, int width, int height) {
        Bitmap next = Bitmap.createBitmap(width, height, tv.miqat.ui.LightGraphics.format());
        Canvas canvas = new Canvas(next);
        // Keep the artwork's 480x270 coordinates, rasterising edges at the destination size.
        canvas.scale(width / Tokens.BACKGROUND_PREVIEW_WIDTH, height / Tokens.BACKGROUND_PREVIEW_HEIGHT);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        if (Arrays.asList(ThemeCatalog.SCENES).contains(style.mode)) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 1;
            while (1920 / (options.inSampleSize * 2) >= width
                    && 1080 / (options.inSampleSize * 2) >= height) options.inSampleSize *= 2;
            try (java.io.InputStream in = c.getAssets().open("backgrounds/" + style.mode + ".jpg")) {
                Bitmap landscape = BitmapFactory.decodeStream(in, null, options);
                if (landscape != null) {
                    p.setFilterBitmap(true);
                    canvas.drawBitmap(landscape, null, new RectF(0, 0, 480, 270), p);
                    landscape.recycle();
                    p.setColor(style.light ? shade(style, 0x99) : 0x33000000);
                    canvas.drawRect(0, 0, 480, 270, p);
                    return next;
                }
            } catch (java.io.IOException failure) { Log.w("MiqatAppearance", "Theme artwork could not be read; using the theme ground", failure); }
        }
        float hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY) + Calendar.getInstance().get(Calendar.MINUTE) / 60f;
        float daylight = "daylight".equals(style.mode) ? Math.max(.15f, (float)Math.sin((hour - 6) / 12 * Math.PI)) : .7f;
        int glow = blend(style.colors[1], style.colors[4], style.lighting / 100f * .45f * daylight);
        p.setShader(new LinearGradient(0, 0, 480, 270, new int[]{style.colors[0], style.colors[1], glow}, null, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, 480, 270, p);
        p.setShader(new RadialGradient(360, 190, 210, glow, 0, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, 480, 270, p);
        p.setShader(null);
        int pattern = 0;
        switch (style.mode) {
            case "arches": pattern = R.drawable.bg_arches; break;
            case "eight_point_stars": pattern = R.drawable.bg_eight_point_stars; break;
            case "mashrabiya": pattern = R.drawable.bg_mashrabiya; break;
            case "arabesque": pattern = R.drawable.bg_arabesque; break;
            case "star_tiles": pattern = R.drawable.bg_star_tiles; break;
            case "rosettes": pattern = R.drawable.bg_rosettes; break;
            case "octagon_lattice": pattern = R.drawable.bg_octagon_lattice; break;
            case "corner_medallions": pattern = R.drawable.bg_corner_medallions; break;
        }
        if (pattern != 0) {
            // Decode only the selected mask, downsampled for the small settings preview.
            // Bypass the drawable cache so cycling eight patterns cannot retain eight HD masks.
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inScaled = false;
            options.inSampleSize = 1;
            while (Tokens.BACKGROUND_MAX_WIDTH / (options.inSampleSize * 2) >= width
                    && Tokens.BACKGROUND_MAX_HEIGHT / (options.inSampleSize * 2) >= height) options.inSampleSize *= 2;
            Bitmap lines = BitmapFactory.decodeResource(c.getResources(), pattern, options);
            if (lines != null) {
                p.setFilterBitmap(true);
                p.setColorFilter(new PorterDuffColorFilter(style.colors[4], PorterDuff.Mode.SRC_IN));
                p.setAlpha(Math.round(255 * Tokens.BACKGROUND_PATTERN_OPACITY) + style.lighting / 6);
                canvas.drawBitmap(lines, null, new RectF(0, 0, 480, 270), p);
                lines.recycle(); // The software canvas copied the mask into the final cached image.
            }
            return next;
        }
        p.setColor(blend(style.colors[0], glow, .18f));
        if ("mountains".equals(style.mode)) {
            for (int layer = 0; layer < 3; layer++) {
                p.setColor(blend(style.colors[0], glow, .5f - layer * .18f));
                Path peaks = new Path(); peaks.moveTo(0, 270);
                int[][] ridge = {{0,202},{72,155},{148,183},{218,112},{304,186},{390,146},{480,192}};
                for (int[] point : ridge) peaks.lineTo(point[0], point[1] + layer * 24);
                peaks.lineTo(480, 270); peaks.close(); canvas.drawPath(peaks, p);
            }
        } else if ("dunes".equals(style.mode)) {
            for (int layer = 0; layer < 3; layer++) {
                p.setColor(blend(style.colors[0], glow, .55f - layer * .18f));
                Path dune = new Path(); dune.moveTo(0, 194 + layer * 24);
                dune.cubicTo(100, 132 + layer * 24, 178, 255 - layer * 10, 288, 198 + layer * 18);
                dune.cubicTo(370, 156 + layer * 28, 422, 205 + layer * 18, 480, 184 + layer * 26);
                dune.lineTo(480, 270); dune.lineTo(0, 270); dune.close(); canvas.drawPath(dune, p);
            }
        } else if ("halo".equals(style.mode)) {
            p.setShader(new RadialGradient(380, 84, 172,
                new int[]{glow, blend(style.colors[1], style.colors[4], style.lighting / 500f), 0},
                new float[]{0, .5f, 1}, Shader.TileMode.CLAMP));
            canvas.drawCircle(380, 84, 172, p); p.setShader(null);
        } else if ("night_sky".equals(style.mode) && !style.light) {
            p.setColor(blend(style.colors[1], style.colors[6], .24f + style.lighting / 100f * .7f * .18f));
            for (int i = 0; i < 28; i++) canvas.drawCircle((i * 73 + 11) % 480, 12 + (i * 47 + 19) % 156, i % 5 == 0 ? .8f : .4f, p);
        }
        p.setColor(blend(style.colors[0], glow, .18f));
        Path ridge = new Path(); ridge.moveTo(0, 234); ridge.cubicTo(100, 208, 175, 255, 278, 226);
        ridge.cubicTo(374, 196, 418, 225, 480, 204); ridge.lineTo(480, 270); ridge.lineTo(0, 270); ridge.close();
        if (!"mountains".equals(style.mode) && !"dunes".equals(style.mode) && !"halo".equals(style.mode)) canvas.drawPath(ridge, p);
        return next;
    }
    private static int blend(int a, int b, float f) {
        return Color.rgb((int)(Color.red(a) * (1 - f) + Color.red(b) * f),
            (int)(Color.green(a) * (1 - f) + Color.green(b) * f), (int)(Color.blue(a) * (1 - f) + Color.blue(b) * f));
    }
}
