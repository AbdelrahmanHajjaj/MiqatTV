package tv.miqat.home;

import android.app.AlertDialog;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import tv.miqat.companion.about.AboutMiqat;
import tv.miqat.companion.about.AboutUpdates;
import tv.miqat.companion.about.ReleaseNotes;
import tv.miqat.companion.qr.QrImage;
import tv.miqat.core.UiContract;

public final class AboutActivity extends Screen {
    static final String PAGE = "tv.miqat.home.ABOUT_PAGE";
    static final String CHANGELOG = "changelog", CREDITS = "credits";
    private static final float ACTION_GAP = 26;
    private String page;
    private boolean pageOnly;

    @Override protected void onCreate(android.os.Bundle state) {
        page = getIntent().getStringExtra(PAGE);
        pageOnly = page != null;
        super.onCreate(state);
    }

    @Override void build() {
        newRoot();
        float scale = Math.max(1, Ui.factor(this)), reach = FocusTile.REACH, inline = Tokens.SPACE_SAFE_INLINE / scale;
        LinearLayout page = scaledPage(scale, reach, inline);
        if (this.page != null) {
            buildText(page, scale, reach);
            return;
        }

        float tight = scale * scale, body = 1020 / scale;
        TextView title = line(page, t.aboutMiqat(), 60, Palette.PLASTER_100, 0, 105 / tight, 1450 / scale);
        ((LinearLayout.LayoutParams) title.getLayoutParams()).setMarginStart(Ui.ipx(reach));

        LinearLayout details = new LinearLayout(this);
        LinearLayout text = column();
        line(text, t.aboutVersion() + " \u2066" + AboutMiqat.version(this) + "\u2069", 36, Palette.PLASTER_100, 0, 70 / tight, body)
                .setTag("about.version");
        line(text, t.aboutDeveloper(), 32, Palette.PLASTER_100, 28 / tight, 90 / tight, body);
        line(text, t.aboutSadaqah(), 28, Palette.PLASTER_100, 13 / tight, 180 / tight, body);
        TextView email = line(text, t.aboutEmail(), 28, Palette.MIST_400, 60 / tight, 108 / tight, body);
        email.setTag("about.email");
        email.setEnabled(false);
        details.addView(text, new LinearLayout.LayoutParams(0, -1, 1));

        LinearLayout feedbackColumn = column();
        TextView feedback = line(feedbackColumn, t.aboutGithub(), 28, Palette.PLASTER_100, 0, 0, -1);
        feedback.getLayoutParams().height = Ui.ipx(90 / scale);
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
        detailsSize.topMargin = Ui.ipx(45 / tight);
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
        addAction(actions, action(t.aboutChangelog(), () -> openPage(CHANGELOG)), "about.changelog", 490);
        UiContract.INSTANCE.bind("about.credits", "action");
        addAction(actions, action(t.aboutCredits(), () -> openPage(CREDITS)), "about.credits", 400);
        LinearLayout.LayoutParams row = new LinearLayout.LayoutParams(
                Ui.ipx(Math.min(visible, 1920 / scale - 2 * inline) + 2 * reach), Ui.ipx(76 + 2 * reach));
        row.topMargin = Ui.ipx(17 / scale - reach);
        page.addView(actions, row);

        FocusTile back = action(t.back(), this::finish);
        LinearLayout.LayoutParams backSize = new LinearLayout.LayoutParams(Ui.ipx(280 + 2 * reach), Ui.ipx(64 + 2 * reach));
        backSize.topMargin = Ui.ipx(71 / scale - 2 * reach);
        page.addView(back, backSize);
        root.addView(page, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        setContentView(root);
        back.requestFocus();
    }

    private LinearLayout scaledPage(float scale, float reach, float inline) {
        LinearLayout page = new LinearLayout(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                super.onMeasure(MeasureSpec.makeMeasureSpec(Math.round(MeasureSpec.getSize(widthSpec) / scale), MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(Math.round(MeasureSpec.getSize(heightSpec) / scale), MeasureSpec.EXACTLY));
            }
        };
        page.setOrientation(LinearLayout.VERTICAL);
        page.setClipToPadding(false);
        page.setClipChildren(false);
        page.setPaddingRelative(Ui.ipx(inline - reach), Ui.ipx(64 / scale / scale), Ui.ipx(inline - reach), Ui.ipx(74 / scale - reach));
        return page;
    }

    private void buildText(LinearLayout page, float scale, float reach) {
        boolean credits = CREDITS.equals(this.page);
        TextView title = line(page, credits ? t.aboutCredits() : t.aboutChangelog(), 60, Palette.PLASTER_100, 0, 105 / (scale * scale), -1);
        ((LinearLayout.LayoutParams) title.getLayoutParams()).setMarginStart(Ui.ipx(reach));
        ScrollView scroll = new ScrollView(this);
        scroll.setTag("about.text");
        scroll.setFocusable(true);
        scroll.setVerticalScrollBarEnabled(true);
        TextView body = text(ui400, 30, Palette.PLASTER_100);
        body.setText(credits ? t.aboutCreditsText() : ReleaseNotes.changelog(this, rtl));
        body.setLineSpacing(0, 1.3f);
        scroll.addView(body, new FrameLayout.LayoutParams(-1, -2));
        // Android clips a scroll view's content only when the scroll view's parent clips children; the page does not.
        FrameLayout clip = new FrameLayout(this);
        clip.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams text = new LinearLayout.LayoutParams(-1, 0, 1);
        text.setMarginStart(Ui.ipx(reach));
        text.setMarginEnd(Ui.ipx(reach));
        text.topMargin = Ui.ipx(24 / scale);
        page.addView(clip, text);
        FocusTile back = action(t.back(), this::closePage);
        back.setTag("about.text-back");
        LinearLayout.LayoutParams backSize = new LinearLayout.LayoutParams(Ui.ipx(280 + 2 * reach), Ui.ipx(64 + 2 * reach));
        backSize.topMargin = Ui.ipx(32 / scale - 2 * reach);
        page.addView(back, backSize);
        root.addView(page, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        setContentView(root);
        scroll.requestFocus();
    }

    private void openPage(String id) {
        page = id;
        build();
    }

    private void closePage() {
        if (pageOnly) { finish(); return; }
        String opened = page;
        page = null;
        build();
        root.findViewWithTag("about." + opened).requestFocus();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (page != null && event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP) closePage();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private TextView line(LinearLayout column, String value, int size, int color, float top, float minHeight, float width) {
        TextView line = text(ui500, size, color);
        line.setText(value);
        line.setMinHeight(Ui.ipx(minHeight));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width < 0 ? -1 : Ui.ipx(width), -2);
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
