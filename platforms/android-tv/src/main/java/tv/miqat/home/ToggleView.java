package tv.miqat.home;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** The filled track and check mark convey state even when the row is focused. */
final class ToggleView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final boolean on, focused;

    ToggleView(Context c, boolean on, boolean focused) {
        super(c);
        this.on = on;
        this.focused = focused;
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), r = h / 2;
        p.setStyle(Paint.Style.FILL);
        p.setColor(on ? Palette.GOLD_400 : focused ? Palette.LAPIS_950 : Palette.LAPIS_700);
        c.drawRoundRect(0, 0, w, h, r, r, p);
        float knob = h * Tokens.LAYOUT_SETTINGS_TOGGLE_KNOB / (2 * Tokens.LAYOUT_SETTINGS_TOGGLE_HEIGHT);
        float inset = h * Tokens.LAYOUT_SETTINGS_TOGGLE_INSET / Tokens.LAYOUT_SETTINGS_TOGGLE_HEIGHT;
        boolean atEnd = on;
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        float cx = (atEnd != rtl) ? w - inset - knob : inset + knob;
        p.setColor(on ? Palette.LAPIS_950 : Palette.MIST_400);
        c.drawCircle(cx, r, knob, p);
        if (on) {
            p.setColor(Palette.GOLD_200);
            p.setStrokeWidth(knob * .18f);
            p.setStrokeCap(Paint.Cap.ROUND);
            c.drawLine(cx - knob * .45f, r, cx - knob * .12f, r + knob * .3f, p);
            c.drawLine(cx - knob * .12f, r + knob * .3f, cx + knob * .48f, r - knob * .34f, p);
        }
    }
}
