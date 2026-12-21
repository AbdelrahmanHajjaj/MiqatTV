package tv.miqat.home;

import android.view.Gravity;
import android.widget.FrameLayout;

import java.util.Date;

public final class ClockActivity extends Screen {
    private MiqatClockFace face;
    private tv.miqat.ui.Stillwater sky;

    @Override void build() {
        newRoot(false);
        sky = Appearance.signature() ? new tv.miqat.ui.Stillwater(
                Palette.LAPIS_950, Palette.LAPIS_700, Palette.GOLD_200, 0) : null;
        if (sky == null) root.setBackgroundColor(Tokens.SCREENSAVER_GROUND);
        else root.setBackground(new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{sky,
                        new android.graphics.drawable.ColorDrawable((Tokens.SCREENSAVER_GROUND & 0xffffff) | 0xb3000000)}));
        face = new MiqatClockFace(this, t);
        face.setTag("clock.face");
        root.addView(face, new FrameLayout.LayoutParams(
            Ui.ipx(MiqatClockFace.WIDTH), Ui.ipx(MiqatClockFace.HEIGHT), Gravity.CENTER));
        setContentView(root);
    }

    @Override void onTick() {
        face.update(new Date());
        if (sky != null) sky.setPrayer(face.prayerDay().nextIndex);
    }
}
