package tv.miqat.home;

import android.app.AlertDialog;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import tv.miqat.companion.about.AboutMiqat;
import tv.miqat.companion.about.AboutUpdates;
import tv.miqat.companion.about.AboutText;
import tv.miqat.companion.qr.QrImage;
import tv.miqat.core.UiContract;

public final class AboutActivity extends Screen {
    static final String PAGE = "tv.miqat.home.ABOUT_PAGE";
    static final String CHANGELOG = "changelog", CREDITS = "credits";
    private static final float ACTION_GAP = 26;
    private String page;
    private boolean pageOnly;
    private LinearLayout aboutPage;
    private FrameLayout popup;

    @Override protected void onCreate(android.os.Bundle state) {
        page = getIntent().getStringExtra(PAGE);
        pageOnly = page != null;
        super.onCreate(state);
    }

    @Override void build() {
        newRoot();
        float scale = Math.max(1, Ui.factor(this)), reach = FocusTile.REACH, inline = Tokens.SPACE_SAFE_INLINE / scale;
        LinearLayout page = scaledPage(scale, reach, inline);
        aboutPage = page;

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
        if (this.page != null) showPage();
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

    private void showPage() {
        float scale = Math.max(1, Ui.factor(this)), reach = FocusTile.REACH;
        boolean credits = CREDITS.equals(page);
        aboutPage.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        popup = new FrameLayout(this);
        popup.setBackgroundColor(Palette.SCRIM_MENU);
        popup.setClickable(true);

        LinearLayout card = column();
        card.setClipChildren(false);
        card.setClipToPadding(false);
        card.setPaddingRelative(Ui.ipx(48 - reach), Ui.ipx(40), Ui.ipx(48 - reach), Ui.ipx(32 - reach));
        GradientDrawable surface = round(Palette.LAPIS_800, Tokens.RADIUS_PANEL);
        surface.setStroke(Ui.ipx(2), Palette.GOLD_400_60);
        card.setBackground(surface);

        TextView head = text(displayBold, Tokens.FONT_SIZE_DISPLAY_S, Palette.GOLD_400);
        head.setText(credits ? t.aboutCredits() : t.aboutChangelog());
        LinearLayout.LayoutParams headSize = new LinearLayout.LayoutParams(-1, -2);
        headSize.setMarginStart(Ui.ipx(reach));
        headSize.setMarginEnd(Ui.ipx(reach));
        card.addView(head, headSize);
        lineHeight(head, 1.2f);

        ScrollView scroll = new ScrollView(this);
        scroll.setTag("about.text");
        scroll.setFocusable(true);
        scroll.setVerticalScrollBarEnabled(true);
        TextView body = text(ui400, 30, Palette.PLASTER_100);
        body.setText(credits ? AboutText.credits(this, rtl) : AboutText.changelog(this, rtl));
        body.setLineSpacing(0, 1.3f);
        scroll.addView(body, new FrameLayout.LayoutParams(-1, -2));
        // Android clips a scroll view's content only when the scroll view's parent clips children; the card does not.
        FrameLayout clip = new FrameLayout(this);
        clip.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams text = new LinearLayout.LayoutParams(-1, 0, 1);
        text.setMarginStart(Ui.ipx(reach));
        text.setMarginEnd(Ui.ipx(reach));
        text.topMargin = Ui.ipx(20);
        card.addView(clip, text);

        FocusTile back = action(t.back(), this::closePage);
        back.setTag("about.text-back");
        LinearLayout.LayoutParams backSize = new LinearLayout.LayoutParams(Ui.ipx(280 + 2 * reach), Ui.ipx(64 + 2 * reach));
        backSize.topMargin = Ui.ipx(24 - reach);
        card.addView(back, backSize);

        FrameLayout.LayoutParams size = new FrameLayout.LayoutParams(Ui.ipx(Math.min(1300, 1920 / scale - 2 * Tokens.SPACE_SAFE_INLINE)),
                Math.round((getResources().getDisplayMetrics().heightPixels - Ui.ipx(144)) / scale), Gravity.CENTER);
        popup.addView(card, size);
        fullOverlay(popup);
        body.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        body.setTextDirection(rtl ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        scroll.requestFocus();
    }

    private void openPage(String id) {
        page = id;
        showPage();
    }

    private void closePage() {
        if (pageOnly) { finish(); return; }
        String opened = page;
        page = null;
        root.removeView(popup);
        popup = null;
        aboutPage.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        root.findViewWithTag("about." + opened).requestFocus();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (page != null) {
            int key = event.getKeyCode();
            if (key == KeyEvent.KEYCODE_BACK) {
                if (event.getAction() == KeyEvent.ACTION_UP) closePage();
                return true;
            }
            if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) movePageFocus(key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1);
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void movePageFocus(int direction) {
        ScrollView scroll = popup.findViewWithTag("about.text");
        View back = popup.findViewWithTag("about.text-back");
        if (scroll.isFocused()) {
            if (scroll.canScrollVertically(direction)) scroll.scrollBy(0, direction * Math.max(1, scroll.getHeight() / 4));
            else if (direction > 0) back.requestFocus();
        } else if (direction < 0) scroll.requestFocus();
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
