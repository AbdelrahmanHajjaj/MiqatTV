package tv.miqat.home;

import android.app.AlertDialog;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import tv.miqat.companion.about.AboutMiqat;
import tv.miqat.companion.about.AboutUpdates;
import tv.miqat.companion.about.ReleaseNotes;
import tv.miqat.companion.qr.QrImage;
import tv.miqat.core.UiContract;

public final class AboutActivity extends Screen {
    private static final float ACTION_GAP = 26;

    @Override void build() {
        newRoot();
        float scale = Math.max(1, Ui.factor(this)), reach = FocusTile.REACH, inline = Tokens.SPACE_SAFE_INLINE / scale;
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setClipToPadding(false);
        page.setClipChildren(false);
        page.setPaddingRelative(Ui.ipx(inline - reach), Ui.ipx(64 / scale / scale), Ui.ipx(inline - reach), Ui.ipx(74 / scale - reach));

        LinearLayout details = new LinearLayout(this);
        LinearLayout text = column();
        line(text, t.aboutMiqat(), 60, Palette.PLASTER_100, 0);
        line(text, t.aboutVersion() + " \u2066" + AboutMiqat.version(this) + "\u2069", 36, Palette.PLASTER_100, 45 / scale / scale)
                .setTag("about.version");
        line(text, t.aboutDeveloper(), 32, Palette.PLASTER_100, 28 / scale / scale);
        line(text, t.aboutSadaqah(), 28, Palette.PLASTER_100, 28 / scale / scale);
        text.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1));
        TextView email = line(text, t.aboutEmail(), 28, Palette.MIST_400, 28 / scale / scale);
        email.setTag("about.email");
        email.setEnabled(false);
        details.addView(text, new LinearLayout.LayoutParams(0, -1, 1));

        LinearLayout feedbackColumn = column();
        TextView feedback = line(feedbackColumn, t.aboutGithub(), 28, Palette.PLASTER_100, 150 / scale);
        feedback.setGravity(Gravity.CENTER);
        ImageView qr = new ImageView(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                super.onMeasure(widthSpec, heightSpec);
                int side = Math.min(getMeasuredWidth(), getMeasuredHeight());
                setMeasuredDimension(side, side);
            }
        };
        qr.setTag("about.github");
        qr.setContentDescription(t.aboutGithub());
        try {
            drawQr(qr, AboutMiqat.FEEDBACK_URL);
            LinearLayout.LayoutParams square = new LinearLayout.LayoutParams(-1, 0, 1);
            square.gravity = Gravity.CENTER_HORIZONTAL;
            square.topMargin = Ui.ipx(24 / scale);
            feedbackColumn.addView(qr, square);
        } catch (Exception failure) {
            Log.w("MiqatAbout", "Feedback QR is unavailable", failure);
            feedback.setText(AboutMiqat.FEEDBACK_URL);
        }
        LinearLayout.LayoutParams side = new LinearLayout.LayoutParams(Ui.ipx(450 / scale), -1);
        side.setMarginStart(Ui.ipx(60 / scale));
        details.addView(feedbackColumn, side);
        LinearLayout.LayoutParams detailsSize = new LinearLayout.LayoutParams(-1, 0, 1);
        detailsSize.setMarginStart(Ui.ipx(reach));
        detailsSize.setMarginEnd(Ui.ipx(reach));
        page.addView(details, detailsSize);

        boolean sideloaded = AboutUpdates.available(this);
        LinearLayout actions = new LinearLayout(this);
        actions.setClipChildren(false);
        float visible = (sideloaded ? 670 + ACTION_GAP : 0) + 490 + ACTION_GAP + 400;
        if (sideloaded) {
            UiContract.INSTANCE.bind("about.check-updates", "action");
            addAction(actions, action(t.aboutCheckUpdates(), this::checkForUpdates), "about.check-updates", 670);
        }
        UiContract.INSTANCE.bind("about.changelog", "action");
        addAction(actions, action(t.aboutChangelog(), () -> ReleaseNotes.show(new AlertDialog.Builder(this), rtl,
                t.aboutChangelog(), t.aboutReleaseNotes(), t.back())), "about.changelog", 490);
        UiContract.INSTANCE.bind("about.credits", "action");
        addAction(actions, action(t.aboutCredits(), () -> ReleaseNotes.show(new AlertDialog.Builder(this), rtl,
                t.aboutCredits(), t.aboutCreditsText(), t.back())), "about.credits", 400);
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(
                Ui.ipx(Math.min(visible, 1920 / scale - 2 * inline) + 2 * reach), Ui.ipx(76 + 2 * reach));
        row.topMargin = Ui.ipx(17 / scale - reach);
        page.addView(actions, row);

        FocusTile back = action(t.back(), this::finish);
        LinearLayout.LayoutParams backSize = new LinearLayout.LayoutParams(Ui.ipx(280 + 2 * reach), Ui.ipx(64 + 2 * reach));
        backSize.topMargin = Ui.ipx(71 / scale - 2 * reach);
        page.addView(back, backSize);
        place(page, 960 - 960 / scale, 540 - 540 / scale, 1920 / scale, 1080 / scale);
        setContentView(root);
        back.requestFocus();
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private TextView line(LinearLayout column, String value, int size, int color, float top) {
        TextView line = text(ui500, size, color);
        line.setText(value);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.ipx(top);
        column.addView(line, lp);
        return line;
    }

    private void addAction(LinearLayout row, FocusTile tile, String tag, float width) {
        tile.setTag(tag);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, width + 2 * FocusTile.REACH);
        if (row.getChildCount() > 0) lp.setMarginStart(Ui.ipx(ACTION_GAP - 2 * FocusTile.REACH));
        row.addView(tile, lp);
    }

    private FocusTile action(String title, Runnable run) {
        FocusTile tile = new FocusTile(this, Tokens.RADIUS_PANEL);
        TextView label = text(ui500, 28, Palette.PLASTER_100);
        label.setText(title);
        label.setGravity(Gravity.CENTER);
        tile.addView(label, new FrameLayout.LayoutParams(-1, -1));
        tile.setLook(focused -> label.setTextColor(focused ? Palette.LAPIS_900 : Palette.PLASTER_100));
        tile.setOnClickListener(view -> run.run());
        return tile;
    }

    private void checkForUpdates() {
        AboutUpdates.show(this, new AlertDialog.Builder(this), rtl, new AboutUpdates.Labels(t.aboutCheckUpdates(), t.aboutCheckingUpdates(),
                t.aboutNoUpdate(), t.aboutNewUpdate(), t.aboutUpdateFailed(), t.aboutInstallUpdate(),
                t.aboutDownloadingUpdate(), t.aboutVerifyingUpdate(), t.aboutInstallUpdateFailed(), t.back()));
    }

    private void drawQr(ImageView image, String url) throws Exception {
        image.setImageBitmap(QrImage.create(this, url, 800, new int[] {
                Palette.LAPIS_900, Palette.LAPIS_700, Palette.GOLD_400, Palette.PLASTER_100, Tokens.PLASTER_100}));
    }

    @Override void onTick() {}
}
