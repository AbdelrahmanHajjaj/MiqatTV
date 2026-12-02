package tv.miqat.home;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Map;

/** Validates the actual call window and its rendered arch without starting adhan audio. */
final class CallLayoutDeviceCheck {
    static void run(Instrumentation test) {
        SharedPreferences prefs = Prefs.of(test.getTargetContext());
        Map<String, ?> saved = prefs.getAll();
        NowActivity[] active = new NowActivity[1];
        Bundle result = new Bundle();
        int code = Activity.RESULT_CANCELED;
        try {
            test.setInTouchMode(false);
            for (String language : new String[] {"en", "ar"}) {
                for (int size = 80; size <= 150; size += 10) {
                    prefs.edit().putString("locale", language).putString("digits", "").putString("clock", "12")
                        .putString("theme", "mihrab").putInt("ui_scale", size).putInt("appearance_cycle", 0)
                        .putBoolean("reduce_motion", true).putBoolean("adhan", false).commit();
                    active[0] = (NowActivity) test.startActivitySync(new Intent(test.getTargetContext(), NowActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("prayer", PrayerDay.MAGHRIB)
                        .putExtra("time", 1796228700000L));
                    test.waitForIdleSync();
                    UiContractDeviceCheck.waitFocus(active[0]);
                    int scale = size;
                    UiContractDeviceCheck.onMain(test, () -> inspect(active[0], language, scale));
                    test.runOnMainSync(active[0]::finish);
                    test.waitForIdleSync();
                    active[0] = null;
                }
            }
            code = Activity.RESULT_OK;
            result.putString("stream", "Native Mihrab call passed: transparent surround, open bottom, and bilingual text at 80–150%.\n");
        } catch (Throwable error) {
            result.putString("stream", android.util.Log.getStackTraceString(error));
        } finally {
            if (active[0] != null) test.runOnMainSync(active[0]::finish);
            UiScaleDeviceCheck.restore(prefs, saved);
        }
        test.finish(code, result);
    }

    private static void inspect(NowActivity activity, String language, int scale) {
        View viewport = scale == 100 ? activity.root : (View) activity.root.getParent();
        Bitmap image = Bitmap.createBitmap(viewport.getWidth(), viewport.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        String scenario = language + " " + scale + "%";
        try {
            viewport.getBackground().draw(canvas);
            int width = image.getWidth();
            int bottom = image.getHeight() - 1;
            check(Color.alpha(image.getPixel(width / 8, bottom / 2)) == 0
                && Color.alpha(image.getPixel(width / 2, bottom / 32)) == 0, "Background shows through around the Mihrab: " + scenario);
            check(Color.alpha(image.getPixel(width / 2, bottom)) == 255, "Mihrab extends to the bottom: " + scenario);
            check(image.getPixel(width / 2, bottom) == image.getPixel(width / 2, bottom - Ui.ipx(12)),
                "There is no border closing across the Mihrab floor: " + scenario);
            int stroke = 0;
            for (int x = 0; x < width; x++) {
                int pixel = image.getPixel(x, bottom - Ui.ipx(24));
                if (Color.alpha(pixel) > 128 && Color.red(pixel) >= Color.red(Palette.GOLD_200) * 3 / 4) stroke++;
            }
            check(stroke >= 2 && stroke <= 2 * Ui.ipx(4), "Mihrab has a fine outline at the bottom: " + scenario);

            LinearLayout column = (LinearLayout) activity.root.getChildAt(activity.root.getChildCount() - 1);
            for (int i = 0; i < 4; i++) {
                TextView text = (TextView) column.getChildAt(i);
                inspectText(text, viewport, image, scale / 100f, scenario);
            }
            int[] at = new int[2];
            viewport.getLocationOnScreen(at);
            UiScaleDeviceCheck.bounds(activity.root, false,
                new Rect(at[0], at[1], at[0] + width, at[1] + image.getHeight()));

            if (scale == 80 || scale == 100 || scale == 150) {
                image.eraseColor(Color.TRANSPARENT);
                viewport.draw(canvas);
                try (FileOutputStream output = new FileOutputStream(activity.getCacheDir() + "/mihrab-call-" + language + "-" + scale + ".png")) {
                    check(image.compress(Bitmap.CompressFormat.PNG, 100, output), "Encode " + scenario);
                } catch (IOException error) {
                    throw new AssertionError(error);
                }
            }
        } finally {
            image.recycle();
        }
    }

    private static void inspectText(TextView text, View viewport, Bitmap background, float factor, String scenario) {
        check(text.getLineCount() == 1 && text.getLayout().getEllipsisCount(0) == 0
            && text.getLayout().getLineWidth(0) <= text.getWidth(), "The full text fits on one line: " + text.getText() + " " + scenario);
        Rect ink = new Rect();
        String label = text.getText().toString();
        text.getPaint().getTextBounds(label, 0, label.length(), ink);
        int[] origin = new int[2], at = new int[2];
        viewport.getLocationOnScreen(origin);
        text.getLocationOnScreen(at);
        int top = at[1] - origin[1] + Math.round((text.getBaseline() + ink.top) * factor);
        int left = at[0] - origin[0] + Math.round(text.getLayout().getLineLeft(0) * factor);
        int right = at[0] - origin[0] + Math.round(text.getLayout().getLineRight(0) * factor);
        int inset = Ui.ipx(12);
        check(top >= 0 && top < background.getHeight() && left >= inset && right + inset < background.getWidth(),
            "Text remains onscreen: " + label + " " + scenario);
        check(Color.alpha(background.getPixel(left - inset, top)) == 255
            && Color.alpha(background.getPixel(right + inset, top)) == 255, "Text clears both sides of the Mihrab: " + label + " " + scenario);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
