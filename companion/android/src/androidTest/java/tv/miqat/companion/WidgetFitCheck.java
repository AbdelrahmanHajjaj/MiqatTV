package tv.miqat.companion;

import android.app.Instrumentation;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.*;
import android.text.Layout;
import android.view.*;
import android.widget.*;

import java.util.*;

/** Every widget type from one cell to a whole tablet screen: text stays whole, inside and apart. */
final class WidgetFitCheck {
    private static final int[][] SIZES = {{40, 40}, {80, 80}, {150, 80}, {340, 60}, {340, 90}, {600, 90}, {110, 260}, {160, 160},
        {160, 340}, {250, 190}, {280, 280}, {340, 160}, {340, 340}, {360, 480}, {500, 200}, {500, 340}, {820, 180}, {820, 420}};

    private WidgetFitCheck() {}

    static void run(Instrumentation test, boolean captures) throws Exception {
        Context c = test.getTargetContext();
        PhoneStore original = PhoneStore.read(c);
        String language = c.getSharedPreferences("companion", 0).getString("language", "system");
        List<String> failures = new ArrayList<>();
        try {
            original.changed(Map.of("prayer.location", "cairo", "prayer.location-ready", "true",
                    "prayer.latitude", "30.0444", "prayer.longitude", "31.2357", "appearance.mode", "dark")).save(c);
            PhoneSchedule.Day today = PhoneStore.read(c).day(System.currentTimeMillis(), 0);
            // Minutes before Isha, then hours before Fajr: the countdown is short, then long.
            long[] moments = {(long) today.times[5] - 9 * 60_000, (long) today.times[5] + 60_000};
            for (String lang : new String[] {"en", "ar"}) {
                c.getSharedPreferences("companion", 0).edit().putString("language", lang).commit();
                List<Bitmap> pickers = new ArrayList<>();
                if (captures) PhoneUiCheck.on(test, () -> {
                    Context shown = MainActivity.localized(c);
                    View picker = new RemoteViews(c.getPackageName(), R.layout.widget_preview_wide).apply(shown, new FrameLayout(shown));
                    picker.setLayoutDirection(lang.equals("ar") ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
                    measure(picker, 340, 90);
                    Bitmap image = Bitmap.createBitmap(picker.getWidth(), picker.getHeight(), Bitmap.Config.ARGB_8888);
                    picker.draw(new Canvas(image));
                    pickers.add(image);
                });
                for (Bitmap image : pickers) PhoneUiCheck.saveCapture(c, lang + "-picker-wide", image);
                for (float font : new float[] {1f, 1.5f}) {
                    Configuration config = new Configuration(c.getResources().getConfiguration());
                    config.fontScale = font;
                    config.setLocale(Locale.forLanguageTag(lang));
                    Context scaled = c.createConfigurationContext(config);
                    for (WidgetType type : WidgetType.values()) for (int percent : new int[] {100, 120}) {
                        List<Bitmap> shots = new ArrayList<>();
                        for (long now : moments) for (int[] size : SIZES) {
                            WidgetOptions options = new WidgetOptions();
                            options.layout = type.layout;
                            options.format = type.format;
                            options.size = percent;
                            options.date = percent == 120;
                            options.scene = percent == 120 ? "plain" : "miqat_signature";
                            options.look = percent == 120 ? "light" : "dark";
                            String name = type + " " + size[0] + "x" + size[1] + " " + lang + " font=" + font + " size=" + percent + (now == moments[0] ? "" : " long");
                            PhoneUiCheck.on(test, () -> {
                                View view = WidgetRenderer.create(scaled, options, size[0], size[1], now).apply(scaled, new FrameLayout(scaled));
                                measure(view, size[0], size[1]);
                                inspect(view, name, failures);
                                if (captures && font == 1f && now == moments[0]) shots.add(draw(view));
                            });
                        }
                        if (!shots.isEmpty()) sheet(c, shots, "fit-" + type + "-" + lang + "-" + percent);
                    }
                }
            }
            follow(test, c, original, moments[0]);
        } finally {
            original.save(c);
            c.getSharedPreferences("companion", 0).edit().putString("language", language).commit();
        }
        for (String failure : failures) android.util.Log.w("MiqatWidgetFit", failure);
        PhoneUiCheck.check(failures.isEmpty(), failures.size() + " widget faults: " + failures.subList(0, Math.min(30, failures.size())));
    }

    private static void follow(Instrumentation test, Context c, PhoneStore original, long now) throws Exception {
        PhoneStore.read(c).changed(Map.of("appearance.mode", "system")).save(c);
        for (boolean night : new boolean[] {false, true}) {
            Configuration config = new Configuration(c.getResources().getConfiguration());
            config.uiMode = config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK
                    | (night ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
            Context host = c.createConfigurationContext(config);
            PhoneUiCheck.on(test, () -> {
                View view = WidgetRenderer.create(c, new WidgetOptions(), 280, 330, now).apply(host, new FrameLayout(host));
                PhoneUiCheck.check((view.findViewById(R.id.widget_dark).getVisibility() == View.VISIBLE) == night
                                && (view.findViewById(R.id.widget_light).getVisibility() == View.VISIBLE) != night,
                        "A widget that follows the phone showed the wrong side");
            });
        }
    }

    private static void measure(View view, int width, int height) {
        float density = view.getResources().getDisplayMetrics().density;
        int w = Math.round(width * density), h = Math.round(height * density);
        view.setLayoutParams(new ViewGroup.LayoutParams(w, h));
        for (int pass = 0; pass < 3; pass++) {
            view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            view.layout(0, 0, w, h);
        }
    }

    private static void inspect(View root, String name, List<String> failures) {
        List<TextView> labels = new ArrayList<>();
        collect(root, labels);
        PhoneUiCheck.check(!labels.isEmpty(), "Empty widget: " + name);
        List<Rect> places = new ArrayList<>();
        for (TextView label : labels) {
            Layout text = label.getLayout();
            if (text == null) { failures.add(name + ": no layout '" + label.getText() + "'"); continue; }
            Rect box = new Rect(0, 0, label.getWidth(), label.getHeight());
            ((ViewGroup) root).offsetDescendantRectToMyCoords(label, box);
            float widest = 0;
            boolean cut = false;
            for (int i = 0; i < text.getLineCount(); i++) {
                widest = Math.max(widest, text.getLineWidth(i));
                cut |= text.getEllipsisCount(i) > 0;
            }
            // Marks such as the dots under a final yeh can fall outside the line box.
            Rect glyphs = new Rect();
            for (int i = 0; i < text.getLineCount(); i++) {
                String line = text.getText().subSequence(text.getLineStart(i), text.getLineEnd(i)).toString();
                label.getPaint().getTextBounds(line, 0, line.length(), glyphs);
                int baseline = label.getBaseline() + text.getLineBaseline(i) - text.getLineBaseline(0);
                if (baseline + glyphs.top < -1 || baseline + glyphs.bottom > label.getHeight() + 1)
                    failures.add(name + ": marks cut '" + line.trim() + "' " + (baseline + glyphs.top) + ".."
                            + (baseline + glyphs.bottom) + " of " + label.getHeight());
            }
            int room = label.getWidth() - label.getPaddingLeft() - label.getPaddingRight();
            if (cut) failures.add(name + ": cut '" + label.getText() + "'");
            else if (widest > room + 2) failures.add(name + ": wide '" + label.getText() + "' " + widest + ">" + room);
            if (text.getHeight() > label.getHeight() + label.getTextSize() * .35f)
                failures.add(name + ": tall '" + label.getText() + "' " + text.getHeight() + ">" + label.getHeight());
            if (!new Rect(-1, -1, root.getWidth() + 1, root.getHeight() + 1).contains(box))
                failures.add(name + ": outside '" + label.getText() + "' " + box);
            // Compare the letters, not the boxes, because centred labels have wide boxes.
            int middle = box.centerY(), half = Math.round(label.getTextSize() * .3f);
            int start = box.left + label.getPaddingLeft() + Math.round(text.getLineLeft(0));
            Rect ink = new Rect(start, middle - half, start + Math.round(text.getLineWidth(0)), middle + half);
            for (Rect other : places) if (Rect.intersects(ink, other)) failures.add(name + ": overlap at '" + label.getText() + "'");
            places.add(ink);
        }
    }

    private static void collect(View view, List<TextView> labels) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (view instanceof TextView && ((TextView) view).getText().length() > 0) labels.add((TextView) view);
        if (view instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) collect(((ViewGroup) view).getChildAt(i), labels);
    }

    private static Bitmap draw(View view) {
        float half = .5f;
        Bitmap image = Bitmap.createBitmap(Math.max(1, Math.round(view.getWidth() * half)), Math.max(1, Math.round(view.getHeight() * half)), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.scale(half, half);
        view.draw(canvas);
        return image;
    }

    private static void sheet(Context c, List<Bitmap> shots, String name) throws Exception {
        int width = 2400, x = 0, y = 0, line = 0;
        Bitmap sheet = Bitmap.createBitmap(width, 2600, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(sheet);
        canvas.drawColor(0xff8a8f98);
        for (Bitmap shot : shots) {
            if (x + shot.getWidth() > width) { x = 0; y += line + 14; line = 0; }
            canvas.drawBitmap(shot, x, y, null);
            x += shot.getWidth() + 14;
            line = Math.max(line, shot.getHeight());
            shot.recycle();
        }
        Bitmap used = Bitmap.createBitmap(sheet, 0, 0, width, Math.min(2600, y + line));
        PhoneUiCheck.saveCapture(c, name, used);
        used.recycle();
        sheet.recycle();
    }
}
