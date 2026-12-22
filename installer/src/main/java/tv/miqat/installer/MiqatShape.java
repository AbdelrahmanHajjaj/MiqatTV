package tv.miqat.installer;

// Generated from shared/design geometry by tools/branding.mjs. Do not edit.
final class MiqatShape {
    private MiqatShape() {}
    static void set(android.graphics.Path path, float width, float height, boolean inner) {
        float x = width / 600f, y = height / 900f;
        if (inner) {
        path.reset();
        path.moveTo(22f * x, 896f * y);
        path.lineTo(22f * x, 377f * y);
        path.cubicTo(22f * x, 207f * y, 192f * x, 165f * y, 300f * x, 30f * y);
        path.cubicTo(408f * x, 165f * y, 578f * x, 207f * y, 578f * x, 377f * y);
        path.lineTo(578f * x, 896f * y);
        } else {
        path.reset();
        path.moveTo(4f * x, 896f * y);
        path.lineTo(4f * x, 377f * y);
        path.cubicTo(4f * x, 196f * y, 185f * x, 151f * y, 300f * x, 4f * y);
        path.cubicTo(415f * x, 151f * y, 596f * x, 196f * y, 596f * x, 377f * y);
        path.lineTo(596f * x, 896f * y);
        path.close();
        }
    }

}
