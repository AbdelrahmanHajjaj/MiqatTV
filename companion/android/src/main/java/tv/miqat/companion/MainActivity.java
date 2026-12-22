package tv.miqat.companion;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

import org.json.JSONObject;

import tv.miqat.companion.core.*;
import tv.miqat.ui.AndroidUiBinding.Widget;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Native phone settings and explicit foreground Remote, with optional isolated demo TVs. */
public final class MainActivity extends Activity implements tv.miqat.companion.about.UpdateVisits.Host {
    private static final String TAG = "MiqatMainActivity";
    final CompanionViews views = new CompanionViews(this);
    Catalog catalog;
    TvListUi tvListUi;
    TvRemoteUi remoteUi;
    LgSetup lgSetup;
    PhoneUi phoneUi;
    TvSetup tvSetup;
    TvUpdates tvUpdates;
    PhoneOnboarding onboarding;
    QiblaUi qibla;
    PhoneRadioUi radio;
    private boolean openRadio;
    WidgetUi widgetUi;
    final DemoTv[] tvs = new DemoTv[2];
    final List<LanTv> lanTvs = new ArrayList<>();
    final ExecutorService io = Executors.newFixedThreadPool(2);
    private Future<?> networkTask;
    Phones phones;
    boolean networkBusy, vaultFailed;
    String networkMessage = "working";
    int networkGeneration;
    PairingUi pairingUi;
    boolean phoneForeground;
    static java.lang.ref.WeakReference<MainActivity> resumed=new java.lang.ref.WeakReference<>(null);
    private String shownAdhan="";

    static void refreshTestPreviews() {
        MainActivity a = resumed.get();
        if (a != null && !a.isFinishing() && a.section.equals("tests")) a.render();
    }

    static void showPlayingAdhan() {
        MainActivity a=resumed.get();
        if (PhoneAlertTest.previewing()) refreshTestPreviews();
        if(a==null || a.isFinishing() || !PhonePlayback.scheduled() || !PhonePlayback.outputStarted())return;
        try {
            String id=PhonePlayback.currentId();
            if(!a.shownAdhan.equals(id) && PhoneStore.read(a).value("reminders.full-screen").equals("true")) {
                a.shownAdhan=id;PhonePlayback.openControls(a);
            }
        } catch(Exception unavailable) { android.util.Log.w("Miqat","Cannot open Adhan controls",unavailable); }
    }

    int selected;
    boolean ar;
    String page = "prayers", section = "", query = "";
    TvSettingsUi settingsUi;
    LinearLayout body, actionHost;
    ScrollView scroll;
    FrameLayout contentRoot;
    String renderedLocation = "";
    Toast toast;
    Typeface regular, heading;
    private JSONObject colors;
    int ground, surface, accent, ink, muted;
    /** Accent for controls in the top bar, which joins the dark sky on Home. */
    int barAccent;
    private boolean lightTheme;

    @Override
    protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(localized(base));
    }

    static android.content.Context localized(android.content.Context base) {
        String language = PhoneStore.language(base);
        android.content.res.Configuration config =
                new android.content.res.Configuration(base.getResources().getConfiguration());
        if (!language.equals("system")) {
            Locale locale = new Locale(language);
            config.setLocale(locale);
            config.setLayoutDirection(locale);
        }
        try {
            config.fontScale *= PhoneStore.read(base).number("display.size") / 100f;
        } catch (Exception unavailable) {
            Log.w(TAG, "Locale preferences invalid", unavailable); }
        base = base.createConfigurationContext(config);
        return base;
    }

    @Override
    public void onCreate(Bundle state) {
        lightTheme = lightSaved(this);
        if (lightTheme) setTheme(R.style.Theme_Companion_Light);
        super.onCreate(state);
        try {
            catalog = new Catalog(this);
            tvListUi = new TvListUi(this);
            remoteUi = new TvRemoteUi(this);
            settingsUi = new TvSettingsUi(this);
            String language = prefs().getString("language", "system");
            ar =
                    language.equals("ar")
                            || language.equals("system")
                                    && getResources()
                                            .getConfiguration()
                                            .getLocales()
                                            .get(0)
                                            .getLanguage()
                                            .equals("ar");
            regular = getResources().getFont(R.font.alexandria_regular);
            heading = getResources().getFont(ar ? R.font.amiri_bold : R.font.marcellus_regular);
            setPalette(catalog.data.getJSONObject("colors"));
            for (int i = 0; i < tvs.length; i++) {
                tvs[i] =
                        catalog.demo(
                                i == 0 ? "android" : "lg",
                                decode(prefs().getString("demo-" + i, "{}")));
                tvs[i].setOnline(prefs().getBoolean("online-" + i, true));
            }
            phoneUi = new PhoneUi(this);
            if (state != null) phoneUi.restore(state);
            pairingUi = new PairingUi(this);
            tvSetup = new TvSetup(this);
            tvUpdates = new TvUpdates(this);
            onboarding = new PhoneOnboarding(this);
            qibla = new QiblaUi(this);
            radio = new PhoneRadioUi(this, PhoneData.get(this));
            widgetUi = new WidgetUi(this);
            if (state != null) {
                tvSetup.restore(state);
                tvUpdates.restore(state);
            }
            try {
                phones = new Phones(this);
                for (Phones.Phone phone : phones.read()) addPhone(phone);
            } catch (Exception unavailable) {
                Log.w(TAG, "Phone vault unavailable", unavailable);
                vaultFailed = true;
            }
            if (state != null) {
                selected = state.getInt("selected");
                page = state.getString("page", "prayers");
                if (page.equals("preferences")) page = "phone-settings";
                section = state.getString("section", "");
                query = state.getString("query", "");
                if (selected >= 2) {
                    String pin = state.getString("selected-pin", "");
                    selected = -1;
                    for (int i = 0; i < lanTvs.size(); i++)
                        if (lanTvs.get(i).phone.pin.equals(pin)) selected = i + 2;
                    if (selected < 0) {
                        selected = 0;
                        boolean missingSetupGrant = !vaultFailed && (page.equals("updates")
                                || page.equals("lg-setup") && tvSetup.targetHost != null);
                        page = missingSetupGrant ? "pair" : "tvs";
                        phoneUi.resetNavigation();
                        state = null;
                    }
                }
                if (selected < 2 && !showDemoTvs()
                        && Arrays.asList("overview", "settings", "updates").contains(page)) {
                    page = "tvs";
                    section = "";
                    state = null;
                }
            }
            if (state != null) {
                settingsUi.restore(state);
                if (page.equals("lg-setup")) {
                    lgSetup = new LgSetup(this, tvSetup.channel);
                    lgSetup.restore(state);
                }
            }
            Object retainedPairing = getLastNonConfigurationInstance();
            if (retainedPairing == null && getIntent().getBooleanExtra("prayer-home", false)) {
                page = "prayers";
                section = "";
            }
            boolean widgetConfiguration = widgetUi.configure(getIntent());
            if (isFinishing()) return;
            if (state != null) widgetUi.restore(state);
            if (!widgetConfiguration && state == null && onboarding.shouldStart())
                page = "onboarding";
            openRadio = !widgetConfiguration && (getIntent().getBooleanExtra("phone-radio", false)
                    || state != null && state.getBoolean("radio-popup") || page.equals("radio"));
            if (page.equals("radio")) page = "prayers";
            render();
            pairingUi.resume(retainedPairing);
            settingsUi.resumeEdit();
            for (LanTv tv : lanTvs) {
                if (pairingUi.pairing != null && pairingUi.pairing.endpoint.pin.equals(tv.phone.pin))
                    pairingUi.deferredConnection = tv;
                else connectSavedTv(tv);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Companion catalog could not be loaded", e);
        }
    }

    void connectSavedTv(LanTv tv) {
        io.execute(() -> {
            tv.connect();
            runOnUiThread(() -> {
                if (isDestroyed() || networkBusy) return;
                if (page.equals("overview") && real() == tv && tv.online && tv.remote.length() == 0)
                    remoteUi.readRemote();
                else if (page.equals("tvs") || real() == tv && (page.equals("overview") || page.equals("settings")))
                    render();
            });
        });
    }

    android.content.SharedPreferences prefs() {
        return getSharedPreferences("companion", MODE_PRIVATE);
    }

    static Map<String, String> decode(String json) {
        try {
            JSONObject value = new JSONObject(json);
            Map<String, String> out = new LinkedHashMap<>();
            Iterator<String> keys = value.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                out.put(key, value.getString(key));
            }
            return out;
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid saved demo state", e);
        }
    }

    static String encode(Map<String, String> values) {
        return new JSONObject(values).toString();
    }

    LanTv real() {
        return selected >= 2 && selected - 2 < lanTvs.size() ? lanTvs.get(selected - 2) : null;
    }

    TvSettings backend() {
        return real() == null ? tv() : real();
    }

    boolean online() {
        return real() == null ? tv().getOnline() : real().online;
    }

    String profile() {
        return real() == null ? (selected == 0 ? "android" : "lg") : real().key;
    }

    DemoTv tv() {
        return tvs[selected];
    }

    String name(int i) {
        return i >= 2
                ? lanTvs.get(i - 2).phone.name
                : prefs().getString("name-" + i, t(i == 0 ? "living" : "bedroom"));
    }

    String t(String key) {
        return catalog.label(catalog.data.optJSONObject("text").optJSONObject(key), ar);
    }

    void setPalette(JSONObject palette) {
        paint(palette);
        systemBars(ground, ground);
    }

    /** Colours for the views made next. The system bars keep theirs. */
    void paint(JSONObject palette) {
        colors = palette;
        ground = color("lapis-900");
        surface = color("lapis-800");
        accent = color("gold-400");
        ink = color("plaster-100");
        muted = color("mist-400");
        barAccent = accent;
    }

    // One call covers every supported Android version.
    @SuppressWarnings("deprecation")
    static void systemBars(android.view.Window window, int status, int navigation) {
        window.setStatusBarColor(status);
        window.setNavigationBarColor(navigation);
        View decor = window.getDecorView();
        int flags = decor.getSystemUiVisibility()
                & ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        if (tv.miqat.core.LightPalette.INSTANCE.isLight(status)) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (tv.miqat.core.LightPalette.INSTANCE.isLight(navigation)) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        decor.setSystemUiVisibility(flags);
    }

    private void systemBars(int status, int navigation) {
        systemBars(getWindow(), status, navigation);
    }

    /** Fields, pickers and dialogs take their colours from the Android theme, which needs a new start. */
    void look(boolean light) {
        if (light != lightTheme && !isFinishing() && !isChangingConfigurations()) getWindow().getDecorView().post(this::recreate);
    }

    private static boolean lightSaved(android.content.Context context) {
        try {
            return PhoneStore.read(context).light;
        } catch (Exception unavailable) {
            Log.w(TAG, "Appearance preferences invalid", unavailable);
            return false;
        }
    }

    int color(String key) {
        return Color.parseColor(colors.optString(key));
    }

    String title(JSONObject c) {
        return catalog.label(c.optJSONObject("title"), ar);
    }

    String sectionTitle(String id) {
        if (id.equals("sync")) return t("tv_sync_settings");
        return catalog.label(catalog.data.optJSONObject("sections").optJSONObject(id), ar);
    }

    void addPhone(Phones.Phone phone) throws Exception {
        LanTv next = new LanTv(this, phones, phone, catalog);
        String cache = prefs().getString("cache-" + next.key, null);
        if (cache != null) next.restore(cache);
        catalog.install(next);
        for (int i = 0; i < lanTvs.size(); i++)
            if (lanTvs.get(i).key.equals(next.key)) {
                lanTvs.set(i, next);
                return;
            }
        lanTvs.add(next);
    }

    void cacheReal(LanTv tv) {
        if (!lanTvs.contains(tv)) return;
        try {
            catalog.install(tv);
            if (!tv.cached().getValues().isEmpty())
                prefs().edit().putString("cache-" + tv.key, tv.cache()).apply();
        } catch (Exception invalid) {
            Log.w(TAG, "TV status refresh failed", invalid);
            tv.online = false;
            tv.needsRefresh = true;
        }
    }

    <T> void network(Callable<T> task, Consumer<T> done, Runnable failed) {
        network(task, done, error -> failed.run());
    }

    <T> void network(Callable<T> task, Consumer<T> done, Consumer<Exception> failed) {
        network(task, done, failed, null);
    }

    <T> void network(Callable<T> task, Consumer<T> done, Consumer<Exception> failed, Consumer<T> discarded) {
        if (networkBusy) return;
        networkBusy = true;
        final int generation = ++networkGeneration;
        render();
        networkTask =
                io.submit(() -> {
                    try {
                        T result = task.call();
                        runOnUiThread(() -> {
                            if (isDestroyed() || generation != networkGeneration) {
                                if (discarded != null) discarded.accept(result);
                                return;
                            }
                            networkTask = null;
                            networkBusy = false;
                            networkMessage = "working";
                            done.accept(result);
                        });
                    } catch (Exception error) {
                        Log.w(TAG, "Network task failed", error);
                        runOnUiThread(() -> {
                            if (isDestroyed() || generation != networkGeneration) return;
                            networkTask = null;
                            networkBusy = false;
                            networkMessage = "working";
                            failed.accept(error);
                        });
                    }
                });
    }

    void cancelNetwork() {
        networkGeneration++;
        networkBusy = false;
        networkMessage = "working";
        Future<?> pending = networkTask;
        networkTask = null;
        if (pending != null) pending.cancel(true);
    }

    private boolean canNavigate() {
        return !networkBusy || tvUpdates.checkingIdentity();
    }

    void tab(String target) {
        if (!canNavigate()) return;
        if (page.equals(target)
                && (!Arrays.asList("settings", "phone-settings").contains(target)
                        || section.isEmpty())) return;
        if (tvUpdates.checkingIdentity()) cancelNetwork();
        if (page.equals("updates")) tvUpdates.leave();
        if (phoneUi != null) {
            phoneUi.resetNavigation();
        }
        if (qibla != null) qibla.stop();
        stopAudio();
        if (lgSetup != null) lgSetup.close();
        pairingUi.cancelPairing();
        settingsUi.clearPending();
        widgetUi.leave();
        section = "";
        query = "";
        page = target;
        if (target.equals("settings")) settingsUi.readSettings();
        else if (target.equals("overview")) remoteUi.readRemote();
        render();
    }

    /** Main destinations, in reading order around the prayer page. */
    private enum Destination {
        QIBLA("qibla", "compass", "phone_qibla", "qibla.open"),
        CALENDAR("calendar", "calendar", "phone_calendar_short", "nav.calendar"),
        PRAYER("prayers", "mihrab", "phone_home", "nav.prayers"),
        TVS("tvs", "tv", "tvs", "nav.tvs"),
        SETTINGS("phone-settings", "gear", "phone_settings", "nav.phone-settings");

        final String page, icon, label, tag;

        Destination(String page, String icon, String label, String tag) {
            this.page = page;
            this.icon = icon;
            this.label = label;
            this.tag = tag;
        }

        /** The destination a page belongs to, so its place stays marked on every sub-page. */
        static Destination of(String page) {
            for (Destination destination : values()) if (destination.page.equals(page)) return destination;
            return page.equals("widgets") ? PRAYER : TVS;
        }
    }

    /** Present on every page. Only first-run setup and Android's own widget setup go without it. */
    private void navigation(LinearLayout shell) {
        if (page.equals("onboarding") || widgetUi.configuring()) return;
        LinearLayout nav = new LinearLayout(this);
        nav.setGravity(Gravity.BOTTOM);
        nav.setTag("navigation");
        GradientDrawable material = views.background(surface, 20);
        material.setStroke(views.dp(1), (muted & 0x00ffffff) | 0x33000000);
        // The prayer button rises above the bar inside space the bar already reserves.
        nav.setBackground(new android.graphics.drawable.InsetDrawable(material, 0, views.dp(14), 0, 0));
        nav.setPadding(views.dp(6), 0, views.dp(6), views.dp(4));
        LinearLayout.LayoutParams bar = new LinearLayout.LayoutParams(
                Math.min(getResources().getDisplayMetrics().widthPixels - views.dp(12), views.dp(480)), -2);
        bar.gravity = Gravity.CENTER_HORIZONTAL;
        bar.bottomMargin = views.dp(4);
        shell.addView(nav, bar);
        Destination active = Destination.of(page.equals("widgets") && widgetUi.origin() != null ? widgetUi.origin() : page);
        for (Destination destination : Destination.values()) navigationItem(nav, destination, destination == active);
    }

    private void navigationItem(LinearLayout nav, Destination destination, boolean selected) {
        boolean prayer = destination == Destination.PRAYER;
        int tint = selected ? accent : muted;
        Button item = views.button(nav, t(destination.label), () -> {
            if (settingsUi.hasPending()) confirmDiscard(() -> tab(destination.page));
            else tab(destination.page);
        });
        LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(0, -2, 1);
        slot.setMarginStart(views.dp(1));
        slot.setMarginEnd(views.dp(1));
        item.setLayoutParams(slot);
        item.setMinHeight(views.dp(56));
        item.setPadding(views.dp(2), prayer ? 0 : views.dp(4), views.dp(2), views.dp(4));
        item.setMaxLines(1);
        item.setAutoSizeTextTypeUniformWithConfiguration(8, 11, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        item.setCompoundDrawablesRelative(
                null, prayer ? prayerBadge(selected) : Icons.get(this, destination.icon, tint), null, null);
        item.setCompoundDrawablePadding(views.dp(prayer ? 2 : 4));
        item.setTag(destination.tag);
        item.setContentDescription(t(destination.label));
        item.setSelected(selected);
        item.setTypeface(regular, selected ? Typeface.BOLD : Typeface.NORMAL);
        item.setBackground(
                new RippleDrawable(
                        ColorStateList.valueOf((accent & 0x00ffffff) | 0x33000000),
                        views.background(selected && !prayer ? color("lapis-700") : Color.TRANSPARENT, 16),
                        views.background(Color.WHITE, 16)));
        item.setTextColor(tint);
        item.setEnabled(canNavigate());
        item.setAlpha(item.isEnabled() ? 1f : 0.45f);
    }

    private android.graphics.drawable.Drawable prayerBadge(boolean selected) {
        GradientDrawable disc = views.background(selected ? accent : color("lapis-700"), 24);
        disc.setStroke(views.dp(selected ? 3 : 1), selected ? ground : accent);
        android.graphics.drawable.LayerDrawable badge = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[] {disc, Icons.get(this, "mihrab", selected ? ground : accent)});
        int size = views.dp(48), inset = views.dp(12);
        badge.setLayerInset(1, inset, inset, inset, inset);
        badge.setBounds(0, 0, size, size);
        return badge;
    }

    void notice(String key) {
        if (toast != null) toast.cancel();
        toast = Toast.makeText(this, t(key), Toast.LENGTH_LONG);
        toast.show();
    }

    void info(String title, String message) {
        views.dialog()
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(t("done"), null)
                .show();
    }

    void navigate(String target) {
        if (!page.equals(target) && tvUpdates.checkingIdentity()) cancelNetwork();
        if (page.equals("updates") && !page.equals(target)) tvUpdates.leave();
        if (phoneUi != null) phoneUi.locationUi.cancelLocation();
        if (qibla != null) qibla.stop();
        stopAudio();
        if (lgSetup != null && !target.equals("lg-setup")) lgSetup.close();
        page = target;
        query = "";
        render();
    }

    void render() {
        render(-1, false);
    }

    void render(int restoredScroll, boolean restoreClockFocus) {
        boolean stylePage = page.equals("phone-settings") && section.equals("appearance");
        boolean clockPage = page.equals("phone-settings") && section.equals("clock");
        boolean styling = stylePage || page.equals("onboarding") && onboarding.style();
        // An unapplied choice must not colour the page that follows.
        if (!styling && !clockPage) phoneUi.appearance.leaveEditor();
        phoneUi.palette();
        String location =
                page.equals("onboarding")
                        ? onboarding.locationKey()
                        : page.equals("tv-setup") ? tvSetup.locationKey() : page + ":" + section;
        String previousLocation = renderedLocation;
        int previousY =
                restoredScroll >= 0 ? restoredScroll
                        : scroll != null && location.equals(renderedLocation) ? scroll.getScrollY() : 0;
        renderedLocation = location;
        LinearLayout shell = views.column();
        shell.setBackgroundColor(ground);
        boolean settingsPage = page.equals("phone-settings") && !clockPage && phoneUi.settings != null;
        boolean homeBackground = page.equals("prayers") && phoneUi.settings != null;
        if (page.equals("onboarding")) onboarding.background(shell);
        else if (stylePage) phoneUi.appearance.background(shell, phoneUi.displayedAppearance);
        else if (settingsPage) phoneUi.appearance.settingsBackground(shell, phoneUi.settings);
        else if (homeBackground) phoneUi.appearance.homeBackground(shell, phoneUi.displayedAppearance);
        shell.setLayoutDirection(ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        LinearLayout heading = views.column();
        shell.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        int bodyInset = views.dp(20);
        if (page.equals("tvs")) {
            bodyInset = Math.max(bodyInset,
                    (getResources().getDisplayMetrics().widthPixels - views.dp(560)) / 2);
            int headerInset = bodyInset - views.dp(12);
            heading.setPadding(headerInset, 0, headerInset, 0);
        }
        toolbar(heading, homeBackground);
        if (page.equals("tvs")) tvListUi.renderActions(shell, bodyInset);
        body = views.column();
        body.setPadding(bodyInset, views.dp(4), bodyInset, views.dp(homeBackground ? 8 : 12));
        body.setBackgroundColor(
                page.equals("onboarding") || settingsPage || homeBackground ? Color.TRANSPARENT : ground);
        String screen =
                page.equals("settings") && section.equals("appearance") ? "appearance" : page;
        if (!CompanionContract.INSTANCE.getScreens().contains(screen))
            throw new IllegalStateException("Unknown companion screen: " + screen);
        body.setTag(screen);
        body.setLayoutDirection(ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        scroll = homeBackground ? new PhoneHome.HomeScroll(this) : new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        // The prayer artwork fills its card. Stretching a short Home page to the viewport
        // would let that layer take the timetable's space during the second measurement.
        scroll.setFillViewport(!page.equals("prayers"));
        scroll.addView(body);
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        boolean attachRoot = contentRoot == null;
        if (attachRoot) contentRoot = new FrameLayout(this);
        else contentRoot.removeAllViews();
        contentRoot.addView(shell, new FrameLayout.LayoutParams(-1, -1));
        shell.addOnLayoutChangeListener(
                (view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                    boolean shortLandscape =
                            getResources().getConfiguration().orientation
                                            == android.content.res.Configuration
                                                    .ORIENTATION_LANDSCAPE
                                    && bottom - top < views.dp(260);
                    int visibility = shortLandscape ? View.GONE : View.VISIBLE;
                    if (heading.getVisibility() != visibility)
                        heading.post(() -> heading.setVisibility(visibility));
                    // A landscape keyboard leaves too little height for the form and the bar.
                    View bar = shell.findViewWithTag("navigation");
                    if (bar != null && bar.getVisibility() != visibility)
                        bar.post(() -> bar.setVisibility(visibility));
                });
        if (attachRoot) setContentView(contentRoot);
        ScrollView current = scroll;
        current.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                current.getViewTreeObserver().removeOnPreDrawListener(this);
                if (restoreClockFocus) current.findViewWithTag("phone.display.open-clock").requestFocus();
                // Restore after measurement, before any replacement frame can appear at the top.
                current.scrollTo(0, previousY);
                return true;
            }
        });
        current.addOnLayoutChangeListener(
                (view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                    View focused = getCurrentFocus();
                    if (current == scroll
                            && bottom - top != oldBottom - oldTop
                            && focused instanceof EditText
                            && focused.isAttachedToWindow())
                        focused.requestRectangleOnScreen(
                                new android.graphics.Rect(
                                        0, 0, focused.getWidth(), focused.getHeight()),
                                true);
                });
        actionHost = views.column();
        shell.addView(actionHost, new LinearLayout.LayoutParams(-1, -2));
        if (phoneUi != null && !page.equals("prayers")) phoneUi.home.leave();
        renderPage();
        renderActions(actionHost);
        navigation(shell);
        if (views.motionEnabled() && !location.equals(previousLocation)) {
            body.setAlpha(0f);
            body.animate().alpha(1f).setDuration(160).start();
        }
    }

    private String pageTitle() {
        switch (page) {
            case "tv-setup": return t("tv_setup");
            case "onboarding": return ar ? "ميقات" : "Miqat";
            case "qibla": return t("phone_qibla");
            case "calendar": return t("phone_calendar");
            case "widgets": return t("phone_widgets");
            case "prayers": return t("phone_home");
            case "phone-settings": return phoneUi.sectionTitle();
            case "overview": return t("remote_title");
            case "settings":
                if (section.isEmpty()) return t(page);
                return section.equals("appearance") ? t("appearance_title") : sectionTitle(section);
            default: return t(page);
        }
    }

    private void toolbar(LinearLayout heading, boolean home) {
        try {
            PhoneStore shown = home ? phoneUi.displayedAppearance : null;
            if (shown == null || !shown.light || !phoneUi.appearance.openSky(shown)) {
                toolbar(heading);
                return;
            }
            int page = ground;
            paint(shown.scenic().colors());
            int sky = ground, tint = accent;
            heading.setBackgroundColor(sky);
            toolbar(heading);
            paint(shown.colors());
            barAccent = tint;
            systemBars(sky, page);
        } catch (Exception unavailable) {
            throw new IllegalStateException("Home colours unavailable", unavailable);
        }
    }

    private void toolbar(LinearLayout shell) {
        LinearLayout toolbar = views.horizontal(shell);
        toolbar.setPadding(views.dp(12), views.dp(6), views.dp(12), views.dp(6));
        toolbar.setMinimumHeight(views.dp(page.equals("prayers") ? 56 : 64));
        if (!page.equals("prayers") && !page.equals("tvs"))
            views.iconButton(toolbar, "back", t("back"), this::back).setTag("navigation.back");
        View backButton = toolbar.findViewWithTag("navigation.back");
        if (backButton != null) backButton.setEnabled(canNavigate() || page.equals("pair"));
        if (page.equals("tvs") || page.equals("prayers")) {
            ImageView brand = new ImageView(this);
            brand.setImageResource(R.drawable.miqat_mark);
            // The gold mark fades on a light bar.
            if (tv.miqat.core.LightPalette.INSTANCE.isLight(ground)) brand.setColorFilter(accent);
            brand.setContentDescription(ar ? "ميقات" : "Miqat");
            LinearLayout.LayoutParams mark =
                    new LinearLayout.LayoutParams(views.dp(40), views.dp(40));
            mark.setMarginEnd(views.dp(12));
            toolbar.addView(brand, mark);
        }
        LinearLayout titles = views.column();
        toolbar.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        TextView title =
                views.text(pageTitle(), page.equals("settings") && !section.isEmpty() ? 22 : 26, ink);
        title.setPadding(0, 0, 0, 0);
        title.setTypeface(heading);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (!page.equals("prayers")
                && !(page.equals("onboarding") && onboarding.step() == 0)) titles.addView(title);
        if (page.equals("prayers")) {
            TextView greeting = views.text(t("phone_greeting"), 17, ink);
            greeting.setTypeface(heading);
            greeting.setTag("phone.greeting");
            greeting.setPadding(0, 0, 0, 0);
            titles.addView(greeting);
        }
        if (page.equals("phone-settings") && section.equals("calculation")) {
            title.setTextSize(20);
            phoneUi.locationUi.addDetect(toolbar);
        }
        if (page.equals("prayers")) {
            radio.addHomeControls(toolbar);
            views.iconButton(toolbar, "widgets", t("phone_widgets"), () -> tab("widgets")).setTag("widgets.open");
        }
        if (page.equals("calendar")) phoneUi.calendar.addToday(toolbar);
        String subtitle =
                Arrays.asList("overview", "settings", "updates").contains(page)
                        ? name(selected) + " · " + t(online() ? "connected" : "disconnected")
                        : "";
        if (!subtitle.isEmpty()) {
            TextView secondary = views.text(subtitle, 11, muted);
            secondary.setPadding(0, views.dp(2), 0, 0);
            titles.addView(secondary);
        }
        if (Arrays.asList("overview", "settings").contains(page))
            views.iconButton(
                            toolbar,
                            "refresh",
                            t("refresh"),
                            () -> {
                                if (page.equals("settings")) settingsUi.readSettings();
                                else remoteUi.readRemote();
                            })
                    .setEnabled(!networkBusy);
        if (Arrays.asList("overview", "settings", "updates").contains(page)) {
            LinearLayout tabInset = views.horizontal(shell);
            tabInset.setPadding(views.dp(20), 0, views.dp(20), 0);
            LinearLayout tabs = views.horizontal(tabInset);
            tabs.setPadding(views.dp(2), views.dp(4), views.dp(2), views.dp(4));
            tabs.setBackground(views.background(surface, 20));
            for (String target : new String[] {"overview", "settings"}) {
                Button item =
                        views.button(
                                tabs,
                                t(target.equals("overview") ? "remote_title" : "settings"),
                                () -> tab(target));
                views.flex(item);
                item.setTag("tv-nav." + target);
                item.setSelected(page.equals(target));
                item.setTextColor(page.equals(target) ? ground : muted);
                item.setBackground(new RippleDrawable(
                        android.content.res.ColorStateList.valueOf((accent & 0xffffff) | 0x33000000),
                        views.background(page.equals(target) ? accent : android.graphics.Color.TRANSPARENT, 16), null));
                item.setEnabled(canNavigate());
                if (target.equals("settings")) views.bindAction(item, "open-settings");
            }
        }
    }

    private void renderPage() {
        switch (page) {
            case "prayers":
            case "calendar":
            case "phone-settings":
                phoneUi.render();
                break;
            case "onboarding":
                onboarding.render();
                break;
            case "tv-setup":
                tvSetup.render();
                break;
            case "qibla":
                qibla.render();
                break;
            case "widgets":
                widgetUi.render();
                break;
            case "lg-setup":
                if (lgSetup == null) lgSetup = new LgSetup(this);
                lgSetup.render(body);
                break;
            case "tvs":
                tvListUi.renderTvs();
                break;
            case "overview":
                remoteUi.renderOverview();
                break;
            case "settings":
                settingsUi.renderSettings();
                break;
            case "pair":
                pairingUi.render();
                break;
            case "updates":
                renderUpdates();
                break;
            default:
                throw new IllegalStateException("Unknown screen");
        }
    }

    private void renderActions(LinearLayout shell) {
        boolean editorActions = shell.getChildCount() > 0;
        if (networkBusy && !page.equals("pair")) {
            views.disableContent(body);
            if (editorActions) views.disableContent(shell);
            if (page.equals("lg-setup") && lgSetup != null) lgSetup.progress(shell);
            else if (!(page.equals("settings") && section.equals("sync"))) {
                ProgressBar progress =
                        new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
                progress.setIndeterminate(views.motionEnabled());
                if (!views.motionEnabled()) progress.setProgress(50);
                progress.setIndeterminateTintList(ColorStateList.valueOf(accent));
                progress.setContentDescription(t(networkMessage));
                progress.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
                shell.addView(progress, new LinearLayout.LayoutParams(-1, views.dp(3)));
                if (page.equals("updates") && real() != null && real().phone.profile.equals("android"))
                    views.button(shell, t("cancel"), () -> {
                        tvUpdates.stop();
                        render();
                    }).setTag("tv.update.cancel");
            }
        }
        if (editorActions) return;
        if (phoneUi.appearance.pending()) phoneUi.appearance.footer(shell);
        else if (page.equals("onboarding")) onboarding.footer(shell);
        else if (page.equals("tv-setup")) tvSetup.footer(shell);
        else if (page.equals("lg-setup") && lgSetup != null) lgSetup.footer(shell);
        else if (page.equals("widgets")) widgetUi.footer(shell);
    }

    static TextWatcher watcher(Consumer<String> changed) {
        return new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {}

            public void onTextChanged(CharSequence s, int st, int b, int c) {
                changed.accept(s.toString());
            }

            public void afterTextChanged(Editable e) {}
        };
    }

    boolean showDemoTvs() {
        return BuildConfig.DEBUG && prefs().getBoolean("show-demo", false);
    }

    void languageChoices(LinearLayout parent) {
        java.util.List<Choices.Option> choices = new java.util.ArrayList<>();
        for (String id : tv.miqat.core.UiContract.INSTANCE.choices(PhoneControls.id("display.language", Widget.SEGMENTS)))
            choices.add(new Choices.Option(id, id.equals("en") ? "English" : id.equals("ar") ? "العربية" : t("system")));
        String selected = prefs().getString("language", "system");
        parent.addView(views.text(t(phoneUi.data.actionLabel("display.language")), 14, ink));
        views.segmentedChoices(parent, "phone.language", choices, selected, value -> {
                    if (value.equals(selected)) return;
                    prefs().edit().putString("language", value).apply();
                    recreate();
                });
    }

    @Override
    protected void onActivityResult(int request, int result, android.content.Intent data) {
        super.onActivityResult(request, result, data);
        if (phoneUi != null && (request == PhoneSettingsFiles.OPEN || request == PhoneSettingsFiles.CREATE))
            phoneUi.files.result(request, result == RESULT_OK && data != null ? data.getData() : null);
        if (request == 79 && phoneUi != null)
            phoneUi.sound.audioResult(result == RESULT_OK && data != null ? data.getData() : null);
        if (request == PhoneAppearance.IMPORT_THEME && result == RESULT_OK && data != null && phoneUi != null)
            phoneUi.appearance.importPalette(data.getData());
        if (request == 71 && result == RESULT_OK && data != null) {
            String qr = data.getStringExtra("qr");
            if (qr != null) pairingUi.beginPairing(qr);
        }
        if (request == TvSetup.REQUEST_SETUP && result == RESULT_OK) pairingUi.openAfterSetup();
        if (request == TvSetup.REQUEST_MANAGE_APPS && result == RESULT_OK) tab("pair");
        if (request == AndroidTvUpdateFiles.PICK_APK || request == AndroidTvUpdateFiles.SAVE_APK)
            tvUpdates.fileResult(request, result, data);
        if (request == 73 && result == RESULT_OK && data != null && data.getData() != null) {
            if (lgSetup == null) lgSetup = new LgSetup(this);
            lgSetup.select(data.getData());
        }
    }

    @Override
    public Object onRetainNonConfigurationInstance() {
        return pairingUi == null ? null : pairingUi.retain();
    }

    void renderUpdates() {
        if (real() != null) {
            tvUpdates.render();
            return;
        }
        body.addView(views.text(t("update_info"), 16, ink));
        views.bindAction(
                        views.button(
                                body,
                                t("simulate_update"),
                                () ->
                                        views.dialog()
                                                .setTitle(t("update_confirm"))
                                                .setMessage(t("demo"))
                                                .setNegativeButton(t("cancel"), null)
                                                .setPositiveButton(
                                                        t("done"),
                                                        (d, w) ->
                                                                info(
                                                                        t("updates"),
                                                                        t("update_done")))
                                                .show()),
                        "simulate-update")
                .setEnabled(tv().getOnline());
    }

    void playAudio(String voice) {
        if (PhonePlayback.scheduled()) {
            notice("phone_stop_first");
            return;
        }
        if (!PhoneAlarms.notifications(this)) {
            phoneUi.open("health");
            return;
        }
        startForegroundService(
                PhonePlayback.intent(this, 0, voice, true, "preview:" + System.nanoTime()));
    }

    void stopAudio() {
        PhonePlayback.stopPreview(this);
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.getBooleanExtra("prayer-home", false)) tab("prayers");
        openRadio = intent.getBooleanExtra("phone-radio", false);
    }

    static void refreshRadio() {
        MainActivity activity = resumed.get();
        if (activity != null && activity.page.equals("prayers")) activity.radio.refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed=new java.lang.ref.WeakReference<>(this);
        if (phoneUi != null) {
            phoneUi.locationUi.background.resume();
            PhoneAlarms.rebuild(this);
            if (page.equals("prayers")
                    || page.equals("phone-settings")
                    || page.equals("onboarding")
                    || page.equals("widgets")
                    || page.equals("calendar")
                    || page.equals("qibla")) render();
            phoneUi.home.start();
            phoneUi.locationUi.refreshTravel();
        }
        if (openRadio && !page.equals("onboarding")) {
            openRadio = false;
            getIntent().removeExtra("phone-radio");
            tab("prayers");
            if (page.equals("prayers")) radio.show();
        }
        getWindow().getDecorView().post(MainActivity::showPlayingAdhan);
        getWindow().getDecorView().post(onboarding::requestLocation);
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == 75) {
            onboarding.notificationResult();
            PhoneAlarms.rebuild(this);
            render();
        }
        if (request == 78 && phoneUi != null) phoneUi.locationUi.locationPermissionResult();
        if (request == QiblaUi.LOCATION_PERMISSION && qibla != null) qibla.locationPermissionResult();
        if ((request == 80 || request == 81) && phoneUi != null)
            phoneUi.locationUi.background.result(request);
    }

    @Override
    protected void onStart() {
        super.onStart();
        phoneForeground = true;
        pairingUi.schedulePoll();
        if (phoneUi != null) phoneUi.checkForUpdates();
        if (page.equals("updates") || lgSetup != null && page.equals("lg-setup")) render();
    }

    @Override public boolean showUpdateResult() {
        return phoneUi != null && phoneUi.showUpdateResultOnFocus();
    }

    private boolean checkedReleaseNotes;

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused || phoneUi == null || showUpdateResult()) return;
        if (checkedReleaseNotes || page.equals("onboarding")
                || android.appwidget.AppWidgetManager.ACTION_APPWIDGET_CONFIGURE.equals(getIntent().getAction())) return;
        checkedReleaseNotes = true;
        phoneUi.showReleaseNotesAfterUpdate();
    }

    @Override
    protected void onPause() {
        if(resumed.get()==this)resumed.clear();
        if (phoneUi != null) phoneUi.locationUi.background.pause();
        super.onPause();
    }

    @Override
    protected void onStop() {
        phoneForeground = false;
        if (phoneUi != null) phoneUi.stop();
        if (qibla != null) qibla.stop();
        pairingUi.pause();
        stopAudio();
        if (lgSetup != null) lgSetup.stop();
        if (tvUpdates != null) tvUpdates.stop();
        if (toast != null) toast.cancel();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (radio != null) radio.dismiss();
        pairingUi.cancelPairing();
        if (lgSetup != null) lgSetup.close();
        if (isFinishing() && tvUpdates != null) tvUpdates.leave();
        io.shutdownNow();
        super.onDestroy();
    }

    void confirmDiscard(Runnable next) {
        views.dialog()
                .setMessage(t("discard"))
                .setNegativeButton(t("cancel"), null)
                .setPositiveButton(t("discard_yes"), (d, w) -> next.run())
                .show();
    }

    void back() {
        if (phoneUi != null) phoneUi.locationUi.cancelLocation();
        if (!canNavigate() && !page.equals("pair")) return;
        stopAudio();
        if (page.equals("widgets") && widgetUi.cancel()) return;
        if (page.equals("onboarding")) {
            onboarding.back();
            return;
        }
        if (page.equals("tv-setup") || page.equals("lg-setup")) {
            tvSetup.back();
            return;
        }
        if (page.equals("widgets")) {
            tab(widgetUi.origin());
            return;
        }
        if (page.equals("qibla") || page.equals("calendar")) {
            tab("prayers");
            return;
        }
        if (page.equals("phone-settings") && phoneUi.back()) return;
        if (page.equals("phone-settings") && !section.isEmpty()) {
            phoneUi.pending = "";
            section = "";
            render();
            return;
        }
        if (page.equals("phone-settings") || page.equals("tvs")) {
            tab("prayers");
            return;
        }
        if (page.equals("prayers")) {
            finish();
            return;
        }
        if (page.equals("pair")) {
            pairingUi.cancelPairing();
            navigate("tvs");
            return;
        }
        if (settingsUi.hasPending() && settingsUi.editor == null) {
            settingsUi.clearPending();
            render();
            return;
        }
        if (page.equals("settings") && !section.isEmpty()) {
            section = "";
            query = "";
            render();
        } else if (page.equals("settings") || page.equals("updates")) navigate("overview");
        else if (!page.equals("tvs")) navigate("tvs");
        else finish();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        back();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (tvSetup != null) tvSetup.save(state);
        if (tvUpdates != null) tvUpdates.save(state);
        if (phoneUi != null) phoneUi.save(state);
        if (widgetUi != null) widgetUi.save(state);
        state.putBoolean("radio-popup", radio != null && radio.popup != null && radio.popup.isShowing());
        state.putInt("selected", selected);
        state.putString("page", page);
        state.putString("section", section);
        state.putString("query", query);
        if (real() != null) state.putString("selected-pin", real().phone.pin);
        settingsUi.saveState(state);
        if (lgSetup != null) lgSetup.save(state);
    }
}
