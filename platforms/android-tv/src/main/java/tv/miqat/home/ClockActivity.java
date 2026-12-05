package tv.miqat.home;

import android.view.Gravity;
import android.widget.FrameLayout;

import java.util.Date;

public final class ClockActivity extends Screen {
    private MiqatClockFace face;

    @Override void build() {
        newRoot(false);
        root.setBackgroundColor(Tokens.SCREENSAVER_GROUND);
        face = new MiqatClockFace(this, t);
        face.setTag("clock.face");
        root.addView(face, new FrameLayout.LayoutParams(
            Ui.ipx(MiqatClockFace.WIDTH), Ui.ipx(MiqatClockFace.HEIGHT), Gravity.CENTER));
        setContentView(root);
    }

    @Override void onTick() {
        face.update(new Date());
    }
}
