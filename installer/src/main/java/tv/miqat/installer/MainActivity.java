package tv.miqat.installer;

import tv.miqat.companion.core.AndroidPackageUpdate;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import io.github.muntashirakon.adb.AdbPairingRequiredException;

/**
 * The installer, one screen at a time in three stages: Prepare (turning on debugging on the TV), Connect (finding
 * the TV, then "Allow debugging?" or a pairing code) and Install (download, install, the setup from
 * tools/install.sh). Every screen is the same frame: stage bar, arch, title, lead, content, and the actions pinned
 * to the bottom.
 */
public abstract class MainActivity extends Activity {
    InstallerPalette palette = InstallerPalette.DEFAULT;

    @FunctionalInterface
    protected interface WirelessCodeAuthorization {
        boolean consume() throws Exception;
    }

    protected abstract WirelessCodeAuthorization verifyPairedTarget(String host) throws Exception;

    protected abstract String verifiedPairingPin(String host) throws IOException;

    protected abstract void repairPairedInstallation(String host, PairedAndroidUpdate.MatchedInstallation match) throws Exception;

    protected abstract String pairedConnectInstruction() throws Exception;

    protected abstract boolean verifiedLegacyPairing(String host) throws IOException, org.json.JSONException;

    protected abstract PairedAndroidUpdate.Version publicUpdateVersion(PublicRelease.Asset asset) throws Exception;

    protected abstract String manualUpdateInstruction(boolean stable, String version) throws IOException, org.json.JSONException;

    protected InstallerPalette createPalette() { return InstallerPalette.DEFAULT; }

    static final int PREPARE = 0, CONNECT = 1, INSTALL = 2, PERSONAL = 3;

    final ExecutorService work = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Finder finder, pairFinder;
    private Adb adb;
    public static final String EXTRA_SETUP_HOST = "setup-host";
    public static final String EXTRA_PAIRED_PIN = "paired-tv-pin";
    public static final String EXTRA_LOCAL_SOURCE = "local-source";
    public static final int RESULT_UPDATE_CONNECTION = RESULT_FIRST_USER + 1;
    private String manageHost;
    private String targetHost;
    private ManualTvUpdate manualUpdate;
    private Bundle restoringManualUpdate;
    private String restoredLocalSource;
    private android.net.Uri manualDestination;
    private CleanupUi cleanup;

    private LinearLayout stages, footer;
    LinearLayout content;
    private ScrollView scroll;
    Hero hero;
    private int stage;
    /** What Back does on this screen; null while it must not be interrupted. */
    Runnable back;
    /**
     * Bumped whenever the user moves to another screen, so a worker that finishes afterwards (a connect that
     * succeeds after the user went Back) leaves the screen alone.
     */
    volatile int gen;
    /** The TV list on the find screen, refreshed as the finder hears from TVs. */
    private LinearLayout tvList;
    private View help;

    /** Embedded hosts may also honor their own reduced-motion preference. */
    public boolean motionEnabled(){return android.animation.ValueAnimator.areAnimatorsEnabled();}

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        palette = createPalette();
        Ui.init(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Ui.palette(this).ground);
        getWindow().setNavigationBarColor(Ui.palette(this).ground);

        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.palette(this).ground);
        stages = Ui.row(this);
        stages.setPadding(dp(20), dp(18), dp(20), dp(6));
        root.addView(stages, Ui.wide(this, 0));
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        content = Ui.column(this);
        content.setPadding(dp(20), dp(4), dp(20), dp(24));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        footer = Ui.column(this);
        footer.setPadding(dp(20), dp(8), dp(20), dp(20));
        root.addView(footer, Ui.wide(this, 0));
        setContentView(root);

        hero = new Hero(this);
        finder = new Finder(this, tvs -> runOnUiThread(() -> showTvs(tvs)));

        manageHost = getIntent().getStringExtra("manage-tv-apps");
        targetHost = manageHost == null ? getIntent().getStringExtra(EXTRA_SETUP_HOST) : manageHost;
        if (state != null && state.containsKey("manualUpdate")) {
            restoringManualUpdate = state.getBundle("manualUpdate");
            restoredLocalSource = state.getString("manualSource");
            String destination = state.getString("manualDestination");
            if (destination != null) manualDestination = android.net.Uri.parse(destination);
            restoreManualUpdate();
            return;
        }
        if (manageHost != null) {
            int port = PairedAndroidUpdate.rememberedPort(this, manageHost, getIntent().getStringExtra(EXTRA_PAIRED_PIN));
            if (port > 0) typed(manageHost + ":" + port); else showFind();
        }
        else if(getIntent().getBooleanExtra("choose-local",false)){showGuide();chooseLocal();}
        else if(getIntent().getBooleanExtra("prepared",false))showFind();
        else showGuide();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        Bundle selection = manualUpdate == null ? restoringManualUpdate : manualUpdate.save();
        if (selection != null) {
            state.putBundle("manualUpdate", selection);
            state.putString("manualSource", localApk == null ? restoredLocalSource : localApk.getName());
            if (manualDestination != null) state.putString("manualDestination", manualDestination.toString());
        }
    }

    private void restoreManualUpdate() {
        Bundle selection = restoringManualUpdate;
        int generation = gen;
        frame(INSTALL, Hero.Mode.TV, getString(R.string.manual_update_title), getString(R.string.install_check_package));
        work.execute(() -> {
            try {
                ManualTvUpdate restored = ManualTvUpdate.restore(this, selection, targetHost, getIntent().getStringExtra(EXTRA_PAIRED_PIN));
                post(generation, () -> {
                    manualUpdate = restored;
                    restoringManualUpdate = null;
                    if (manualDestination == null) renderManualUpdate(); else exportManualUpdate();
                });
            } catch (IOException | org.json.JSONException error) {
                Log.w("MiqatInstaller", "Could not restore the selected TV update", error);
                post(generation, this::unavailableManualUpdate);
            }
        });
    }

    private void unavailableManualUpdate() {
        gen++;
        restoringManualUpdate = null;
        manualDestination = null;
        frame(INSTALL, Hero.Mode.PROBLEM, getString(R.string.manual_update_title), getString(R.string.manual_update_save_failed));
        stages.setVisibility(View.GONE);
        back = this::finish;
        foot(Ui.secondary(this, getString(R.string.cancel), v -> finish()));
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (back != null) back.run();
    }

    @Override
    protected void onStop() {
        if (cleanup != null) cleanup.pause();
        super.onStop();
    }

    void openCleanup(Tv target, boolean setup, Runnable done) {
        cleanup = new CleanupUi(this, target, setup, done);
        cleanup.open();
    }

    @Override
    protected void onDestroy() {
        gen++;
        stopFinders();
        work.shutdownNow();
        if (isFinishing() && manualUpdate != null) {
            ManualUpdatePackage candidate = manualUpdate.candidate;
            new Thread(() -> {
                try {
                    candidate.discard();
                } catch (IOException failure) {
                    Log.w("MiqatInstaller", "Could not remove the finished manual update package", failure);
                }
            }).start();
        }
        if (adb != null) {
            Adb a = adb;
            new Thread(() -> { try { a.disconnect(); } catch (IOException failure) { Log.w("MiqatInstaller", "Could not disconnect from the TV", failure); } }).start();
        }
        super.onDestroy();
    }

    // Prepare

    private void showGuide() {
        stopFinders();
        frame(PREPARE, Hero.Mode.TV, getString(R.string.guide_title), getString(R.string.guide_lead));
        TextView both = Ui.chip(this, getString(R.string.guide_both), false);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.gravity = Gravity.CENTER_HORIZONTAL;
        bp.topMargin = dp(12);
        content.addView(both, bp);
        add(step(1, R.string.g1_title, 0, Ui.tvText(this, R.string.tv_about_en, R.string.tv_about_ar)), 18);
        add(step(2, R.string.g2_title, R.string.g2_body, Ui.tvText(this, R.string.tv_build_en, R.string.tv_build_ar)), 10);
        add(step(3, R.string.g3_title, R.string.g3_body, Ui.tvText(this, R.string.tv_dev_en, R.string.tv_dev_ar),
                Ui.tvText(this, R.string.tv_usb_en, R.string.tv_usb_ar),
                Ui.small(this, getString(R.string.g3_wireless)),
                Ui.tvText(this, R.string.tv_wireless_en, R.string.tv_wireless_ar)), 10);
        add(step(4, R.string.g4_title, R.string.g4_body), 10);
        add(Ui.small(this,getString(localApk==null?R.string.public_download_help:R.string.local_package_selected)),12);
        foot(Ui.secondary(this, getString(R.string.advanced_setup), v -> new AlertDialog.Builder(this)
            .setTitle(R.string.advanced_setup).setItems(new String[]{getString(R.string.choose_local_apk),getString(R.string.use_public_download)}, (d,which) -> {
                if(which==1){localApk=null;showGuide();}
                else chooseLocal();
            }).show()));
        foot(Ui.primary(this, getString(R.string.guide_ready), v -> go(this::showFind)));
        recoveryActions();
        back = this::finish;
    }

    private void chooseLocal(){
        startActivityForResult(new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
            .setType("application/vnd.android.package-archive").addCategory(android.content.Intent.CATEGORY_OPENABLE),81);
    }

    private void leavePreparation(){
        if(getIntent().getBooleanExtra("prepared",false))finish();else go(this::showGuide);
    }

    /** A numbered card: its title, then what to find on the TV (in both languages), with the detail after the first. */
    private View step(int n, int title, int body, View... tv) {
        LinearLayout card = Ui.card(this);
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.TOP);
        row.addView(Ui.badge(this, number(n)));
        LinearLayout words = Ui.column(this);
        words.setPaddingRelative(dp(14), dp(3), 0, 0);
        words.addView(Ui.label(this, getString(title)));
        for (int i = 0; i < tv.length; i++) {
            words.addView(tv[i], Ui.wide(this, 8));
            if (i == 0 && body != 0) words.addView(Ui.small(this, getString(body)), Ui.wide(this, 8));
        }
        if (tv.length == 0 && body != 0) words.addView(Ui.small(this, getString(body)), Ui.wide(this, 8));
        row.addView(words, Ui.fill(this));
        card.addView(row);
        return card;
    }

    // Connect: finding the TV

    private void showFind() {
        if(getIntent().getBooleanExtra("choose-local",false)&&localApk==null){chooseLocal();return;}
        stopFinders();
        back = manageHost == null ? this::leavePreparation : this::finish;
        if (Finder.phoneAddress(this) == null) {
            frame(CONNECT, Hero.Mode.PROBLEM, getString(R.string.not_wifi_title), getString(R.string.not_wifi));
            foot(Ui.primary(this, getString(R.string.try_again), v -> go(this::showFind)));
            foot(Ui.secondary(this, getString(R.string.back), v -> back.run()));
            return;
        }
        frame(CONNECT, Hero.Mode.SEARCH, getString(manageHost == null ? R.string.find_title : R.string.cleanup_manage),
                getString(manageHost == null ? R.string.find_lead : R.string.cleanup_reconnect));
        LinearLayout heading = Ui.row(this);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(14), dp(14));
        sp.setMarginEnd(dp(8));
        heading.addView(Timeline.spinner(this), sp);
        heading.addView(Ui.text(this, getString(R.string.found_heading), Ui.palette(this).muted, 13, Ui.medium()));
        add(heading, 22);
        tvList = Ui.column(this);
        add(tvList, 0);
        LinearLayout h = Ui.card(this);
        h.addView(Ui.label(this, getString(R.string.help_title)));
        h.addView(Ui.small(this, getString(R.string.help_body)), Ui.wide(this, 8));
        h.setVisibility(View.GONE);
        help = h;
        add(h, 8);
        add(addressCard(), 20);
        int g = gen;
        // Help only once a search has had time to turn something up.
        main.postDelayed(() -> {
            if (g == gen && help != null && tvList != null && tvList.getChildCount() == 0) {
                help.setAlpha(motionEnabled()?0f:1f);
                help.setVisibility(View.VISIBLE);
                if(motionEnabled())help.animate().alpha(1f).setDuration(300).start();
            }
        }, 8000);
        if (manageHost == null) finder.start(); else finder.startWireless();
    }

    private void showTvs(List<Finder.Tv> tvs) {
        if (tvList == null || tvList.getParent() == null) return;
        tvList.removeAllViews();
        for (Finder.Tv t : tvs) {
            if (targetHost != null && !targetHost.equals(t.host)) continue;
            if (t.classic == 0 && t.tls == 0 && t.pairing == 0) continue;
            tvList.addView(tvCard(t), Ui.wide(this, tvList.getChildCount() == 0 ? 8 : 10));
        }
        if (help != null && tvList.getChildCount() > 0) help.setVisibility(View.GONE);
    }

    private View tvCard(Finder.Tv t) {
        LinearLayout card = Ui.row(this);
        GradientDrawable bg = Ui.round(Ui.palette(this).surface, 18, this);
        bg.setStroke(dp(1), Ui.alpha(Ui.palette(this).accent, 0x66));
        Ui.pressable(card, bg, Ui.alpha(Ui.palette(this).accent, 0x33));
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.addView(new TvGlyph(this), new LinearLayout.LayoutParams(dp(48), dp(48)));

        LinearLayout words = Ui.column(this);
        words.setPaddingRelative(dp(14), 0, dp(8), 0);
        words.addView(Ui.small(this, getString(R.string.tv_found)));
        TextView host = Ui.latin(Ui.text(this, t.host, Ui.palette(this).ink, 18, Ui.semibold()));
        host.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        words.addView(host, Ui.wide(this, 2));
        if (t.tls > 0) words.addView(door(R.string.badge_wireless, t.tls, true), Ui.wide(this, 6));
        if (t.classic > 0) words.addView(door(R.string.badge_network, t.classic, false), Ui.wide(this, 4));
        if (t.pairing > 0) words.addView(door(R.string.badge_pair, t.pairing, true), Ui.wide(this, 4));
        card.addView(words, Ui.fill(this));

        TextView chevron = Ui.text(this, "›", Ui.palette(this).accent, 26, Ui.medium());
        card.addView(chevron);
        card.setOnClickListener(v -> go(() -> connect(t.host, t.tls, t.classic)));
        return card;
    }

    /** "● Wireless debugging · 41234": a way into the TV and its port. */
    private View door(int name, int port, boolean accent) {
        LinearLayout row = Ui.row(this);
        View dot = new View(this);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(accent ? Ui.palette(this).accent : Ui.palette(this).muted);
        dot.setBackground(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(6), dp(6));
        lp.setMarginEnd(dp(8));
        row.addView(dot, lp);
        row.addView(Ui.text(this, getString(name), accent ? Ui.palette(this).accentLight : Ui.palette(this).muted, 13, Ui.medium()));
        TextView p = Ui.latin(Ui.text(this, "·  " + number(port), Ui.palette(this).muted, 13, Ui.medium()));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        pp.setMarginStart(dp(8));
        row.addView(p, pp);
        return row;
    }

    /**
     * The TV's address, typed: "192.168.1.50" checks every port, "192.168.1.50:41234" goes straight there. The
     * last address that worked is filled in, so a second run is one tap.
     */
    private View addressCard() {
        LinearLayout card = Ui.card(this);
        card.addView(Ui.label(this, getString(R.string.manual_title)));
        card.addView(Ui.small(this, getString(R.string.manual_body)), Ui.wide(this, 6));
        LinearLayout row = Ui.row(this);
        EditText field = new EditText(this);
        field.setHint(R.string.manual_hint);
        field.setHintTextColor(Ui.alpha(Ui.palette(this).muted, 0x80));
        field.setTextColor(Ui.palette(this).ink);
        field.setTextSize(16);
        field.setTypeface(Ui.medium());
        field.setSingleLine();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
        field.setBackground(Ui.round(Ui.palette(this).ground, 12, this));
        field.setPadding(dp(14), dp(12), dp(14), dp(12));
        Ui.latin(field);
        if (manageHost != null) field.setText(String.join(":", manageHost, Integer.toString(Finder.CLASSIC_PORT)));
        else field.setText(targetHost == null ? getPreferences(MODE_PRIVATE).getString("last_tv", "") : targetHost);
        row.addView(field, Ui.fill(this));
        TextView go = Ui.primary(this, getString(R.string.connect), v -> typed(field.getText().toString()));
        go.setMinHeight(dp(46));
        go.setPadding(dp(18), dp(10), dp(18), dp(10));
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        gp.setMarginStart(dp(10));
        row.addView(go, gp);
        field.setOnEditorActionListener((v, action, e) -> {
            typed(field.getText().toString());
            return true;
        });
        card.addView(row, Ui.wide(this, 12));
        return card;
    }

    private void typed(String text) {
        String s = text.trim().replace(" ", "");
        if (s.isEmpty()) return;
        int colon = s.lastIndexOf(':');
        String address = colon > 0 ? s.substring(0, colon) : s;
        if ((manageHost != null && colon <= 0) || (targetHost != null && !targetHost.equals(address))) {
            fieldMismatch();
            return;
        }
        if (colon > 0) {
            int port = port(s.substring(colon + 1));
            if (port == 0) return;
            if (port == Finder.CLASSIC_PORT) go(() -> connect(address, 0, port));
            else go(() -> connect(address, port, 0));
        } else {
            go(() -> scan(s));
        }
    }

    private void fieldMismatch() {
        android.widget.Toast.makeText(this, R.string.cleanup_reconnect, android.widget.Toast.LENGTH_LONG).show();
    }

    /** No port given: try 5555 and every port Wireless debugging may use. */
    private void scan(String host) {
        this.host = host;
        stopFinders();
        frame(CONNECT, Hero.Mode.SEARCH, getString(R.string.scanning_title), getString(R.string.scanning, host));
        foot(Ui.secondary(this, getString(R.string.back), v -> go(this::showFind)));
        back = () -> go(this::showFind);
        int g = gen;
        work.execute(() -> {
            try {
                WirelessCodeAuthorization authorization = targetHost == null ? null : verifyPairedTarget(host);
                Adb a = transport();
                List<Integer> open = Finder.scanPorts(host);
                if (g != gen) return;
                for (int port : open) {
                    if (port == Finder.CLASSIC_PORT) continue;
                    // Wireless debugging answers a stranger with "pairing required"; anything else isn't ADB.
                    a.setTimeout(5, TimeUnit.SECONDS);
                    try {
                        a.disconnect();
                        if (a.connect(host, port)) {
                            connected(g, port, a);
                            return;
                        }
                    } catch (AdbPairingRequiredException e) {
                        Log.i("MiqatInstaller", "Pairing is required", e);
                        post(g, () -> showPair(host, port, authorization));
                        return;
                    } catch (Exception notAdb) {
                        Log.i("MiqatInstaller", "Port is not an ADB endpoint", notAdb);
                    } finally {
                        a.setTimeout(90, TimeUnit.SECONDS);
                    }
                }
                if (open.contains(Finder.CLASSIC_PORT)) {
                    post(g, () -> connect(host, 0, Finder.CLASSIC_PORT));
                    return;
                }
                fail(g, getString(R.string.scan_none, host));
            } catch (Exception e) {
                Log.w("MiqatInstaller", "Could not scan for the TV", e);
                fail(g, getString(R.string.error_connect, message(e)));
            }
        });
    }

    /** Wireless debugging first (no prompt on the TV once paired), then classic with "Allow debugging?". */
    private void connect(String host, int tls, int classic) {
        this.host = host;
        stopFinders();
        frame(CONNECT, Hero.Mode.SEARCH, getString(R.string.connecting_title), getString(R.string.connecting, host));
        back = manualUpdate == null ? () -> go(this::showFind) : null;
        if (back != null) foot(Ui.secondary(this, getString(R.string.back), v -> back.run()));
        int g = gen;
        work.execute(() -> {
            Adb a;
            WirelessCodeAuthorization authorization;
            try {
                authorization = targetHost == null ? null : verifyPairedTarget(host);
                a = transport();
                if (manualUpdate != null) {
                    int port = PairedAndroidUpdate.reconnectManual(this, host, manualUpdate.port, a);
                    connected(g, port, a);
                    return;
                }
                a.disconnect();
            } catch (Exception e) {
                Log.w("MiqatInstaller", "Could not prepare the TV connection", e);
                fail(g, getString(R.string.error_connect, message(e)));
                return;
            }
            if (tls > 0) {
                try {
                    if (a.connect(host, tls)) {
                        connected(g, tls, a);
                        return;
                    }
                } catch (AdbPairingRequiredException e) {
                    Log.i("MiqatInstaller", "Pairing is required", e);
                    post(g, () -> showPair(host, tls, authorization));
                    return;
                } catch (Exception e) {
                    Log.w("MiqatInstaller", "Could not connect to the TV", e);
                    if (classic == 0) {
                        fail(g, getString(R.string.error_connect, message(e)));
                        return;
                    }
                }
            }
            if (classic > 0) {
                post(g, this::showAllow);
                try {
                    if (a.connect(host, classic)) {
                        connected(g, classic, a);
                        return;
                    }
                    fail(g, getString(R.string.not_accepted));
                } catch (Exception e) {
                    Log.w("MiqatInstaller", "Could not connect to the TV", e);
                    fail(g, getString(R.string.error_connect, message(e)));
                }
                return;
            }
            fail(g, getString(R.string.error_connect, host));
        });
    }

    /** Classic network debugging: the TV asks to allow this phone. */
    private void showAllow() {
        frame(CONNECT, Hero.Mode.ALLOW, getString(R.string.allow_title), getString(R.string.allow_lead));
        add(Ui.tvText(this, R.string.tv_allow_q_en, R.string.tv_allow_q_ar), 14);
        LinearLayout card = Ui.card(this);
        card.addView(numbered(1, getString(R.string.allow_1), Ui.tvText(this, R.string.tv_always_en, R.string.tv_always_ar)));
        card.addView(numbered(2, getString(R.string.allow_2), Ui.tvText(this, R.string.tv_allow_en, R.string.tv_allow_ar)),
                Ui.wide(this, 14));
        add(card, 14);
        add(waiting(getString(R.string.waiting)), 18);
        foot(Ui.secondary(this, getString(R.string.back), v -> go(this::showFind)));
    }

    // Connect: pairing

    /** Pairing for Wireless debugging: the TV shows a six-digit code and its own pairing port. */
    private void showPair(String host, int tlsPort, WirelessCodeAuthorization authorization) {
        stopFinders();
        frame(CONNECT, Hero.Mode.PAIR, getString(R.string.pair_title), getString(R.string.pair_lead));
        LinearLayout card = Ui.card(this);
        card.addView(numbered(1, getString(R.string.pair_1),
                Ui.tvText(this, R.string.tv_wireless_path_en, R.string.tv_wireless_path_ar)));
        card.addView(numbered(2, getString(R.string.pair_2), Ui.tvText(this, R.string.tv_pair_en, R.string.tv_pair_ar)),
                Ui.wide(this, 14));
        card.addView(numbered(3, getString(R.string.pair_3), null), Ui.wide(this, 14));
        add(card, 20);

        TextView pairButton = Ui.primary(this, getString(R.string.pair_button), null);
        EditText port = new EditText(this);
        CodeInput code = new CodeInput(this, c -> {
            boolean ready = c.length() == 6 && port(port.getText()) > 0;
            Ui.enabled(pairButton, ready);
            if (ready) pairButton.performClick();
        });
        add(code, 20);

        // The pairing port: found by mDNS while the TV's dialog is open, or typed.
        TextView found = Ui.latin(Ui.chip(this, "", true));
        found.setVisibility(View.GONE);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        fp.gravity = Gravity.CENTER_HORIZONTAL;
        fp.topMargin = dp(16);
        content.addView(found, fp);
        View wait = waiting(getString(R.string.pair_port_waiting));
        add(wait, 14);
        port.setHint(R.string.pair_port_hint);
        port.setInputType(InputType.TYPE_CLASS_NUMBER);
        port.setTextColor(Ui.palette(this).ink);
        port.setHintTextColor(Ui.palette(this).muted);
        port.setTextSize(15);
        port.setTypeface(Ui.medium());
        port.setGravity(Gravity.CENTER);
        port.setBackground(Ui.round(Ui.palette(this).surface, 12, this));
        port.setPadding(dp(12), dp(12), dp(12), dp(12));
        Ui.latin(port);
        add(port, 10);
        port.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void afterTextChanged(Editable e) {
                Ui.enabled(pairButton, code.code().length() == 6 && port(e) > 0);
            }
        });
        pairFinder = new Finder(this, tvs -> runOnUiThread(() -> {
            for (Finder.Tv t : tvs) {
                if (t.host.equals(host) && t.pairing > 0) {
                    port.setText(number(t.pairing));
                    port.setVisibility(View.GONE);
                    wait.setVisibility(View.GONE);
                    found.setText(getString(R.string.pair_port_found, number(t.pairing)));
                    found.setVisibility(View.VISIBLE);
                }
            }
        }));
        pairFinder.start();

        Ui.enabled(pairButton, false);
        pairButton.setOnClickListener(v -> {
            String c = code.code();
            int pp = port(port.getText());
            if (c.length() != 6 || pp == 0) return;
            go(() -> pair(host, pp, c, tlsPort, authorization));
        });
        foot(pairButton);
        foot(Ui.secondary(this, getString(R.string.back), v -> go(this::showFind)));
        back = () -> go(this::showFind);
        code.post(code::focus);
    }

    private static int port(CharSequence text) {
        try {
            int port = Integer.parseInt(text.toString().trim());
            return port > 0 && port <= 65535 ? port : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void pair(String host, int pairPort, String code, int tlsPort, WirelessCodeAuthorization authorization) {
        stopFinders();
        frame(CONNECT, Hero.Mode.PAIR, getString(R.string.pair_title), getString(R.string.pairing));
        back = null;
        int g = gen;
        work.execute(() -> {
            try {
                if (targetHost != null && (authorization == null || !authorization.consume())) {
                    fail(g, getString(R.string.cleanup_reconnect));
                    return;
                }
                Adb a = transport();
                a.pair(host, pairPort, code);
                a.disconnect();
                if (targetHost != null) {
                    String instruction = pairedConnectInstruction();
                    post(g, () -> showPairedConnect(instruction, () -> connect(host, tlsPort, 0)));
                } else if (a.connect(host, tlsPort)) {
                    connected(g, tlsPort, a);
                } else {
                    fail(g, getString(R.string.error_connect, host));
                }
            } catch (Exception e) {
                Log.w("MiqatInstaller", "Pairing failed", e);
                fail(g, getString(R.string.pair_failed, message(e)));
            }
        });
    }

    private void showPairedConnect(String instruction, Runnable connect) {
        frame(CONNECT, Hero.Mode.PAIR, getString(R.string.badge_wireless), instruction);
        foot(Ui.primary(this, getString(R.string.stage_connect), v -> go(connect)));
        back = () -> go(this::showFind);
        foot(Ui.secondary(this, getString(R.string.back), v -> back.run()));
    }

    // Install

    private Timeline timeline;
    private TextView installStatus;
    TextView titleView, leadView;
    /** Bundled setup steps, mirrored in tools/setup-steps.txt. */
    private List<Setup.Step> steps;
    /** The release's version ("0.5"), and whether every required step went through. */
    String version = "";
    boolean installedOk;
    /** The address of the TV this run is working on, remembered for next time. */
    private String host;
    private Tv tv;
    private File localApk;
    private int connectedPort;

    private void connected(int generation, int port, Adb connection) throws Exception {
        if (generation != gen) return;
        String pin;
        String serial;
        try {
            pin = manageHost == null && targetHost != null ? verifiedPairingPin(targetHost) : null;
            serial = pin == null ? null : PairedAndroidUpdate.serial(connection);
            if (pin != null) {
                Tv installed = new Tv(connection);
                PairedAndroidUpdate.MatchedInstallation repair;
                if (manualUpdate != null) {
                    if (verifiedLegacyPairing(targetHost)) throw new IOException("The TV still needs the selected update");
                    repair = manualUpdate.previous.afterUpdate(PairedAndroidUpdate.settings(this), port, targetHost,
                            pin, serial, manualUpdate.version, PairedAndroidUpdate.version(installed), installed::query);
                } else {
                    try {
                        repair = PairedAndroidUpdate.checkRepair(PairedAndroidUpdate.settings(this), targetHost, port, pin,
                                serial, installed::query);
                    } catch (PairedAndroidUpdate.MissingLegacyComparison missing) {
                        Log.i("MiqatInstaller", "The previous installation cannot confirm its pairing", missing);
                        if (!verifiedLegacyPairing(targetHost)) throw missing;
                        prepareManualUpdate(generation, port, missing, installed);
                        return;
                    }
                }
                if (generation != gen) return;
                if (repair != null) repairPairedInstallation(targetHost, repair);
                if (manualUpdate != null) {
                    post(generation, () -> finishPairedConnection(pin));
                    return;
                }
            }
        } catch (IOException | InterruptedException error) {
            Log.w("MiqatInstaller", "Could not confirm the paired update connection", error);
            if (error instanceof InterruptedException) Thread.currentThread().interrupt();
            fail(generation, manualUpdate == null ? getString(R.string.error_connect, message(error))
                    : getString(R.string.manual_update_check_failed));
            return;
        }
        post(generation, () -> useConnection(port, pin, serial));
    }

    private void prepareManualUpdate(int generation, int port, PairedAndroidUpdate.MissingLegacyComparison missing, Tv installed)
            throws Exception {
        PairedAndroidUpdate.Version before = PairedAndroidUpdate.version(installed);
        if (!ManualTvUpdate.supportsManualUpdate(installed.info(), before))
            throw new IOException("Could not verify the legacy Miqat installation");
        String channel = getIntent().getStringExtra("release-channel");
        if (!"production".equals(channel) && !"staging".equals(channel)) throw new IOException("Unknown release channel");
        PublicRelease.Asset release = localApk == null ? PublicRelease.latest(false, channel) : null;
        PairedAndroidUpdate.Version expected = release == null ? PairedAndroidUpdate.archiveVersion(this, localApk)
                : publicUpdateVersion(release);
        if (!AndroidPackageUpdate.INSTANCE.available(before.code(), expected.code())) {
            fail(generation, getString(R.string.manual_update_unsupported));
            return;
        }
        ManualUpdatePackage candidate;
        try {
            candidate = ManualUpdatePackage.freeze(this, localApk, release, expected);
        } catch (ManualUpdatePackage.Unsupported unsupported) {
            Log.i("MiqatInstaller", "Selected release lacks pairing confirmation", unsupported);
            fail(generation, getString(R.string.manual_update_unsupported));
            return;
        }
        ManualTvUpdate selected = new ManualTvUpdate(missing, before, candidate,
                manualUpdateInstruction(candidate.stable, expected.name()), port);
        post(generation, () -> showManualUpdate(selected));
    }

    void showManualUpdate(ManualTvUpdate selected) {
        manualUpdate = selected;
        renderManualUpdate();
    }

    private void renderManualUpdate() {
        ManualTvUpdate selected = manualUpdate;
        showManualUpdate(selected.instruction, () -> {
            try {
                ManualUpdateExport.choose(this, selected.version);
            } catch (android.content.ActivityNotFoundException unavailable) {
                Log.w("MiqatInstaller", "The update document picker is unavailable", unavailable);
                manualStatus(R.string.manual_update_save_failed);
            }
        },
                () -> go(() -> connect(targetHost, 0, 0)));
    }

    private void manualStatus(int text) {
        renderManualUpdate();
        add(Ui.small(this, getString(text)), 8);
    }

    void showManualUpdate(String instruction, Runnable save, Runnable check) {
        frame(INSTALL, Hero.Mode.TV, getString(R.string.manual_update_title), instruction);
        stages.setVisibility(View.GONE);
        TextView export = Ui.primary(this, getString(R.string.manual_update_save), v -> save.run());
        export.setTag("manual.update.save");
        foot(export);
        TextView verify = Ui.secondary(this, getString(R.string.manual_update_check), v -> check.run());
        verify.setTag("manual.update.check");
        foot(verify);
        back = () -> go(this::finish);
        TextView cancel = Ui.secondary(this, getString(R.string.cancel), v -> back.run());
        cancel.setTag("manual.update.cancel");
        foot(cancel);
    }

    void useConnection(int port, String pin, String verifiedSerial) {
        connectedPort = port;
        if (manageHost != null) {
            manage(port);
        } else if (targetHost == null) {
            install();
        } else {
            try {
                if (pin == null || !pin.equals(getIntent().getStringExtra(EXTRA_PAIRED_PIN)))
                    throw new IOException("Selected TV pairing changed");
                PairedAndroidUpdate.rememberPaired(this, pin, targetHost, port, verifiedSerial);
            } catch (IOException error) {
                Log.w("MiqatInstaller", "Could not save the verified update connection", error);
                fail(gen, getString(R.string.cleanup_reconnect));
                return;
            }
            finishPairedConnection(pin);
        }
    }

    private void finishPairedConnection(String pin) {
        setResult(RESULT_UPDATE_CONNECTION, new android.content.Intent()
                .putExtra(EXTRA_SETUP_HOST, targetHost)
                .putExtra(EXTRA_PAIRED_PIN, pin)
                .putExtra(EXTRA_LOCAL_SOURCE, localApk == null ? restoredLocalSource : localApk.getName())
                .putExtra("release-channel", getIntent().getStringExtra("release-channel")));
        finish();
    }

    private void manage(int port) {
        stopFinders();
        frame(CONNECT, Hero.Mode.SEARCH, getString(R.string.cleanup_manage), getString(R.string.clean_loading));
        back = () -> go(this::finish);
        int generation = gen;
        work.execute(() -> {
            try {
                Adb connection = adb(manageHost);
                String pin = verifiedPairingPin(manageHost);
                String actual = PairedAndroidUpdate.verifiedSerial(this, manageHost, pin, connection);
                Tv target = new Tv(connection);
                if (Integer.parseInt(connection.shell("getprop ro.build.version.sdk").out) < 26
                        || target.miqatVersion() == null) throw new IOException("Miqat Android TV is unavailable");
                target.recovery = new Recovery(connection, getFilesDir(), manageHost, target);
                PairedAndroidUpdate.rememberPaired(this, pin, manageHost, port, actual);
                post(generation, () -> openCleanup(target, false, this::finish));
            } catch (Exception error) {
                Log.w("MiqatInstaller", "Could not reconnect to the TV for cleanup", error);
                fail(generation, getString(R.string.cleanup_reconnect));
            }
        });
    }

    @SuppressWarnings("deprecation")
    private static long versionCode(android.content.pm.PackageInfo info) {
        return android.os.Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    private void install() {
        stopFinders();
        if (host != null) getPreferences(MODE_PRIVATE).edit().putString("last_tv", host).apply();
        frame(INSTALL, Hero.Mode.PROGRESS, getString(R.string.install_title), getString(R.string.install_lead));
        installStatus = Ui.small(this, getString(R.string.install_check_tv));
        installStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(installStatus, 12);
        back = null;
        int g = gen;
        work.execute(() -> {
            try {
                Adb a = adb(host);
                tv = new Tv(a);
                Adb.Result sdk = a.shell("getprop ro.build.version.sdk");
                int api = 0;
                try { api = Integer.parseInt(sdk.out.trim()); } catch (NumberFormatException ignored) { }
                if (api < 26) {
                    fail(g, getString(R.string.tv_too_old));
                    return;
                }
                tv.recovery = new Recovery(a, getFilesDir(), host, tv);
                steps = Setup.steps(null);
                post(g, () -> {
                    timeline = timeline();
                    add(timeline, 20);
                    add(Timeline.legend(this), 12);
                    timeline.set(0, Timeline.State.WORKING);
                    installPhase(localApk == null ? R.string.install_find_release : R.string.install_check_package, -1);
                });
                PublicRelease.Asset release=localApk==null?PublicRelease.latest(false,getIntent().getStringExtra("release-channel")==null?"production":getIntent().getStringExtra("release-channel")):null;
                if (release != null) post(g, () -> installPhase(R.string.t_download, 0));
                File apk=localApk!=null?localApk:release.download(getCacheDir(),(done,total)->post(g,()->{
                    installPhase(R.string.t_download, (float) done / total);
                    timeline.progress(0, (int) (done * 100 / total));
                    timeline.note(0, getString(R.string.mb_of, mb(done), mb(total)));
                    if (done == total) installPhase(R.string.install_check_package, -1);
                }));
                android.content.pm.PackageInfo archive=getPackageManager().getPackageArchiveInfo(apk.getPath(),0);
                if(archive==null||!Setup.PACKAGE.equals(archive.packageName)||archive.versionName==null)throw new IOException("Choose a Miqat APK");
                version=archive.versionName;
                long code=versionCode(archive);
                String onTv=tv.miqatVersion();long installedCode=onTv==null?-1:tv.miqatVersionCode();
                if(onTv!=null&&(installedCode<0||code<installedCode))throw new IOException(getString(R.string.downgrade_kept));
                boolean current=onTv!=null&&onTv.equals(version)&&code==installedCode;
                post(g, () -> {
                    leadView.setText(release!=null&&release.staging?getString(R.string.install_staging_version,version):getString(R.string.install_lead_version,version));
                    if (current) {
                        timeline.set(0, release == null ? Timeline.State.SKIPPED : Timeline.State.CHECKED);
                        timeline.set(1, Timeline.State.CHECKED);
                        timeline.note(1, getString(R.string.already_on_tv, version));
                    } else {
                        timeline.set(0, Timeline.State.WORKING);
                    }
                });
                if (current) {
                    runSteps(g, a);
                    return;
                }
                send(g, a, apk, release != null);
            } catch (Exception e) {
                Log.w("MiqatInstaller", "Install failed", e);
                fail(g, e instanceof PublicRelease.Unavailable?getString(R.string.public_unavailable):getString(R.string.error_install,message(e)));
            }
        });
    }

    private void installPhase(int label, float progress) {
        String text = getString(label);
        if (!text.contentEquals(installStatus.getText())) installStatus.setText(text);
        hero.progress(progress);
    }

    private Timeline timeline() {
        if (steps == null) steps = Setup.steps(null);
        List<String> labels = new ArrayList<>();
        labels.add(getString(R.string.t_download));
        labels.add(getString(R.string.t_send));
        boolean ar = Ui.arabic(this);
        for (Setup.Step s : steps) labels.add(s.label(ar));
        return new Timeline(this, labels.toArray(new String[0]));
    }

    /** On the worker thread: the APK into the TV, then the setup steps. */
    private void send(int g, Adb a, File apk, boolean downloaded) throws IOException, InterruptedException {
        post(g, () -> {
            timeline.set(0, downloaded ? Timeline.State.CHECKED : Timeline.State.SKIPPED);
            timeline.set(1, Timeline.State.WORKING);
            installPhase(R.string.t_send, 0);
        });
        long size = apk.length();
        String result = a.install(apk, f -> post(g, () -> {
            installPhase(R.string.t_send, f);
            timeline.progress(1, Math.round(f * 100));
            timeline.note(1, getString(R.string.mb_of, mb((long) (f * size)), mb(size)));
            if (f >= 1) installPhase(R.string.install_wait_tv, -1);
        }));
        if (result.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE")) {
            // Keep the installed Home and its data when signatures differ.
            fail(g, getString(R.string.signature_kept));
            return;
        }
        if (!result.startsWith("Success")) {
            fail(g, getString(R.string.install_failed, result));
            return;
        }
        // Checked: the TV now reports the version just sent.
        post(g, () -> installPhase(R.string.install_check_version, -1));
        String now = tv.miqatVersion();
        post(g, () -> timeline.set(1, version.equals(now) ? Timeline.State.CHECKED : Timeline.State.DONE));
        runSteps(g, a);
    }

    /**
     * On the worker thread: each setup step from init to checked. A step whose check already passes is checked
     * as it stands; otherwise its command runs (done) and the check runs again (checked, or failed / not on this TV).
     */
    private void runSteps(int g, Adb a) throws IOException, InterruptedException {
        post(g, () -> installPhase(R.string.install_apply_setup, 0));
        tv.startHome("tv.miqat.home/.MainActivity");
        for (String p : tv.enabledPackages()) if (p.startsWith("com.cvte."))
            throw new IOException("CVTE: select Home and verify a reboot with PC setup before enabling remote helpers.");
        try { tv.recovery.prepareSetup(); } catch (Exception e) { throw new IOException("Could not journal setup changes", e); }
        for (int i = 0; i < steps.size(); i++) {
            Setup.Step s = steps.get(i);
            int row = i + 2;
            float at = (float) (i + 1) / (steps.size() + 1);
            post(g, () -> timeline.set(row, Timeline.State.WORKING));
            Timeline.State end;
            if (s.check != null && a.shell(s.check).ok()) {
                end = Timeline.State.CHECKED;
                post(g, () -> timeline.note(row, getString(R.string.state_was_set)));
            } else {
                boolean ran = a.shell(s.command).ok();
                if (s.check == null) {
                    end = ran ? Timeline.State.DONE : s.required ? Timeline.State.FAILED : Timeline.State.SKIPPED;
                } else {
                    post(g, () -> timeline.set(row, Timeline.State.DONE));
                    end = a.shell(s.check).ok() ? Timeline.State.CHECKED
                            : s.required ? Timeline.State.FAILED : Timeline.State.SKIPPED;
                }
            }
            if (end == Timeline.State.FAILED) {
                installedOk = false;
                post(g, () -> {
                    timeline.set(row, Timeline.State.FAILED);
                    timeline.note(row, getString(R.string.state_failed));
                    hero.set(Hero.Mode.PROBLEM);
                    installStatus.setVisibility(View.GONE);
                    titleView.setText(R.string.done_partly_title);
                    leadView.setText(R.string.steps_failed_lead);
                    foot(Ui.primary(this, getString(R.string.try_again), v -> go(this::install)));
                });
                return;
            }
            Timeline.State shown = end;
            post(g, () -> {
                boolean keepNote = shown == Timeline.State.CHECKED && timeline.hasNote(row);
                timeline.set(row, shown);
                if (keepNote) timeline.note(row, getString(R.string.state_was_set));
                if (shown == Timeline.State.SKIPPED) timeline.note(row, getString(R.string.state_not_here));
                if (shown == Timeline.State.FAILED) timeline.note(row, getString(R.string.state_failed));
                hero.progress(at);
            });
        }
        tv.requireHome();
        try {
            PairedAndroidUpdate.remember(this, host, connectedPort, a);
        } catch (IOException unavailable) {
            android.util.Log.w("MiqatInstaller", "Could not remember the TV debugging identity");
        }
        installedOk = true;
        post(g, () -> installPhase(R.string.install_setup_checked, 1));
        // A moment on the finished list, then the next stage.
        Thread.sleep(900);
        post(g, () -> new Personalise(this, tv).start());
    }

    /** The end: what was set, and the tip about debugging. */
    void showDone(List<String> summary, boolean oldMiqat) {
        Timeline steps = timeline;
        if (steps != null && steps.getParent() != null) ((ViewGroup) steps.getParent()).removeView(steps);
        boolean ok = installedOk;
        String lead = !ok ? getString(R.string.done_partly_lead)
                : version.isEmpty() ? getString(R.string.done_lead_plain) : getString(R.string.done_lead, version);
        frame(PERSONAL, ok ? Hero.Mode.DONE : Hero.Mode.PROBLEM,
                getString(ok ? R.string.done_title : R.string.done_partly_title), lead);
        if (!ok && steps != null) add(steps, 20);
        if (!summary.isEmpty()) {
            LinearLayout card = Ui.card(this);
            for (int i = 0; i < summary.size(); i++) {
                LinearLayout row = Ui.row(this);
                row.setGravity(Gravity.TOP);
                TextView tick = Ui.text(this, "✓", Ui.palette(this).accent, 15, Ui.semibold());
                tick.setPadding(0, 0, dp(10), 0);
                row.addView(tick);
                row.addView(Ui.text(this, summary.get(i), Ui.palette(this).ink, 15, Ui.medium()), Ui.fill(this));
                card.addView(row, Ui.wide(this, i == 0 ? 0 : 10));
            }
            add(card, 20);
        }
        if (oldMiqat) {
            LinearLayout note = Ui.card(this);
            note.addView(Ui.small(this, getString(R.string.personal_old)));
            add(note, 12);
        } else if (ok) {
            LinearLayout uninstall = Ui.card(this);
            uninstall.addView(Ui.label(this, getString(R.string.clean_uninstall_title)));
            uninstall.addView(Ui.small(this, getString(R.string.clean_uninstall_guide)), Ui.wide(this, 8));
            add(uninstall, 12);
        }
        LinearLayout tip = Ui.card(this);
        tip.addView(Ui.label(this, getString(R.string.tip_title)));
        tip.addView(Ui.small(this, getString(R.string.tip_body)), Ui.wide(this, 8));
        add(tip, 12);
        boolean embedded = getCallingActivity() != null && getPackageName().equals(getCallingActivity().getPackageName());
        foot(Ui.primary(this, getString(ok && embedded ? R.string.pair_tv : R.string.finish), v -> {
            if (ok && embedded) setResult(RESULT_OK);
            finish();
        }));
        foot(Ui.secondary(this, getString(R.string.another), v -> go(this::showGuide)));
        recoveryActions();
        back = this::finish;
    }

    private void recoveryActions() {
        if (manageHost == null && targetHost != null) return;
        if (tv == null || tv.recovery == null) return;
        foot(Ui.secondary(this, getString(R.string.export_backup), v -> {
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
                .setType("application/json").addCategory(android.content.Intent.CATEGORY_OPENABLE)
                .putExtra(android.content.Intent.EXTRA_TITLE, "recovery.json");
            startActivityForResult(i, 80);
        }));
        foot(Ui.secondary(this, getString(R.string.restore_backup), v -> new AlertDialog.Builder(this)
            .setMessage(R.string.restore_backup_help)
            .setPositiveButton(R.string.restore_backup, (d, w) -> work.execute(() -> {
                int g = gen;
                try {
                    tv.recovery.restore(tv);
                    post(g, () -> { installedOk = false; showDone(java.util.Collections.singletonList(getString(R.string.backup_restored)), false); });
                } catch (Exception e) { Log.w("MiqatInstaller", "Could not restore the backup", e); fail(g, message(e)); }
            })).setNegativeButton(R.string.cancel, null).show()));
    }

    @Override protected void onActivityResult(int request, int result, android.content.Intent data) {
        super.onActivityResult(request, result, data);
        if (request == ManualUpdateExport.REQUEST) {
            if (result == RESULT_OK) {
                manualDestination = data == null ? null : data.getData();
                if (manualDestination == null || manualUpdate == null && restoringManualUpdate == null) unavailableManualUpdate();
                else if (manualUpdate != null) exportManualUpdate();
            }
            return;
        }
        if(request==81&&(result!=RESULT_OK||data==null||data.getData()==null)&&getIntent().getBooleanExtra("choose-local",false)){finish();return;}
        if (request == 81 && result == RESULT_OK && data != null && data.getData() != null) {
            android.net.Uri uri = data.getData();
            final int generation=gen;
            work.execute(() -> {
                try {
                    File selected = targetHost != null
                            ? PairedAndroidUpdate.importLocal(this, uri)
                            : PackageImport.copy(getContentResolver().openInputStream(uri),new File(getCacheDir(),"local-miqat.apk"),PackageImport.MAX_APK_BYTES,file->{
                        android.content.pm.PackageInfo archive=getPackageManager().getPackageArchiveInfo(file.getPath(),0);
                        if(archive==null||!Setup.PACKAGE.equals(archive.packageName))throw new IOException("Choose a Miqat APK");
                    });
                    post(generation,()->{localApk=selected;go(this::showFind);});
                } catch (Exception e) { Log.w("MiqatInstaller", "Could not read the selected APK", e); fail(generation, message(e)); }
            });
            return;
        }
        if (request != 80 || result != RESULT_OK || data == null || data.getData() == null || tv == null || tv.recovery == null) return;
        File backup = tv.recovery.file;
        android.net.Uri uri = data.getData();
        work.execute(() -> {
            try (java.io.OutputStream out = getContentResolver().openOutputStream(uri);
                 java.io.InputStream in = new java.io.FileInputStream(backup)) {
                if (out == null) throw new IOException("Cannot open backup destination");
                byte[] bytes = new byte[8192];
                int n;
                while ((n = in.read(bytes)) != -1) out.write(bytes, 0, n);
            } catch (Exception e) { Log.w("MiqatInstaller", "Could not copy the selected APK", e); fail(gen, message(e)); }
        });
    }

    private void exportManualUpdate() {
        ManualTvUpdate selected = manualUpdate;
        android.net.Uri destination = manualDestination;
        int generation = ++gen;
        frame(INSTALL, Hero.Mode.TV, getString(R.string.manual_update_save), getString(R.string.install_check_package));
        back = null;
        work.execute(() -> {
            try {
                selected.candidate.export(this, destination);
                post(generation, () -> finishManualExport(R.string.manual_update_saved));
            } catch (IOException | SecurityException error) {
                Log.w("MiqatInstaller", "Could not save the selected TV update", error);
                post(generation, () -> finishManualExport(R.string.manual_update_save_failed));
            }
        });
    }

    private void finishManualExport(int message) {
        manualDestination = null;
        manualStatus(message);
    }

    /** The connection, for a last command after the work is done; null if there is none. */
    Adb adbOrNull() {
        return adb;
    }

    // Problems

    private void fail(int g, String message) {
        post(g, () -> {
            stopFinders();
            if (manualUpdate != null) {
                manualStatus(R.string.manual_update_check_failed);
                return;
            }
            frame(stage, Hero.Mode.PROBLEM, getString(R.string.problem_title), message);
            LinearLayout card = Ui.card(this);
            card.addView(Ui.label(this, getString(R.string.check_title)));
            card.addView(Ui.small(this, getString(R.string.check_body)), Ui.wide(this, 8));
            add(card, 20);
            foot(Ui.primary(this, getString(R.string.try_again), v -> go(this::showFind)));
            foot(Ui.secondary(this, getString(R.string.back), v -> back.run()));
            if (manageHost == null) recoveryActions();
            back = manageHost == null ? this::leavePreparation : this::finish;
        });
    }

    private static String message(Exception e) {
        String m = e.getMessage();
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }

    // The frame

    /** Moves to another screen on the user's word: workers still running for the old one are ignored. */
    void go(Runnable screen) {
        gen++;
        screen.run();
    }

    /** Runs on the main thread if the user is still on the screen that started the work. */
    void post(int g, Runnable r) {
        runOnUiThread(() -> {
            if (g == gen) r.run();
        });
    }

    void frame(int stageNow, Hero.Mode mode, String title, String lead) {
        stage = stageNow;
        tvList = null;
        help = null;
        content.removeAllViews();
        footer.removeAllViews();
        footer.setVisibility(View.GONE);
        stages(stageNow);
        hero.set(mode);
        content.addView(hero, Ui.wide(this, 8));
        titleView = Ui.title(this, title);
        content.addView(titleView, Ui.wide(this, 18));
        leadView = Ui.lead(this, lead);
        content.addView(leadView, Ui.wide(this, 10));
        scroll.scrollTo(0, 0);
        content.animate().cancel();content.setAlpha(1f);content.setTranslationY(0);
        if(motionEnabled()){content.setAlpha(0f);content.setTranslationY(dp(8));content.animate().alpha(1f).translationY(0).setDuration(220).start();}
    }

    void add(View v, int topDp) {
        content.addView(v, Ui.wide(this, topDp));
    }

    void foot(View v) {
        footer.setVisibility(View.VISIBLE);
        footer.addView(v, Ui.wide(this, footer.getChildCount() == 0 ? 0 : 10));
    }

    /** Prepare · Connect · Install: done in plaster, now in gold, to come in lapis. */
    private void stages(int now) {
        stages.removeAllViews();
        stages.setVisibility(manageHost == null ? View.VISIBLE : View.GONE);
        if (manageHost != null) return;
        int[] names = {R.string.stage_prepare, R.string.stage_connect, R.string.stage_install, R.string.stage_personal};
        for (int i = 0; i < names.length; i++) {
            LinearLayout s = Ui.column(this);
            View bar = new View(this);
            bar.setBackground(Ui.round(i < now ? Ui.palette(this).ink : i == now ? Ui.palette(this).accent : Ui.palette(this).raised, 2, this));
            s.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)));
            TextView t = Ui.text(this, number(i + 1) + "  " + getString(names[i]),
                    i < now ? Ui.palette(this).ink : i == now ? Ui.palette(this).accent : Ui.palette(this).muted, 12, i == now ? Ui.semibold() : Ui.medium());
            s.addView(t, Ui.wide(this, 8));
            LinearLayout.LayoutParams lp = Ui.fill(this);
            if (i > 0) lp.setMarginStart(dp(8));
            stages.addView(s, lp);
        }
    }

    /** A numbered line, with what to find on the TV under it (in both languages) if there is one. */
    private View numbered(int n, String text, View tv) {
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.TOP);
        TextView b = Ui.badge(this, number(n));
        row.addView(b);
        LinearLayout words = Ui.column(this);
        words.setPaddingRelative(dp(12), dp(4), 0, 0);
        words.addView(Ui.text(this, text, Ui.palette(this).ink, 15, Ui.medium()));
        if (tv != null) words.addView(tv, Ui.wide(this, 8));
        row.addView(words, Ui.fill(this));
        return row;
    }

    /** A small spinning mark and a line of status, centred. */
    View waiting(String text) {
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(18), dp(18));
        lp.setMarginEnd(dp(10));
        row.addView(Timeline.spinner(this), lp);
        row.addView(Ui.small(this, text));
        return row;
    }

    private void stopFinders() {
        finder.stop();
        if (pairFinder != null) pairFinder.stop();
        pairFinder = null;
    }

    private Adb adb(String address) throws Exception {
        if (targetHost != null) verifyPairedTarget(address);
        return transport();
    }

    private synchronized Adb transport() throws Exception {
        if (adb == null) adb = new Adb(this);
        return adb;
    }

    /** Latin digits whatever the language, to match what the TV shows. */
    private static String number(long n) {
        return String.format(Locale.US, "%d", n);
    }

    private static String mb(long bytes) {
        return String.format(Locale.US, "%.1f", bytes / 1_048_576f);
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    /** A TV outline with Miqat’s small arch on it, for the found-TV cards. */
    private static final class TvGlyph extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final android.graphics.Path mark = new android.graphics.Path();

        TvGlyph(Context c) {
            super(c);
            setBackground(Ui.round(Ui.palette(getContext()).raised, 12, c));
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            p.setStrokeWidth(w * 0.05f);
            p.setColor(Ui.palette(getContext()).ink);
            r.set(w * 0.2f, h * 0.24f, w * 0.8f, h * 0.66f);
            c.drawRoundRect(r, w * 0.05f, w * 0.05f, p);
            c.drawLine(w * 0.38f, h * 0.78f, w * 0.62f, h * 0.78f, p);
            p.setColor(Ui.palette(getContext()).accent);
            MiqatShape.set(mark, w * .18f, h * .3f, false);
            mark.offset(w * .41f, h * .29f);
            c.drawPath(mark, p);
        }
    }
}
