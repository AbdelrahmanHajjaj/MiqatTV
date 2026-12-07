package tv.miqat.companion;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Region;
import android.graphics.Shader;

final class RadioCardArtwork {
    private static final double EDGE_COLOR_TOLERANCE = .17;
    private static final int MIN_STROKE_CONTRAST = 12;
    private static final int REQUIRED_OUTLINE_ROWS = 3;
    // SystemUI's localized output switcher can obscure the arch higher in the card.
    private static final double[] OUTLINE_HEIGHTS = {.70, .36, .32, .30, .27, .24, .21};
    private static final int RIDGE_COLUMNS = 12;
    private static final int RIDGE_ROWS = 7;
    private static final double MIN_RIDGE_ENERGY = 1;
    private static final double MIN_RIDGE_CORRELATION = .70;

    private record Crop(Bitmap cover, Rect card, double scale) {
        Crop(Bitmap cover, Rect card) {
            this(cover, card, Math.max((double) card.width() / cover.getWidth(), (double) card.height() / cover.getHeight()));
        }

        int pixel(int x, int y) {
            int sourceX = (int) ((x + .5 - card.exactCenterX()) / scale + cover.getWidth() / 2.0);
            int sourceY = (int) ((y + .5 - card.exactCenterY()) / scale + cover.getHeight() / 2.0);
            return cover.getPixel(sourceX, sourceY);
        }

        RectF bounds() {
            float halfWidth = (float) (cover.getWidth() * scale / 2);
            float halfHeight = (float) (cover.getHeight() * scale / 2);
            return new RectF(card.exactCenterX() - halfWidth, card.exactCenterY() - halfHeight,
                    card.exactCenterX() + halfWidth, card.exactCenterY() + halfHeight);
        }
    }

    @FunctionalInterface
    private interface Pixels {
        int at(int x, int y);
    }

    private record Contrast(int red, int green, int blue) {
        boolean matches(Contrast expected) {
            return red >= MIN_STROKE_CONTRAST
                    && Math.abs((double) green / red - (double) expected.green / expected.red) <= EDGE_COLOR_TOLERANCE
                    && Math.abs((double) blue / red - (double) expected.blue / expected.red) <= EDGE_COLOR_TOLERANCE;
        }
    }

    record Features(int sampledRows, boolean outerOutline, boolean innerOutline, boolean ridges) {
        boolean match() { return sampledRows == REQUIRED_OUTLINE_ROWS && outerOutline && innerOutline && ridges; }

        @Override public String toString() {
            if (sampledRows < REQUIRED_OUTLINE_ROWS) {
                return "Card crop exposes only " + sampledRows + "/" + REQUIRED_OUTLINE_ROWS + " required outline rows";
            }
            return "outer=" + outerOutline + ", inner=" + innerOutline + ", ridges=" + ridges;
        }
    }

    private record StrokeSample(int inset, int tolerance, int radius) {
        StrokeSample(Crop crop) {
            this(Math.max(2, crop.card.width() / 85), Math.max(2, (int) Math.ceil(crop.scale * 2)),
                    (int) Math.ceil(crop.scale * 4));
        }
    }

    static Features features(Bitmap frame, Rect card, Bitmap cover, boolean hills) {
        Crop expected = new Crop(cover, card);
        RectF bounds = expected.bounds();
        Rect full = new Rect();
        bounds.roundOut(full);
        Path outer = outline(bounds, false), inner = outline(bounds, true);
        StrokeSample sample = new StrokeSample(expected);
        Rect visible = new Rect(card);
        visible.inset(sample.inset + sample.radius + sample.tolerance, 0);
        Pixels displayed = frame::getPixel;
        boolean outerMatches = true, innerMatches = true;
        int rows = 0, previousY = Integer.MAX_VALUE;
        for (double height : OUTLINE_HEIGHTS) {
            int y = (int) (bounds.top + bounds.height() * height);
            if (y < card.top || y >= card.bottom || y == previousY) continue;
            Region row = new Region(full.left, y, full.right, y + 1);
            Rect outerEdges = edges(outer, row), innerEdges = edges(inner, row);
            if (outerEdges.isEmpty() || innerEdges.isEmpty()
                    || !visible.contains(outerEdges) || !visible.contains(innerEdges)) continue;
            outerMatches &= matchesEdges(displayed, expected, outerEdges, sample);
            innerMatches &= matchesEdges(displayed, expected, innerEdges, sample);
            previousY = y;
            if (++rows == REQUIRED_OUTLINE_ROWS) break;
        }
        if (rows < REQUIRED_OUTLINE_ROWS) return new Features(rows, false, false, false);
        return new Features(rows, outerMatches, innerMatches, matchesRidges(displayed, expected::pixel, card, bounds, hills));
    }

    private static Rect edges(Path path, Region row) {
        Region slice = new Region();
        slice.setPath(path, row);
        return slice.getBounds();
    }

    private static boolean matchesEdges(Pixels displayed, Crop expected, Rect edges, StrokeSample sample) {
        return matchesStroke(displayed, expected, edges.left, edges.top, sample)
                && matchesStroke(displayed, expected, edges.right - 1, edges.top, sample);
    }

    private static Path outline(RectF bounds, boolean inner) {
        Path path = new Path();
        MiqatShape.set(path, bounds.width() * .90f, bounds.height() * .90f, inner);
        path.offset(bounds.left + bounds.width() * .05f, bounds.top + bounds.height() * .05f);
        return path;
    }

    private static boolean matchesStroke(Pixels displayed, Crop expected, int edge, int y, StrokeSample sample) {
        int first = edge - sample.radius, last = edge + sample.radius;
        int stroke = first;
        Contrast reference = contrast(expected::pixel, first, y, sample.inset);
        for (int x = first + 1; x <= last; x++) {
            Contrast candidate = contrast(expected::pixel, x, y, sample.inset);
            if (candidate.red > reference.red) {
                stroke = x;
                reference = candidate;
            }
        }
        if (reference.red < MIN_STROKE_CONTRAST) return false;
        for (int x = stroke - sample.tolerance; x <= stroke + sample.tolerance; x++) {
            if (contrast(displayed, x, y, sample.inset).matches(reference)) return true;
        }
        return false;
    }

    private static Contrast contrast(Pixels pixels, int x, int y, int distance) {
        int center = pixels.at(x, y);
        int left = pixels.at(x - distance, y);
        int right = pixels.at(x + distance, y);
        return new Contrast(2 * Color.red(center) - Color.red(left) - Color.red(right),
                2 * Color.green(center) - Color.green(left) - Color.green(right),
                2 * Color.blue(center) - Color.blue(left) - Color.blue(right));
    }

    private static boolean matchesRidges(Pixels observed, Pixels expected, Rect card, RectF cover, boolean hills) {
        int step = Math.max(1, (int) Math.round(card.height() * .018));
        double firstY = card.top + card.height() * .70;
        double lastY = Math.min(card.top + card.height() * .93, cover.top + cover.height() * .90);
        double measured = 0, reference = 0, shared = 0;
        for (int row = 0; row < RIDGE_ROWS; row++) {
            int y = (int) Math.round(firstY + (lastY - firstY) * row / (RIDGE_ROWS - 1));
            for (int column = 0; column < RIDGE_COLUMNS; column++) {
                int x = card.left + (int) Math.round(card.width() * (.16 + .64 * column / (RIDGE_COLUMNS - 1)));
                double wanted = ridge(expected, x, y, step);
                double actual = ridge(observed, x, y, step);
                reference += wanted * wanted;
                measured += actual * actual;
                shared += wanted * actual;
            }
        }
        double minimum = RIDGE_ROWS * RIDGE_COLUMNS * MIN_RIDGE_ENERGY * MIN_RIDGE_ENERGY;
        if (!hills) return reference < minimum && measured < minimum;
        return reference >= minimum && measured >= minimum
                && shared / Math.sqrt(measured * reference) >= MIN_RIDGE_CORRELATION;
    }

    private static double ridge(Pixels pixels, int x, int y, int step) {
        return luminance(pixels.at(x, y - step)) + luminance(pixels.at(x, y + step)) - 2 * luminance(pixels.at(x, y));
    }

    private static double luminance(int pixel) {
        return (3 * Color.red(pixel) + 6 * Color.green(pixel) + Color.blue(pixel)) / 10.0;
    }

    private static void rejectIncompleteArches(Canvas canvas, Bitmap frame, Rect card, Bitmap cover) {
        RectF bounds = new Crop(cover, card).bounds();
        Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(cover, null, bounds, bitmapPaint);
        Features complete = features(frame, card, cover, false);
        CompanionCheck.check(complete.match(), "Correctly cropped Radio cover " + card + " produced " + complete);
        Paint erase = new Paint(Paint.ANTI_ALIAS_FLAG);
        erase.setColor(cover.getPixel(cover.getWidth() / 2, cover.getHeight() / 2));
        erase.setStyle(Paint.Style.STROKE);
        erase.setStrokeWidth(6 * bounds.width() / cover.getWidth());
        for (boolean inner : new boolean[] {false, true}) {
            canvas.drawBitmap(cover, null, bounds, bitmapPaint);
            canvas.drawPath(outline(bounds, inner), erase);
            Features partial = features(frame, card, cover, false);
            CompanionCheck.check(partial.outerOutline == inner && partial.innerOutline != inner && partial.ridges,
                    "Removing the " + (inner ? "inner" : "outer") + " Radio outline produced " + partial);
        }
        canvas.drawBitmap(cover, null, bounds, bitmapPaint);
        erase.setStyle(Paint.Style.FILL);
        canvas.drawRect(card.left, card.top, card.right, card.centerY(), erase);
        Features lower = features(frame, card, cover, false);
        CompanionCheck.check(!lower.outerOutline && !lower.innerOutline && lower.ridges,
                "Blanking the upper Radio arch produced " + lower);
    }

    static void checkArtworkMutations(Rect displayed, Bitmap previous, Bitmap expected, boolean hills) {
        Rect card = new Rect(0, 0, displayed.width(), displayed.height());
        Bitmap frame = Bitmap.createBitmap(card.width(), card.height(), Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(frame);
            Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
            paint.setShader(new LinearGradient(0, 0, 0, card.height(), 0xff586d64, 0xff25362b, Shader.TileMode.CLAMP));
            canvas.drawRect(card, paint);
            CompanionCheck.check(!features(frame, card, expected, hills).match(), "A gradient alone matched the Radio cover");
            paint.setShader(null);
            canvas.drawBitmap(previous, null, new Crop(previous, card).bounds(), paint);
            paint.setShader(new LinearGradient(0, 0, 0, card.height(), 0x80586d64, 0x5025362b, Shader.TileMode.CLAMP));
            canvas.drawRect(card, paint);
            CompanionCheck.check(!features(frame, card, expected, hills).match(),
                    "Tinted stale artwork matched the expected Radio cover");
            if (!hills) {
                rejectIncompleteArches(canvas, frame, card, expected);
                Rect narrow = new Rect(0, 0, 280, 184);
                Bitmap narrowFrame = Bitmap.createBitmap(narrow.width(), narrow.height(), Bitmap.Config.ARGB_8888);
                try {
                    rejectIncompleteArches(new Canvas(narrowFrame), narrowFrame, narrow, expected);
                } finally {
                    narrowFrame.recycle();
                }
            }
        } finally {
            frame.recycle();
        }
    }
}
