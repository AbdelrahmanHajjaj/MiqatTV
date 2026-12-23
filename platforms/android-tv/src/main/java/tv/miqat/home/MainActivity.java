package tv.miqat.home;

import static tv.miqat.home.FavouriteChoice.*;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.icu.util.IslamicCalendar;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.text.format.DateFormat;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.HorizontalScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.batoulapps.adhan.Coordinates;
import com.batoulapps.adhan.Madhab;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import tv.miqat.ui.AndroidUiBinding.Widget;

/** Miqat Home: independently arranged countdown, prayer information and app rows. */
public class MainActivity extends Screen implements tv.miqat.companion.about.UpdateVisits.Host {

    private final View[] nodes = new View[NODES];
    private final TextView[] cellIcon = new TextView[6], cellTag = new TextView[6], cellName = new TextView[6], cellTime = new TextView[6];
    private final View[] cell = new View[6];
    private final String[] nodePackage = new String[NODES];
    private FocusGlow focusGlow;
    private String replacementPackage;

    @Override boolean companionEditing() { return replacementPackage != null || card != null || radioCard != null || quickMenu != null && quickMenu.isShowing(); }
    private TextView clock, gdate, hdate, wifiName, homePrayerTime;
    private int favouriteCount, recentCount;
    private boolean classicHome, centered, recentDock;
    private final View[] indicators = new View[6];
    private HomeLayout home;
    private View countdownPanel;
    private tv.miqat.ui.Stillwater landscape;
    private tv.miqat.ui.Stillwater.Stars stars;
    private tv.miqat.ui.Stillwater.Dial dial;
    private PrayerDay day;
    private long lastMinute = -1;
    private int lastFav = F0;
    /** What Home was built with, so it rebuilds when All apps changes favourites or apps come and go. */
    private String builtApps = "";
    /** The reminder card (design/Home.dc.html, mode "approach") and the prayer it is for. */
    private LinearLayout card;
    private FocusTile cardOk, cardDay;
    private Date cardFor;
    /** The radio's header pill and, while open, its card. */
    private Icon radioIcon, playIcon;
    private RadioBars pillBars, cardBars;
    private TextView radioLabel, cardStatus, playLabel;
    private LinearLayout radioCard;
    private android.widget.PopupWindow quickMenu;
    private FocusTile cardPlay, cardDark;
    private final Radio.Listener onRadio = state -> styleRadio();
    /** Test only (shiftTo): how far Home's clock is moved. */
    private long shift;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!tv.miqat.companion.about.UpdateJob.reconcileDaily(this, AboutActivity.updateLabels(t)))
            android.util.Log.w("MiqatUpdate", "Could not schedule automatic updates");
        if (readReplacement(getIntent())) build();
        runTest(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        boolean changed = loadSettings(intent);
        boolean replacementChanged = readReplacement(intent);
        if (changed || replacementChanged) build();
        // Home starts at the first app. Posted, because the
        // window puts back its previously focused view when it regains focus after onNewIntent.
        root.post(() -> firstApp().requestFocus());
        runTest(intent);
    }

    /**
     * Checking reminders on the TV without waiting for a prayer: `--es test reminder` shows Home's card now, with
     * the spoken reminder if it is on; `banner`, `call` and `announce` come from the remote buttons service 8 s
     * later, time enough to open another app.
     * `--es station <id>` (ids in Radio.STATIONS) picks a radio station as Settings does, before any test runs.
     */
    private void runTest(Intent i) {
        String station = i == null ? null : i.getStringExtra("station");
        if (station != null) {
            i.removeExtra("station");
            for (int k = 0; k < Radio.STATIONS.length; k++) if (Radio.STATIONS[k].id.equals(station)) Radio.switchTo(this, k);
        }
        String kind = i == null ? null : i.getStringExtra("test");
        if (kind == null) return;
        i.removeExtra("test");
        if ("reminder".equals(kind)) root.post(() -> {
            showReminder();
            if (Prefs.remindVoice(this)) Announce.before(this, day.nextIndex, day.friday);
        });
        else if ("friday".equals(kind) || "ramadan".equals(kind) || "now".equals(kind)) shiftTo(kind);
        else if ("radio".equals(kind)) Radio.toggle(this);
        else RemoteKeys.testPrayer(kind, 8000);
    }

    /**
     * Test only: Home's clock jumps to the coming Friday at 10:30 (Jumu'ah next) or to 15 Ramadan at 16:30
     * (iftar next) and keeps ticking from there; "now" puts it back. Nothing else in Miqat is shifted.
     */
    private void shiftTo(String kind) {
        Calendar c = Calendar.getInstance(Prefs.zone(this));
        if ("friday".equals(kind)) {
            while (c.get(Calendar.DAY_OF_WEEK) != Calendar.FRIDAY) c.add(Calendar.DAY_OF_MONTH, 1);
            c.set(Calendar.HOUR_OF_DAY, 10);
            c.set(Calendar.MINUTE, 30);
        } else if ("ramadan".equals(kind)) {
            IslamicCalendar h = PrayerDay.hijriCalendar(c.getTimeZone());
            if (h.get(IslamicCalendar.MONTH) > IslamicCalendar.RAMADAN) h.add(IslamicCalendar.YEAR, 1);
            h.set(IslamicCalendar.MONTH, IslamicCalendar.RAMADAN);
            h.set(IslamicCalendar.DAY_OF_MONTH, 15);
            c.setTime(h.getTime());
            c.set(Calendar.HOUR_OF_DAY, 16);
            c.set(Calendar.MINUTE, 30);
        }
        shift = "now".equals(kind) ? 0 : c.getTimeInMillis() - System.currentTimeMillis();
        lastMinute = -1;
        day = null;
    }

    private Date now() {
        return new Date(System.currentTimeMillis() + shift);
    }

    private boolean checkedReleaseNotes;

    @Override public boolean showUpdateResult() {
        return t != null && tv.miqat.companion.about.UpdateVisits.takeFocus(this)
                && tv.miqat.companion.about.AboutUpdates.onVisit(this, new android.app.AlertDialog.Builder(this),
                        rtl, AboutActivity.updateLabels(t)) != null;
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused || t == null || showUpdateResult() || checkedReleaseNotes) return;
        checkedReleaseNotes = true;
        if (tv.miqat.companion.about.ReleaseNotes.claimAfterUpdate(this))
            startActivity(new Intent(this, AboutActivity.class).putExtra(AboutActivity.PAGE, AboutActivity.CHANGELOG));
    }

    @Override
    protected void onResume() {
        Apps.invalidate();
        ServiceRepair.restore(this);
        if (!builtApps.equals(appsKey())) build();
        lastMinute = -1;
        updateWifi();
        super.onResume();
        Reminders.home = this::showReminder;
        Radio.listen(onRadio);
        styleRadio();
    }

    @Override
    protected void onPause() {
        if (quickMenu != null) { quickMenu.dismiss(); quickMenu = null; }
        Reminders.home = null;
        Radio.unlisten(onRadio);
        if (focusGlow != null) focusGlow.stop();
        super.onPause();
    }

    @Override
    void onTick() {
        render(false);
        // The prayer the card was about has arrived (the call takes over) or the card outlived its prayer.
        if (card != null && day != null && !day.nextTime.equals(cardFor)) dismissReminder();
        if (hasWindowFocus() && card == null && radioCard == null && replacementPackage == null
                && (quickMenu == null || !quickMenu.isShowing()) && Appearance.cycleIfDue(this)) {
            loadSettings(null);
            build(); // Recolours every view and restores the focused app/control.
        }
    }

    // ---------------------------------------------------------------- layout

    @Override
    void build() {
        int previousNode = currentNode();
        String previousPackage = previousNode < 0 ? null : nodePackage[previousNode];
        boolean signature = Appearance.signature();
        newRoot(!signature);
        landscape = signature ? Appearance.skyline(day == null ? 3 : day.upcomingIndex) : null;
        if (landscape != null) root.setBackground(Appearance.readable(this, landscape));
        stars = landscape == null ? null : new tv.miqat.ui.Stillwater.Stars(root, Math.max(2, Ui.ipx(4)));
        if (Appearance.surface().modern()) { display = ui400; displayBold = ui600; }
        java.util.Arrays.fill(nodePackage, null);
        java.util.Arrays.fill(nodes, null);
        focusGlow = Prefs.of(this).getBoolean("focus_lighting", false) ? new FocusGlow(this) : null;
        if (focusGlow != null) root.addView(focusGlow, new FrameLayout.LayoutParams(-1, -1));
        card = null;   // a reminder card went with the old root
        radioCard = null;
        List<String> favs = Apps.slots(this, t);
        classicHome = Prefs.classicHome(this);
        home = new HomeLayout(Prefs.homeCountdown(this), Prefs.homeSide(this), Prefs.homeBar(this),
            Prefs.homePrayers(this), favs.size(), classicHome, rtl, Prefs.quickLabels(this), Ui.safeInline(this), Ui.mihrabWidth(this));
        favouriteCount = home.count;
        centered = signature && home.mode == HomeLayout.MIHRAB && Prefs.homeSide(this) == 0
                && Ui.factor(this) <= 1.1f && !classicHome && replacementPackage == null;
        if (centered) centeredHome(favs);
        else gridHome(favs);

        for (int i = 0; i < NODES; i++) {
            final int n = i;
            if (nodes[i] == null) continue;
            nodes[i].setOnFocusChangeListener((v, has) -> { if (has) onNodeFocused(n); });
        }

        if (replacementPackage != null) {
            for (int i = 0; i < NODES; i++) {
                if (nodes[i] == null) continue;
                boolean candidate = i >= F0 && i < M0;
                if (candidate) nodes[i].setTag(TvControls.INSTANCE.binding("favourites.replace").require(Widget.BUTTON));
                nodes[i].setFocusable(candidate);
                nodes[i].setEnabled(candidate);
                if (!candidate) nodes[i].setAlpha(.4f);
            }
        }
        setContentView(root);
        builtApps = appsKey();
        lastMinute = -1;
        render(true);
        View restore = previousNode >= 0 ? nodes[previousNode] : null;
        if (previousPackage != null) {
            for (int i = 0; i < NODES; i++) if (previousPackage.equals(nodePackage[i])) { restore = nodes[i]; break; }
        }
        if (centered && restore != null && restore.getVisibility() == View.GONE && previousNode >= M0 && previousNode < ALL) {
            recentDock = true;
            layoutDock();
        }
        if (restore == null || !restore.isFocusable()) restore = firstApp();
        restore.requestFocus();
    }

    /** Default signature home. Keep side-pinned, classic, enlarged and edit layouts intact. */
    private void centeredHome(List<String> favourites) {
        arch = null;
        float margin = Ui.safeInline(this);
        float width = Tokens.LAYOUT_HOME_WIDTH - 2 * margin;
        int ink = Palette.PLASTER_100, gold = Palette.GOLD_200;
        TextView title = text(ui600, 37, ink);
        title.setText(rtl ? "ميقات" : "Miqat");
        title.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mark = new ImageView(this);
        Appearance.logo(mark);
        place(mark, margin, 51, 62, 62);
        place(title, margin + 76, 48, 124, 70);
        divider(margin + 196, 64, 1, 36);
        hdate = text(ui400, 25, ink);
        hdate.setTag("home.hijri");
        hdate.setGravity(Gravity.CENTER_VERTICAL);
        hdate.setMaxLines(2);
        hdate.setEllipsize(TextUtils.TruncateAt.END);
        FocusTile place = new FocusTile(this, 25);
        place.setRest(0, 0, 0);
        hdate.setPadding(Ui.ipx(14), 0, Ui.ipx(14), 0);
        place.addView(hdate, new FrameLayout.LayoutParams(-1, -1));
        place.setLook(focused -> hdate.setTextColor(focused ? Palette.LAPIS_900 : ink));
        place.setOnClickListener(v -> startSafely(new Intent(this, SettingsActivity.class).putExtra(SettingsActivity.LOCATION, true)));
        nodes[LOCATION] = place;
        placeTile(place, margin + 218, 42, 362, 82);
        clock = text(ui400, 48, ink);
        clock.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        clock.setSingleLine(true);
        clock.setTextDirection(rtl ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        placeEnd(clock, margin + 212, 44, 326, 78);
        gdate = text(ui400, 21, Palette.MIST_400);
        gdate.setGravity(Gravity.END);
        placeEnd(gdate, margin + 212, 122, 330, 66);
        nodes[INPUTS] = QuickMenus.iconButton(this, t.inputsTitle(), Icon.INPUT, false, () -> openQuick(true));
        nodes[WIFI] = wifiPill();
        wifiName.setVisibility(View.GONE);
        placeEnd(nodes[INPUTS], margin + 104, 46, 88, 76);
        placeEnd(nodes[WIFI], margin, 46, 88, 76);

        dial = new tv.miqat.ui.Stillwater.Dial(Palette.LAPIS_950, gold);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        panel.setBackground(dial);
        countdownPanel = panel;
        archLabel = text(ui400, 21, ink);
        archName = text(ui600, 43, gold);
        archCount = text(rtl ? ui400 : display, 92, ink);
        archCount.setFontFeatureSettings("tnum");
        archCount.setTextDirection(View.TEXT_DIRECTION_LTR);
        homePrayerTime = text(ui500, 33, ink);
        archSub = text(ui400, 22, ink);
        archSub2 = text(ui400, 23, gold);
        for (TextView line : new TextView[]{archLabel, archName, archCount, homePrayerTime, archSub2}) {
            line.setSingleLine(true);
            line.setGravity(Gravity.CENTER);
            line.setIncludeFontPadding(false);
            panel.addView(line, new LinearLayout.LayoutParams(-1, -2));
        }
        showDescenders(archLabel);
        panel.setPadding(Ui.ipx(30), 0, Ui.ipx(30), 0);
        place(panel, 690, 60, 540, 540);
        TextView verse = text(sacred, 46, Palette.GOLD_400);
        verse.setText(SacredText.PRAYER_VERSE.replace('\n', ' '));
        verse.setTextDirection(View.TEXT_DIRECTION_RTL);
        verse.setGravity(Gravity.CENTER);
        verse.setIncludeFontPadding(false);
        place(verse, margin, 570, width, 98);

        java.util.Arrays.fill(cell, null);
        int count = HomeLayout.prayers(home.table, -1, 0).length;
        float step = Math.min(380, width / Math.max(1, count));
        for (int i = 0; i < count; i++) {
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            cell[i] = item;
            cellIcon[i] = text(ui400, 27, ink);
            cellTag[i] = text(ui400, 20, gold);
            cellName[i] = text(ui500, 28, ink);
            cellTime[i] = text(ui600, 44, ink);
            cellTime[i].setTextDirection(rtl ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
            for (TextView line : new TextView[]{cellName[i], cellTime[i]}) {
                line.setGravity(Gravity.CENTER);
                line.setSingleLine(true);
                item.addView(line, new LinearLayout.LayoutParams(-1, 0, 1));
            }
            float x = 960 + (i - count / 2f) * step;
            place(item, x, 680, step, 132);
            if (i > 0) divider(x, 710, 1, 70);
            indicators[i] = divider(x + step * .2f, 842, step * .6f, 4);
            indicators[i].setBackgroundColor(gold);
        }
        divider(margin, 846, width, 1);

        List<String> recents = Apps.recent(this);
        recentCount = recents.size();
        nodes[QIBLA] = dockItem(t.today(), Icon.COMPASS, null,
                () -> startActivity(new Intent(this, PrayerDayActivity.class)));
        nodes[RADIO] = radioPill();
        nodes[ALL] = dockItem(t.allTitle(), Icon.MORE, null,
                () -> startActivity(new Intent(this, AllAppsActivity.class)));
        nodes[SETTINGS] = dockItem(t.settings(), Icon.GEAR, null,
                () -> startActivity(new Intent(this, SettingsActivity.class)));
        for (int i = 0; i < favouriteCount; i++) dockApp(F0 + i, favourites.get(i));
        for (int i = 0; i < recentCount; i++) dockApp(M0 + i, recents.get(i));
        recentDock = favouriteCount == 0 && recentCount > 0;
        layoutDock();
    }

    private View divider(float x, float y, float w, float h) {
        View line = new View(this);
        line.setBackgroundColor(Palette.LINE_SOFT);
        place(line, x, y, w, h);
        return line;
    }

    private void dockApp(int index, String pkg) {
        nodePackage[index] = pkg;
        nodes[index] = dockItem(Apps.name(this, t, pkg), Icon.MORE, Apps.icon(this, pkg), () -> activateApp(pkg));
    }

    private FocusTile dockItem(String name, int kind, Drawable app, Runnable open) {
        FocusTile tile = new FocusTile(this, 25).outlined(true);
        tile.setContentDescription(name);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        content.setPadding(0, Ui.ipx(app == null ? 26 : 21), 0, 0);
        Icon glyph = new Icon(this, kind, 1.8f);
        if (app == null) content.addView(glyph, new LinearLayout.LayoutParams(Ui.ipx(42), Ui.ipx(42)));
        else {
            ImageView image = new ImageView(this);
            image.setImageDrawable(app);
            content.addView(image, new LinearLayout.LayoutParams(Ui.ipx(52), Ui.ipx(52)));
        }
        TextView caption = text(ui500, 22, Palette.PLASTER_100);
        caption.setText(name);
        caption.setGravity(Gravity.CENTER);
        caption.setMaxLines(2);
        caption.setEllipsize(TextUtils.TruncateAt.END);
        caption.setPadding(0, Ui.ipx(app == null ? 40 : 35), 0, 0);
        content.addView(caption, new LinearLayout.LayoutParams(-1, -2));
        tile.addView(content, new FrameLayout.LayoutParams(-1, -1));
        tile.setLook(focused -> {
            int ink = focused ? Palette.LAPIS_900 : Palette.PLASTER_100;
            glyph.setColor(ink);
            caption.setTextColor(focused ? Palette.PLASTER_100 : Palette.MIST_400);
        });
        tile.setOnClickListener(v -> open.run());
        return tile;
    }

    private void layoutDock() {
        int[] row = tv.miqat.core.HomeNavigation.INSTANCE.dock(favouriteCount, recentCount, false, recentDock);
        float step = Math.min(192, (1920 - 2 * Ui.safeInline(this)) / row.length);
        // Keep both the focus ring and the scaled tile inside the usable viewport.
        float bottom = getResources().getDisplayMetrics().heightPixels / Ui.scale;
        float dockTop = Math.min(878, bottom - 168 - FocusTile.REACH - 12);
        for (int i = F0; i < ALL; i++) if (nodes[i] != null) nodes[i].setVisibility(View.GONE);
        for (int i = 0; i < row.length; i++) {
            FocusTile tile = (FocusTile) nodes[row[i]];
            if (tile.getParent() != null) root.removeView(tile);
            tile.setVisibility(View.VISIBLE);
            placeTile(tile, 960 + (i - row.length / 2f) * step + 6, dockTop, step - 12, 168);
        }
    }

    private void gridHome(List<String> favs) {
        buildCountdown();
        nodes[QIBLA] = quickPill(t.today(), Icon.COMPASS, () -> startActivity(new Intent(this, PrayerDayActivity.class)));

        // The header stays available in every Home layout.
        LinearLayout when = new LinearLayout(this);
        when.setOrientation(LinearLayout.VERTICAL);
        clock = text(display, 96, Palette.PLASTER_100);
        clock.setIncludeFontPadding(false);
        clock.setTextDirection(rtl ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        clock.setFontFeatureSettings("tnum");
        // The full prayer card owns its Hijri date; other layouts keep it in the header.
        if (home.mode != HomeLayout.MIHRAB) hdate = text(ui400, 26, Palette.PLASTER_100);
        gdate = text(ui400, 24, Palette.MIST_400);
        when.addView(clock);
        if (home.mode != HomeLayout.MIHRAB) when.addView(hdate);
        when.addView(gdate);
        if (home.mode != HomeLayout.MIHRAB) ((LinearLayout.LayoutParams) hdate.getLayoutParams()).topMargin = Ui.ipx(6);
        ((LinearLayout.LayoutParams) gdate.getLayoutParams()).topMargin = Ui.ipx(6);
        lineHeight(clock, 1f);
        when.setClipChildren(false);
        place(when, home.x, Tokens.SPACE_SAFE_BLOCK, home.width, ViewGroup.LayoutParams.WRAP_CONTENT);

        // Quick controls end beside Settings; the clock keeps its own space.
        nodes[INPUTS] = inputPill();
        nodes[RADIO] = radioPill();
        nodes[WIFI] = wifiPill();
        nodes[SETTINGS] = settingsButton();
        LinearLayout pills = new LinearLayout(this);
        pills.setClipChildren(false);
        float reach = FocusTile.REACH;
        pills.setGravity(Gravity.END);
        for (int n : new int[] {QIBLA, INPUTS, RADIO, WIFI, SETTINGS}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(n == SETTINGS ? Ui.ipx(Tokens.LAYOUT_BUTTON_HEIGHT + 2 * reach) : -2, Ui.ipx(Tokens.LAYOUT_BUTTON_HEIGHT + 2 * reach));
            if (n != QIBLA) lp.setMarginStart(Ui.ipx(Tokens.LAYOUT_HOME_GAP - 2 * reach));
            pills.addView(nodes[n], lp);
        }
        place(pills, home.x - reach, home.quickY - reach, home.width + 2 * reach, Tokens.LAYOUT_BUTTON_HEIGHT + 2 * reach);

        // The prayer strip: information only, never focusable.
        java.util.Arrays.fill(cell, null);
        int slots = HomeLayout.prayers(home.table, -1, 0).length;
        float cw = Math.min(Tokens.LAYOUT_HOME_TILE_MAX_WIDTH, (home.width - (slots - 1) * 12) / Math.max(1, slots));
        for (int i = 0; i < slots; i++) {
            LinearLayout v = new LinearLayout(this);
            v.setOrientation(LinearLayout.VERTICAL);
            v.setPadding(Ui.ipx(Tokens.LAYOUT_HOME_CELL_INSET), Ui.ipx(Tokens.LAYOUT_HOME_CELL_PADDING), Ui.ipx(Tokens.LAYOUT_HOME_CELL_INSET), Ui.ipx(Tokens.LAYOUT_HOME_CELL_PADDING));
            cellTag[i] = text(ui400, 20, Palette.PLASTER_100);
            cellIcon[i] = text(ui400, Tokens.FONT_SIZE_CAPTION, Palette.PLASTER_100);
            cellIcon[i].setIncludeFontPadding(false);
            cellIcon[i].setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            cellName[i] = text(ui400, Tokens.LAYOUT_HOME_CELL_NAME_SIZE, Palette.PLASTER_100);
            cellTime[i] = text(ui400, Tokens.LAYOUT_HOME_CELL_TIME_SIZE, Palette.PLASTER_100);
            cellTag[i].setIncludeFontPadding(false);
            cellTag[i].setSingleLine(true);
            cellTag[i].setEllipsize(TextUtils.TruncateAt.END);
            cellName[i].setSingleLine(true);
            cellName[i].setEllipsize(TextUtils.TruncateAt.END);
            cellTime[i].setTextDirection(rtl ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
            for (TextView label : new TextView[]{cellName[i], cellTime[i]}) {
                label.setGravity(Gravity.START);
                label.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            }
            cellTag[i].setGravity(Gravity.END);
            cellTag[i].setTextAlignment(View.TEXT_ALIGNMENT_VIEW_END);
            cellTime[i].setFontFeatureSettings("tnum");
            cellTime[i].setSingleLine(true);
            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.addView(cellIcon[i], new LinearLayout.LayoutParams(-2, -2));
            head.addView(cellTag[i], new LinearLayout.LayoutParams(0, -2, 1));
            v.addView(head, new LinearLayout.LayoutParams(-1, 0, 1));
            v.addView(cellName[i], new LinearLayout.LayoutParams(-1, -2));
            v.addView(cellTime[i], new LinearLayout.LayoutParams(-1, -2));
            showDescenders(cellTag[i]);
            lineHeight(cellName[i], 1.1f);
            lineHeight(cellTime[i], 1.1f);
            v.setClipChildren(false);
            cell[i] = v;
            place(v, home.x + i * (cw + 12), home.tableY, cw, Tokens.LAYOUT_HOME_TABLE_HEIGHT);
        }

        TextView fav = caps(text(ui400, 22, Palette.MIST_400));
        fav.setText(replacementPackage == null ? t.fav() : t.replaceWith(Apps.name(this, t, replacementPackage)));
        fav.setSingleLine(true);
        fav.setMaxWidth(Ui.ipx(home.width));
        fav.setEllipsize(TextUtils.TruncateAt.END);
        if (favouriteCount > 0) place(fav, home.x, home.labelY, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        int columns = home.columns;
        float fw = home.tileWidth;
        for (int i = 0; i < favouriteCount; i++) {
            nodes[F0 + i] = favouriteTile(favs.get(i), F0 + i,
                home.x + (i % columns) * (fw + Tokens.LAYOUT_HOME_GAP), home.favouritesY + (i / columns) * (home.tileHeight + Tokens.LAYOUT_HOME_GAP), fw);
        }

        TextView recent = caps(text(ui400, 22, Palette.MIST_400));
        recent.setText(t.recentApps());
        place(recent, home.x, home.recentLabelY, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        float mw = (home.width - 5 * 20) / 6f;
        List<String> recentApps = Apps.recent(this);
        recentCount = recentApps.size();
        for (int i = 0; i < recentCount; i++) {
            nodes[M0 + i] = moreTile(recentApps.get(i), M0 + i, home.x + i * (mw + 20), home.recentY, mw);
        }
        nodes[ALL] = allAppsTile(home.x + 5 * (mw + 20), home.recentY, mw);

        if (Ui.factor(this) > 1.1f) largeHome(when, pills, fav, recent, slots);
    }

    /** Large text keeps the existing sections in flow; scrolling replaces clipping. */
    private void largeHome(View when, LinearLayout pills, View fav, View recent, int slots) {
        float reach = FocusTile.REACH;
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setClipChildren(false);
        when.setPadding(Ui.ipx(reach), 0, Ui.ipx(reach), 0);
        fav.setPadding(Ui.ipx(reach), 0, Ui.ipx(reach), 0);
        recent.setPadding(Ui.ipx(reach), 0, Ui.ipx(reach), 0);
        boolean compact = home.mode == HomeLayout.COMPACT, bottom = Prefs.homeBar(this) == 1;
        if (compact && !bottom) appendLarge(column, countdownPanel, 0);
        if (slots > 0) {
            FrameLayout times = new FrameLayout(this);
            int columns = Math.min(slots, 3);
            float width = Math.min(Tokens.LAYOUT_HOME_TILE_MAX_WIDTH, (home.width - (columns - 1) * 12) / columns);
            for (int i = 0; i < slots; i++) {
                root.removeView(cell[i]);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.ipx(width), Ui.ipx(Tokens.LAYOUT_HOME_TABLE_HEIGHT), Gravity.TOP | Gravity.START);
                lp.setMarginStart(Ui.ipx(reach + i % columns * (width + 12)));
                lp.topMargin = Ui.ipx(i / columns * (Tokens.LAYOUT_HOME_TABLE_HEIGHT + 12));
                times.addView(cell[i], lp);
            }
            appendLarge(column, times, compact && !bottom ? Tokens.LAYOUT_HOME_GAP : 0);
        }
        if (favouriteCount > 0) {
            appendLarge(column, fav, slots > 0 ? Tokens.LAYOUT_HOME_GAP / 2 : 0);
            appendLarge(column, largeGroup(F0, M0, home.x - reach, home.favouritesY - reach), Tokens.SPACE_2);
        }
        appendLarge(column, recent, Tokens.SPACE_4);
        appendLarge(column, largeShelf(largeGroup(M0, ALL + 1, home.x - reach, home.recentY - reach)), Tokens.SPACE_2);
        if (compact && bottom) appendLarge(column, countdownPanel, Tokens.SPACE_4);
        float margin = Ui.safeInline(this), full = 1920 - 2 * margin;
        FrameLayout header = new FrameLayout(this);
        header.setClipChildren(false);
        root.removeView(when); root.removeView(pills);
        header.addView(when, new FrameLayout.LayoutParams(Ui.ipx(full * Tokens.LAYOUT_HOME_HEADER_CLOCK_SHARE), -2, Gravity.TOP | Gravity.START));
        pills.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        boolean labels = Prefs.quickLabels(this);
        for (int i = 0; i < pills.getChildCount(); i++) {
            View node = pills.getChildAt(i);
            boolean labelled = labels && node != nodes[SETTINGS];
            if (labelled) {
                LinearLayout words = (LinearLayout) ((ViewGroup) node).getChildAt(0);
                words.setOrientation(LinearLayout.VERTICAL); words.setGravity(Gravity.CENTER);
                words.setPadding(Ui.ipx(8), Ui.ipx(8), Ui.ipx(8), Ui.ipx(8));
                words.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
                TextView label = (TextView) words.getChildAt(1);
                label.setSingleLine(false); label.setMaxLines(3); label.setMaxWidth(Integer.MAX_VALUE);
                label.setIncludeFontPadding(false); lineHeightPixels(label, Math.round(label.getTextSize() * 1.3f));
                label.setEllipsize(TextUtils.TruncateAt.END); label.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.topMargin = Ui.ipx(8);
                label.setLayoutParams(lp);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(labelled ? 0 : Ui.ipx(Tokens.LAYOUT_BUTTON_HEIGHT + 2 * reach),
                Ui.ipx((labelled ? Tokens.LAYOUT_HOME_QUICK_LABEL_HEIGHT : Tokens.LAYOUT_BUTTON_HEIGHT) + 2 * reach), labelled ? 1 : 0);
            if (i > 0) lp.setMarginStart(Ui.ipx(4));
            node.setLayoutParams(lp);
        }
        FrameLayout.LayoutParams quick = new FrameLayout.LayoutParams(Ui.ipx(full * (1 - Tokens.LAYOUT_HOME_HEADER_CLOCK_SHARE) - Tokens.LAYOUT_HOME_GAP), -2, Gravity.CENTER_VERTICAL | Gravity.END);
        header.addView(pills, quick);

        FrameLayout body = new FrameLayout(this), panel = new FrameLayout(this);
        body.setClipChildren(false); panel.setClipChildren(false);
        for (int i = root.getChildCount() - 1; i >= 0; i--) {
            View child = root.getChildAt(i);
            if (child == focusGlow) continue;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) child.getLayoutParams();
            root.removeView(child);
            lp.setMarginStart(lp.getMarginStart() - Ui.ipx(home.panelX)); lp.topMargin -= Ui.ipx(home.panelY);
            panel.addView(child, 0, lp);
        }
        if (home.mode == HomeLayout.MIHRAB) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.ipx(home.panelWidth), Ui.ipx(Tokens.LAYOUT_HOME_MIHRAB_HEIGHT), Gravity.TOP | Gravity.START);
            lp.setMarginStart(Ui.ipx(home.panelX - margin)); body.addView(panel, lp);
        }
        FrameLayout.LayoutParams columnLp = new FrameLayout.LayoutParams(Ui.ipx(home.width + 2 * reach), -2, Gravity.TOP | Gravity.START);
        columnLp.setMarginStart(Ui.ipx(home.x - margin - reach)); body.addView(column, columnLp);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL); content.setClipChildren(false);
        content.addView(header, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(-1, -2); bodyLp.topMargin = Ui.ipx(Tokens.LAYOUT_HOME_GAP);
        content.addView(body, bodyLp);
        FrameLayout canvas = new FrameLayout(this);
        canvas.setLayoutDirection(root.getLayoutDirection()); canvas.setClipChildren(false);
        canvas.setPadding(0, 0, 0, Ui.ipx(Tokens.SPACE_SAFE_BLOCK));
        FrameLayout.LayoutParams contentLp = new FrameLayout.LayoutParams(Ui.ipx(full), -2, Gravity.TOP | Gravity.START);
        contentLp.setMarginStart(Ui.ipx(margin)); contentLp.topMargin = Ui.ipx(Tokens.SPACE_SAFE_BLOCK);
        canvas.addView(content, contentLp);
        final float factor = Ui.factor(this);
        ScrollView scroll = new ScrollView(this) {
            @Override public boolean requestChildRectangleOnScreen(View child, android.graphics.Rect rectangle, boolean immediate) {
                rectangle.inset(0, -Ui.ipx(Tokens.SPACE_4));
                return super.requestChildRectangleOnScreen(child, rectangle, true);
            }
        };
        scroll.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        scroll.setVerticalScrollBarEnabled(false);
        FrameLayout.LayoutParams canvasLp = new FrameLayout.LayoutParams(Ui.ipx(1920), -2, Gravity.TOP | Gravity.START);
        canvasLp.leftMargin = -Ui.ipx(960 - 960 / factor);
        scroll.addView(canvas, canvasLp);
        FrameLayout host = new FrameLayout(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
                scroll.measure(MeasureSpec.makeMeasureSpec(Math.round(width / factor), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(Math.round(height / factor), MeasureSpec.EXACTLY));
                setMeasuredDimension(width, height);
            }
        };
        host.addView(scroll, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        root.addView(host, new FrameLayout.LayoutParams(-1, -1));
    }

    private void appendLarge(LinearLayout column, View child, float gap) {
        if (child.getParent() instanceof ViewGroup) ((ViewGroup) child.getParent()).removeView(child);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.ipx(gap);
        column.addView(child, lp);
    }

    private FrameLayout largeGroup(int first, int end, float x, float y) {
        FrameLayout group = new FrameLayout(this);
        group.setClipChildren(false);
        int slot = 0;
        for (int i = first; i < end; i++) {
            View child = nodes[i];
            if (child == null) continue;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) child.getLayoutParams();
            root.removeView(child);
            lp.setMarginStart(lp.getMarginStart() - Ui.ipx(x)); lp.topMargin -= Ui.ipx(y);
            if (first == M0) {
                lp.width = Ui.ipx(Tokens.LAYOUT_HOME_MORE_MIN_WIDTH + 2 * FocusTile.REACH);
                lp.setMarginStart(Ui.ipx(slot++ * (Tokens.LAYOUT_HOME_MORE_MIN_WIDTH + 20))); lp.topMargin = 0;
            }
            group.addView(child, lp);
        }
        return group;
    }

    private HorizontalScrollView largeShelf(View child) {
        if (child.getParent() instanceof ViewGroup) ((ViewGroup) child.getParent()).removeView(child);
        HorizontalScrollView shelf = new HorizontalScrollView(this);
        shelf.setHorizontalScrollBarEnabled(false);
        shelf.setFillViewport(true);
        shelf.setClipToPadding(false);
        int reach = Ui.ipx(FocusTile.REACH);
        shelf.setPadding(reach, reach, reach, reach);
        shelf.addView(child, new FrameLayout.LayoutParams(-2, -2));
        return shelf;
    }

    private void buildCountdown() {
        arch = null;
        dial = null;
        archLabel = archName = archCount = archSub = archSub2 = null;
        homePrayerTime = null; countdownPanel = null;
        if (home.mode == HomeLayout.HIDDEN) return;
        boolean compact = home.mode == HomeLayout.COMPACT;
        float inset = Tokens.LAYOUT_HOME_PANEL_INSET;
        if (!compact) {
            if (landscape == null || Ui.factor(this) > 1.1f) {
                arch = new ArchView(this, Prefs.mihrabOpacity(this));
                place(arch, home.panelX, home.panelY, home.panelWidth, Tokens.LAYOUT_HOME_MIHRAB_HEIGHT);
            } else {
                dial = new tv.miqat.ui.Stillwater.Dial(Palette.LAPIS_950, Palette.GOLD_200);
                View circle = new View(this);
                circle.setBackground(dial);
                place(circle, home.panelX, home.panelY + Tokens.LAYOUT_HOME_MIHRAB_HEIGHT - home.panelWidth,
                        home.panelWidth, home.panelWidth);
            }
            TextView verse = text(sacred, Tokens.FONT_SIZE_SACRED, Palette.GOLD_400);
            verse.setText(SacredText.PRAYER_VERSE);
            verse.setTextDirection(View.TEXT_DIRECTION_RTL);
            verse.setGravity(Gravity.CENTER);
            lineHeightPixels(verse, Ui.ipx(Tokens.FONT_SIZE_SACRED * 1.55f));
            place(verse, home.panelX + inset, home.panelY + Tokens.LAYOUT_HOME_VERSE_TOP,
                home.panelWidth - 2 * inset, -2);
        }
        LinearLayout info = new LinearLayout(this);
        countdownPanel = info;
        info.setOrientation(compact ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        info.setGravity(Gravity.CENTER);
        if (compact) {
            info.setBackground(Appearance.panel(Palette.LAPIS_800, Tokens.RADIUS_CELL));
            info.setPadding(Ui.ipx(inset), 0, Ui.ipx(inset), 0);
        }
        archLabel = text(ui400, Tokens.FONT_SIZE_CAPTION, Palette.MIST_400);
        archName = text(displayBold, compact ? Tokens.FONT_SIZE_HEADING : Tokens.LAYOUT_HOME_PRAYER_NAME_SIZE, Palette.GOLD_400);
        archCount = text(display, compact ? Tokens.LAYOUT_HOME_COMPACT_COUNTDOWN_SIZE : Tokens.LAYOUT_HOME_COUNTDOWN_SIZE, Palette.PLASTER_100);
        archCount.setTextDirection(View.TEXT_DIRECTION_LTR);
        archCount.setFontFeatureSettings("tnum");
        archSub = text(ui400, Tokens.FONT_SIZE_CAPTION, Palette.MIST_400);
        archSub2 = text(ui400, Tokens.FONT_SIZE_CAPTION, Palette.GOLD_200);
        homePrayerTime = text(ui400, compact ? Tokens.FONT_SIZE_BODY : Tokens.FONT_SIZE_SACRED, Palette.PLASTER_100);
        LinearLayout name = new LinearLayout(this), detail = new LinearLayout(this);
        name.setOrientation(LinearLayout.VERTICAL); detail.setOrientation(LinearLayout.VERTICAL);
        name.setGravity(Gravity.CENTER); detail.setGravity(Gravity.CENTER);
        if (!compact) {
            hdate = text(ui400, Tokens.FONT_SIZE_BODY, Palette.PLASTER_100);
            hdate.setGravity(Gravity.CENTER);
            hdate.setTag("home.hijri");
            LinearLayout metadata = new LinearLayout(this);
            metadata.setGravity(Gravity.CENTER_VERTICAL);
            if (dial != null) metadata.setPadding(Ui.ipx(64), 0, Ui.ipx(64), 0);
            hdate.setMaxLines(2);
            hdate.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Ui.px(Tokens.FONT_SIZE_CAPTION));
            metadata.addView(hdate, new LinearLayout.LayoutParams(0, -2, 2));
            archSub.setMaxLines(2);
            metadata.addView(archSub, new LinearLayout.LayoutParams(0, -2, 1));
            info.addView(metadata, new LinearLayout.LayoutParams(-1, -2));
            ((LinearLayout.LayoutParams) metadata.getLayoutParams()).bottomMargin = Ui.ipx(Tokens.SPACE_3);
        }
        name.addView(archLabel); name.addView(archName);
        if (compact) detail.addView(homePrayerTime);
        if (compact) detail.addView(archSub); detail.addView(archSub2);
        for (TextView v : new TextView[] {archLabel, archName, homePrayerTime, archCount, archSub, archSub2}) {
            v.setGravity(Gravity.CENTER); v.setIncludeFontPadding(false);
        }
        info.addView(name, new LinearLayout.LayoutParams(compact ? 0 : -1, -2, compact ? 1 : 0));
        if (!compact) {
            info.addView(homePrayerTime, new LinearLayout.LayoutParams(-1, -2));
            ((LinearLayout.LayoutParams) homePrayerTime.getLayoutParams()).bottomMargin = Ui.ipx(Tokens.SPACE_3);
        }
        info.addView(archCount, new LinearLayout.LayoutParams(compact ? 0 : -1, compact ? -2 : 0, 1));
        info.addView(detail, new LinearLayout.LayoutParams(compact ? 0 : -1, -2, compact ? 1 : 0));
        showDescenders(archLabel);
        lineHeight(archName, 1.15f); lineHeight(archCount, 1f);
        if (dial != null) info.setPadding(0, 0, 0, Ui.ipx(68));
        info.setClipChildren(false);
        place(info, compact ? home.x : home.panelX + inset,
            compact ? home.panelY : home.panelY + Tokens.LAYOUT_HOME_INFO_TOP,
            compact ? home.width : home.panelWidth - 2 * inset,
            compact ? Tokens.LAYOUT_HOME_BAR_HEIGHT : Tokens.LAYOUT_HOME_MIHRAB_HEIGHT - Tokens.LAYOUT_HOME_INFO_TOP - inset);
    }

    private View inputPill() {
        return quickPill(t.inputsTitle(), Icon.INPUT, () -> openQuick(true));
    }

    private View quickPill(String name, int kind, Runnable action) {
        return QuickMenus.iconButton(this, name, kind, Prefs.quickLabels(this), action);
    }

    private void openQuick(boolean inputs) {
        if (quickMenu != null) quickMenu.dismiss();
        closeRadioCard(false);
        if (card != null) dismissReminder();
        if (inputs) quickMenu = QuickMenus.show(this, nodes[INPUTS]);
        else SystemScreens.wifi(this);
    }

    private View wifiPill() {
        FocusTile b = new FocusTile(this, 36);
        b.setRest(Palette.LAPIS_800, Palette.LINE_SOFT, 2);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.ipx(28), 0, Ui.ipx(28), 0);
        Icon icon = new Icon(this, Icon.WIFI, 2f);
        wifiName = text(ui400, 24, Palette.PLASTER_100);
        updateWifi(); // A foreground theme rebuild does not run onResume again.
        wifiName.setTextDirection(View.TEXT_DIRECTION_LTR);
        wifiName.setSingleLine(true); wifiName.setMaxWidth(Ui.ipx(180));
        wifiName.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(icon, new LinearLayout.LayoutParams(Ui.ipx(30), Ui.ipx(30)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginStart(Ui.ipx(14));
        wifiName.setVisibility(Prefs.quickLabels(this) ? View.VISIBLE : View.GONE);
        b.setContentDescription("Wi-Fi");
        row.addView(wifiName, lp);
        b.addView(row, new FrameLayout.LayoutParams(-2, -1));
        b.setLook(f -> {
            int c = f ? Palette.LAPIS_900 : Palette.PLASTER_100;
            wifiName.setTextColor(c);
            icon.setColor(c);
        });
        b.setOnClickListener(v -> openQuick(false));
        return b;
    }

    private View settingsButton() {
        FocusTile b = new FocusTile(this, 36);
        b.setRest(Palette.LAPIS_800, Palette.LINE_SOFT, 2);
        Icon gear = new Icon(this, Icon.GEAR, 1.8f);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.ipx(34), Ui.ipx(34), Gravity.CENTER);
        b.addView(gear, lp);
        b.setContentDescription(t.settings());
        b.setLook(f -> gear.setColor(f ? Palette.LAPIS_900 : Palette.PLASTER_100));
        b.setOnClickListener(v -> startSafely(new Intent(this, SettingsActivity.class)));
        return b;
    }

    private View favouriteTile(String pkg, int node, float x, float y, float w) {
        FocusTile b = new FocusTile(this, Tokens.RADIUS_TILE);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.ipx(Tokens.LAYOUT_HOME_APP_INSET_INLINE), Ui.ipx(Tokens.LAYOUT_HOME_APP_INSET_BLOCK),
            Ui.ipx(Tokens.LAYOUT_HOME_APP_INSET_INLINE), Ui.ipx(Tokens.LAYOUT_HOME_APP_INSET_BLOCK));
        ImageView icon = new ImageView(this);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        Drawable d = Apps.icon(this, pkg);
        if (d != null) icon.setImageDrawable(d);
        String name = pkg == null ? "" : Apps.name(this, t, pkg);
        TextView label = text(ui500, Apps.isLatin(name) ? (classicHome ? 28 : 24) : (classicHome ? 30 : 26), Palette.PLASTER_100);
        label.setText(name);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        float desired = classicHome ? Tokens.LAYOUT_HOME_APP_ICON_CLASSIC_SIZE : Tokens.LAYOUT_HOME_APP_ICON_SIZE;
        int available = Ui.ipx(home.tileHeight - 2 * Tokens.LAYOUT_HOME_APP_INSET_BLOCK - Tokens.LAYOUT_HOME_APP_ICON_GAP) - label.getLineHeight();
        int iconSize = Math.max(1, Math.min(Ui.ipx(desired), available));
        col.addView(icon, new LinearLayout.LayoutParams(iconSize, iconSize));
        col.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        col.addView(label, new LinearLayout.LayoutParams(-1, -2));
        b.addView(col, new FrameLayout.LayoutParams(-1, -1));
        b.setLook(f -> label.setTextColor(f ? Palette.LAPIS_900 : Palette.PLASTER_100));
        b.setOnClickListener(v -> activateApp(pkg));
        nodePackage[node] = pkg;
        placeTile(b, x, y, w, home.tileHeight);
        return b;
    }

    private View moreTile(String pkg, int node, float x, float y, float w) {
        FocusTile b = new FocusTile(this, Tokens.RADIUS_CELL);
        String name = pkg == null ? "" : Apps.name(this, t, pkg);
        TextView label = text(ui400, 22, Palette.PLASTER_100);
        label.setText(name);
        label.setMaxLines(2);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setPadding(Ui.ipx(18), Ui.ipx(18), Ui.ipx(18), Ui.ipx(18));
        label.setGravity(Gravity.BOTTOM | Gravity.START);
        b.addView(label, new FrameLayout.LayoutParams(-1, -1));
        b.setLook(f -> label.setTextColor(f ? Palette.LAPIS_900 : Palette.PLASTER_100));
        b.setOnClickListener(v -> activateApp(pkg));
        nodePackage[node] = pkg;
        placeTile(b, x, y, w, 94);
        return b;
    }

    private View allAppsTile(float x, float y, float w) {
        FocusTile b = new FocusTile(this, Tokens.RADIUS_CELL);
        b.setRest(0, Palette.LINE_DASH, 2).setDashed();
        TextView label = text(ui400, 22, Palette.PLASTER_100);
        // Two lines: the dashed tile is too narrow for "All apps · N" on one.
        label.setText(t.all(Apps.allApps(this, t).size()));
        label.setPadding(Ui.ipx(12), Ui.ipx(18), Ui.ipx(12), Ui.ipx(18));
        label.setGravity(Gravity.BOTTOM | Gravity.START);
        b.addView(label, new FrameLayout.LayoutParams(-1, -1));
        b.setLook(f -> label.setTextColor(f ? Palette.LAPIS_900 : Palette.PLASTER_100));
        b.setOnClickListener(v -> startActivity(new Intent(this, AllAppsActivity.class)));
        placeTile(b, x, y, w, 94);
        return b;
    }

    // ---------------------------------------------------------------- live content

    /** Called every second. Recomputes the prayer day once a minute; the countdown changes every call. */
    private void render(boolean force) {
        Date now = now();
        long minute = now.getTime() / 60000;
        if (force || minute != lastMinute || day == null) {
            lastMinute = minute;
            day = new PrayerDay(this, now);
            renderMinute(now);
        }
        if (secondsUntil(day.upcomingTime, now) == 0) {
            // The prayer time has arrived: move on to the next one at once.
            day = new PrayerDay(this, new Date(now.getTime() + 1000));
            renderMinute(now);
        }
        if (landscape != null) landscape.setPrayer(day.upcomingIndex);
        boolean motion = Appearance.motion(1) > 0 && android.animation.ValueAnimator.areAnimatorsEnabled();
        if (stars != null) stars.tick(now.getTime(), motion && !Appearance.light(this) && Prefs.of(this).getBoolean("sky_motion", true), day.upcomingIndex);
        if (dial != null) dial.tick(now.getTime(), motion && Prefs.of(this).getBoolean("prayer_glow", true));
        if (dial != null && Double.isFinite(day.intervalStart))
            dial.remaining(1 - tv.miqat.core.PrayerRules.INSTANCE.intervalProgress(
                    day.intervalStart, day.upcomingTime.getTime(), now.getTime()));
        if (archCount != null) {
            long left = secondsUntil(day.upcomingTime, now);
            archCount.setText(t.d(duration(left, true)));
            float size = Ui.px(home.mode == HomeLayout.COMPACT ? Tokens.LAYOUT_HOME_COMPACT_COUNTDOWN_SIZE
                : left >= 36000 ? Tokens.FONT_SIZE_DISPLAY_L : left >= 3600 ? Tokens.FONT_SIZE_DISPLAY_XL_HOURS : Tokens.LAYOUT_HOME_COUNTDOWN_SIZE);
            if (centered) size = Ui.px(left >= 36000 ? 87 : left >= 3600 ? 96 : 131);
            else if (dial != null) size *= .82f;
            else if (Appearance.surface().modern()) size *= Tokens.SURFACE_MODERN_COUNTDOWN_SCALE;
            if (archCount.getTextSize() != size) { archCount.setTextSize(TypedValue.COMPLEX_UNIT_PX, size); lineHeight(archCount, 1f); }
        }
        if (arch != null) arch.setState(secondsUntil(day.upcomingTime, now) <= Tokens.APPROACH_MIN * 60L ? ArchView.APPROACHING : ArchView.REST);
    }

    private void renderMinute(Date now) {
        readClockFormat();
        clock.setText(time(now, 0.4f));
        gdate.setText(gregorian(now));
        hdate.setText(centered ? t.city() + "  ·  " + hijri(day) : hijri(day));

        String[] names = t.prayerNamesFor(day.friday);
        String label = day.upcomingIndex == PrayerDay.SUNRISE ? t.fajrEnds() : t.nextPrayer(), name = names[day.upcomingIndex];
        String sub2 = "";
        if (day.friday && day.upcomingIndex == PrayerDay.DHUHR) label = t.jumuahLabel();
        if (day.friday) sub2 = t.kahf();
        if (day.ramadan) {
            sub2 = t.suhoorEnds(time(day.suhoorEnd, 1f).toString());
            if (day.upcomingIndex == PrayerDay.MAGHRIB) {
                label = t.iftarIn();
                name = t.iftar();
            }
        }
        if (archLabel != null) {
            archLabel.setText(label);
            if (centered) archLabel.setVisibility(label.equals(t.nextPrayer()) ? View.GONE : View.VISIBLE);
            PrayerIcon.set(archName, day.upcomingIndex, name);
            homePrayerTime.setText(time(day.upcomingTime, .55f));
            archSub.setText(t.city());
            archSub2.setText(t.d(sub2));
            archSub2.setVisibility(sub2.isEmpty() ? View.GONE : View.VISIBLE);
        }

        int[] prayers = HomeLayout.prayers(home.table, day.nowIndex, day.upcomingIndex);
        for (int slot = 0; slot < prayers.length; slot++) {
            int i = prayers[slot];
            if (centered) indicators[slot].setVisibility(i == day.upcomingIndex ? View.VISIBLE : View.INVISIBLE);
            if (i < 0) {
                cell[slot].setBackground(Appearance.prayerPanel(Palette.LAPIS_800));
                cellIcon[slot].setText("");
                cellTag[slot].setText(t.nowTag()); cellName[slot].setText("—"); cellTime[slot].setText("—");
                cell[slot].setContentDescription(t.noCurrentPrayer());
                for (TextView v : new TextView[] {cellTag[slot], cellName[slot], cellTime[slot]}) {
                    v.setTextColor(Palette.MIST_400); v.setTypeface(ui400);
                }
                continue;
            }
            cell[slot].setContentDescription(null);
            String tag = i == day.nowIndex ? t.nowTag() : (i != day.upcomingIndex ? "" : i == PrayerDay.SUNRISE ? t.nextTagSunrise() : t.nextTag());
            if (day.ramadan && i == PrayerDay.FAJR) tag = t.suhoorTag();
            if (day.ramadan && i == PrayerDay.MAGHRIB) tag = t.iftarTag();
            boolean past = i != day.upcomingIndex && !day.times[i].after(now);
            int bg, fg, ring = 0;
            boolean bold;
            if (i == day.upcomingIndex) { bg = 0; fg = Palette.GOLD_400; ring = Palette.GOLD_400; bold = true; }
            else if (past) { bg = Palette.LAPIS_800_60; fg = Palette.MIST_400; bold = false; }
            else { bg = Palette.LAPIS_800; fg = Palette.PLASTER_100; bold = false; }
            GradientDrawable g = Appearance.prayerPanel(bg);
            if (ring != 0) {
                g.setColor((Math.round(255 * Tokens.SURFACE_NEXT_PRAYER_OPACITY) << 24)
                    | (Appearance.surface().panel & 0xffffff));
                g.setStroke(Ui.ipx(3), ring);
            }
            cell[slot].setBackground(centered ? null : g);
            cellTag[slot].setText(tag);
            PrayerIcon.set(cellIcon[slot], i, "");
            if (centered) {
                PrayerIcon.set(cellName[slot], i, names[i]);
                cell[slot].setContentDescription(tag + " " + names[i] + " " + time(day.times[i], 1f));
            } else cellName[slot].setText(names[i]);
            cellTime[slot].setText(time(day.times[i], 0.55f));
            Typeface tf = bold ? ui600 : ui400;
            for (TextView v : new TextView[] {cellIcon[slot], cellTag[slot], cellName[slot], cellTime[slot]}) v.setTextColor(fg);
            cellTag[slot].setTypeface(ui400);
            cellName[slot].setTypeface(tf);
            cellTime[slot].setTypeface(tf);
            if (!t.ar) cellTag[slot].setLetterSpacing(0.2f);
        }
    }

    private void updateWifi() {
        if (wifiName == null) return;
        String ssid = ssid();
        wifiName.setText(ssid == null ? "Wi-Fi" : ssid);
    }

    // ---------------------------------------------------------------- focus

    private void onNodeFocused(int n) {
        if (focusGlow != null) focusGlow.show(nodePackage[n]);
        if (n >= F0 && n < M0) lastFav = n;
        if (Ui.factor(this) > 1.1f) {
            View node = nodes[n];
            node.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                @Override public boolean onPreDraw() {
                    node.getViewTreeObserver().removeOnPreDrawListener(this);
                    if (node.isFocused()) {
                        int edge = Ui.ipx(Tokens.SPACE_4);
                        node.requestRectangleOnScreen(new android.graphics.Rect(0, -edge, node.getWidth(), node.getHeight() + edge), true);
                    }
                    return true;
                }
            });
        }
    }


    // ---------------------------------------------------------------- radio

    /** The header pill: "Radio" with a broadcast icon when off; level bars and "On air" (gold outline) when on. */
    private View radioPill() {
        FocusTile b = new FocusTile(this, 36);
        b.setRest(Palette.LAPIS_800, Palette.LINE_SOFT, 2);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.ipx(28), 0, Ui.ipx(28), 0);
        FrameLayout glyph = new FrameLayout(this);
        radioIcon = new Icon(this, Icon.RADIO, 2f);
        glyph.addView(radioIcon, new FrameLayout.LayoutParams(-1, -1));
        pillBars = new RadioBars(this, 3);
        glyph.addView(pillBars, new FrameLayout.LayoutParams(Ui.ipx(22), Ui.ipx(22), Gravity.CENTER));
        radioLabel = text(ui400, 24, Palette.PLASTER_100);
        radioLabel.setSingleLine(true);
        row.addView(glyph, new LinearLayout.LayoutParams(Ui.ipx(30), Ui.ipx(30)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginStart(Ui.ipx(14));
        radioLabel.setVisibility(Prefs.quickLabels(this) ? View.VISIBLE : View.GONE);
        b.setContentDescription(t.radio());
        row.addView(radioLabel, lp);
        b.addView(row, new FrameLayout.LayoutParams(-2, -1));
        if (centered) {
            b.outlined(true);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            row.setPadding(0, Ui.ipx(26), 0, 0);
            glyph.getLayoutParams().width = glyph.getLayoutParams().height = Ui.ipx(42);
            row.getLayoutParams().width = -1;
            ((LinearLayout.LayoutParams) glyph.getLayoutParams()).gravity = Gravity.CENTER_HORIZONTAL;
            radioLabel.setVisibility(View.VISIBLE);
            radioLabel.setGravity(Gravity.CENTER);
            radioLabel.setEllipsize(TextUtils.TruncateAt.END);
            lp.setMarginStart(0);
            lp.topMargin = Ui.ipx(40);
            lp.width = -1;
        }
        nodes[RADIO] = b;
        b.setLook(f -> styleRadio());
        b.setOnClickListener(v -> showRadioCard());
        return b;
    }

    /** Puts the pill and the open card in step with the radio. */
    void styleRadio() {
        if (radioLabel == null || nodes[RADIO] == null) return;
        int state = Radio.state();
        boolean on = Radio.on(), playing = state == Radio.PLAYING;
        boolean focused = nodes[RADIO].isFocused();
        // The pill keeps to a short word; "retrying" reads as connecting there, the card says more.
        int shown = state == Radio.RETRYING ? Radio.CONNECTING : state;
        radioLabel.setText(on ? t.radioStatus(shown) : t.radio());
        radioIcon.setVisibility(on ? View.GONE : View.VISIBLE);
        pillBars.setVisibility(on ? View.VISIBLE : View.GONE);
        pillBars.setLive(playing);
        int fg = focused ? Palette.LAPIS_900 : Palette.PLASTER_100;
        radioLabel.setTextColor(centered ? (on ? Palette.GOLD_200 : Palette.PLASTER_100) : fg);
        radioIcon.setColor(fg);
        pillBars.setColor(focused ? Palette.LAPIS_900 : Palette.GOLD_400);
        ((FocusTile) nodes[RADIO]).setRest(Palette.LAPIS_800, on ? Palette.GOLD_400_60 : Palette.LINE_SOFT, 2);
        if (radioCard != null) {
            cardStatus.setText(t.join(t.stationWhere(Radio.station(this)), t.radioStatus(state)));
            cardBars.setLive(playing);
            playLabel.setText(on ? t.radioStop() : t.radioPlay());
            cardPlay.setTag(TvControls.INSTANCE.binding(on ? "radio.stop" : "radio.play").require(Widget.BUTTON));
            playIcon.setKind(on ? Icon.STOP : Icon.PLAY);
        }
    }

    /**
     * The card under the pill: the station, its state and live bars; Play/Stop (focused) and Screen off. Back
     * closes it and the radio carries on. Built like the reminder card, in the lapis of the header.
     */
    private void showRadioCard() {
        if (radioCard != null || card != null) return;
        radioCard = new LinearLayout(this);
        radioCard.setOrientation(LinearLayout.VERTICAL);
        radioCard.setPadding(Ui.ipx(36), Ui.ipx(30), Ui.ipx(36), Ui.ipx(30));
        GradientDrawable bg = new GradientDrawable();
        bg.setColors(new int[]{Palette.LAPIS_800, Palette.LAPIS_950});
        bg.setCornerRadius(Ui.px(36));
        bg.setStroke(Ui.ipx(2), Palette.GOLD_400_60);
        radioCard.setBackground(bg);
        radioCard.setClipChildren(false);
        radioCard.setClipToPadding(false);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        cardBars = new RadioBars(this, 5);
        cardBars.setColor(Palette.GOLD_400);
        Icon station = new Icon(this, Icon.RADIO, 1.6f);
        station.setColor(Palette.GOLD_200);
        top.addView(station, new LinearLayout.LayoutParams(Ui.ipx(82), Ui.ipx(82)));
        top.addView(cardBars, new LinearLayout.LayoutParams(Ui.ipx(46), Ui.ipx(34)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        TextView label = caps(text(ui400, 20, Palette.MIST_400));
        label.setText(t.radio());
        TextView title = text(displayBold, 48, Palette.PLASTER_100);
        title.setText(t.station(Radio.station(this)));
        cardStatus = text(ui400, 24, Palette.GOLD_400);
        words.addView(label);
        words.addView(title);
        words.addView(cardStatus);
        lineHeight(title, 1.15f);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(0, -2, 1);
        wlp.setMarginStart(Ui.ipx(28));
        top.addView(words, wlp);
        radioCard.addView(top);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setClipChildren(false);
        playIcon = new Icon(this, Icon.PLAY, 2f);
        playLabel = text(ui400, 24, Palette.PLASTER_100);
        cardPlay = radioButton(playIcon, playLabel, t.radioPlay());
        cardPlay.setOnClickListener(v -> Radio.toggle(this));
        cardDark = radioButton(new Icon(this, Icon.MOON, 2f), text(ui400, 24, Palette.PLASTER_100), t.screenOff());
        cardDark.setOnClickListener(v -> {
            closeRadioCard(true);
            ScreenOffActivity.start(this);
        });
        float r = FocusTile.REACH;
        buttons.addView(cardPlay, new LinearLayout.LayoutParams(-2, Ui.ipx(68 + 2 * r)));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, Ui.ipx(68 + 2 * r));
        dlp.setMarginStart(Ui.ipx(16 - 2 * r));
        buttons.addView(cardDark, dlp);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.topMargin = Ui.ipx(28 - r);
        blp.setMarginStart(-Ui.ipx(r));
        radioCard.addView(buttons, blp);

        // Hangs from the header, end-aligned with the Settings button, over the dates and the prayer strip.
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.ipx(720), -2, Gravity.TOP | Gravity.END);
        lp.setMarginEnd(Ui.ipx(1920 - (Tokens.COURT_X + Tokens.COURT_W)));
        lp.topMargin = Ui.ipx(56 + 72 + 24);
        root.addView(radioCard, lp);
        for (View n : nodes) if (n != null) n.setFocusable(false);
        styleRadio();
        cardPlay.requestFocus();
    }

    /** A 68px pill on the card with an icon: lapis at rest, gold when focused. */
    private FocusTile radioButton(Icon icon, TextView v, String label) {
        FocusTile b = new FocusTile(this, 34);
        b.setRest(Palette.LAPIS_900, Palette.LINE_SOFT, 2);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.ipx(28), 0, Ui.ipx(32), 0);
        v.setText(label);
        row.addView(icon, new LinearLayout.LayoutParams(Ui.ipx(26), Ui.ipx(26)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMarginStart(Ui.ipx(12));
        row.addView(v, lp);
        b.addView(row, new FrameLayout.LayoutParams(-2, -1));
        b.setLook(f -> {
            int c = f ? Palette.LAPIS_900 : Palette.PLASTER_100;
            v.setTextColor(c);
            icon.setColor(c);
        });
        return b;
    }

    private void closeRadioCard(boolean focusPill) {
        if (radioCard == null) return;
        root.removeView(radioCard);
        radioCard = null;
        for (View n : nodes) if (n != null) n.setFocusable(true);
        if (focusPill) nodes[RADIO].requestFocus();
    }

    // ---------------------------------------------------------------- reminder card

    /** "Asr in 13 minutes" at the bottom end, over the apps; it takes focus until Got it, Today's prayers or Back. */
    private void showReminder() {
        if (quickMenu != null) { quickMenu.dismiss(); quickMenu = null; }
        if (card != null) dismissReminder();
        closeRadioCard(false);
        Appearance.load(this);
        Date now = new Date();
        day = new PrayerDay(this, now);
        cardFor = day.nextTime;
        readClockFormat();

        card = reminderCard(day.nextIndex, day.nextTime, now, day.friday);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setClipChildren(false);
        cardOk = cardButton(t.apOk(), true);
        cardOk.setOnClickListener(v -> dismissReminder());
        cardDay = cardButton(t.dayTitle(), false);
        cardDay.setOnClickListener(v -> {
            dismissReminder();
            startSafely(new Intent(this, PrayerDayActivity.class));
        });
        float r = FocusTile.REACH;
        buttons.addView(cardOk, new LinearLayout.LayoutParams(-2, Ui.ipx(68 + 2 * r)));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, Ui.ipx(68 + 2 * r));
        dlp.setMarginStart(Ui.ipx(16 - 2 * r));
        buttons.addView(cardDay, dlp);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.topMargin = Ui.ipx(24 - r);
        blp.setMarginStart(-Ui.ipx(r));
        card.addView(buttons, blp);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.ipx(Prefs.of(this).getBoolean("large_reminder_card", false) ? 880 : 680), -2, Gravity.BOTTOM | Gravity.END);
        lp.setMarginEnd(Ui.ipx(96));
        lp.bottomMargin = Ui.ipx(56);
        root.addView(card, lp);
        for (View n : nodes) if (n != null) n.setFocusable(false);
        cardOk.requestFocus();
    }

    /** A 68px pill on the reminder card, using the same focus colours as Home. */
    private FocusTile cardButton(String label, boolean filled) {
        FocusTile b = new FocusTile(this, 34);
        b.setRest(filled ? Palette.LAPIS_800 : 0, Palette.LINE_SOFT, filled ? 0 : 2);
        TextView v = text(ui400, 24, Palette.PLASTER_100);
        v.setText(label);
        v.setGravity(Gravity.CENTER);
        v.setPadding(Ui.ipx(32), 0, Ui.ipx(32), 0);
        b.addView(v, new FrameLayout.LayoutParams(-2, -1));
        b.setLook(f -> v.setTextColor(f ? Palette.LAPIS_900 : Palette.PLASTER_100));
        return b;
    }

    private void dismissReminder() {
        if (card == null) return;
        root.removeView(card);
        card = null;
        for (View n : nodes) if (n != null) n.setFocusable(true);
        firstApp().requestFocus();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (replacementPackage != null && k == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) { replacementPackage = null; build(); }
            return true;
        }
        // Source, where the firmware leaves it to the app in front (CVTE) and nothing else opens the source menu.
        if (k == KeyEvent.KEYCODE_TV_INPUT) {
            Intent source = new Intent(this, InputsActivity.class);
            if (source != null) {
                if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) {
                    try {
                        startActivity(source.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (RuntimeException failure) {
                        Log.w("MiqatHome", "Remote key target could not be opened", failure);
                    }
                }
                return true;
            }
        }
        if (radioCard != null) {
            if (k == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP) closeRadioCard(true);
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                boolean toEnd = (k == KeyEvent.KEYCODE_DPAD_RIGHT) != rtl;
                if (e.getAction() == KeyEvent.ACTION_DOWN) (toEnd ? cardDark : cardPlay).requestFocus();
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) return true;
            return super.dispatchKeyEvent(e);
        }
        if (card != null) {
            if (k == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP) dismissReminder();
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT) {
                // Got it sits at the start; toward the end is Today's prayers (Left in Arabic).
                boolean toEnd = (k == KeyEvent.KEYCODE_DPAD_RIGHT) != rtl;
                if (e.getAction() == KeyEvent.ACTION_DOWN) (toEnd ? cardDay : cardOk).requestFocus();
                return true;
            }
            if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) return true;
            return super.dispatchKeyEvent(e);
        }
        if (k == KeyEvent.KEYCODE_BACK) {
            // Back on Home returns to the first app and never leaves Home.
            if (e.getAction() == KeyEvent.ACTION_UP) firstApp().requestFocus();
            return true;
        }
        if (k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT
                || k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) move(k);
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    /** The focus map uses logical directions; Arabic swaps Left/Right. */
    private void move(int key) {
        if (rtl && key == KeyEvent.KEYCODE_DPAD_LEFT) key = KeyEvent.KEYCODE_DPAD_RIGHT;
        else if (rtl && key == KeyEvent.KEYCODE_DPAD_RIGHT) key = KeyEvent.KEYCODE_DPAD_LEFT;
        int from = currentNode();
        if (replacementPackage != null) {
            int to = FavouriteChoice.move(from - F0, favouriteCount,
                key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0,
                key == KeyEvent.KEYCODE_DPAD_UP ? -1 : key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : 0, home.columns);
            if (to >= 0) nodes[F0 + to].requestFocus();
            return;
        }
        if (from < 0) { firstApp().requestFocus(); return; }
        if (centered) {
            int to = tv.miqat.core.HomeNavigation.INSTANCE.dockMove(from, favouriteCount, recentCount,
                    false, lastFav, key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0,
                    key == KeyEvent.KEYCODE_DPAD_UP ? -1 : key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : 0);
            boolean recents = recentCount > 0 && (favouriteCount == 0 || to >= M0 && to < ALL);
            if (recents != recentDock) {
                recentDock = recents;
                layoutDock();
            }
            nodes[to].requestFocus();
            return;
        }
        int to = FavouriteChoice.homeMove(from, favouriteCount, recentCount, home.columns, lastFav,
            key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0,
            key == KeyEvent.KEYCODE_DPAD_UP ? -1 : key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : 0);
        if (nodes[to] != null) nodes[to].requestFocus();
    }

    private View firstApp() {
        if (centered && recentDock && favouriteCount > 0) {
            recentDock = false;
            layoutDock();
        }
        View first = nodes[tv.miqat.core.HomeNavigation.INSTANCE.initial(favouriteCount, recentCount)];
        // A mouse/touch app can leave Android in touch mode when Home is pressed.
        first.setFocusableInTouchMode(true);
        return first;
    }

    private int currentNode() {
        View f = getCurrentFocus();
        if (f == null) return -1;
        for (int i = 0; i < NODES; i++) if (nodes[i] == f) return i;
        return -1;
    }

    // ---------------------------------------------------------------- apps

    private boolean readReplacement(Intent intent) {
        String next = intent == null ? null : intent.getStringExtra("replace_favourite");
        if (intent != null) intent.removeExtra("replace_favourite");
        if (next != null && (!Apps.installed(this).contains(next) || Apps.slots(this, t).contains(next))) next = null;
        boolean changed = !java.util.Objects.equals(replacementPackage, next);
        replacementPackage = next;
        return changed;
    }

    private void activateApp(String pkg) {
        if (replacementPackage == null) { if (pkg != null) Apps.launch(this, pkg); return; }
        List<String> current = Apps.slots(this, t);
        int at = current.indexOf(pkg);
        if (at >= 0 && Apps.installed(this).contains(replacementPackage) && !current.contains(replacementPackage))
            Apps.saveFavourites(this, FavouriteChoice.replace(current, at, replacementPackage));
        replacementPackage = null;
        build();
    }

    private String appsKey() {
        return Apps.favourites(this) + "|" + Apps.recent(this) + "|" + Apps.installed(this).toString();
    }
}
