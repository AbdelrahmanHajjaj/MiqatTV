package tv.miqat.ui;

import android.graphics.Canvas;
import android.graphics.Paint;

/** Static 16:9 miniature of the centered launcher for both Android appearance editors. */
public final class SignaturePreview {
    private final Stillwater sky;
    private final Stillwater.Dial dial;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int gold, text, surface;

    public SignaturePreview(int ground, int hill, int gold, int text, int surface) {
        this.gold = gold;
        this.text = text;
        this.surface = surface;
        sky = new Stillwater(ground, hill, gold, 3);
        sky.setBounds(0, 0, 640, 360);
        dial = new Stillwater.Dial(ground, gold, false);
        dial.setBounds(219, 7, 421, 209);
        dial.remaining(.6);
        paint.setTextAlign(Paint.Align.CENTER);
    }

    public void draw(Canvas canvas, int width, int height, boolean rtl, int slots,
                     int mode, boolean bottom, boolean skyline, String name, String countdown, String clock) {
        int save = canvas.save();
        canvas.scale(width / 640f, height / 360f);
        if (skyline) sky.draw(canvas);
        if (mode == 0) {
            dial.draw(canvas);
            paint.setColor(gold);
            paint.setTextSize(19);
            canvas.drawText(name, 320, 87, paint);
            paint.setColor(text);
            paint.setTextSize(42);
            canvas.drawText(countdown, 320, 136, paint);
        } else if (mode == 1) {
            float y = bottom ? 173 : 70;
            paint.setColor(surface);
            canvas.drawRoundRect(107, y, 533, y + 34, 8, 8, paint);
            paint.setColor(gold);
            paint.setTextSize(17);
            canvas.drawText(name, rtl ? 465 : 175, y + 23, paint);
            paint.setColor(text);
            canvas.drawText(countdown, 320, y + 23, paint);
        }
        paint.setColor(text);
        paint.setTextSize(17);
        canvas.drawText(clock, rtl ? 66 : 574, 34, paint);
        if (rtl) canvas.scale(-1, 1, 320, 180);
        for (int i = 0; i < slots; i++) {
            float x = 320 + (i - (slots - 1) / 2f) * 96;
            paint.setColor(i == slots / 2 ? gold : text);
            canvas.drawRoundRect(x - 18, 216, x + 18, 221, 3, 3, paint);
            canvas.drawRoundRect(x - 24, 232, x + 24, 241, 4, 4, paint);
        }
        paint.setColor(surface);
        for (int i = 0; i < 10; i++) {
            float x = 50 + 60 * i;
            canvas.drawRoundRect(x - 22, 277, x + 22, 321, 13, 13, paint);
            paint.setColor(i == 0 ? gold : text);
            canvas.drawCircle(x, 299, 9, paint);
            paint.setColor(surface);
        }
        canvas.restoreToCount(save);
    }
}
