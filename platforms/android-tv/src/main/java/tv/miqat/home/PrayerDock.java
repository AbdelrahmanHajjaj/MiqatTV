package tv.miqat.home;

import android.accessibilityservice.AccessibilityService;
import android.content.*;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;
import android.widget.*;
import java.util.Date;

/** One small, non-focusable tab; only an explicitly opened panel receives remote navigation. */
final class PrayerDock {
    private final AccessibilityService service;
    private final WindowManager wm;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final Runnable timeout = this::collapse;
    private View window;
    private String foreground = "", screen = "", page = "";
    private boolean returnToDock;
    private TextView next;
    private final TextView[] times = new TextView[6], names = new TextView[6], tags = new TextView[6];
    private final View[] cells = new View[6];
    private long shownMinute = -1;
    private String shownPrefs = "";
    private final SharedPreferences.OnSharedPreferenceChangeListener changed = (p, key) -> {
        if ("ui_scale".equals(key)) {
            if (page.isEmpty()) { remove(); update(new Date(), asleep()); }
            else open(page, returnToDock);
        }
        else if ("dock_mode".equals(key) || "dock_position".equals(key)) collapse();
        else if (Prefs.DOCK_TIMEOUT.equals(key)) resetTimeout();
        else if ("quick_labels".equals(key) && "dock".equals(page)) open("dock", true);
    };
    private final BroadcastReceiver power = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) hide(); }
    };

    PrayerDock(AccessibilityService service) {
        this.service = service; wm = service.getSystemService(WindowManager.class);
        Prefs.of(service).registerOnSharedPreferenceChangeListener(changed);
        service.registerReceiver(power, new IntentFilter(Intent.ACTION_SCREEN_OFF));
    }

    void stop() {
        hide(); Prefs.of(service).unregisterOnSharedPreferenceChangeListener(changed);
        service.unregisterReceiver(power);
    }

    void onWindow(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || event.getPackageName() == null) return;
        String pkg = event.getPackageName().toString(), cls = String.valueOf(event.getClassName());
        // Overlay widgets and transient volume dialogs do not replace the app underneath.
        if (cls.startsWith("android.widget.") || cls.startsWith("android.view.") || cls.endsWith("Dialog")) return;
        if (!pkg.equals(foreground) || !cls.equals(screen)) hide();
        foreground = pkg; screen = cls;
        update(new Date(), asleep());
    }

    private boolean asleep() {
        PowerManager pm = service.getSystemService(PowerManager.class);
        return pm != null && !pm.isInteractive();
    }

    private String mode() { return Prefs.of(service).getString("dock_mode", "hidden"); }

    void toggle() {
        if (!page.isEmpty()) { collapse(); return; }
        if ("off".equals(mode())) {
            Toast.makeText(service, Screen.loadText(service).dockDisabled(), Toast.LENGTH_SHORT).show(); return;
        }
        open("dock", true);
    }

    void inputs() { open("inputs", false); }

    void hide() { remove(); page = ""; }

    private void remove() {
        timer.removeCallbacks(timeout);
        if (window != null) try { wm.removeView(window); } catch (RuntimeException failure) { android.util.Log.w("MiqatDock", "Prayer bar window could not be removed", failure); }
        window = null; next = null; java.util.Arrays.fill(times, null); java.util.Arrays.fill(names, null);
        java.util.Arrays.fill(tags, null); java.util.Arrays.fill(cells, null);
        shownMinute = -1;
    }

    private void collapse() { hide(); update(new Date(), asleep()); }

    private void resetTimeout() {
        timer.removeCallbacks(timeout);
        if (window == null || !"dock".equals(page)) return;
        int seconds = Prefs.dockTimeout(service);
        if (seconds > 0) timer.postDelayed(timeout, seconds * 1000L);
    }

    private void back() {
        if (!"dock".equals(page) && returnToDock) open("dock", true); else collapse();
    }

    private void open(String which, boolean fromDock) {
        remove(); page = which; returnToDock = fromDock;
        Ui.init(service);
        FrameLayout root = new FrameLayout(service) {
            @Override public boolean dispatchKeyEvent(KeyEvent e) {
                if (window == this && e.getAction() == KeyEvent.ACTION_DOWN) resetTimeout();
                if (e.getKeyCode() == KeyEvent.KEYCODE_BACK || e.getKeyCode() == KeyEvent.KEYCODE_ESCAPE) {
                    if (e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled()) back();
                    return true;
                }
                return super.dispatchKeyEvent(e);
            }
        };
        View content = "inputs".equals(which) ? QuickMenus.inputs(service, this::hide)
            : content();
        root.setClipChildren(false); root.setClipToPadding(false);
        root.addView(Ui.sizedPanel(content));
        int width = "dock".equals(which) ? Ui.ipx(Tokens.LAYOUT_PRAYER_DOCK_WIDTH)
            : Math.round(Ui.ipx(Tokens.LAYOUT_QUICK_MENU_WIDTH) * Ui.factor(service));
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        attach(root, width, Math.min(root.getMeasuredHeight(), Ui.ipx(Tokens.LAYOUT_QUICK_MENU_MAX_HEIGHT)), true, fromDock);
        QuickMenus.focusFirst(content);
        update(new Date(), asleep());
        resetTimeout();
    }

    private View content() {
        Text t = Screen.loadText(service);
        LinearLayout panel = QuickMenus.panel(service, null);
        GradientDrawable bar = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Palette.LAPIS_800, Palette.LAPIS_950});
        bar.setCornerRadius(Ui.px(32));
        bar.setStroke(Ui.ipx(1), Palette.LINE_SOFT);
        panel.setBackground(bar);
        panel.setPadding(Ui.ipx(Tokens.SPACE_4), Ui.ipx(Tokens.LAYOUT_PRAYER_DOCK_PADDING_BLOCK), Ui.ipx(Tokens.SPACE_4), Ui.ipx(Tokens.LAYOUT_PRAYER_DOCK_PADDING_BLOCK));
        panel.setOrientation(LinearLayout.HORIZONTAL); panel.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout prayers = new LinearLayout(service);

        for (int i = 0; i < 6; i++) {
            LinearLayout prayer = new LinearLayout(service); prayer.setOrientation(LinearLayout.VERTICAL);
            prayer.setPadding(Ui.ipx(Tokens.SPACE_2), Ui.ipx(Tokens.LAYOUT_PRAYER_DOCK_CELL_PADDING_BLOCK), Ui.ipx(Tokens.SPACE_2), Ui.ipx(Tokens.LAYOUT_PRAYER_DOCK_CELL_PADDING_BLOCK));
            cells[i] = prayer;
            tags[i] = QuickMenus.text(service, "", Tokens.FONT_SIZE_COMPACT_TAG, Palette.PLASTER_100); prayer.addView(tags[i]);
            names[i] = QuickMenus.text(service, "", Tokens.FONT_SIZE_COMPACT_LABEL, Palette.PLASTER_100); prayer.addView(names[i]);
            times[i] = QuickMenus.text(service, "", Tokens.FONT_SIZE_CONTROL, Palette.PLASTER_100); prayer.addView(times[i]);
            for (TextView text : new TextView[] {tags[i], names[i], times[i]}) text.setIncludeFontPadding(false);
            Screen.showDescenders(tags[i]);
            names[i].setSingleLine(true); names[i].setEllipsize(android.text.TextUtils.TruncateAt.END);
            times[i].setSingleLine(true);
            LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -2, 1); cell.setMarginEnd(Ui.ipx(Tokens.SPACE_1));
            prayers.addView(prayer, cell);
        }
        panel.addView(prayers, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout buttons = new LinearLayout(service); buttons.setClipChildren(false); buttons.setClipToPadding(false);
        buttons.setGravity(Gravity.END);
        buttons.setPaddingRelative(Ui.ipx(Tokens.SPACE_2), 0, 0, 0);
        String[] labels = {t.home(), t.inputsTitle(), "Wi-Fi", t.settings()};
        int[] icons = {Icon.HOME, Icon.INPUT, Icon.WIFI, Icon.GEAR};
        Runnable[] actions = {
            () -> { hide(); InputSources.launch(service, new Intent(service, MainActivity.class)); },
            () -> open("inputs", true), () -> { hide(); SystemScreens.wifi(service); },
            () -> { hide(); InputSources.launch(service, new Intent(service, SettingsActivity.class)); }
        };
        for (int i = 0; i < labels.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Ui.ipx(Tokens.LAYOUT_PRAYER_DOCK_BUTTON_SIZE)); lp.setMarginEnd(Ui.ipx(Tokens.SPACE_1));
            buttons.addView(QuickMenus.iconButton(service, labels[i], icons[i], Prefs.quickLabels(service), actions[i]), lp);
        }
        FocusTile minimize = new FocusTile(service, Tokens.RADIUS_QUICK_BUTTON);
        minimize.setRest(Palette.LAPIS_800, Palette.LINE_SOFT, Tokens.BORDER_THIN);
        minimize.setContentDescription(t.collapseDock());
        Icon minus = new Icon(service, Icon.MINUS, Tokens.BORDER_CHIP_WIDTH);
        minimize.addView(minus, new FrameLayout.LayoutParams(Ui.ipx(Tokens.LAYOUT_QUICK_MENU_ICON_SIZE), Ui.ipx(Tokens.LAYOUT_QUICK_MENU_ICON_SIZE), Gravity.CENTER));
        minimize.setLook(f -> minus.setColor(f ? Palette.LAPIS_900 : Palette.PLASTER_100));
        minimize.setOnClickListener(v -> collapse());
        buttons.addView(minimize, new LinearLayout.LayoutParams(Ui.ipx(Tokens.LAYOUT_PRAYER_DOCK_BUTTON_SIZE), Ui.ipx(Tokens.LAYOUT_PRAYER_DOCK_BUTTON_SIZE)));
        panel.addView(buttons, new LinearLayout.LayoutParams(-2, -2));
        return panel;
    }

    void update(Date now, boolean asleep) {
        if (asleep) { hide(); return; }
        if (page.isEmpty()) {
            if (!DockPolicy.tab(mode(), foreground, screen, false)) { remove(); return; }
            if (window == null) {
                Ui.init(service);
                LinearLayout tab = QuickMenus.panel(service, null);
                tab.setPadding(Ui.ipx(Tokens.SPACE_4), Ui.ipx(Tokens.LAYOUT_PRAYER_DOCK_CELL_PADDING_BLOCK), Ui.ipx(Tokens.SPACE_4), Ui.ipx(Tokens.LAYOUT_PRAYER_DOCK_CELL_PADDING_BLOCK));
                next = QuickMenus.text(service, "", Tokens.FONT_SIZE_COMPACT_LABEL, Palette.PLASTER_100); next.setGravity(Gravity.CENTER); tab.addView(next);
                attach(Ui.sizedPanel(tab), Ui.ipx(Tokens.LAYOUT_PRAYER_DOCK_WIDTH), WindowManager.LayoutParams.WRAP_CONTENT, false, true);
            }
        }
        if (next == null && times[0] == null) return;
        String prefs = Prefs.key(service);
        if (shownMinute == now.getTime()/60000 && shownPrefs.equals(prefs)) return;
        shownMinute = now.getTime()/60000; shownPrefs = prefs;
        PrayerDay day = new PrayerDay(service, now);
        Text t = Screen.loadText(service);
        String[] names = t.prayerNamesFor(day.friday);
        if (next != null) PrayerIcon.set(next, day.upcomingIndex, names[day.upcomingIndex] + t.sep() + Screen.clock(t, day.upcomingTime, Prefs.clock24(service), 1f, day.zone));
        for (int i = 0; i < times.length; i++) if (times[i] != null) {
            PrayerIcon.set(this.names[i], i, names[i]);
            times[i].setText(Screen.clock(t, day.times[i], Prefs.clock24(service), 1f, day.zone));
            boolean current = i == day.nowIndex, upcoming = i == day.upcomingIndex;
            boolean past = !upcoming && !day.times[i].after(now);
            int color = current ? Palette.LAPIS_900 : upcoming ? Palette.GOLD_400 : past ? Palette.MIST_400 : Palette.PLASTER_100;
            GradientDrawable cell = new GradientDrawable(); cell.setCornerRadius(Ui.px(Tokens.RADIUS_CELL));
            cell.setColor(current ? Palette.PLASTER_100 : upcoming ? Palette.LAPIS_700 : 0);
            cell.setStroke(Ui.ipx(upcoming ? Tokens.BORDER_CHIP_WIDTH : Tokens.BORDER_THIN), upcoming ? Palette.GOLD_400 : 0);
            cells[i].setBackground(cell);
            tags[i].setText(current ? t.nowTag() : !upcoming ? "" : i == PrayerDay.SUNRISE ? t.nextTagSunrise() : t.nextTag());
            tags[i].setTextColor(color); this.names[i].setTextColor(color); times[i].setTextColor(color);
        }
    }

    private void attach(View view, int width, int height, boolean interactive, boolean dockPosition) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(width, height,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | (interactive ? 0 : WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
            PixelFormat.TRANSLUCENT);
        boolean bottom = dockPosition && !"top".equals(Prefs.of(service).getString("dock_position", "bottom"));
        lp.gravity = (bottom ? Gravity.BOTTOM : Gravity.TOP) | Gravity.getAbsoluteGravity(Gravity.END, Screen.loadText(service).ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        lp.x = Ui.ipx(dockPosition ? 0 : Tokens.SPACE_SAFE_INLINE); lp.y = Ui.ipx(dockPosition ? 0 : Tokens.LAYOUT_QUICK_MENU_TOP);
        lp.setTitle("Miqat prayer bar");
        try { wm.addView(view, lp); window = view; }
        catch (RuntimeException unavailable) {
            android.util.Log.w("MiqatDock", "Prayer bar window unavailable", unavailable);
            page = ""; next = null;
        }
    }
}
