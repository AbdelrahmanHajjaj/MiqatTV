package tv.miqat.home;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.batoulapps.adhan.Madhab;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntConsumer;

import tv.miqat.core.AppearanceCarousel;
import tv.miqat.core.AppearanceDraft;
import tv.miqat.core.PrayerRules;
import tv.miqat.core.UiContract;
import tv.miqat.core.UiControl;
import tv.miqat.ui.AndroidUiBinding;

/**
 * Miqat Settings (design/Settings.dc.html): sections down the start side, the section's rows beside them, and
 * a live Home/appearance preview. Themes and backgrounds save on Apply.
 * Other screens rebuild when they come back to the front.
 *
 * <p>Up/Down move between sections or rows. Left/Right preview carousel choices directly; other rows use OK
 * to open a list, flip a switch. ◀▶ adjusts choices and steppers immediately;
 * Back returns to the sections. Back on a row returns to the sections, Back again goes Home. Network and Device
 * settings open the TV's own screens. Every save shows ✓ Saved at the end of the hint line for a moment.
 */
public class SettingsActivity extends Screen {

    private static final int PRAYER = 0, REMINDERS = 1, RADIO = 2, APPEARANCE = 3, DISPLAY = 4, NETWORK = 5, DEVICE = 6, SECTIONS = 7;
    private static final int VALUE = 0, SEG = 1, STEP = 2, TOGGLE = 3, CAROUSEL = 4, SWATCHES = 5, HUE = 6;
    static final String LOCATION = "location";
    private static final int HUE_STEP = 10;
    private static final float ROWS_TOP = Tokens.LAYOUT_SETTINGS_ROWS_TOP, ROW_H = Tokens.LAYOUT_SETTINGS_ROW_HEIGHT, ROW_GAP = Tokens.LAYOUT_SETTINGS_ROW_GAP;
    private boolean largeUi;
    private float sideStart, contentStart, contentWidth, headerTop, rowsTop, canvasHeight;
    private static final float NAV_TOP = 152, NAV_H = 76, NAV_GAP = 10;
    private final Radio.Listener onRadio = state -> updateRadioPlayback();

    /** One row: what it shows and what OK (and ◀▶ to adjust) do. */
    abstract class Row {
        final int kind;
        final UiControl contract;
        FocusTile tile;
        TextView label, help;
        LinearLayout control;
        String artworkKey;
        GradientDrawable carouselSelection;

        Row(String id) {
            AndroidUiBinding binding = TvControls.INSTANCE.binding(id);
            contract = binding.control();
            kind = switch (binding.widget()) {
                case LIST, BUTTON, DISCLOSURE, COMPASS -> VALUE;
                case SEGMENTS -> SEG;
                case STEPPER -> STEP;
                case SWITCH -> TOGGLE;
                case CAROUSEL -> CAROUSEL;
                case HIDDEN -> throw new IllegalStateException(id + " is hidden: " + binding.reason());
            };
        }

        /** A colour control inside "Make your own"; the shared contract names the whole editor. */
        Row(String id, int kind) {
            this.kind = kind;
            contract = new UiControl(id, "appearance", "colour", "", "apply", "", "", "", new String[0], new int[0]);
        }

        abstract String label();
        int prayer() { return -1; }

        String help() { return ""; }

        /** VALUE rows. */
        String value() { return ""; }

        /** SEG rows: the choices (already in the screen's digits) and the chosen one. */
        String[] segs() { return new String[0]; }

        String[] keys() {
            if (contract.getKind().equals("choice")) throw new IllegalArgumentException("Missing UI choice binding: " + contract.getId());
            return new String[0];
        }

        int selected() { return 0; }

        boolean hasSelection() { return true; }

        void select(int i) {}

        /** STEP rows: the saved amount, its range, and how an amount reads. */
        int amount() { return 0; }

        void setAmount(int n) {}

        int lowest() { return UiContract.INSTANCE.minimum(contract.getId()); }

        int highest() { return UiContract.INSTANCE.maximum(contract.getId()); }

        int step() { return UiContract.INSTANCE.numberStep(contract.getId()); }

        String valueOf(int n) { return ""; }

        boolean on() { return false; }

        void set(boolean on) {}

        /** False for playback actions which are not preference changes. */

        /** VALUE rows: OK. */
        void open() {}
    }

    private int section = PRAYER;
    @Override boolean companionEditing() { return chooser != null || testCard != null; }
    private boolean onNav = true;
    private int rowIndex;
    private String remindersPage = "";
    private android.app.AlertDialog testCard;
    private final int[] homeChoices = new int[5];
    private ScrollView rowScroll;
    private LinearLayout rowList;
    private HomeLayout homePreviewLayout;
    private int homePreviewSlots;
    private int remindersParentRow;
    private FrameLayout appearancePreview;
    private TextView appearanceName;
    private LinearLayout appearanceSwatches;
    private Appearance.Style previewStyle;
    private boolean appearanceDirty, appearanceAdvanced, paletteOpen;
    /** The custom theme being edited or kept, as a theme document; empty until there is one. */
    private String customTheme = "";
    private LinearLayout appearanceBar;
    private int beforeBar;
    private final Runnable recolour = this::relaunch;
    private String previewKey;
    private int presetChoice, themeChoice, backgroundChoice, lightChoice, cycleChoice, mihrabOpacityChoice;
    private boolean focusChoice, motionChoice;
    private static final String[] BACKGROUNDS = UiContract.INSTANCE.choices("appearance.background");
    private static final String[] PRESETS = UiContract.INSTANCE.choices("appearance.presets");
    private static final int[] APPEARANCE_SWATCHES = {0, 2, 4, 6};
    private final FocusTile[] nav = new FocusTile[SECTIONS];
    private final TextView[] navLabel = new TextView[SECTIONS];
    private final List<Row> rows = new ArrayList<>();
    private TextView sectionLabel;
    private TextView saved;
    private final Runnable hideSaved = () -> saved.animate().alpha(0).setDuration(Appearance.motion(Tokens.MOTION_OVERLAY_FADE_MS));
    private FrameLayout chooser;
    /** What Back in the open chooser goes back to (the city list returns to the countries); null closes it. */
    private Runnable chooserBack;
    /** The voice being previewed in the adhan list. */
    private android.media.MediaPlayer previewPlayer;
    private PrayerDay day;

    @Override
    protected void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        if (state == null) openLocation(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        openLocation(intent);
    }

    private void openLocation(Intent intent) {
        if (!intent.getBooleanExtra(LOCATION, false)) return;
        intent.removeExtra(LOCATION);
        section = PRAYER;
        remindersPage = "";
        onNav = false;
        rowIndex = 0;
        build();
        rows.get(0).open();
    }

    @Override
    void build() {
        // A rebuild (back with settings changed elsewhere, or a language change) drops an open chooser with the
        // old root; left set, it would swallow every key while nothing shows.
        stopPreview();
        chooser = null;
        chooserBack = null;
        newRoot();
        readClockFormat();
        largeUi = Ui.factor(this) > 1.1f;
        canvasHeight = getResources().getDisplayMetrics().heightPixels / Ui.scale;
        sideStart = largeUi ? Ui.safeInline(this) : 96;
        contentStart = largeUi ? sideStart + 504 : Tokens.LAYOUT_SETTINGS_CONTENT_START;
        contentWidth = largeUi ? 1920 - sideStart - contentStart : Tokens.LAYOUT_SETTINGS_ROW_WIDTH;
        headerTop = largeUi ? canvasHeight / 2 * (1 - 1 / Ui.factor(this)) + Tokens.SPACE_2 / Ui.factor(this) : 56;
        rowsTop = largeUi ? headerTop + 104 : ROWS_TOP + 28;

        View side = new View(this);
        side.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Palette.LAPIS_950, (Palette.LAPIS_900 & 0xffffff) | 0x99000000}));
        place(side, 0, 0, largeUi ? sideStart + 464 : Tokens.LAYOUT_SETTINGS_SIDEBAR_WIDTH, 1080);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageView mark = new android.widget.ImageView(this);
        Appearance.logo(mark);
        head.addView(mark, new LinearLayout.LayoutParams(Ui.ipx(64), Ui.ipx(64)));
        TextView title = text(displayBold, 52, Palette.PLASTER_100);
        title.setText(t.settings());
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.setMarginStart(Ui.ipx(16));
        head.addView(title, tlp);
        lineHeight(title, 1.1f);
        head.setClipChildren(false);
        place(head, sideStart, headerTop, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);

        for (int i = 0; i < SECTIONS; i++) nav[i] = navItem(i);

        sectionLabel = text(displayBold, 38, Palette.GOLD_200);
        place(sectionLabel, contentStart, headerTop, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        // Keep Amiri's tall font metrics inside the header above the settings card.
        lineHeight(sectionLabel, 1.3f);

        // Save feedback sits below the settings rows.
        saved = text(ui500, 22, Palette.GOLD_400);
        saved.setText(t.saved());
        saved.setAlpha(0);
        placeEnd(saved, largeUi ? 1920 - contentStart - contentWidth : 1920 - 640 - Tokens.LAYOUT_SETTINGS_ROW_WIDTH, largeUi ? headerTop : 1016,
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);

        setContentView(root);
        showSection();
        {
            FrameLayout measuredRoot = root;
            measuredRoot.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                @Override public void onGlobalLayout() {
                    if (measuredRoot.getHeight() == 0) return;
                    measuredRoot.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                    if (measuredRoot == root) fitRows();
                }
            });
        }
        if (onNav || rows.isEmpty()) focusNav();
        else focusRow(Math.min(rowIndex, rows.size() - 1));
    }

    @Override
    void onTick() {
        // Nothing moves on this screen; the preview changes only with the settings.
    }

    // ---------------------------------------------------------------- sections

    private String sectionName(int i) {
        switch (i) {
            case PRAYER: return t.sectionPrayer();
            case REMINDERS: return t.sectionReminders();
            case RADIO: return t.sectionRadio();
            case DISPLAY: return t.sectionDisplay();
            case APPEARANCE: return t.sectionAppearance();
            case NETWORK: return t.sectionNetwork(ssid());
            default: return t.sectionDevice();
        }
    }

    private static final int[] SECTION_ICONS = {Icon.COMPASS, Icon.BELL, Icon.RADIO,
            Icon.HOME, Icon.INPUT, Icon.WIFI, Icon.GEAR};
    private final Icon[] navIcons = new Icon[SECTIONS];

    private FocusTile navItem(int i) {
        FocusTile b = new FocusTile(this, 14);
        Icon symbol = navIcons[i] = new Icon(this, SECTION_ICONS[i], 1.65f);
        FrameLayout.LayoutParams iconSlot = new FrameLayout.LayoutParams(Ui.ipx(32), Ui.ipx(32),
                Gravity.START | Gravity.CENTER_VERTICAL);
        iconSlot.setMarginStart(Ui.ipx(22));
        b.addView(symbol, iconSlot);
        TextView v = text(ui400, 26, Palette.MIST_400);
        v.setText(sectionName(i));
        v.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        v.setPaddingRelative(Ui.ipx(76), 0, Ui.ipx(12), 0);
        v.setSingleLine(true);
        b.addView(v, new FrameLayout.LayoutParams(-1, -1));
        navLabel[i] = v;
        b.setFocusScale(1f).setLook(f -> styleNav(i));
        b.setOnFocusChangeListener((view, focused) -> {
            if (!focused) return;
            // Rebuilding rows can briefly focus the sidebar before restoring the row.
            b.post(() -> {
                if (!b.isFocused()) return;
                if (i != section) navTo(i); else focusNav();
            });
        });
        float height = largeUi ? 64 : NAV_H;
        float groups = (i >= APPEARANCE ? 1 : 0) + (i >= NETWORK ? 1 : 0);
        placeTile(b, sideStart, (largeUi ? rowsTop : NAV_TOP) + i * (height + NAV_GAP) + groups * NAV_GAP, 424, height);
        return b;
    }

    /** The selected section stays tinted. Only the remote target gets a focus ring. */
    private void styleNav(int i) {
        boolean focused = nav[i] != null && nav[i].isFocused();
        boolean open = i == section;
        if (nav[i] != null) nav[i].setRest(open ? Palette.LAPIS_800 : 0, 0, 0);
        navIcons[i].setColor(focused ? Palette.LAPIS_950 : open ? Palette.GOLD_400 : Palette.MIST_400);
        navLabel[i].setTextColor(focused ? Palette.LAPIS_900 : (open ? Palette.GOLD_200 : Palette.MIST_400));
    }

    private void showSection() {
        sectionLabel.setText(switch (remindersPage) {
            case "adhan-screen" -> t.adhanScreen();
            case "offsets" -> t.prayerOffsets();
            case "tests" -> t.testPrayerAlerts();
            default -> sectionName(section);
        });
        if (section == NETWORK) sectionLabel.setText(t.sectionNetwork(null));
        for (int i = 0; i < SECTIONS; i++) styleNav(i);
        if (appearancePreview != null) root.removeView(appearancePreview);
        appearancePreview = null;
        if (rowScroll != null) root.removeView(rowScroll);
        rowScroll = null;
        if (section == APPEARANCE) {
            homeChoices[0] = Prefs.homeCountdown(this); homeChoices[1] = Prefs.homeSide(this);
            homeChoices[2] = Prefs.homeBar(this); homeChoices[3] = Prefs.homePrayers(this);
            homeChoices[4] = Prefs.classicHome(this) ? 1 : 0;
            if (!appearanceDirty) {
                Appearance.Look look = Appearance.saved(this);
                customTheme = look.custom();
                themeChoice = Math.max(0, Arrays.asList(Appearance.PRESETS).indexOf(look.theme()));
                if (custom() && customTheme.isEmpty()) themeChoice = 0;
                backgroundChoice = Math.max(0, Arrays.asList(BACKGROUNDS).indexOf(look.background()));
                presetChoice = Arrays.asList(PRESETS).indexOf(prefs().getString("appearance_preset", ""));
                if (presetChoice < 0) presetChoice = matchesPreset(themeChoice) ? themeChoice : 0;
            }
            lightChoice = prefs().getInt("lighting", -1);
            mihrabOpacityChoice = Prefs.mihrabOpacity(this);
            cycleChoice = 0;
            for (int i = 0; i < AppearanceCycle.MINUTES.length; i++) if (AppearanceCycle.MINUTES[i] == Appearance.cycleMinutes(this)) cycleChoice = i;
            focusChoice = prefs().getBoolean("focus_lighting", false);
            motionChoice = Appearance.reduced(this);
            showAppearancePreview();
        }
        {
            rowScroll = new ScrollView(this) {
                @Override public boolean requestChildRectangleOnScreen(View child, android.graphics.Rect rectangle, boolean immediate) {
                    return super.requestChildRectangleOnScreen(child, rectangle, largeUi || immediate);
                }
            };
            rowScroll.setClipToPadding(true);
            int padding = Ui.ipx(Tokens.LAYOUT_SETTINGS_SCROLL_PADDING);
            int edge = Ui.ipx(Tokens.SPACE_1);
            rowScroll.setPadding(edge, edge, edge, edge);
            rowList = new LinearLayout(this);
            rowList.setOrientation(LinearLayout.VERTICAL);
            rowList.setBackground(round((Palette.LAPIS_900 & 0xffffff) | 0xe6000000, 36));
            rowList.setClipChildren(false);
            rowList.setClipToPadding(false);
            rowList.setPadding(padding - edge, padding - edge, padding - edge, padding - edge);
            rowScroll.addView(rowList);
            float outside = Tokens.LAYOUT_SETTINGS_SCROLL_PADDING + FocusTile.REACH;
            float top = largeUi ? rowsTop + (section == APPEARANCE ? 224 : 0) : section == APPEARANCE ? Tokens.LAYOUT_SETTINGS_APPEARANCE_TOP + 28 : rowsTop;
            float height = largeUi ? canvasHeight - headerTop - top + outside : section == APPEARANCE ? Tokens.LAYOUT_SETTINGS_APPEARANCE_ROWS_HEIGHT
                : getResources().getDisplayMetrics().heightPixels / Ui.scale / Ui.factor(this) - top - Tokens.SPACE_SAFE_BLOCK;
            place(rowScroll, contentStart - outside, top - outside, contentWidth + 2 * outside, height);
        }
        buildRows();
        fitRows();
        refresh();
    }

    private void buildRows() {
        rowList.removeAllViews();
        if (appearanceBar != null) appearanceBar.removeAllViews();
        rows.clear();
        rows.addAll(switch (remindersPage) {
            case "adhan-screen" -> adhanScreenRows();
            case "offsets" -> offsetRows();
            case "tests" -> testRows();
            default -> rowsFor(section);
        });
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            if (row.contract.getId().equals("appearance.countdown")) {
                TextView heading = text(ui500, Tokens.FONT_SIZE_BODY, Palette.MIST_400);
                heading.setText(t.homeLayout());
                if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
                heading.setPadding(Ui.ipx(28), Ui.ipx(24), Ui.ipx(28), Ui.ipx(8));
                rowList.addView(heading);
            }
            addRow(row, i);
        }
    }

    private void fitRows() {
        if (rowScroll == null || root.getHeight() == 0) return;
        float factor = Ui.factor(this);
        float visibleBottom = Math.min(root.getHeight(), root.getHeight() * (1 + 1 / factor) / 2);
        float bottom = visibleBottom - Ui.px(Tokens.SPACE_2) / factor;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) rowScroll.getLayoutParams();
        int height = Math.max(1, (int) Math.floor(bottom - lp.topMargin));
        if (lp.height != height) { lp.height = height; rowScroll.setLayoutParams(lp); }
    }

    private static String[] numberKeys(int[] values) {
        return Arrays.stream(values).mapToObj(String::valueOf).toArray(String[]::new);
    }

    private List<Row> homeRows() {
        return Arrays.asList(
            new Row("appearance.countdown") {
                String[] keys() { return new String[] {"mihrab", "compact", "hidden"}; }
                String label() { return t.homeCountdown(); }
                String[] segs() { return t.homeCountdowns(); }
                int selected() { return homeChoices[0]; }
                void select(int i) { homeChoices[0] = i; prefs().edit().putInt("home_countdown", i).apply(); }
            },
            new Row("appearance.position") {
                String[] keys() { return homeChoices[0] == HomeLayout.HIDDEN ? new String[0] : homeChoices[0] == HomeLayout.COMPACT ? new String[] {"top", "bottom"} : new String[] {"auto", "left", "right"}; }
                String label() { return t.homePosition(); }
                String[] segs() { return homeChoices[0] == HomeLayout.HIDDEN ? new String[] {"—"} : homeChoices[0] == HomeLayout.COMPACT ? t.homeBars() : t.homeSides(); }
                int selected() { return homeChoices[0] == HomeLayout.HIDDEN ? 0 : homeChoices[homeChoices[0] == HomeLayout.COMPACT ? 2 : 1]; }
                void select(int i) {
                    if (homeChoices[0] == HomeLayout.HIDDEN) return;
                    boolean compact = homeChoices[0] == HomeLayout.COMPACT;
                    homeChoices[compact ? 2 : 1] = i;
                    prefs().edit().putInt(compact ? "home_bar" : "home_side", i).apply();
                }
            },
            new Row("appearance.prayers") {
                String[] keys() { return new String[] {"all", "current", "next", "both", "none"}; }
                String label() { return t.homePrayers(); }
                String[] segs() { return t.homePrayerModes(); }
                int selected() { return homeChoices[3]; }
                void select(int i) { homeChoices[3] = i; prefs().edit().putInt("home_prayers", i).apply(); }
            },
            new Row("appearance.favourites") {
                String[] keys() { return new String[] {"two_rows", "classic"}; }
                String label() { return t.homeFavourites(); }
                String[] segs() { return t.homeLayouts(); }
                int selected() { return homeChoices[4]; }
                void select(int i) { homeChoices[4] = i; prefs().edit().putString("home_layout", keys()[i]).apply(); }
            }
        );
    }

    private View homeLayoutPreview() {
        View plan = new View(this) {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            final Path mihrab = new Path();
            private Appearance.Style drawnStyle;
            private tv.miqat.ui.SignaturePreview signature;
            private void box(Canvas c, float x, float y, float w, float h, int color) {
                ThemeSurface s = previewStyle.surface;
                float radius = s.radius(Tokens.RADIUS_CELL);
                paint.setStyle(Paint.Style.FILL); paint.setColor(s.fill(color));
                c.drawRoundRect(x, y, x + w, y + h, radius, radius, paint);
                if (s.isPanel(color) && s.stroke > 0) {
                    paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(s.stroke); paint.setColor(s.edge);
                    c.drawRoundRect(x, y, x + w, y + h, radius, radius, paint);
                    paint.setStyle(Paint.Style.FILL);
                }
                if (s.isPanel(color) && "blocks".equals(s.name)) {
                    paint.setColor(s.edge);
                    c.drawRect(x + radius, y + h - Tokens.SURFACE_BLOCKS_STRIPE, x + w - radius, y + h, paint);
                }
            }
            @Override protected void onDraw(Canvas c) {
                boolean dial = "miqat_signature".equals(previewStyle.mode)
                        && homeChoices[0] == HomeLayout.MIHRAB && Ui.factor(SettingsActivity.this) <= 1.1f;
                if (Ui.factor(SettingsActivity.this) <= 1.1f && homeChoices[4] == 0
                        && (homeChoices[0] != HomeLayout.MIHRAB || dial && homeChoices[1] == 0)) {
                    if (drawnStyle != previewStyle) {
                        int[] colors = previewStyle.colors;
                        signature = new tv.miqat.ui.SignaturePreview(colors[0], colors[3], colors[4], colors[6], colors[2]);
                        drawnStyle = previewStyle;
                    }
                    signature.draw(c, getWidth(), getHeight(), rtl, homePreviewSlots,
                            homeChoices[0], homeChoices[2] == 1, "miqat_signature".equals(previewStyle.mode),
                            rtl ? "العصر" : "Asr", t.d("45:00"), t.d("14:30"));
                    return;
                }
                c.save(); c.scale(getWidth() / Tokens.LAYOUT_HOME_WIDTH, getHeight() / 1080f);
                if (rtl) c.scale(-1, 1, 960, 540);
                HomeLayout h = homePreviewLayout;
                box(c, h.x, Tokens.SPACE_SAFE_BLOCK, 400, 100, previewStyle.colors[6]);
                for (int i = 0; i < 5; i++) box(c, h.x + h.width - 472 + i * 100, h.quickY, 72, 72, i == 0 ? previewStyle.colors[4] : previewStyle.colors[3]);
                if (h.mode == HomeLayout.MIHRAB) {
                    c.save(); c.translate(h.panelX, h.panelY);
                    if (dial) {
                        float radius = h.panelWidth / 2f;
                        mihrab.reset();
                        mihrab.addCircle(radius, Tokens.LAYOUT_HOME_MIHRAB_HEIGHT - radius, radius, android.graphics.Path.Direction.CW);
                    } else {
                        MiqatShape.set(mihrab, h.panelWidth, Tokens.LAYOUT_HOME_MIHRAB_HEIGHT, false);
                    }
                    paint.setStyle(Paint.Style.FILL); paint.setColor(previewStyle.surface.fill(previewStyle.colors[2]));
                    paint.setAlpha(Math.round(255 * mihrabOpacityChoice / 100f)); c.drawPath(mihrab, paint);
                    paint.setAlpha(255); paint.setStyle(Paint.Style.STROKE);
                    paint.setColor(previewStyle.surface.archEdge()); paint.setStrokeWidth(previewStyle.surface.archStroke());
                    if (paint.getStrokeWidth() > 0) c.drawPath(mihrab, paint);
                    paint.setStyle(Paint.Style.FILL); c.restore();
                }
                if (h.mode == HomeLayout.COMPACT) box(c, h.x, h.panelY, h.width, Tokens.LAYOUT_HOME_BAR_HEIGHT, previewStyle.colors[3]);
                int slots = homePreviewSlots;
                float cw = Math.min(Tokens.LAYOUT_HOME_TILE_MAX_WIDTH, (h.width - (slots - 1) * 12) / Math.max(1, slots));
                for (int i = 0; i < slots; i++) box(c, h.x + i * (cw + 12), h.tableY, cw, Tokens.LAYOUT_HOME_TABLE_HEIGHT, previewStyle.colors[4]);
                for (int i = 0; i < h.count; i++) box(c, h.x + i % h.columns * (h.tileWidth + Tokens.LAYOUT_HOME_GAP), h.favouritesY + i / h.columns * (h.tileHeight + Tokens.LAYOUT_HOME_GAP), h.tileWidth, h.tileHeight, previewStyle.colors[3]);
                box(c, h.x, h.recentY, 360, Tokens.LAYOUT_HOME_RECENT_HEIGHT, previewStyle.colors[2]);
                c.restore();
            }
        };
        plan.setContentDescription(t.homeHelp());
        return plan;
    }

    private List<Row> rowsFor(int s) {
        Context c = this;
        switch (s) {
            case PRAYER: return Arrays.asList(
                new Row("prayer.location") {
                    String[] keys() { return Arrays.stream(Prefs.CITIES).map(city -> city.id).toArray(String[]::new); }
                    String label() { return t.location(); }
                    String help() { Prefs.City city = Prefs.city(c); return t.locationHelp(city.lat, city.lng); }
                    String value() { Prefs.City city = Prefs.city(c); return t.ar ? t.place(city.ar, city.countryAr) : t.place(city.en, city.countryEn); }
                    void open() {
                        // The next list opens once this chooser has closed (closeChooser runs after the pick).
                        openChooser(t.region(), t.regions(), Prefs.region(Prefs.city(c)),
                            i -> root.post(() -> openCountries(i, this::open)));
                    }
                },
                new Row("prayer.method") {
                    String[] keys() { return UiContract.INSTANCE.choices(contract.getId()); }
                    String label() { return t.method(); }
                    String help() { return t.methodAngles(Prefs.method(c)); }
                    String methodLabel(String key) {
                        return PrayerRules.CITY_DEFAULT_METHOD.equals(key) ? t.cityDefaultMethod() : t.methodName(PrayerMethod.valueOf(key));
                    }
                    String value() { return methodLabel(Prefs.methodChoice(c)); }
                    void open() {
                        String[] methods = keys();
                        String[] names = Arrays.stream(methods).map(this::methodLabel).toArray(String[]::new);
                        int sel = Arrays.asList(methods).indexOf(Prefs.methodChoice(c));
                        openChooser(t.method(), names, sel, i -> { Prefs.setMethod(c, methods[i]); showSaved(); }, null, contract.getId(), methods);
                    }
                },
                new Row("prayer.asr") {
                    String[] keys() { return new String[] {"shafi", "hanafi"}; }
                    String label() { return t.asrSchool(); }
                    String help() {
                        PrayerDay shown = day;
                        return t.preview() + t.sep() + time(shown.times[PrayerDay.ASR], 1f);
                    }
                    String[] segs() { return t.asrSchools(); }
                    int selected() { return Prefs.madhab(c) == Madhab.HANAFI ? 1 : 0; }
                    void select(int i) { Prefs.setMadhab(c, i == 1 ? Madhab.HANAFI : Madhab.SHAFI); }
                },
                new Row("prayer.zone") {
                    String[] keys() { return UiContract.INSTANCE.choices(contract.getId()); }
                    String label() { return t.timeZone(); }
                    String zoneLabel(String key) {
                        if ("system".equals(key)) return t.systemTimeZone();
                        int minutes = Integer.parseInt(key);
                        return t.d(String.format(Locale.ROOT, "UTC%s%02d:%02d", minutes < 0 ? "−" : "+", Math.abs(minutes) / 60, Math.abs(minutes) % 60));
                    }
                    String value() { return zoneLabel(Prefs.zoneChoice(c)); }
                    void open() {
                        String[] zones = keys();
                        String[] names = Arrays.stream(zones).map(this::zoneLabel).toArray(String[]::new);
                        int selected = Arrays.asList(zones).indexOf(Prefs.zoneChoice(c));
                        openChooser(label(), names, selected, i -> { prefs().edit().putString(Prefs.PRAYER_ZONE, zones[i]).apply(); showSaved(); }, null, contract.getId(), zones);
                    }
                },
                new Row("prayer.hijri") {
                    String label() { return t.hijriAdjust(); }
                    String help() { return t.hijriToday(hijri(day)); }
                    int amount() { return Prefs.hijriOffset(c); }
                    void setAmount(int n) { Prefs.setHijriOffset(c, n); }
                    String valueOf(int n) { return t.days(n); }
                },
                new Row("prayer.facing") {
                    String label() { return t.roomRow(); }
                    String help() { return t.roomHelp(); }
                    String value() { int f = facing(); return f < 0 ? t.notSet() : t.bearingLabel(f); }
                    void open() { startSafely(new Intent(c, PrayerDayActivity.class).putExtra("room", true)); }
                },
                new Row("prayer.today") {
                    String label() { return t.today(); }
                    void open() { startSafely(new Intent(c, PrayerDayActivity.class)); }
                },
                new Row("prayer.online") {
                    String label() { return t.checkOnline(); }
                    String help() { return t.onlineHelp(); }
                    void open() { startSafely(new Intent(c, OnlinePrayerActivity.class)); }
                });
            case REMINDERS: return Arrays.asList(
                new Row("reminders.enabled") {
                    String label() { return t.scheduledAlerts(); }
                    boolean on() { return Prefs.scheduledAlerts(c); }
                    void set(boolean on) { prefs().edit().putBoolean(Prefs.SCHEDULED_ALERTS, on).apply(); }
                },
                new Row("prayer.offsets") {
                    String label() { return t.prayerOffsets(); }
                    String help() { return t.prayerOffsetsHelp(); }
                    String value() {
                        int changed = 0;
                        for (int n : Prefs.prayerOffsets(c)) if (n != 0) changed++;
                        return t.offsetCount(changed);
                    }
                    void open() { openRemindersPage("offsets"); }
                },
                new Row("reminders.before") {
                    // Six choices are too many for a segmented control: a list, like the adhan voices.
                    final int[] minutes = {5, 10, 15, 20, 30, 0};
                    String[] keys() { return numberKeys(minutes); }
                    String label() { return t.remind(); }
                    String help() { return t.remindHelp(); }
                    int selected() {
                        int m = Prefs.remindMinutes(c);
                        for (int i = 0; i < minutes.length; i++) if (minutes[i] == m) return i;
                        return 2;
                    }
                    String value() { return digits(t.remindChoices())[selected()]; }
                    void open() {
                        openChooser(t.remind(), digits(t.remindChoices()), selected(),
                            i -> { Prefs.setRemindMinutes(c, minutes[i]); showSaved(); }, null, contract.getId(), keys());
                    }
                },
                new Row("reminders.large-card") {
                    String label() { return t.largeReminderCard(); }
                    boolean on() { return prefs().getBoolean("large_reminder_card", false); }
                    void set(boolean on) { prefs().edit().putBoolean("large_reminder_card", on).apply(); }
                },
                new Row("reminders.spoken") {
                    String label() { return t.remindVoiceRow(); }
                    String help() { return t.remindVoiceHelp(); }
                    boolean on() { return Prefs.remindVoice(c); }
                    void set(boolean on) { Prefs.setRemindVoice(c, on); }
                },
                new Row("reminders.adhan") {
                    String label() { return t.adhanRow(); }
                    String help() { return t.adhanHelp(); }
                    boolean on() { return Prefs.adhan(c); }
                    void set(boolean on) { Prefs.setAdhan(c, on); }
                },
                new Row("reminders.pause-media") {
                    String label() { return t.pauseMediaForAdhan(); }
                    boolean on() { return Prefs.pauseMediaForAdhan(c); }
                    void set(boolean on) { prefs().edit().putBoolean(Prefs.ADHAN_PAUSE_MEDIA, on).apply(); }
                },
                new Row("reminders.announce") {
                    String label() { return t.announceRow(); }
                    String help() { return t.announceHelp(); }
                    boolean on() { return Prefs.announce(c); }
                    void set(boolean on) { Prefs.setAnnounce(c, on); }
                },
                voiceRow("reminders.voice", false),
                voiceRow("reminders.fajr-voice", true),
                new Row("reminders.volume") {
                    String label() { return t.appVolume(); }
                    int amount() { return Prefs.adhanVolume(c); }
                    String valueOf(int n) { return t.d(n + "%"); }
                    void setAmount(int n) { prefs().edit().putInt(Prefs.ADHAN_VOLUME, n).apply(); }
                },
                new Row("reminders.screen") {
                    String label() { return t.adhanScreen(); }
                    void open() { openRemindersPage("adhan-screen"); }
                },
                new Row("reminders.per-prayer") {
                    String label() { return t.perPrayerAdhan(); }
                    void open() { startSafely(new Intent(c, PrayerDayActivity.class)); }
                },
                new Row("tests.open") {
                    String label() { return t.testPrayerAlerts(); }
                    void open() { openRemindersPage("tests"); }
                });
            case RADIO: return Arrays.asList(
                new Row("radio.station") {
                    String[] keys() { return Arrays.stream(Radio.STATIONS).map(station -> station.id).toArray(String[]::new); }
                    String label() { return t.stationRow(); }
                    String help() { return t.stationGroups()[Radio.station(c).reciter ? 1 : 0]; }
                    String value() { return t.stationChoice(Radio.station(c)); }
                    void open() {
                        int sel = Radio.station(c).reciter ? 1 : 0;
                        // The station list opens once this chooser has closed (closeChooser runs after the pick).
                        openChooser(t.stationRow(), t.stationGroups(), sel, i -> root.post(() -> openStations(i == 1, this::open)));
                    }
                },
                new Row("radio.playback") {
                    String label() { return t.sectionRadio(); }
                    boolean on() { return Radio.on(); }
                    void set(boolean active) { if (active) Radio.start(c); else Radio.stop(); }
                },
                new Row("radio.resume") {
                    String label() { return t.afterAdhanRow(); }
                    String help() { return t.afterAdhanHelp(); }
                    boolean on() { return Prefs.radioResume(c); }
                    void set(boolean on) { Prefs.setRadioResume(c, on); }
                },
                new Row("radio.screen-off") {
                    final int[] minutes = {0, 15, -1};
                    String[] keys() { return numberKeys(minutes); }
                    String label() { return t.radioDarkRow(); }
                    String help() { return t.radioDarkHelp(); }
                    String[] segs() { return digits(t.radioDarkChoices()); }
                    int selected() {
                        int m = Prefs.radioScreenOff(c);
                        for (int i = 0; i < minutes.length; i++) if (minutes[i] == m) return i;
                        return 0;
                    }
                    void select(int i) { Prefs.setRadioScreenOff(c, minutes[i]); }
                });
            case DISPLAY: return Arrays.asList(
                new Row("display.language") {
                    final String[] values = {"system", "ar", "en"};
                    String[] keys() { return values.clone(); }
                    String label() { return t.language(); }
                    String help() { return t.languageHelp(); }
                    String[] segs() { return t.languages(); }
                    int selected() { return Math.max(0, Arrays.asList(values).indexOf(prefs().getString("locale", "system"))); }
                    void select(int i) { prefs().edit().putString("locale", values[i]).apply(); relaunch(); }
                },
                new Row("display.digits") {
                    String[] keys() { return UiContract.INSTANCE.choices(contract.getId()); }
                    String label() { return t.digits(); }
                    String[] segs() { return new String[] {t.automatic(), "0123", "٠١٢٣"}; }
                    int selected() { return Arrays.asList(keys()).indexOf(Prefs.digits(c)); }
                    void select(int i) { prefs().edit().putString("digits", keys()[i]).apply(); relaunch(); }
                },
                new Row("display.clock") {
                    final String[] values = {"system", "12", "24"};
                    String[] keys() { return values.clone(); }
                    String label() { return t.clockRow(); }
                    String help() { return t.clockHelp(); }
                    String[] segs() { return digits(t.clocks()); }
                    int selected() { return Math.max(0, Arrays.asList(values).indexOf(Prefs.clock(c))); }
                    void select(int i) { prefs().edit().putString("clock", values[i]).apply(); readClockFormat(); }
                },
                new Row("display.size") {
                    String label() { return t.uiSize(); }
                    String help() { return t.uiSizeHelp(); }
                    int amount() { return Prefs.uiScale(c); }
                    String valueOf(int n) { return t.d(n + "%"); }
                    void setAmount(int n) { Prefs.setUiScale(c, n); relaunch(); }
                },
                new Row("display.hide-system-apps") {
                    String label() { return t.hideSystemApps(); }
                    String help() { return t.hideSystemAppsHelp(); }
                    boolean on() { return prefs().getBoolean("hide_system_apps", false); }
                    void set(boolean on) { prefs().edit().putBoolean("hide_system_apps", on).apply(); }
                },
                new Row("display.quick-labels") {
                    String label() { return t.quickLabels(); }
                    boolean on() { return Prefs.quickLabels(c); }
                    void set(boolean on) { prefs().edit().putBoolean("quick_labels", on).apply(); }
                },
                new Row("display.bar-mode") {
                    final String[] modes = {"hidden", "tab", "off"};
                    String[] keys() { return modes.clone(); }
                    String label() { return t.prayerDock(); }
                    int selected() { return Math.max(0, Arrays.asList(modes).indexOf(prefs().getString("dock_mode", "hidden"))); }
                    String value() { return t.dockModes()[selected()]; }
                    void open() { openChooser(label(), t.dockModes(), selected(), i -> { prefs().edit().putString("dock_mode", modes[i]).apply(); showSaved(); }, null, contract.getId(), keys()); }
                },
                new Row("display.bar-position") {
                    String[] keys() { return new String[] {"top", "bottom"}; }
                    String label() { return t.dockPosition(); }
                    String[] segs() { return t.dockPositions(); }
                    int selected() { return "top".equals(prefs().getString("dock_position", "bottom")) ? 0 : 1; }
                    void select(int i) { prefs().edit().putString("dock_position", i == 0 ? "top" : "bottom").apply(); }
                },
                new Row("display.bar-timeout") {
                    String[] keys() { return UiContract.INSTANCE.choices(contract.getId()); }
                    String label() { return t.dockAutoHide(); }
                    String[] segs() { return digits(t.dockAutoHideChoices()); }
                    int selected() { return Arrays.asList(keys()).indexOf(String.valueOf(Prefs.dockTimeout(c))); }
                    void select(int i) { prefs().edit().putString(Prefs.DOCK_TIMEOUT, keys()[i]).apply(); }
                },
                new Row("display.open-bar") {
                    String label() { return t.openDock(); }
                    void open() { if (!RemoteKeys.toggleDock()) SystemScreens.open(c, Settings.ACTION_ACCESSIBILITY_SETTINGS); }
                },
                new Row("display.open-clock") {
                    String label() { return t.clockScreen(); }
                    void open() { startSafely(new Intent(c, ClockActivity.class)); }
                });
            case APPEARANCE: {
                List<Row> appearance = new ArrayList<>();
                appearance.add(new Row("appearance.mode") {
                    String[] keys() { return new String[] {"dark", "light"}; }
                    String label() { return t.lookRow(); }
                    String[] segs() { return Arrays.copyOf(t.lookModes(), keys().length); }
                    int selected() { return Appearance.light(c) ? 1 : 0; }
                    void select(int i) {
                        prefs().edit().putString(Appearance.MODE, keys()[i]).apply();
                        if (appearanceDirty) Appearance.tryOn(look());
                        relaunch();
                    }
                });
                appearance.add(new Row("appearance.presets") {
                    String label() { return t.appearancePresets(); }
                    String[] keys() { return PRESETS.clone(); }
                    String[] segs() { return Arrays.copyOf(t.themeNames(), PRESETS.length); }
                    int selected() { return presetChoice; }
                    boolean hasSelection() { return matchesPreset(presetChoice); }
                    void select(int i) {
                        selectAppearance(appearanceDraft().pickPreset(PRESETS[i], "theme"));
                    }
                });
                appearance.add(new Row("appearance.advanced") {
                    String label() { return t.customizeAppearance(); }
                    String value() { return appearanceAdvanced ? "−" : "+"; }
                    void open() {
                        appearanceAdvanced = !appearanceAdvanced;
                        rebuildRows(contract.getId());
                    }
                });
                appearance.addAll(Arrays.asList(
                new Row("appearance.theme") {
                    String[] keys() { return Appearance.PRESETS.clone(); }
                    String label() { return t.themeRow(); }
                    String[] segs() { return t.themeNames(); }
                    int selected() { return themeChoice; }
                    void select(int i) {
                        if ("custom".equals(Appearance.PRESETS[i])) startPalette();
                        selectAppearance(appearanceDraft().pickTheme(Appearance.PRESETS[i], previewStyle.mode));
                    }
                },
                new Row("appearance.background") {
                    String[] keys() { return BACKGROUNDS.clone(); }
                    String label() { return t.backgroundRow(); }
                    String[] segs() {
                        String[] original = java.util.stream.Stream.concat(java.util.stream.Stream.of("theme"), Arrays.stream(ThemeCatalog.BACKGROUNDS)).toArray(String[]::new);
                        return Arrays.stream(BACKGROUNDS).map(id -> t.backgroundNames()[Arrays.asList(original).indexOf(id)]).toArray(String[]::new);
                    }
                    int selected() { return backgroundChoice; }
                    void select(int i) { selectAppearance(appearanceDraft().pickBackground(BACKGROUNDS[i])); }
                }));
                appearance.add(new Row("appearance.palette") {
                    String label() { return t.paletteOwn(); }
                    String value() { return paletteOpen ? "−" : "+"; }
                    void open() {
                        paletteOpen = !paletteOpen;
                        if (paletteOpen && !custom()) {
                            startPalette();
                            selectAppearance(appearanceDraft().pickTheme("custom", previewStyle.mode));
                            stage();
                        }
                        rebuildRows(contract.getId());
                    }
                });
                appearance.add(new Row("appearance.cancel") {
                    String label() { return t.cancel(); }
                    void open() {
                        dropDraft();
                        relaunch();
                    }
                });
                appearance.add(new Row("appearance.apply") {
                    String label() { return t.applyAppearance(); }
                    void open() {
                        if (!appearanceDirty) return;
                        android.content.SharedPreferences.Editor save = prefs().edit()
                            .putString("theme", Appearance.PRESETS[themeChoice])
                            .putString("background", BACKGROUNDS[backgroundChoice])
                            .putString("appearance_preset", PRESETS[presetChoice]);
                        if (custom()) save.putString("theme_json", customTheme);
                        save.apply();
                        dropDraft();
                        relaunch();
                        showSaved();
                    }
                });
                List<Row> editor = new ArrayList<>(List.of(appearance.get(0)));
                for (String id : UiContract.INSTANCE.appearanceRows(appearanceAdvanced)) {
                    editor.add(appearance.stream().filter(row -> row.contract.getId().equals(id)).findFirst().orElseThrow(
                        () -> new IllegalArgumentException("Missing appearance row: " + id)));
                    if (id.equals("appearance.palette") && paletteOpen) editor.addAll(paletteRows());
                }
                appearance = editor;
                appearance.addAll(homeRows());
                appearance.addAll(Arrays.asList(
                new Row("appearance.mihrab-opacity") {
                    String label() { return t.mihrabOpacity(); }
                    String help() { return t.d(t.mihrabOpacityHelp()); }
                    int amount() { return mihrabOpacityChoice; }
                    String valueOf(int n) { return t.d(n + "%"); }
                    void setAmount(int n) { mihrabOpacityChoice = n; prefs().edit().putInt("mihrab_opacity", n).apply(); }
                },
                new Row("appearance.lighting") {
                    String label() { return t.lightingRow(); }
                    int amount() { return previewStyle.lighting; }
                    String valueOf(int n) { return t.d(n + "%"); }
                    void setAmount(int n) { lightChoice = n; prefs().edit().putInt("lighting", n).apply(); }
                },
                new Row("appearance.cycle") {
                    String[] keys() { return numberKeys(AppearanceCycle.MINUTES); }
                    String label() { return t.appearanceCycle(); }
                    String help() { return t.appearanceCycleHelp(); }
                    String[] segs() { return t.appearanceCycleChoices(); }
                    int selected() { return cycleChoice; }
                    void select(int i) {
                        cycleChoice = i;
                        int interval = AppearanceCycle.MINUTES[i];
                        android.content.SharedPreferences.Editor save = prefs().edit();
                        if (interval == 0) save.remove("appearance_cycle").remove("appearance_cycle_at");
                        else save.putInt("appearance_cycle", interval).putLong("appearance_cycle_at", AppearanceCycle.next(System.currentTimeMillis(), interval));
                        save.apply();
                    }
                },
                new Row("appearance.focus-lighting") {
                    String label() { return t.focusLighting(); }
                    String help() { return t.focusLightingHelp(); }
                    boolean on() { return focusChoice; }
                    void set(boolean on) { focusChoice = on; prefs().edit().putBoolean("focus_lighting", on).apply(); }
                },
                new Row("appearance.sky-motion") {
                    String label() { return t.skyMotion(); }
                    boolean on() { return prefs().getBoolean("sky_motion", true); }
                    void set(boolean on) { prefs().edit().putBoolean("sky_motion", on).apply(); }
                },
                new Row("appearance.counterclockwise") {
                    String label() { return t.counterclockwise(); }
                    boolean on() { return Prefs.counterclockwise(SettingsActivity.this); }
                    void set(boolean on) { prefs().edit().putBoolean("counterclockwise", on).apply(); }
                },
                new Row("appearance.prayer-glow") {
                    String label() { return t.prayerGlow(); }
                    boolean on() { return prefs().getBoolean("prayer_glow", true); }
                    void set(boolean on) { prefs().edit().putBoolean("prayer_glow", on).apply(); }
                },
                new Row("appearance.reduce-motion") {
                    String label() { return t.reduceMotion(); }
                    boolean on() { return motionChoice; }
                    void set(boolean on) { motionChoice = on; prefs().edit().putBoolean("reduce_motion", on).apply(); }
                },
                new Row("appearance.reset") {
                    String label() { return t.homeReset(); }
                    void open() {
                        Arrays.fill(homeChoices, 0);
                        prefs().edit().putInt("home_countdown", 0).putInt("home_side", 0)
                            .putInt("home_bar", 0).putInt("home_prayers", 0).putString("home_layout", "two_rows").apply();
                        refresh();
                        showSaved();
                    }
                },
                new Row("appearance.home") {
                    String label() { return t.home(); }
                    void open() {
                        if (InputSources.launch(c, new Intent(c, MainActivity.class))) finish();
                    }
                }));
                return appearance;
            }
            case NETWORK: return Arrays.asList(
                new Row("network.settings") {
                    String label() { return t.networkRow(); }
                    String help() { return t.networkHelp(); }
                    String value() { String s = ssid(); return s == null ? "" : s; }
                    void open() { SystemScreens.open(SettingsActivity.this, Settings.ACTION_WIFI_SETTINGS); }
                });
            default: return Arrays.asList(
                new Row("device.companion") {
                    String label() { return t.companionPhones(); }
                    void open() { startSafely(new Intent(c, PairingActivity.class)); }
                },
                new Row("device.settings") {
                    String label() { return t.deviceRow(); }
                    String help() { return t.deviceHelp(); }
                    void open() { SystemScreens.open(SettingsActivity.this, Settings.ACTION_SETTINGS); }
                },
                new Row("device.home") {
                    String label() { return t.homeSettings(); }
                    void open() { SystemScreens.home(SettingsActivity.this); }
                },
                new Row("device.inputs") {
                    String label() { return t.inputsTitle(); }
                    void open() { startSafely(new Intent(c, InputsActivity.class)); }
                },
                new Row("device.apps") {
                    String label() { return t.tvApps(); }
                    void open() { startSafely(new Intent(c, AllAppsActivity.class)); }
                },
                new Row("device.screensaver") {
                    String label() { return t.screensaver(); }
                    void open() { SystemScreens.dreams(SettingsActivity.this); }
                },
                new Row("device.remote") {
                    String label() { return t.remoteButtons(); }
                    void open() { startSafely(new Intent(c, RemoteButtonsActivity.class)); }
                },
                new Row("device.health") {
                    String label() { return t.serviceHealth(); }
                    String help() { return t.serviceHelp(); }
                    String value() { return !RemoteKeys.isRunning() ? t.serviceStopped() : t.serviceRunning(); }
                    void open() { SystemScreens.open(SettingsActivity.this, Settings.ACTION_ACCESSIBILITY_SETTINGS); }
                },
                new Row("device.repair") {
                    String label() { return t.repairService(); }
                    String help() { return t.repairHelp(); }
                    boolean on() { return prefs().getBoolean("repair_service", false); }
                    void set(boolean on) { prefs().edit().putBoolean("repair_service", on).apply(); }
                },
                new Row("device.about") {
                    String label() { return t.aboutMiqat(); }
                    void open() { startSafely(new Intent(c, AboutActivity.class)); }
                });
        }
    }

    /** The adhan recording for every prayer but Fajr, or for Fajr: a list that plays each voice as focus reaches it. */
    private Row voiceRow(String id, boolean fajr) {
        return new Row(id) {
            String[] keys() { return Arrays.stream(Adhans.VOICES).map(voice -> voice[0]).toArray(String[]::new); }
            String label() { return fajr ? t.fajrVoiceRow() : t.voiceRow(); }
            String help() { return fajr ? t.fajrVoiceHelp() : t.voiceHelp(); }
            String value() {
                return CustomAdhan.active(SettingsActivity.this, fajr)
                    ? (t.ar ? "تسجيل خاص" : "Custom recording")
                    : Adhans.name(t, Prefs.voice(SettingsActivity.this, fajr));
            }
            void open() {
                String[] names = new String[Adhans.VOICES.length];
                for (int i = 0; i < names.length; i++) names[i] = Adhans.name(t, Adhans.VOICES[i][0]);
                openChooser(label(), names, Adhans.index(Prefs.voice(SettingsActivity.this, fajr)),
                    i -> {
                        try {
                            CustomAdhan.clear(SettingsActivity.this, fajr);
                            Prefs.setVoice(SettingsActivity.this, fajr, Adhans.VOICES[i][0]);
                            showSaved();
                        } catch (java.io.IOException failed) {
                            Log.e("MiqatSettings", "Fajr recording could not be changed", failed);
                            android.widget.Toast.makeText(SettingsActivity.this,
                                t.ar ? "تعذّر تغيير التسجيل" : "Couldn’t change the recording",
                                android.widget.Toast.LENGTH_SHORT).show();
                        }
                    },
                    i -> preview(Adhans.VOICES[i][0]), contract.getId(), keys());
            }
        };
    }

    private void preview(String id) {
        Adhans.stop(previewPlayer);
        previewPlayer = Adhans.play(this, id);
    }

    private void stopPreview() {
        Adhans.stop(previewPlayer);
        previewPlayer = null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        Radio.listen(onRadio);
        updateRadioPlayback();
        // Re-read immediate settings after another screen or a paired phone changes them.
        if (section == APPEARANCE && !appearanceDirty) {
            showSection();
            if (onNav) focusNav(); else focusRow(Math.min(rowIndex, rows.size() - 1));
        }
    }

    @Override
    protected void onPause() {
        Radio.unlisten(onRadio);
        stopPreview();
        Announce.cancelPreview(this);
        // The next screen shows the saved look; coming back rebuilds this one in it.
        dropDraft();
        super.onPause();
    }

    private void updateRadioPlayback() {
        if (section != RADIO) return;
        for (Row row : rows) {
            if (row.contract.getId().equals("radio.playback")) render(row, row.tile.isFocused());
        }
    }

    private String[] digits(String[] s) {
        String[] out = new String[s.length];
        for (int i = 0; i < s.length; i++) out[i] = t.d(s[i]);
        return out;
    }

    private boolean matchesPreset(int index) {
        String background = BACKGROUNDS[backgroundChoice];
        return themeChoice == index && index < PRESETS.length && ("theme".equals(background)
            || index == 0 && ThemeCatalog.DEFAULT_BACKGROUND.equals(background));
    }

    private AppearanceDraft appearanceDraft() {
        return new AppearanceDraft(PRESETS[presetChoice], Appearance.PRESETS[themeChoice], BACKGROUNDS[backgroundChoice]);
    }

    private boolean custom() { return "custom".equals(Appearance.PRESETS[themeChoice]); }

    private Appearance.Look look() {
        return new Appearance.Look(Appearance.PRESETS[themeChoice], BACKGROUNDS[backgroundChoice], customTheme, Appearance.light(this));
    }

    /** Colours the whole page from the choice. Waits a moment so that a held key can run along the cards. */
    private void stage() {
        appearanceDirty = true;
        Appearance.tryOn(look());
        root.removeCallbacks(recolour);
        root.postDelayed(recolour, 180);
    }

    private void dropDraft() {
        root.removeCallbacks(recolour);
        if (inBar()) rowIndex = beforeBar;
        appearanceDirty = false;
        paletteOpen = false;
        Appearance.tryOn(null);
    }

    /** Custom colours start from the theme on screen. */
    private void startPalette() {
        if (customTheme.isEmpty()) customTheme = PaletteEditor.from(this, look());
    }

    private Map<String, String> paletteColors() {
        try {
            return Appearance.colors(this, look());
        } catch (java.io.IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    private void setPalette(Map<String, String> colors) {
        customTheme = PaletteEditor.recolour(customTheme, colors);
        selectAppearance(appearanceDraft().pickTheme("custom", previewStyle.mode));
    }

    private List<Row> paletteRows() {
        List<Row> result = new ArrayList<>();
        for (PaletteEditor.Part part : PaletteEditor.Part.values()) {
            boolean accent = part == PaletteEditor.Part.ACCENT;
            String title = accent ? t.paletteAccent() : t.palettePage();
            result.add(new Row("palette." + (accent ? "accent" : "page"), SWATCHES) {
                String label() { return title; }
                String[] segs() { return accent ? t.accentNames() : t.pageNames(); }
                int selected() { return part.selected(paletteColors()); }
                void select(int i) { setPalette(part.pick(paletteColors(), i)); }
            });
            result.add(new Row("palette." + (accent ? "accent" : "page") + "-hue", HUE) {
                String label() { return title; }
                int amount() { return part.hue(paletteColors()); }
                void setAmount(int n) { setPalette(part.atHue(paletteColors(), n)); }
            });
        }
        return result;
    }

    private void rebuildRows(String focus) {
        buildRows();
        refresh();
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).contract.getId().equals(focus)) focusRow(i);
    }

    /** Cancel and Apply sit beside the preview, outside the list. */
    private static boolean pinned(Row row) {
        String id = row.contract.getId();
        return id.equals("appearance.cancel") || id.equals("appearance.apply");
    }

    private boolean inBar() { return rowIndex < rows.size() && pinned(rows.get(rowIndex)); }

    private void focusApply() {
        beforeBar = rowIndex;
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).contract.getId().equals("appearance.apply")) focusRow(i);
    }

    private void selectAppearance(AppearanceDraft draft) {
        presetChoice = Arrays.asList(PRESETS).indexOf(draft.getPreset());
        themeChoice = Arrays.asList(Appearance.PRESETS).indexOf(draft.getTheme());
        backgroundChoice = Arrays.asList(BACKGROUNDS).indexOf(draft.getBackground());
    }

    /** Language or digits changed: every string on the screen changes, so rebuild it where it was. */
    private void relaunch() {
        int scroll = rowScroll == null ? 0 : rowScroll.getScrollY();
        loadSettings(null);
        build();
        if (rowScroll != null) rowScroll.scrollTo(0, scroll);
    }

    // ---------------------------------------------------------------- rows

    private void addPinned(Row r) {
        FocusTile tile = r.tile = new FocusTile(this, 36).setFocusScale(1f);
        tile.setTag(r);
        boolean apply = r.contract.getId().equals("appearance.apply");
        tile.setRest(apply ? Palette.LAPIS_700 : 0, apply ? Palette.GOLD_400 : Palette.LINE_SOFT, 2);
        r.label = text(ui500, Tokens.FONT_SIZE_LABEL, Palette.PLASTER_100);
        r.label.setText(r.label());
        r.label.setGravity(Gravity.CENTER);
        r.label.setSingleLine(true);
        r.label.setPadding(Ui.ipx(30), 0, Ui.ipx(30), 0);
        tile.addView(r.label, new FrameLayout.LayoutParams(-2, -1));
        tile.setLook(focused -> r.label.setTextColor(focused ? Palette.LAPIS_900 : Palette.PLASTER_100));
        tile.setOnClickListener(v -> r.open());
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, Ui.ipx(64 + 2 * FocusTile.REACH));
        appearanceBar.addView(tile, size);
    }

    private void addRow(Row r, int i) {
        if (pinned(r)) {
            addPinned(r);
            return;
        }
        if (r.contract.getKind().equals("choice")) {
            String[] keys = r.keys();
            String editor = UiContract.INSTANCE.choiceEditor(r.contract.getId());
            if (!(editor.equals("segments") && r.kind == SEG || editor.equals("carousel") && r.kind == CAROUSEL
                    || editor.equals("list") && r.kind == VALUE)) {
                throw new IllegalArgumentException("Wrong UI choice editor: " + r.contract.getId());
            }
            UiContract.INSTANCE.validateChoices(r.contract.getId(), keys);
            if ((r.kind == SEG || r.kind == CAROUSEL) && keys.length != r.segs().length
                    && !(keys.length == 0 && r.segs().length == 1)) {
                throw new IllegalArgumentException("Wrong UI choice count: " + r.contract.getId());
            }
        }
        if (r.kind == STEP && (r.lowest() != UiContract.INSTANCE.minimum(r.contract.getId())
                || r.highest() != UiContract.INSTANCE.maximum(r.contract.getId())
                || r.step() != UiContract.INSTANCE.numberStep(r.contract.getId())
                || !UiContract.INSTANCE.numberEditor(r.contract.getId()).equals("inline"))) {
            throw new IllegalArgumentException("Wrong UI number bounds: " + r.contract.getId());
        }
        // One continuous list. Only the remote target gets a surface and a keyline.
        r.tile = new FocusTile(this, 22) {
            final Paint divider = new Paint();
            @Override protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                if (!isFocused() && i + 1 < rows.size() && r.kind != CAROUSEL && r.kind != SWATCHES) {
                    divider.setColor(Palette.LINE_SOFT);
                    divider.setStrokeWidth(Math.max(1, Ui.px(1)));
                    canvas.drawLine(Ui.px(38), getHeight() - 1, getWidth() - Ui.px(38), getHeight() - 1, divider);
                }
            }
        };
        r.tile.setTag(r);
        r.tile.setFocusScale(1f);
        r.tile.setFocusDecoration(false);
        r.tile.setRest(0, 0, 0);
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        boolean inlineChoice = !largeUi && r.kind == SEG && r.segs().length <= 3
                && !r.contract.getId().equals("appearance.position");
        boolean trailingAction = r.kind == VALUE && r.value().isEmpty();
        boolean stacked = (largeUi && r.kind != TOGGLE && !trailingAction)
                || (r.kind == SEG && !inlineChoice) || r.kind == CAROUSEL
                || r.kind == SWATCHES || r.kind == HUE;
        boolean flexible = stacked || largeUi || inlineChoice;
        if (stacked) line.setOrientation(LinearLayout.VERTICAL);
        line.setPadding(Ui.ipx(28), flexible ? Ui.ipx(12) : 0, Ui.ipx(28), flexible ? Ui.ipx(12) : 0);
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        r.label = text(ui500, Tokens.FONT_SIZE_BODY, Palette.PLASTER_100);
        r.help = text(r.prayer() >= 0 ? ui500 : ui400, r.prayer() >= 0 ? Tokens.FONT_SIZE_BODY_L : Tokens.FONT_SIZE_CAPTION, Palette.PLASTER_100);
        r.help.setSingleLine(!largeUi);
        if (r.prayer() >= 0) r.help.setTextDirection(View.TEXT_DIRECTION_LTR);
        words.addView(r.label);
        if (r.prayer() < 0 || largeUi) words.addView(r.help);
        lineHeight(r.label, 1.25f);
        if (r.prayer() < 0) lineHeight(r.help, 1.35f);
        else r.help.setIncludeFontPadding(false);
        line.addView(words, stacked ? new LinearLayout.LayoutParams(-1, -2) : new LinearLayout.LayoutParams(0, -2, 1));
        r.control = new LinearLayout(this);
        r.control.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(stacked ? -1 : -2, -2);
        if (inlineChoice) clp.width = Ui.ipx(contentWidth * .59f);
        if (r.kind == HUE) words.setVisibility(View.GONE);
        else if (stacked) clp.topMargin = Ui.ipx(12); else clp.setMarginStart(Ui.ipx(24));
        line.addView(r.control, clp);
        r.tile.addView(line, new FrameLayout.LayoutParams(-1, flexible ? -2 : -1));
        if (flexible) r.tile.setMinimumHeight(Ui.ipx(ROW_H + 2 * FocusTile.REACH));
        if (r.prayer() >= 0 && !largeUi) {
            r.help.setGravity(Gravity.CENTER);
            r.tile.addView(r.help, new FrameLayout.LayoutParams(Ui.ipx(Tokens.LAYOUT_SETTINGS_OFFSET_TIME_WIDTH), -2, Gravity.CENTER));
        }
        r.tile.setLook(f -> render(r, f));
        r.tile.setOnClickListener(v -> {
            focusRow(rows.indexOf(r));
            if (r.kind == TOGGLE) toggle(r);
            else if (r.kind == VALUE) r.open();
        });
        if (rowScroll != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, flexible ? -2 : Ui.ipx(ROW_H + 2 * FocusTile.REACH));
            if (i > 0) lp.topMargin = Ui.ipx(ROW_GAP - 2 * FocusTile.REACH);
            rowList.addView(r.tile, lp);
        } else placeTile(r.tile, Tokens.LAYOUT_SETTINGS_CONTENT_START, ROWS_TOP + i * (ROW_H + ROW_GAP), Tokens.LAYOUT_SETTINGS_ROW_WIDTH, ROW_H);
    }

    /** Refresh rows and the live preview from the current settings. */
    private void refresh() {
        if (appearancePreview != null) updateAppearancePreview();
        if (appearancePreview != null) {
            homePreviewLayout = new HomeLayout(homeChoices[0], homeChoices[1], homeChoices[2], homeChoices[3], Apps.slots(this).size(), homeChoices[4] == 1, rtl, Prefs.quickLabels(this), Ui.safeInline(this), Ui.mihrabWidth(this));
            homePreviewSlots = HomeLayout.prayers(homePreviewLayout.table, -1, 0).length;
            appearancePreview.getChildAt(0).invalidate();
        }
        if (day == null || appearancePreview == null) day = new PrayerDay(this, new Date());
        for (Row r : rows) {
            if (r.contract.getId().equals("appearance.position")) {
                r.tile.setVisibility(homeChoices[0] == HomeLayout.HIDDEN ? View.GONE : View.VISIBLE);
            } else if (r.contract.getId().equals("appearance.mihrab-opacity")) {
                boolean dial = "miqat_signature".equals(previewStyle.mode) && Ui.factor(this) <= 1.1f;
                r.tile.setVisibility(homeChoices[0] == HomeLayout.MIHRAB && !dial ? View.VISIBLE : View.GONE);
            }
            render(r, r.tile.isFocused());
        }
    }

    private void render(Row r, boolean focused) {
        if (day == null || pinned(r)) return;
        boolean highlight = focused && r.kind != CAROUSEL;
        r.tile.setRest(highlight ? Palette.LAPIS_800 : 0, Palette.GOLD_400, highlight ? Tokens.FOCUS_RING_WIDTH : 0);
        int ink = Palette.PLASTER_100;
        if (r.prayer() >= 0) PrayerIcon.set(r.label, r.prayer(), r.label());
        else r.label.setText(r.label());
        r.label.setTextColor(ink);
        String help = r.help();
        r.help.setText(help);
        r.help.setVisibility(help.isEmpty() ? View.GONE : View.VISIBLE);
        r.help.setTextColor(Palette.MIST_400);
        r.help.setAlpha(r.prayer() >= 0 ? 1f : 0.75f);
        if (r.kind == CAROUSEL) {
            int artworkTheme = r.contract.getId().equals("appearance.background") ? themeChoice : -1;
            String key = r.selected() + ":" + artworkTheme + ":" + r.hasSelection() + ":" + (custom() ? customTheme : "");
            if (key.equals(r.artworkKey)) {
                styleCarouselCard(r.carouselSelection, r.hasSelection(), focused);
                return;
            }
            r.artworkKey = key;
        }
        r.control.removeAllViews();
        if (r.kind == STEP) {
            r.control.setBackground(round(Palette.LAPIS_950, 40));
            int pad = Ui.ipx(7);
            r.control.setPadding(pad, pad, pad, pad);
        }
        switch (r.kind) {
            case CAROUSEL: {
                String[] names = r.segs();
                int selected = r.selected();
                int start = AppearanceCarousel.INSTANCE.start(selected, names.length);
                int end = Math.min(names.length, start + 3);
                boolean presetPicker = r.contract.getId().equals("appearance.presets");
                boolean themePicker = r.contract.getId().equals("appearance.theme");
                for (int i = start; i < end; i++) {
                    LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -2, 1);
                    if (i > start) size.setMarginStart(Ui.ipx(12));
                    final int choice = i;
                    LinearLayout card = new LinearLayout(this);
                    card.setOrientation(LinearLayout.VERTICAL);
                    card.setPadding(Ui.ipx(8), Ui.ipx(8), Ui.ipx(8), Ui.ipx(8));
                    GradientDrawable fill = round(Palette.LAPIS_800, Tokens.RADIUS_ROW);
                    boolean checked = i == selected && r.hasSelection();
                    if (i == selected) {
                        r.carouselSelection = fill;
                        styleCarouselCard(fill, checked, focused);
                    }
                    card.setBackground(fill);
                    String theme = Appearance.PRESETS[themePicker || presetPicker ? i : themeChoice];
                    String background = themePicker ? "solid" : presetPicker ? "theme" : BACKGROUNDS[i];
                    Appearance.Style candidate = Appearance.style(this, new Appearance.Look(theme, background, customTheme.isEmpty() ? PaletteEditor.EMPTY : customTheme, Appearance.light(this)), -1);
                    LinearLayout.LayoutParams previewSize = new LinearLayout.LayoutParams(-1, Ui.ipx(presetPicker ? 132 : 92));
                    if (themePicker) {
                        LinearLayout colours = new LinearLayout(this);
                        for (int colour : APPEARANCE_SWATCHES) {
                            View swatch = new View(this);
                            swatch.setBackgroundColor(candidate.colors[colour]);
                            colours.addView(swatch, new LinearLayout.LayoutParams(0, -1, 1));
                        }
                        card.addView(colours, previewSize);
                    } else {
                        android.widget.ImageView art = new android.widget.ImageView(this);
                        art.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                        art.setImageDrawable(Appearance.preview(this, candidate));
                        card.addView(art, previewSize);
                    }
                    TextView label = text(ui400, Tokens.FONT_SIZE_CAPTION, checked ? Palette.GOLD_400 : Palette.PLASTER_100);
                    label.setText(checked ? "✓ " + names[i] : names[i]);
                    label.setGravity(Gravity.CENTER);
                    label.setMaxLines(2);
                    label.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    card.addView(label, new LinearLayout.LayoutParams(-1, Ui.ipx(56)));
                    card.setContentDescription(names[i]);
                    card.setSelected(checked);
                    card.setFocusable(false);
                    card.setOnClickListener(v -> adjust(r, choice - r.selected()));
                    r.control.addView(card, size);
                }
                break;
            }
            case SWATCHES:
                r.control.addView(PaletteEditor.swatches(this, partOf(r), look(), paletteColors(), r.segs(),
                    i -> adjust(r, i - r.selected())), new LinearLayout.LayoutParams(-1, Ui.ipx(60)));
                break;
            case HUE:
                r.control.addView(PaletteEditor.spectrum(this, partOf(r), look(), paletteColors()),
                    new LinearLayout.LayoutParams(-1, Ui.ipx(44)));
                r.tile.setContentDescription(r.label());
                break;
            case VALUE: {
                TextView v = text(ui500, 24, Palette.GOLD_200);
                v.setText(r.value());
                v.setSingleLine(true);
                r.control.addView(v);
                if (r.contract.getComponent().equals("disclosure")) break;
                Chevron ch = new Chevron(this, Palette.GOLD_400);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.ipx(22), Ui.ipx(22));
                lp.setMarginStart(Ui.ipx(12));
                r.control.addView(ch, lp);
                break;
            }
            case SEG: {
                LinearLayout track = new LinearLayout(this);
                int pad = Ui.ipx(6);
                track.setPadding(pad, pad, pad, pad);
                track.setBackground(round(Palette.LAPIS_950, 40));
                String[] segs = r.segs();
                for (int i = 0; i < segs.length; i++) {
                    boolean chosen = i == (r.selected());
                    int segmentInk = chosen ? Palette.LAPIS_950 : Palette.MIST_400;
                    TextView s = text(chosen ? ui600 : ui400, Tokens.FONT_SIZE_LABEL, segmentInk);
                    s.setText(segs[i]);
                    s.setGravity(Gravity.CENTER);
                    s.setPadding(Ui.ipx(10), Ui.ipx(6), Ui.ipx(10), Ui.ipx(6));
                    s.setSelected(chosen);
                    if (chosen) s.setBackground(round(Palette.GOLD_400, 34));
                    final int choice = i;
                    s.setFocusable(false);
                    s.setOnClickListener(v -> adjust(r, choice - r.selected()));
                    s.setMinHeight(Ui.ipx(56));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                    if (i > 0) lp.setMarginStart(Ui.ipx(6));
                    track.addView(s, lp);
                }
                r.control.addView(track, new LinearLayout.LayoutParams(-1, -2));
                break;
            }
            case STEP: {
                r.control.addView(stepButton("−", () -> adjust(r, -1)), new LinearLayout.LayoutParams(Ui.ipx(Tokens.LAYOUT_SETTINGS_STEP_SIZE), Ui.ipx(Tokens.LAYOUT_SETTINGS_STEP_SIZE)));
                TextView v = text(ui500, 26, Palette.GOLD_200);
                v.setText(r.valueOf(r.amount()));
                v.setGravity(Gravity.CENTER);
                if (r.contract.getId().equals("display.size")) v.setTextDirection(View.TEXT_DIRECTION_LTR);
                v.setMinWidth(Ui.ipx(150));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.setMarginStart(Ui.ipx(18));
                lp.setMarginEnd(Ui.ipx(18));
                r.control.addView(v, lp);
                r.control.addView(stepButton("+", () -> adjust(r, 1)), new LinearLayout.LayoutParams(Ui.ipx(Tokens.LAYOUT_SETTINGS_STEP_SIZE), Ui.ipx(Tokens.LAYOUT_SETTINGS_STEP_SIZE)));
                break;
            }
            default:
                r.control.addView(new ToggleView(this, r.on(), focused), new LinearLayout.LayoutParams(Ui.ipx(Tokens.LAYOUT_SETTINGS_TOGGLE_WIDTH), Ui.ipx(Tokens.LAYOUT_SETTINGS_TOGGLE_HEIGHT)));
        }
    }

    private static PaletteEditor.Part partOf(Row row) {
        return row.contract.getId().startsWith("palette.accent") ? PaletteEditor.Part.ACCENT : PaletteEditor.Part.PAGE;
    }

    private static void styleCarouselCard(GradientDrawable card, boolean selected, boolean focused) {
        card.setStroke(Ui.ipx(focused ? 5 : selected ? 3 : 0), focused ? Palette.PLASTER_100 : Palette.GOLD_400);
    }

    private TextView stepButton(String sign, Runnable change) {
        TextView b = text(ui500, 30, Palette.GOLD_400);
        b.setText(sign);
        b.setFocusable(false);
        b.setOnClickListener(v -> change.run());
        b.setGravity(Gravity.CENTER);
        b.setIncludeFontPadding(false);
        b.setBackground(round(Palette.LAPIS_700, 24));
        return b;
    }

    // ---------------------------------------------------------------- focus and keys

    private void focusNav() {
        onNav = true;
        nav[section].requestFocus();
    }

    private void focusRow(int i) {
        onNav = false;
        rowIndex = i;
        Row r = rows.get(i);
        r.tile.requestFocus();
        Runnable reveal = () -> {
            if (rowScroll == null || !r.tile.isFocused()) return;
            int padding = Ui.ipx(Tokens.LAYOUT_SETTINGS_SCROLL_PADDING);
            int top = r.tile.getTop() - padding, bottom = r.tile.getBottom() + padding;
            int y = rowScroll.getScrollY(), height = rowScroll.getHeight()
                - rowScroll.getPaddingTop() - rowScroll.getPaddingBottom();
            if (top < y) rowScroll.scrollTo(0, top);
            else if (bottom > y + height) rowScroll.scrollTo(0, bottom - height);
        };
        if (rowScroll != null) {
            if (largeUi) r.tile.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    r.tile.getViewTreeObserver().removeOnPreDrawListener(this);
                    reveal.run();
                    return true;
                }
            });
            else r.tile.post(reveal);
        }
        styleNav(section);
    }

    private void adjust(Row r, int direction) {
        if (r.kind == HUE) {
            r.setAmount(Math.floorMod(r.amount() + direction * HUE_STEP, 360));
            stage();
            refresh();
            return;
        }
        int current = r.kind == STEP ? r.amount() : r.selected();
        int next = r.kind == STEP ? UiContract.INSTANCE.adjustNumber(r.contract.getId(), current, direction)
            : Math.max(0, Math.min(r.segs().length - 1, current + direction));
        if (next == current && (direction != 0 || r.hasSelection())) return;
        if (r.kind == STEP) r.setAmount(next); else r.select(next);
        if (r.kind == CAROUSEL || r.kind == SWATCHES) stage();
        else showSaved();
        refresh();
    }

    private void toggle(Row row) {
        row.set(!row.on());
        if (!row.contract.getId().equals("radio.playback")) showSaved();
        refresh();
    }

    /** Brief feedback after a settings change. */
    private void showSaved() {
        showStatus(t.saved());
    }

    private void showStatus(String message) {
        saved.setText(message);
        saved.removeCallbacks(hideSaved);
        saved.animate().alpha(1).setDuration(Appearance.motion(Tokens.MOTION_OVERLAY_FADE_MS));
        saved.postDelayed(hideSaved, Tokens.MOTION_SAVED_LIFETIME_MS);
    }

    private void navTo(int i) {
        if (i < 0 || i >= SECTIONS || i == section) return;
        boolean draft = appearanceDirty;
        dropDraft();
        section = i;
        appearanceAdvanced = false;
        remindersPage = "";
        onNav = true;
        if (draft) relaunch();
        else {
            showSection();
            focusNav();
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (chooser != null) {
            if (k == KeyEvent.KEYCODE_BACK) {
                if (!down) {
                    Runnable back = chooserBack;
                    closeChooser();
                    if (back != null) back.run();
                }
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) return true;
            return super.dispatchKeyEvent(e);
        }
        if (k == KeyEvent.KEYCODE_BACK) {
            if (!down) {
                if (!remindersPage.isEmpty()) {
                    remindersPage = "";
                    showSection();
                    focusRow(remindersParentRow);
                }
                else if (onNav) finish();
                else if (appearanceDirty) {
                    dropDraft();
                    onNav = true;
                    relaunch();
                }
                else focusNav();
            }
            return true;
        }
        boolean ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER;
        boolean horizontal = k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT;
        boolean vertical = k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN;
        if (!ok && !horizontal && !vertical) return super.dispatchKeyEvent(e);
        if (!down || (ok && e.getRepeatCount() > 0)) return true;
        // "Toward the end" is Right in English and Left in Arabic; choices and steppers run the same way.
        boolean toEnd = (k == KeyEvent.KEYCODE_DPAD_RIGHT) != rtl;
        int up = k == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1;

        if (onNav) {
            if (vertical) {
                if (e.getRepeatCount() == 0) navTo(section + up);
            }
            else if (ok && section == NETWORK) startSafely(new Intent(Settings.ACTION_WIFI_SETTINGS));
            else if ((ok || toEnd) && !rows.isEmpty()) focusRow(0);
            return true;
        }

        Row r = rows.get(rowIndex);
        if (pinned(r)) {
            if (horizontal) focusRow(rowIndex + (r.contract.getId().equals("appearance.cancel") ? toEnd ? 1 : 0 : toEnd ? 0 : -1));
            else if (ok) r.open();
            else if (up > 0) focusRow(beforeBar);
            return true;
        }
        if (vertical) {
            if (up < 0 && rowIndex == 0 && appearanceDirty) {
                focusApply();
                return true;
            }
            int to = rowIndex + up;
            while (to >= 0 && to < rows.size() && (pinned(rows.get(to)) || rows.get(to).tile.getVisibility() == View.GONE)) to += up;
            if (to >= 0 && to < rows.size()) focusRow(to);
            return true;
        }
        if (horizontal) {
            if (r.kind != VALUE && r.kind != TOGGLE) adjust(r, toEnd ? 1 : -1);
            else if (!toEnd) focusNav();
            return true;
        }
        switch (r.kind) {
            case CAROUSEL:
            case SWATCHES:
            case HUE:
                if (appearanceDirty) focusApply();
                else adjust(r, 0);
                return true;
            case SEG:
            case STEP: return true;
            case TOGGLE:
                toggle(r);
                return true;
            default:
                r.open();
                return true;
        }
    }

    // ---------------------------------------------------------------- list chooser

    /** Location's second step: one region's countries, A to Z in the app's language ("ال" not counted). Back runs back. */
    private void openCountries(int region, Runnable back) {
        List<String> countries = new ArrayList<>();
        for (String en : Prefs.REGIONS[region]) {
            for (Prefs.City city : Prefs.CITIES) {
                if (city.countryEn.equals(en)) { countries.add(t.ar ? city.countryAr : city.countryEn); break; }
            }
        }
        java.text.Collator order = java.text.Collator.getInstance(t.ar ? new Locale("ar") : Locale.ENGLISH);
        Collections.sort(countries, (a, b) -> order.compare(a.replaceFirst("^ال", ""), b.replaceFirst("^ال", "")));
        Prefs.City now = Prefs.city(this);
        int sel = countries.indexOf(t.ar ? now.countryAr : now.countryEn);
        Runnable self = () -> openCountries(region, back);
        openChooser(t.regions()[region], countries.toArray(new String[0]), sel,
            i -> root.post(() -> openCities(countries.get(i), self)));
        chooserBack = back;
    }

    /** Location's third step: one country's cities. A country with a single city takes it at once. Back runs back. */
    private void openCities(String country, Runnable back) {
        List<Integer> found = new ArrayList<>();
        for (int i = 0; i < Prefs.CITIES.length; i++) {
            Prefs.City city = Prefs.CITIES[i];
            if ((t.ar ? city.countryAr : city.countryEn).equals(country)) found.add(i);
        }
        String[] keys = found.stream().map(i -> Prefs.CITIES[i].id).toArray(String[]::new);
        UiContract.INSTANCE.validateChoices("prayer.location", keys);
        if (found.size() == 1) {
            Prefs.setCity(this, found.get(0));
            refresh();
            focusRow(rowIndex);
            showSaved();
            return;
        }
        String[] names = new String[found.size()];
        int current = Prefs.cityIndex(this);
        // -1 when the saved city is in another country: nothing is marked, focus starts on the first city.
        int sel = -1;
        for (int k = 0; k < names.length; k++) {
            Prefs.City city = Prefs.CITIES[found.get(k)];
            names[k] = t.ar ? city.ar : city.en;
            if (found.get(k) == current) sel = k;
        }
        openChooser(country, names, sel, k -> { Prefs.setCity(this, found.get(k)); showSaved(); }, null, "prayer.location", keys);
        chooserBack = back;
    }

    private void openRemindersPage(String page) {
        remindersParentRow = rowIndex;
        remindersPage = page;
        showSection();
        focusRow(0);
    }

    private List<Row> adhanScreenRows() {
        Context c = this;
        return Arrays.asList(
                new Row("reminders.close") {
                    final int[] minutes = {0, 1, 5, 10};
                    String[] keys() { return numberKeys(minutes); }
                    String label() { return t.callCloseRow(); }
                    String help() { return t.callCloseHelp(); }
                    String[] segs() { return digits(t.callCloseChoices()); }
                    int selected() {
                        int m = Prefs.callCloseMinutes(c);
                        for (int i = 0; i < minutes.length; i++) if (minutes[i] == m) return i;
                        return minutes.length - 1;
                    }
                    void select(int i) { Prefs.setCallCloseMinutes(c, minutes[i]); }
                },
                new Row("reminders.adhan-circle") {
                    String label() { return t.adhanCircle(); }
                    boolean on() { return getSharedPreferences("adhan-player", MODE_PRIVATE).getBoolean("circle", false); }
                    void set(boolean on) { getSharedPreferences("adhan-player", MODE_PRIVATE).edit().putBoolean("circle", on).apply(); }
                },
                new Row("reminders.adhan-background") {
                    String label() { return t.adhanBackground(); }
                    boolean on() { return getSharedPreferences("adhan-player", MODE_PRIVATE).getBoolean("background", false); }
                    void set(boolean on) { getSharedPreferences("adhan-player", MODE_PRIVATE).edit().putBoolean("background", on).apply(); }
                });
    }

    private List<Row> testRows() {
        return Arrays.asList(
            new Row("tests.prayer") {
                String[] keys() { return UiContract.INSTANCE.choices(contract.getId()); }
                String label() { return t.testPrayer(); }
                String value() { return t.prayerNames()[Prefs.testPrayer(SettingsActivity.this)]; }
                void open() {
                    String[] keys = keys();
                    String[] labels = Arrays.stream(keys).map(key -> t.prayerNames()[Integer.parseInt(key)]).toArray(String[]::new);
                    int selected = Arrays.asList(keys).indexOf(String.valueOf(Prefs.testPrayer(SettingsActivity.this)));
                    openChooser(label(), labels, selected, index -> {
                        prefs().edit().putInt("test_prayer", Integer.parseInt(keys[index])).apply();
                        showSaved();
                    }, null, contract.getId(), keys);
                }
            },
            testAction("tests.banner", t.testBanner(), () -> {
                if (!RemoteKeys.isRunning()) showStatus(t.testServiceUnavailable());
                else showStatus(RemoteKeys.previewBanner(Prefs.testPrayer(this)) ? t.testBanner() : t.testBannerUnavailable());
            }),
            testAction("tests.card", t.testCard(), this::showTestCard),
            testAction("tests.adhan-short", t.testAdhanShort(), () -> startSafely(AdhanPreviewActivity.intent(this, Prefs.testPrayer(this), false))),
            testAction("tests.adhan-full", t.testAdhanFull(), () -> startSafely(AdhanPreviewActivity.intent(this, Prefs.testPrayer(this), true))),
            testAction("tests.spoken", t.testSpoken(), () -> previewSpeech(true)),
            testAction("tests.announcement", t.testAnnouncement(), () -> previewSpeech(false)),
            testAction("tests.background", t.testBackground(), () -> showStatus(RemoteKeys.schedulePrayerTest(Prefs.testPrayer(this)) ? t.testScheduled() : t.testServiceUnavailable())),
            testAction("tests.cancel", t.cancelTest(), () -> {
                RemoteKeys.cancelPrayerTest();
                Announce.cancelPreview(this);
                showStatus(t.testCancelled());
            })
        );
    }

    private Row testAction(String id, String title, Runnable run) {
        return new Row(id) {
            String label() { return title; }
            String help() {
                return !RemoteKeys.isRunning() && (id.equals("tests.banner") || id.equals("tests.background")) ? t.testServiceUnavailable() : "";
            }
            void open() { run.run(); }
        };
    }

    private void showTestCard() {
        int prayer = Prefs.testPrayer(this);
        PrayerDay today = new PrayerDay(this, new Date());
        Date at = today.times[prayer];
        LinearLayout card = reminderCard(prayer, at, Reminders.previewStart(this, at), today.friday);
        card.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        testCard = new android.app.AlertDialog.Builder(Ui.dialogContext(this)).setView(Ui.sizedPanel(card)).setPositiveButton(t.apOk(), null).create();
        testCard.setOnDismissListener(dialog -> testCard = null);
        testCard.show();
        View close = testCard.getButton(android.app.AlertDialog.BUTTON_POSITIVE);
        close.setFocusableInTouchMode(true);
        close.requestFocus();
    }

    private void previewSpeech(boolean before) {
        boolean started = Announce.preview(this, before, Prefs.testPrayer(this), new PrayerDay(this, new Date()).friday);
        showStatus(started ? (before ? t.testSpoken() : t.testAnnouncement()) : t.testAudioUnavailable());
    }

    @Override
    protected void onDestroy() {
        if (testCard != null) testCard.dismiss();
        super.onDestroy();
    }

    private List<Row> offsetRows() {
        List<Row> result = new ArrayList<>();
        for (int i = 0; i < t.prayerNames().length; i++) {
            final int prayer = i;
            result.add(new Row("offsets." + new String[] {"fajr", "sunrise", "dhuhr", "asr", "maghrib", "isha"}[prayer]) {
                String label() { return t.prayerNames()[prayer]; }
                int prayer() { return prayer; }
                String help() {
                    int change = 0;
                    return time(new Date(day.times[prayer].getTime() + change * 60_000L), 1f).toString();
                }
                int amount() { return Prefs.prayerOffset(SettingsActivity.this, prayer); }
                void setAmount(int n) { Prefs.setPrayerOffset(SettingsActivity.this, prayer, n); }
                String valueOf(int n) { return t.offsetMinutes(n); }
            });
        }
        result.add(new Row("offsets.reset") {
            String label() { return t.resetOffsets(); }
            void open() {
                Prefs.resetPrayerOffsets(SettingsActivity.this);
                showSaved();
                refresh();
            }
        });
        return result;
    }

    private void showAppearancePreview() {
        appearancePreview = new FrameLayout(this);
        previewKey = null;
        previewStyle = Appearance.style(this, look(), lightChoice);
        View home = homeLayoutPreview();
        home.setContentDescription(t.appearancePreview());
        float previewWidth = largeUi ? contentWidth * .45f : Tokens.LAYOUT_SETTINGS_PREVIEW_WIDTH;
        float previewHeight = largeUi ? previewWidth * 9 / 16 : Tokens.LAYOUT_SETTINGS_PREVIEW_HEIGHT;
        appearancePreview.addView(home, new FrameLayout.LayoutParams(Ui.ipx(previewWidth), Ui.ipx(previewHeight), Gravity.START | Gravity.CENTER_VERTICAL));
        LinearLayout caption = new LinearLayout(this);
        caption.setOrientation(LinearLayout.VERTICAL);
        TextView label = text(ui400, Tokens.FONT_SIZE_LABEL, Palette.MIST_400); label.setText(t.appearanceDraftHelp()); caption.addView(label);
        appearanceName = text(displayBold, Tokens.FONT_SIZE_APPEARANCE_TITLE, Palette.PLASTER_100);
        caption.addView(appearanceName);
        appearanceSwatches = new LinearLayout(this);
        caption.addView(appearanceSwatches);
        appearanceBar = new LinearLayout(this);
        appearanceBar.setClipChildren(false);
        LinearLayout.LayoutParams bar = new LinearLayout.LayoutParams(-2, -2);
        bar.topMargin = Ui.ipx(16);
        bar.setMarginStart(-Ui.ipx(FocusTile.REACH));
        caption.addView(appearanceBar, bar);
        appearancePreview.addView(caption, new FrameLayout.LayoutParams(Ui.ipx(largeUi ? contentWidth - previewWidth - 24 : Tokens.LAYOUT_SETTINGS_APPEARANCE_CAPTION_WIDTH), -2, Gravity.END | Gravity.CENTER_VERTICAL));
        place(appearancePreview, contentStart, rowsTop, contentWidth, largeUi ? 200 : Tokens.LAYOUT_SETTINGS_PREVIEW_HEIGHT);
        updateAppearancePreview();
    }

    private void updateAppearancePreview() {
        appearanceBar.setVisibility(appearanceDirty ? View.VISIBLE : View.INVISIBLE);
        String key = look() + ":" + lightChoice;
        if (key.equals(previewKey)) return;
        previewKey = key;
        previewStyle = Appearance.style(this, look(), lightChoice);
        View home = appearancePreview.getChildAt(0);
        home.setBackground(Appearance.preview(this, previewStyle));
        home.invalidate();
        appearanceName.setText(t.themeNames()[themeChoice]);
        appearanceSwatches.removeAllViews();
        for (int i : APPEARANCE_SWATCHES) {
            View swatch = new View(this); swatch.setBackground(round(previewStyle.colors[i], 24));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.ipx(48), Ui.ipx(48)); lp.setMarginEnd(Ui.ipx(Tokens.LAYOUT_SETTINGS_SWATCH_GAP));
            appearanceSwatches.addView(swatch, lp);
        }
    }

    /** Station's second step: the broadcast stations or the reciters. Playing radio moves to the pick. Back runs back. */
    private void openStations(boolean reciters, Runnable back) {
        List<Integer> found = new ArrayList<>();
        for (int i = 0; i < Radio.STATIONS.length; i++) if (Radio.STATIONS[i].reciter == reciters) found.add(i);
        String[] names = new String[found.size()];
        int current = Radio.stationIndex(this);
        // -1 when the station is in the other group: nothing is marked, focus starts on the first one.
        int sel = -1;
        for (int k = 0; k < names.length; k++) {
            names[k] = t.stationChoice(Radio.STATIONS[found.get(k)]);
            if (found.get(k) == current) sel = k;
        }
        String[] keys = found.stream().map(i -> Radio.STATIONS[i].id).toArray(String[]::new);
        openChooser(t.stationGroups()[reciters ? 1 : 0], names, sel, k -> { Radio.switchTo(this, found.get(k)); showSaved(); }, null, "radio.station", keys);
        chooserBack = back;
    }

    /** A list over the screen (cities, methods): OK picks, Back cancels. Up/Down are the system's own. */
    private void openChooser(String title, String[] items, int selected, IntConsumer pick) {
        openChooser(title, items, selected, pick, null, null, null);
    }

    /** onFocus, if given, hears each item as focus reaches it (the adhan list plays that voice). */
    private void openChooser(String title, String[] items, int selected, IntConsumer pick, IntConsumer onFocus, String control, String[] keys) {
        if (control != null) {
            UiContract.INSTANCE.validateChoices(control, keys);
            if (items.length != keys.length) throw new IllegalArgumentException("Wrong UI choice count: " + control);
        }
        chooser = new FrameLayout(this);
        chooser.setBackgroundColor(Palette.SCRIM_MENU);
        chooser.setClickable(true);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.ipx(48), Ui.ipx(40), Ui.ipx(48), Ui.ipx(32));
        GradientDrawable bg = round(Palette.LAPIS_800, 24);
        bg.setStroke(Ui.ipx(2), Palette.GOLD_400_60);
        card.setBackground(bg);
        card.setClipChildren(true);

        TextView head = text(displayBold, Tokens.FONT_SIZE_DISPLAY_S, Palette.GOLD_400);
        head.setText(title);
        card.addView(head);
        lineHeight(head, 1.2f);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setHorizontalScrollBarEnabled(false);
        int reach = Ui.ipx(FocusTile.REACH);
        scroll.setPadding(reach, reach, reach, reach);
        scroll.setClipToPadding(true);
        scroll.setClipChildren(true);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setClipChildren(false);
        FocusTile first = null;
        for (int i = 0; i < items.length; i++) {
            final int index = i;
            boolean chosen = i == selected;
            FocusTile item = new FocusTile(this, 14);
            if (control != null) item.setTag(new String[] {control, keys[index]});
            item.setFocusScale(1f);   // the list scrolls, so a grown tile would be clipped at its edges
            item.setRest(chosen ? Palette.LAPIS_700 : 0, 0, 0);
            TextView v = text(chosen ? ui500 : ui400, 26, Palette.PLASTER_100);
            v.setText(items[i]);
            v.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            v.setPadding(Ui.ipx(24), 0, Ui.ipx(24), 0);
            item.addView(v, new FrameLayout.LayoutParams(-1, -1));
            item.setLook(f -> {
                v.setTextColor(f ? Palette.LAPIS_900 : (chosen ? Palette.GOLD_400 : Palette.PLASTER_100));
                if (f && onFocus != null) onFocus.accept(index);
            });
            item.setOnClickListener(x -> {
                pick.accept(index);
                closeChooser();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.ipx(68 + 2 * FocusTile.REACH));
            if (i > 0) lp.topMargin = Ui.ipx(ROW_GAP - 2 * FocusTile.REACH);
            list.addView(item, lp);
            if (chosen || first == null) first = item;
        }
        scroll.addView(list);
        float listH = Math.min(items.length, 7) * (68 + ROW_GAP) - ROW_GAP + 2 * FocusTile.REACH;
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, Ui.ipx(listH));
        slp.topMargin = Ui.ipx(20 - FocusTile.REACH);
        slp.setMarginStart(-reach);
        slp.setMarginEnd(-reach);
        card.addView(scroll, slp);

        chooser.addView(card, new FrameLayout.LayoutParams(Ui.ipx(900), -2, Gravity.CENTER));
        setRowsFocusable(false);
        fullOverlay(chooser);
        FocusTile start = first;
        if (start != null) root.post(start::requestFocus);
    }

    private void closeChooser() {
        stopPreview();
        root.removeView(chooser);
        chooser = null;
        chooserBack = null;
        setRowsFocusable(true);
        refresh();
        focusRow(rowIndex);
    }

    private void setRowsFocusable(boolean on) {
        for (FocusTile n : nav) n.setFocusable(on);
        for (Row r : rows) r.tile.setFocusable(on);
    }

    // ---------------------------------------------------------------- small views

    /** The value row's chevron toward the end side (design: M9 5l7 7-7 7); mirrored in Arabic. */
    private static final class Chevron extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Chevron(Context c, int color) {
            super(c);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(color);
        }

        @Override
        protected void onDraw(Canvas c) {
            float k = getWidth() / 24f;
            p.setStrokeWidth(2.2f * k);
            if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) c.scale(-1, 1, getWidth() / 2f, 0);
            path.reset();
            path.moveTo(9 * k, 5 * k);
            path.lineTo(16 * k, 12 * k);
            path.lineTo(9 * k, 19 * k);
            c.drawPath(path, p);
        }
    }

}
