package tv.miqat.home;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.graphics.Typeface;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * What every Miqat screen shares: language and digit settings, fonts, design-px placement, the clock format,
 * a once-a-second tick, and the mihrab arch with its crown, next prayer and countdown.
 */
abstract class Screen extends Activity {

    final Handler tick = new Handler(Looper.getMainLooper());

    Text t;
    boolean rtl;
    boolean h24;
    Typeface ui400, ui500, ui600, display, displayBold, sacred;
    FrameLayout root;
    private FrameLayout viewport;
    ArchView arch;
    TextView archLabel, archName, archCount, archSub, archSub2;
    /** {@link Prefs#key} when the screen was last built. */
    private String builtSettings;
    private String backgroundKey;
    private boolean interior;

    private final Runnable everySecond = new Runnable() {
        @Override
        public void run() {
            if (root != null && backgroundKey != null) {
                String key = Appearance.backgroundKey(Screen.this);
                if (!key.equals(backgroundKey)) {
                    setPageBackground(interior ? interiorBackground() : Appearance.background(Screen.this));
                    backgroundKey = key;
                }
            }
            onTick();
            long now = System.currentTimeMillis();
            tick.postDelayed(this, 1000 - (now % 1000) + 5);
        }
    };

    /** Builds the whole screen into a fresh {@link #root}; called again when the language changes. */
    abstract void build();

    LinearLayout reminderCard(int prayer, Date at, Date now, boolean friday) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.ipx(36), Ui.ipx(32), Ui.ipx(36), Ui.ipx(32));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColors(new int[]{Palette.LAPIS_800, Palette.LAPIS_950});
        bg.setCornerRadius(Ui.px(34));
        bg.setStroke(Ui.ipx(2), Palette.GOLD_400_60);
        card.setBackground(bg);
        card.setClipChildren(false);
        card.setClipToPadding(false);

        String[] names = t.prayerNamesFor(friday);
        TextView label = caps(text(ui400, 20, Palette.GOLD_400));
        label.setText(t.apLabel());
        boolean largeCard = Prefs.of(this).getBoolean("large_reminder_card", false);
        TextView title = text(displayBold, largeCard ? 66 : 52, Palette.PLASTER_100);
        PrayerIcon.set(title, prayer, t.apTitle(names[prayer], Reminders.minutesLeft(at, now), duration(secondsUntil(at, now), false)));
        TextView sub = text(ui400, largeCard ? 30 : 24, Palette.MIST_400);
        sub.setText(t.apSub(time(at, 1f)));
        card.addView(label);
        card.addView(title);
        card.addView(sub);
        lineHeight(title, 1.15f);
        ((LinearLayout.LayoutParams) sub.getLayoutParams()).topMargin += Ui.ipx(6);
        return card;
    }

    /** Once a second while the screen is in front. */
    abstract void onTick();

    boolean companionEditing() { return false; }

    /** Screens for a dark room keep the dark palette in light mode. */
    boolean alwaysDark() { return false; }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Appearance.darkScreen(alwaysDark());
        Ui.init(this);
        loadSettings(getIntent());
        build();
    }

    /** The TV's language changed (the manifest keeps the activity alive for it); rebuild if Miqat follows it. */
    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        Apps.invalidate();
        boolean wasAr = t.ar;
        loadSettings(null);
        if (t.ar != wasAr) build();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Appearance.darkScreen(alwaysDark());
        Appearance.load(this);
        // Back from Miqat Settings with something changed: rebuild in the new language, place or method.
        if (builtSettings != null && !builtSettings.equals(Prefs.key(this))) {
            loadSettings(null);
            build();
        }
        tick.removeCallbacks(everySecond);
        everySecond.run();
    }

    @Override
    protected void onPause() {
        tick.removeCallbacks(everySecond);
        Appearance.darkScreen(false);
        super.onPause();
    }

    private final android.content.BroadcastReceiver appChanges = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            Apps.invalidate();
            if (Screen.this instanceof MainActivity || Screen.this instanceof AllAppsActivity) build();
        }
    };
    @Override protected void onStart() {
        super.onStart();
        android.content.IntentFilter filter = new android.content.IntentFilter();
        filter.addAction(Intent.ACTION_PACKAGE_ADDED); filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        filter.addAction(Intent.ACTION_PACKAGE_CHANGED); filter.addAction(Intent.ACTION_PACKAGE_REPLACED);
        filter.addDataScheme("package");
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(appChanges, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(appChanges, filter);
    }
    @Override protected void onStop() { unregisterReceiver(appChanges); super.onStop(); }

    // ---------------------------------------------------------------- settings

    /**
     * Language and digits. "locale" is "system" (default: Arabic only when the TV's language is Arabic), "ar" or
     * "en"; "digits" is "auto" (Eastern in Arabic, Western in English), "eastern" or "western". Set in Miqat
     * Settings, or for testing: `adb shell am start -n tv.miqat.home/.MainActivity --es locale ar|en|system`.
     *
     * @return whether a setting changed since the screen was built: by the intent, or while it was away (Miqat
     *     Settings, or the phone installer through SetupProvider) and Home brought it back through onNewIntent
     */
    boolean loadSettings(Intent i) {
        Appearance.load(this);
        SharedPreferences p = prefs();
        String built = builtSettings;
        boolean changed = false;
        if (i != null && i.hasExtra("locale")) {
            p.edit().putString("locale", i.getStringExtra("locale")).apply();
            changed = true;
        }
        if (i != null && i.hasExtra("digits")) {
            p.edit().putString("digits", i.getStringExtra("digits")).apply();
            changed = true;
        }
        t = loadText(this);
        rtl = t.ar;
        builtSettings = Prefs.key(this);
        return changed || (built != null && !built.equals(builtSettings));
    }

    /** The saved language and digits, for screens and for the screensaver, which is not an Activity. */
    static Text loadText(Context c) {
        SharedPreferences p = c.getSharedPreferences("miqat", MODE_PRIVATE);
        String locale = p.getString("locale", "system");
        boolean ar = "system".equals(locale)
            ? "ar".equals(c.getResources().getConfiguration().getLocales().get(0).getLanguage())
            : "ar".equals(locale);
        Text t = new Text(ar, tv.miqat.core.DisplayText.INSTANCE.easternDigits(Prefs.digits(c), ar));
        Prefs.City city = Prefs.city(c);
        t.cityName = ar ? city.ar : city.en;
        return t;
    }

    /**
     * The direction the viewer faces when watching, in degrees from true north (read once from a phone compass
     * while facing the TV); -1 until it is set.
     */
    int facing() {
        return prefs().getInt("facing", -1);
    }

    void setFacing(int degrees) {
        prefs().edit().putInt("facing", degrees).apply();
    }

    SharedPreferences prefs() {
        return getSharedPreferences("miqat", MODE_PRIVATE);
    }

    // ---------------------------------------------------------------- shared layout

    /** Fonts for the current language, and an empty root laid out in its direction over the star lattice. */
    /** Interior screens use a still, shaded version of the same artwork as Home. */
    void newRoot() {
        newRoot(false);
        interior = true;
        backgroundKey = Appearance.backgroundKey(this);
        root.setBackground(interiorBackground());
    }

    private android.graphics.drawable.Drawable interiorBackground() {
        android.graphics.drawable.Drawable scene = Appearance.signature()
                ? Appearance.skyline(new PrayerDay(this, new Date()).upcomingIndex)
                : Appearance.background(this);
        return new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{scene, new android.graphics.drawable.ColorDrawable(
                        (Palette.LAPIS_950 & 0xffffff) | 0x99000000)});
    }

    void newRoot(boolean appearanceBackground) {
        interior = false;
        viewport = null;
        ui400 = getResources().getFont(R.font.alexandria_regular);
        ui500 = getResources().getFont(R.font.alexandria_medium);
        ui600 = getResources().getFont(R.font.alexandria_semibold);
        display = getResources().getFont(t.ar ? R.font.amiri_regular : R.font.marcellus_regular);
        displayBold = t.ar ? getResources().getFont(R.font.amiri_bold) : display;
        sacred = getResources().getFont(R.font.amiri_regular);

        root = new FrameLayout(this);
        root.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        if (appearanceBackground) root.setBackground(Appearance.background(this));
        backgroundKey = appearanceBackground ? Appearance.backgroundKey(this) : null;
        root.setClipChildren(false);
    }

    @Override public void setContentView(View view) {
        if (view != root) { super.setContentView(view); return; }
        viewport = root;
        float factor = Ui.factor(this);
        if (factor != 1f) {
            viewport = new FrameLayout(this) {
                @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                    super.onLayout(changed, left, top, right, bottom);
                    root.setPivotX(root.getWidth() / 2f); root.setPivotY(root.getHeight() / 2f);
                    if (factor > 1f) fitPage(factor);
                }
            };
            viewport.setLayoutDirection(root.getLayoutDirection());
            android.graphics.drawable.Drawable background = root.getBackground();
            root.setBackground(null);
            viewport.setBackground(background);
            root.setScaleX(factor); root.setScaleY(factor);
            viewport.addView(root, new FrameLayout.LayoutParams(-1, -1));
        }
        super.setContentView(viewport);
    }

    /** Appearance changes keep artwork on the unscaled viewport. */
    void setPageBackground(android.graphics.drawable.Drawable background) {
        (viewport == null ? root : viewport).setBackground(background);
    }

    /** Modal backdrops cover the viewport while their contents retain the global UI scale. */
    void fullOverlay(FrameLayout overlay) {
        float factor = Ui.factor(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER);
        if (factor != 1f) {
            int width = root.getWidth() > 0 ? root.getWidth() : Ui.ipx(1920);
            int height = root.getHeight() > 0 ? root.getHeight() : getResources().getDisplayMetrics().heightPixels;
            lp.width = Math.round(width / factor); lp.height = Math.round(height / factor);
        }
        root.addView(overlay, lp);
    }

    /** Fit native root groups after measurement, preserving their internal spacing and maximum focus rings. */
    private void fitPage(float factor) {
        float edge = Ui.px(Tokens.SPACE_2) / factor;
        RectF available = new RectF(root.getWidth() * (1 - 1 / factor) / 2 + edge,
            root.getHeight() * (1 - 1 / factor) / 2 + edge, root.getWidth(), root.getHeight());
        available.right -= available.left; available.bottom -= available.top;
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            if (child.getVisibility() == View.GONE || !(child instanceof ViewGroup || child instanceof TextView || child instanceof ArchView)) continue;
            RectF bounds = focusBounds(child);
            bounds.offset(child.getLeft() + child.getTranslationX(), child.getTop() + child.getTranslationY());
            if (bounds.width() <= available.width()) child.offsetLeftAndRight(Math.round(Math.max(available.left - bounds.left, Math.min(0, available.right - bounds.right))));
            if (bounds.height() <= available.height()) child.offsetTopAndBottom(Math.round(Math.max(available.top - bounds.top, Math.min(0, available.bottom - bounds.bottom))));
        }
    }

    private RectF focusBounds(View view) {
        RectF bounds = new RectF(0, 0, view.getWidth(), view.getHeight());
        if (view instanceof FocusTile) {
            float growth = (((FocusTile) view).focusedScale() - 1) / 2;
            bounds.inset(-view.getWidth() * growth, -view.getHeight() * growth);
        } else if (view instanceof ViewGroup && !(view instanceof android.widget.ScrollView)) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child.getVisibility() == View.GONE) continue;
                RectF inner = focusBounds(child);
                inner.offset(child.getLeft() + child.getTranslationX() - group.getScrollX(), child.getTop() + child.getTranslationY() - group.getScrollY());
                bounds.union(inner);
            }
        }
        return bounds;
    }

    private tv.miqat.ui.Stillwater.Dial dayDial;

    /** Today keeps the verse above the dial and calculation details below it. */
    void buildDayCountdown() {
        dayDial = new tv.miqat.ui.Stillwater.Dial(Palette.LAPIS_950, Palette.GOLD_400, Prefs.counterclockwise(this));
        FrameLayout plate = new FrameLayout(this);
        plate.setBackground(dayDial);
        place(plate, 94, 336, 604, 604);

        TextView verse = text(sacred, 32, Palette.GOLD_400);
        verse.setText(SacredText.PRAYER_VERSE);
        verse.setGravity(Gravity.CENTER_HORIZONTAL);
        verse.setTextDirection(View.TEXT_DIRECTION_RTL);
        lineHeightPixels(verse, Ui.ipx(32 * 1.55f));
        place(verse, 156, 104, 480, ViewGroup.LayoutParams.WRAP_CONTENT);

        TextView ref = text(ui400, 20, Palette.MIST_400);
        ref.setText(t.ref());
        ref.setGravity(Gravity.CENTER_HORIZONTAL);
        place(ref, 156, 294, 480, ViewGroup.LayoutParams.WRAP_CONTENT);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setGravity(Gravity.CENTER_HORIZONTAL);
        archLabel = caps(text(ui400, 22, Palette.MIST_400));
        archName = text(displayBold, 74, Palette.GOLD_400);
        archCount = text(display, 118, Palette.PLASTER_100);
        archCount.setTextDirection(View.TEXT_DIRECTION_LTR);
        archCount.setFontFeatureSettings("tnum");
        archSub = text(ui400, 24, Palette.MIST_400);
        archSub2 = text(ui400, 24, Palette.MIST_400);
        for (TextView v : new TextView[] {archLabel, archName, archCount, archSub, archSub2}) {
            v.setGravity(Gravity.CENTER_HORIZONTAL);
            info.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        ((LinearLayout.LayoutParams) archSub.getLayoutParams()).topMargin = Ui.ipx(18);
        ((LinearLayout.LayoutParams) archSub2.getLayoutParams()).topMargin = 0;
        lineHeight(archName, 1.15f);
        lineHeight(archCount, 1f);
        info.setClipChildren(false);
        place(info, 136, 458, 520, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    void renderDayCountdown(PrayerDay day, Date now) {
        long left = secondsUntil(day.upcomingTime, now);
        archCount.setText(t.d(duration(left, true)));
        float countSize = Ui.px(left >= 3600 ? 100 : 118);
        if (archCount.getTextSize() != countSize) {
            archCount.setTextSize(TypedValue.COMPLEX_UNIT_PX, countSize);
            lineHeight(archCount, 1f);
        }
        dayDial.remaining(1 - tv.miqat.core.PrayerRules.INSTANCE.intervalProgress(
                day.intervalStart, day.upcomingTime.getTime(), now.getTime()));
    }

    static long secondsUntil(Date when, Date now) {
        return Math.max(0, (when.getTime() - now.getTime() + 999) / 1000);
    }

    /** mm:ss under an hour; above it h:mm:ss, or h:mm without seconds. Western digits; pass through t.d(). */
    static String duration(long seconds, boolean withSeconds) {
        long h = seconds / 3600, m = (seconds % 3600) / 60, s = seconds % 60;
        if (h == 0) return String.format(Locale.US, "%02d:%02d", m, s);
        return withSeconds ? String.format(Locale.US, "%d:%02d:%02d", h, m, s) : String.format(Locale.US, "%d:%02d", h, m);
    }

    /** "Wednesday 21 October 2026" in the screen's language and digits. */
    String gregorian(Date now) {
        return gregorian(now, Prefs.zone(this));
    }

    String gregorian(Date now, TimeZone zone) {
        Locale dateLocale = t.ar ? Locale.forLanguageTag("ar-EG-u-nu-latn") : Locale.UK;
        return t.d(format(now, "EEEE d MMMM yyyy", dateLocale, zone));
    }

    /** "10 Jumada al-Ula 1448 AH". */
    String hijri(PrayerDay day) {
        return t.d(day.hijriDay + " " + t.hijriMonths()[day.hijriMonth] + " " + day.hijriYear + t.hijriSuffix());
    }

    /**
     * A clock time in the 12/24-hour format from Miqat Settings, by default the TV's own (Settings → Date & time);
     * call {@link #readClockFormat()} first. In 12-hour the marker (ص/م, AM/PM) is drawn at markerScale of the digits; 1 for running text.
     */
    CharSequence time(Date d, float markerScale) {
        return clock(t, d, h24, markerScale, Prefs.zone(this));
    }

    static String format(Date date, String pattern, Locale locale, TimeZone zone) {
        SimpleDateFormat formatter = new SimpleDateFormat(pattern, locale);
        formatter.setTimeZone(zone);
        return formatter.format(date);
    }

    static CharSequence clock(Text t, Date d, boolean h24, float markerScale, TimeZone zone) {
        if (h24) return t.d(format(d, "HH:mm", Locale.US, zone));
        String hm = t.d(format(d, "h:mm", Locale.US, zone));
        Calendar c = Calendar.getInstance(zone);
        c.setTime(d);
        SpannableString s = new SpannableString(hm + " " + t.ampm(c.get(Calendar.AM_PM) == Calendar.AM));
        if (markerScale != 1f) s.setSpan(new RelativeSizeSpan(markerScale), hm.length(), s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    void readClockFormat() {
        h24 = Prefs.clock24(this);
    }

    /** The connected Wi-Fi network's name, or null when there is none or it can't be read. */
    @SuppressWarnings("deprecation")
    String ssid() {
        String ssid = null;
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo info = wm == null ? null : wm.getConnectionInfo();
            if (info != null) ssid = info.getSSID();
        } catch (SecurityException failure) {
            Log.w("MiqatScreen", "Wi-Fi name is unavailable", failure);
        }
        if (ssid == null || ssid.isEmpty() || "<unknown ssid>".equals(ssid)) return null;
        if (ssid.length() > 1 && ssid.startsWith("\"") && ssid.endsWith("\"")) ssid = ssid.substring(1, ssid.length() - 1);
        return ssid;
    }

    void startSafely(Intent i) {
        try {
            startActivity(i);
        } catch (ActivityNotFoundException | SecurityException failure) {
            Log.w("MiqatScreen", "Screen could not be opened", failure);
        }
    }

    // ---------------------------------------------------------------- helpers

    static android.graphics.drawable.GradientDrawable round(int color, float radiusDesignPx) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(Ui.px(radiusDesignPx));
        return d;
    }

    TextView text(Typeface tf, float sizeDesignPx, int color) {
        TextView v = new TextView(this);
        v.setTypeface(tf);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, Ui.px(sizeDesignPx));
        v.setTextColor(color);
        return v;
    }

    /**
     * CSS line-height for a single line already in a LinearLayout: the glyph box is centred in a line box of
     * lh × size. Android keeps the font's full ascent and descent instead, which for Amiri is far taller than the
     * design, so negative margins take back the difference. Safe to call again after the text size changes.
     */
    static void lineHeightPixels(TextView v, int height) {
        v.setLineSpacing(height - v.getPaint().getFontMetricsInt(null), 1f);
    }

    static void lineHeight(TextView v, float lh) {
        v.setIncludeFontPadding(false);
        android.graphics.Paint.FontMetricsInt fm = v.getPaint().getFontMetricsInt();
        int half = Math.round((v.getTextSize() * lh - (fm.descent - fm.ascent)) / 2);
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
        Object base = v.getTag();
        int[] b = base instanceof int[] ? (int[]) base : new int[] {lp.topMargin, lp.bottomMargin};
        v.setTag(b);
        lp.topMargin = b[0] + half;
        lp.bottomMargin = b[1] + half;
        v.setLayoutParams(lp);
    }

    /** Room for dots below the line, as in "ينتهي", which a line without font padding cuts off. Moves nothing. */
    static void showDescenders(TextView v) {
        int room = Math.round(v.getTextSize() * .35f);
        v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), v.getPaddingBottom() + room);
        ((ViewGroup.MarginLayoutParams) v.getLayoutParams()).bottomMargin -= room;
    }

    /** English caps labels get 0.2em tracking; Arabic is never letter-spaced. */
    TextView caps(TextView v) {
        if (!t.ar) v.setLetterSpacing(0.2f);
        return v;
    }

    /** Places a view at a design rect, measured from the start edge, so Arabic mirrors it. */
    void place(View v, float x, float y, float w, float h) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size(w), size(h), Gravity.TOP | Gravity.START);
        lp.setMarginStart(Ui.ipx(x));
        lp.topMargin = Ui.ipx(y);
        root.addView(v, lp);
    }

    /** Places a view measured from the end edge; a focus tile grows by the ring's reach. */
    void placeEnd(View v, float endInset, float y, float w, float h) {
        float r = v instanceof FocusTile ? FocusTile.REACH : 0;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
            w < 0 ? (int) w : size(w + 2 * r), size(h + 2 * r), Gravity.TOP | Gravity.END);
        lp.setMarginEnd(Ui.ipx(endInset - r));
        lp.topMargin = Ui.ipx(y - r);
        root.addView(v, lp);
    }

    /** Places a focus tile by its design rect; the view grows by the ring's reach on each side. */
    void placeTile(FocusTile v, float x, float y, float w, float h) {
        float r = FocusTile.REACH;
        place(v, x - r, y - r, w + 2 * r, h + 2 * r);
    }

    static int size(float designPx) {
        return designPx < 0 ? (int) designPx : Ui.ipx(designPx);
    }
}
