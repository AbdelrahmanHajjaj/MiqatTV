package tv.miqat.companion;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.content.res.ColorStateList;
import android.text.InputType;
import android.util.Log;
import android.view.View;
import android.widget.*;

import tv.miqat.core.WebOsRelease;
import tv.miqat.companion.core.LgGuidePassphrase;
import tv.miqat.installer.PackageImport;
import tv.miqat.installer.PublicRelease;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Uses the companion's native surfaces/controls; all privileged work is explicit. */
final class LgSetup {
    private static final String TAG = "MiqatLgSetup";
    record Download(LgGuidePackage staged, boolean staging, String status, String installed, boolean reconnect) {
        LgPackage selected() { return staged == null ? null : staged.pkg(); }
        void discard() { if (staged != null) staged.discard(); }
    }
    private static final class Connection {
        final String untrustedKey, installed, phrase;
        final boolean saved;

        Connection(String untrustedKey, String installed, boolean saved, String phrase) {
            this.untrustedKey = untrustedKey;
            this.installed = installed;
            this.saved = saved;
            this.phrase = phrase;
        }
    }
    private final MainActivity a;
    private final LgCredentials credentials;
    private final boolean updateOnly;
    private final String pairedPin, pairedGrant;
    private final LgGuidePassphrase retryPassphrase = new LgGuidePassphrase();
    private volatile LgInstall client;
    private boolean connected;
    private String address = "";
    private String version = "", message = "lg_intro";
    private LgPackage selected;
    private LgGuidePackage publicPackage;
    private boolean installingPublic;
    private boolean downloadOnConnect = true;
    private String packageHostKey;
    private String sessionHostKey;
    private final Handler expiry = new Handler(Looper.getMainLooper());
    private final Runnable expire = () -> expirePublicPackage(SystemClock.elapsedRealtime());
    private boolean preview, local, downloading;
    private String channel;
    private String passphrase = "";
    private boolean remember, credentialSaveFailed;
    private String stage;
    private int percent;
    private TextView stageLabel;
    private ProgressBar stageBar;

    LgSetup(MainActivity activity) {
        this(activity, "production");
    }

    LgSetup(MainActivity activity, String channel) {
        this(activity, channel, false);
    }

    LgSetup(MainActivity activity, String channel, boolean local) {
        a = activity;
        credentials = new LgCredentials(a.prefs());
        updateOnly = a.tvSetup.targetHost != null;
        pairedPin = a.tvSetup.targetPin;
        pairedGrant = a.tvSetup.targetGrant;
        address = updateOnly ? a.tvSetup.targetHost : a.prefs().getString("lg-host", "");
        remember = credentials.has(address);
        this.channel = channel;
        this.local = local;
        a.tvSetup.channel = channel;
    }

    void source(String channel, boolean local) {
        if (this.local != local || !this.channel.equals(channel)) {
            discardPublicPackage();
            selected = null;
            preview = false;
        }
        this.channel = channel;
        this.local = local;
    }

    void save(android.os.Bundle state) {
        state.putString("lg-selected-version", !local || selected == null ? "" : selected.version);
        state.putBoolean("lg-download-on-connect", downloadOnConnect);
        state.putBoolean("lg-preview", preview);
        state.putBoolean("lg-local", local);
        state.putString("lg-address", address);
    }

    void restore(android.os.Bundle state) {
        local = state.getBoolean("lg-local", local);
        downloadOnConnect = state.getBoolean("lg-download-on-connect", true);
        if (a.tvSetup.targetHost == null) address = state.getString("lg-address", address);
        remember = credentials.has(address.trim());
        String version = state.getString("lg-selected-version", "");
        if (local && !version.isEmpty())
            try {
                LgPackage pkg = LgPackage.read(new File(a.getCacheDir(), "lg-selected.ipk"));
                if (pkg.version.equals(version)) {
                    selected = pkg;
                    preview = state.getBoolean("lg-preview");
                }
            } catch (IOException invalid) {
                Log.w(TAG, "LG package unavailable", invalid);
                message = "lg_no_package";
            }
    }

    boolean offersInstall(String installed, String candidate) {
        return !updateOnly || WebOsRelease.INSTANCE.canInstallPackage(installed, candidate, true);
    }

    void render(LinearLayout parent) {
        boolean pairing = !updateOnly && connected && message.equals("lg_launched");
        int step = pairing ? 4 : connected ? 3
                : a.networkBusy && "lg_connecting".equals(stage) ? 2 : 1;
        String[] stages = {"lg_phase_prepare", "lg_phase_connect", "lg_phase_install", "pair"};
        parent.addView(a.views.heading(String.format(a.t("lg_phase"), step, a.t(stages[step - 1]))));
        if (!connected) {
            a.tvSetup.lgGuide();
            EditText host = field(parent, a.t("lg_address"), address, false);
            host.setTag("lg.host");
            host.setEnabled(a.tvSetup.targetHost == null);
            EditText phrase = field(parent, a.t("lg_passphrase"), passphrase, true);
            phrase.setTag("lg.passphrase");
            phrase.addTextChangedListener(MainActivity.watcher(value -> {
                retryPassphrase.clear();
                passphrase = value;
            }));
            Switch keep = a.views.toggle(parent, a.t("lg_remember"), remember, value -> remember = value);
            keep.setTag("lg.remember");
            if (credentials.has(address.trim())) phrase.setHint(a.t("lg_saved_passphrase"));
            host.addTextChangedListener(MainActivity.watcher(value -> {
                boolean changed = !value.trim().equals(address.trim());
                address = value;
                if (changed) {
                    discardPublicPackage();
                    boolean saved = credentials.has(value.trim());
                    keep.setChecked(saved);
                    phrase.setHint(saved ? a.t("lg_saved_passphrase") : "");
                }
            }));
            if (!message.equals("lg_intro"))
                parent.addView(a.views.text(a.t(message), 14, a.accent));
            String hostToForget = a.tvSetup.targetHost == null ? a.prefs().getString("lg-host", "") : a.tvSetup.targetHost;
            if (!a.prefs().getString("lg-key-" + hostToForget, "").isEmpty())
                forgetButton(parent, hostToForget);
            return;
        }
        LinearLayout connect = parent;
        connect.addView(a.views.text(a.t(message), 14, a.accent));
        if (credentialSaveFailed)
            connect.addView(a.views.text(a.t("lg_save_failed"), 14, a.accent));
        if (selected != null)
            connect.addView(a.views.text("Miqat " + selected.version + " · IPK", 16, a.ink));
        if (preview) connect.addView(a.views.text(a.t("tv_public_staging"), 13, a.muted));
        if (message.startsWith("tv_public_") || !local && selected == null && message.equals("lg_connected"))
            a.views
                    .button(connect, a.t("tv_public_download"), this::download)
                    .setTag("lg.download");
        if (connected) {
            connect.addView(a.views.text(a.t("lg_expiry"), 13, a.muted));
            connect.addView(
                    a.views.text(
                            version.isEmpty() ? a.t("lg_not_installed") : "Miqat " + version,
                            16,
                            a.ink));
            if (selected != null && offersInstall(version, selected.version))
                a.views.button(connect, a.t("lg_install"), () -> confirmInstall(selected, client)).setTag("lg.install");
            if (!version.isEmpty())
                a.views.button(connect, a.t("lg_launch"), () -> launch(client)).setTag("lg.launch");
            if (!version.isEmpty() && !updateOnly)
                a.views.button(
                        connect,
                        a.t("pair"),
                        () -> {
                            close();
                            a.pairingUi.openAfterSetup();
                        });
        }
        forgetButton(parent, address);
    }

    private void launch(LgInstall transport) {
        a.tvSetup.withVerifiedTarget(address, () -> {
            if (!connected || transport != client || a.lgSetup != this) return;
            setStage("lg_launch", -1);
            run(() -> {
                transport.launch();
                return true;
            }, ignored -> {
                message = "lg_launched";
                a.render();
            });
        });
    }

    private void confirmInstall(LgPackage pkg, LgInstall transport) {
        if (pkg == null || transport == null) return;
        a.views.dialog()
                .setTitle(a.t("lg_install"))
                .setMessage(a.t("lg_install_confirm") + "\nMiqat " + pkg.version)
                .setNegativeButton(a.t("cancel"), null)
                .setPositiveButton(a.t("lg_install"), (dialog, which) -> {
                    if (selected == pkg && client == transport)
                        a.tvSetup.withVerifiedTarget(address, () -> install(pkg, transport));
                })
                .show();
    }

    private void forgetButton(LinearLayout parent, String host) {
        a.views.button(
                parent,
                a.t("lg_forget_key"),
                () ->
                        a.views
                                .dialog()
                                .setMessage(a.t("lg_forget_key_info") + "\n\n" + host)
                                .setNegativeButton(a.t("cancel"), null)
                                .setPositiveButton(
                                        a.t("lg_forget_key"),
                                        (d, w) -> {
                                            close();
                                            credentials.forget(host);
                                            remember = credentials.has(address.trim());
                                            message = "lg_intro";
                                            a.render();
                                        })
                                .show());
    }

    void footer(LinearLayout shell) {
        if (connected || a.networkBusy) return;
        Button next =
                a.views.primaryAction(
                        a.views.actionBar(shell),
                        a.t("lg_connect"),
                        this::connect);
        next.setTag("lg.connect");
        next.setEnabled(!local || selected != null);
        next.setAlpha(next.isEnabled() ? 1f : .45f);
    }

    private EditText field(LinearLayout parent, String label, String value, boolean secret) {
        parent.addView(a.views.text(label, 13, a.muted));
        EditText field = new EditText(a);
        field.setImeOptions(
                field.getImeOptions() | android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN);

        field.setSingleLine(true);
        field.setText(value);
        field.setTextColor(a.ink);
        field.setTextSize(16);
        field.setTypeface(a.regular);
        field.setTextDirection(View.TEXT_DIRECTION_LTR);
        field.setInputType(
                InputType.TYPE_CLASS_TEXT
                        | (secret
                                ? InputType.TYPE_TEXT_VARIATION_PASSWORD
                                : InputType.TYPE_TEXT_VARIATION_URI));
        field.setSaveEnabled(false);
        field.setContentDescription(label);
        parent.addView(field, new LinearLayout.LayoutParams(-1, a.views.dp(56)));
        return field;
    }

    private void connect() {
        if (!a.networkBusy) a.tvSetup.withVerifiedTarget(address.trim(), this::connectVerified);
    }

    private void connectVerified(String pairing) {
        final String host;
        try {
            host = LgInstall.host(address.trim());
        } catch (IOException invalid) {
            Log.w(TAG, "LG host invalid", invalid);
            message = "lg_invalid_host";
            a.render();
            return;
        }
        address = host;
        a.prefs().edit().putString("lg-host", host).apply();
        String pinned = a.prefs().getString("lg-key-" + host, "");
        if (publicPackage != null && !pinned.equals(packageHostKey)) discardPublicPackage();
        String phrase = retryPassphrase.forConnection(pairing, pinned, passphrase, null);
        boolean keep = remember;
        if (client != null) client.close();
        LgInstall transport = new LgInstall();
        client = transport;
        credentialSaveFailed = false;
        message = "lg_intro";
        setStage("lg_connecting", -1);
        a.network(
                () -> {
                    boolean useSaved = phrase.isEmpty() && !pinned.isEmpty() && credentials.has(host);
                    byte[] pass = new byte[0];
                    if (!pinned.isEmpty()) pass = useSaved ? credentials.read(host, pinned) : phrase.getBytes(StandardCharsets.UTF_8);
                    byte[] attempt = pass.clone();
                    byte[] privateKey = new byte[0];
                    try {
                        if (client != transport) throw new IOException("Setup closed");
                        if (updateOnly) requireSavedGrant();
                        try {
                            if (useSaved)
                                credentials.connectSaved(transport, host, pinned, attempt, keep);
                            else {
                                if (!pinned.isEmpty()) privateKey = LgInstall.downloadKey(host);
                                transport.connect(host, pinned, attempt, privateKey);
                            }
                        } catch (LgInstall.Trust trust) {
                            Log.w(TAG, "LG host key not trusted", trust);
                            transport.close();
                            return new Connection(trust.key, "", false, "");
                        }
                        String installed = transport.installedVersion();
                        if (client != transport || Thread.currentThread().isInterrupted())
                            throw new IOException("Setup closed");
                        if (updateOnly) requireSavedGrant();
                        boolean saved = true;
                        try {
                            if (keep && !phrase.isEmpty()) credentials.save(host, pinned, pass, privateKey);
                            else if (!keep) credentials.clearPassphrase(host);
                        } catch (Exception unavailable) {
                            Log.w(TAG, "Saving LG TV failed", unavailable);
                            saved = false;
                        }
                        String used = pairing != null && !keep ? new String(pass, StandardCharsets.UTF_8) : "";
                        return new Connection("", installed, saved, used);
                    } finally {
                        Arrays.fill(attempt, (byte) 0);
                        Arrays.fill(pass, (byte) 0);
                        Arrays.fill(privateKey, (byte) 0);
                    }
                },
                result -> {
                    if (client != transport) return;
                    if (!result.untrustedKey.isEmpty()) {
                        String fingerprint;
                        try {
                            fingerprint = LgInstall.fingerprint(result.untrustedKey);
                        } catch (Exception invalid) {
                            Log.e(TAG, "LG install failed", invalid);
                            message = "lg_failed";
                            a.render();
                            return;
                        }
                        a.views
                                .dialog()
                                .setTitle(a.t("lg_trust"))
                                .setMessage(
                                        a.t("lg_trust_info") + "\n\n" + host + "\n" + fingerprint)
                                .setNegativeButton(a.t("cancel"), null)
                                .setPositiveButton(
                                        a.t("lg_trust"),
                                        (d, w) -> {
                                            if (client != transport) return;
                                            a.prefs()
                                                    .edit()
                                                    .putString("lg-key-" + host, result.untrustedKey)
                                                    .apply();
                                            connect();
                                        })
                                .show();
                    } else {
                        connected = true;
                        sessionHostKey = pinned;
                        version = result.installed;
                        credentialSaveFailed = !result.saved;
                        retryPassphrase.connected(pairing, pinned, result.phrase, keep);
                        passphrase = "";
                        message = "lg_connected";
                    }
                    if (connected && publicPackage != null) {
                        if (!publicPackage.pkg().file.isFile() || !withinRetryWindow(SystemClock.elapsedRealtime())) {
                            discardPublicPackage();
                        } else if (!offersInstall(version, publicPackage.pkg().version)) {
                            discardPublicPackage();
                            message = "aboutNoUpdate";
                            a.render();
                            return;
                        }
                    }
                    a.render();
                    if (connected && !local && selected == null && downloadOnConnect) download();
                },
                failure -> {
                    if (client != transport) return;
                    if (LanTv.isPairingRejected(failure)) {
                        a.navigate("pair");
                        return;
                    }
                    if (updateOnly && (LgInstall.rejectedCredentials(failure) || failure instanceof org.json.JSONException
                            || failure instanceof IOException
                            && !(failure instanceof LgInstall.VersionReadFailed) && !(failure instanceof java.net.SocketException)
                            && !(failure instanceof java.net.SocketTimeoutException))) {
                        discardPublicPackage();
                        retryPassphrase.clear();
                        passphrase = "";
                    }
                    disconnect();
                    message = "lg_failed";
                    a.render();
                });
    }

    void progress(LinearLayout shell) {
        stageLabel = a.views.text("", 14, a.accent);
        stageLabel.setTag("lg.progress");
        stageLabel.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        shell.addView(stageLabel);
        stageBar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        stageBar.setIndeterminateTintList(ColorStateList.valueOf(a.accent));
        stageBar.setProgressTintList(ColorStateList.valueOf(a.accent));
        shell.addView(stageBar, new LinearLayout.LayoutParams(-1, a.views.dp(4)));
        setStage(stage, percent);
        if (!downloading) return;
        LinearLayout actions = a.views.horizontal(shell);
        actions.setPadding(a.views.dp(20), 0, a.views.dp(20), 0);
        a.views
                .secondaryAction(actions, a.t("cancel"), this::cancelDownload)
                .setTag("lg.download.cancel");
    }

    private void setStage(String stage, int percent) {
        this.stage = stage;
        this.percent = percent;
        if (!a.networkBusy || stageLabel == null) return;
        String label = a.t(stage == null ? "working" : stage);
        String fraction = NumberFormat.getPercentInstance(a.ar ? Locale.forLanguageTag("ar") : Locale.ENGLISH)
                .format(percent / 100d);
        stageLabel.setText(percent < 0 ? label : label + " · " + fraction);
        stageBar.setVisibility(percent >= 0 || a.views.motionEnabled() ? View.VISIBLE : View.GONE);
        stageBar.setIndeterminate(percent < 0 && a.views.motionEnabled());
        stageBar.setProgress(Math.max(0, percent));
    }

    private void postStage(int generation, String stage, int percent) {
        a.runOnUiThread(() -> {
            if (a.networkBusy && generation == a.networkGeneration && !a.isDestroyed())
                setStage(stage, percent);
        });
    }

    private void cancelDownload() {
        if (!downloading) return;
        downloading = false;
        selected = null;
        preview = false;
        a.cancelNetwork();
        message = "tv_public_cancelled";
        a.render();
    }

    static Download stagePublicPackage(Callable<String> pairedVersion, String tag, boolean staging, File cache,
            LgPublicDownload.Transfer transfer) throws Exception {
        LgPublicDownload.Checked checked = LgPublicDownload.stage(cache, tag, pairedVersion, transfer);
        boolean available = checked.value() != null;
        boolean reconnect = checked.disconnected();
        String status = reconnect ? "lg_reconnect" : available ? "lg_release_ready" : "aboutNoUpdate";
        return new Download(checked.value(), available && staging, status, checked.installed(), reconnect);
    }

    private String verifyPeer(LgInstall session) throws Exception {
        if (session != client || Thread.currentThread().isInterrupted()) throw new InterruptedIOException("LG setup closed");
        return LgPublicDownload.verifyPeer(a, pairedPin, address, pairedGrant);
    }

    String pairedVersion(LgInstall session) throws Exception {
        verifyPeer(session);
        return session.installedVersion();
    }

    private void download() {
        LgInstall session = client;
        Callable<String> pairedVersion = updateOnly ? () -> pairedVersion(session) : null;
        int generation = a.networkGeneration + 1;
        String selectedChannel = channel;
        startDownload(session, selectedChannel,
                () -> {
                    try {
                        PublicRelease.Asset asset = PublicRelease.latest(true, selectedChannel);
                        return stagePublicPackage(pairedVersion, asset.tag, asset.staging, a.getCacheDir(), directory -> {
                            postStage(generation, "tv_public_downloading", 0);
                            return asset.download(directory, new PublicRelease.Progress() {
                                private int last;

                                @Override public void on(long done, long total) {
                                    int next = (int) (100 * done / total);
                                    if (next != last) postStage(generation, "tv_public_downloading", next);
                                    last = next;
                                    if (done == total) postStage(generation, "tv_public_verifying", -1);
                                }
                            });
                        });
                    } catch (PublicRelease.Unavailable unavailable) {
                        Log.w(TAG, "LG release unavailable", unavailable);
                        return new Download(null, false, "tv_public_unavailable", null, false);
                    }
                });
    }

    void startDownload(LgInstall session, String selectedChannel, Callable<Download> work) {
        LanTv target = a.real();
        if (a.networkBusy || session == null || !currentDownload(session, target, selectedChannel)) return;
        if (updateOnly) downloadOnConnect = false;
        downloading = true;
        discardPublicPackage();
        selected = null;
        preview = false;
        setStage("tv_public_lookup", -1);
        a.network(work,
                result -> downloadCompleted(session, target, selectedChannel, result),
                error -> downloadFailed(session, target, selectedChannel, error),
                Download::discard);
    }

    void downloadCompleted(LgInstall session, LanTv target, String selectedChannel, Download result) {
        if (!currentDownload(session, target, selectedChannel)) {
            result.discard();
            return;
        }
        downloading = false;
        if (result.installed() != null) version = result.installed();
        acceptPublicPackage(result, sessionHostKey, result.reconnect());
    }

    void retryDownload(Download result, String hostKey) {
        acceptPublicPackage(result, hostKey, true);
    }

    void waitForDownload() {
        downloadOnConnect = false;
    }

    private void acceptPublicPackage(Download result, String hostKey, boolean reconnect) {
        discardPublicPackage();
        publicPackage = result.staged();
        selected = result.selected();
        preview = result.staging();
        message = reconnect ? "lg_reconnect" : result.status();
        if (reconnect) disconnect();
        if (publicPackage != null) {
            packageHostKey = hostKey;
            if (updateOnly) {
                downloadOnConnect = false;
                long remaining = publicPackage.remainingMillis(SystemClock.elapsedRealtime());
                if (remaining == 0) {
                    discardPublicPackage();
                    message = connected ? "lg_connected" : "lg_reconnect";
                } else expiry.postDelayed(expire, remaining);
            }
        }
        a.render();
    }

    private boolean withinRetryWindow(long now) {
        return !updateOnly || publicPackage.remainingMillis(now) > 0;
    }

    void expirePublicPackage(long now) {
        if (publicPackage == null || installingPublic || withinRetryWindow(now)) return;
        discardPublicPackage();
        message = connected ? "lg_connected" : "lg_reconnect";
        if (a.lgSetup == this && a.page.equals("lg-setup")) a.render();
    }

    private void discardPublicPackage() {
        if (publicPackage == null) return;
        expiry.removeCallbacks(expire);
        publicPackage.discard();
        publicPackage = null;
        packageHostKey = null;
        selected = null;
        preview = false;
        installingPublic = false;
    }

    private boolean currentDownload(LgInstall session, LanTv target, String selectedChannel) {
        return connected && client == session && a.lgSetup == this && a.page.equals("lg-setup")
                && !local && selectedChannel.equals(channel) && (!updateOnly || target != null && a.real() == target);
    }

    void downloadFailed(LgInstall session, LanTv target, String selectedChannel, Exception error) {
        if (!currentDownload(session, target, selectedChannel)) return;
        downloading = false;
        if (LanTv.isPairingRejected(error)) {
            a.navigate("pair");
            return;
        }
        if (error instanceof LgInstall.VersionReadFailed) {
            disconnect();
            message = "lg_reconnect";
        } else {
            message = "tv_public_failed";
        }
        a.render();
    }

    void select(Uri uri) {
        close();
        setStage("tv_public_verifying", -1);
        run(
                () -> {
                    File file =
                            PackageImport.copy(
                                    a.getContentResolver().openInputStream(uri),
                                    new File(a.getCacheDir(), "lg-selected.ipk"),
                                    LgPackage.MAX_BYTES,
                                    LgPackage::read);
                    return LgPackage.read(file);
                },
                pkg -> {
                    selected = pkg;
                    local = true;
                    preview = false;
                    message = "lg_package_ready";
                    a.render();
                });
    }

    private void install(LgPackage pkg, LgInstall transport) {
        expirePublicPackage(SystemClock.elapsedRealtime());
        if (!connected || pkg != selected || transport != client) return;
        if (!WebOsRelease.INSTANCE.canInstallPackage(version, pkg.version, updateOnly)) {
            message = updateOnly ? "lg_failed" : "lg_downgrade";
            a.render();
            return;
        }
        setStage("tv_public_verifying", -1);
        int generation = a.networkGeneration + 1;
        LgGuidePackage staged = publicPackage;
        installingPublic = staged != null;
        run(
                () -> {
                    if (staged != null && (!pkg.file.isFile() || !staged.matches()
                            || updateOnly && staged.remainingMillis(SystemClock.elapsedRealtime()) == 0)) return false;
                    transport.install(pkg, updateOnly ? () -> verifyPeer(transport) : null,
                            (stage, percent) -> postStage(generation, stage.label, percent));
                    return true;
                },
                installed -> {
                    installingPublic = false;
                    if (installed) {
                        version = pkg.version;
                        message = "lg_installed";
                    } else {
                        message = "tv_public_failed";
                    }
                    if (updateOnly || !installed) discardPublicPackage();
                    a.render();
                });
    }

    private void requireSavedGrant() throws Exception {
        LanTv.savedSetupTarget(a.phones, pairedPin, address, "lg", pairedGrant);
        if (sessionHostKey != null && !sessionHostKey.equals(a.prefs().getString("lg-key-" + address, "")))
            throw new IOException("Approved LG host key changed");
    }

    private <T> void run(Callable<T> work, Consumer<T> done) {
        LgInstall session = client;
        a.network(
                () -> {
                    if (updateOnly && session != null) requireSavedGrant();
                    return work.call();
                },
                value -> {
                    if (a.lgSetup == this && session == client && a.page.equals("lg-setup")) done.accept(value);
                },
                failure -> {
                    if (a.lgSetup != this || session != client || !a.page.equals("lg-setup")) return;
                    if (installingPublic && !(failure instanceof LgInstall.OperationUnconfirmed)
                            && !(failure instanceof LgInstall.VersionReadFailed)) {
                        discardPublicPackage();
                        downloadOnConnect = false;
                    }
                    installingPublic = false;
                    if (LanTv.isPairingRejected(failure)) {
                        a.navigate("pair");
                        return;
                    }
                    if (!updateOnly || session == null || !connected) {
                        retryPassphrase.clear();
                        passphrase = "";
                    }
                    disconnect();
                    message = failure instanceof LgInstall.InstallBusy ? "lg_install_pending" : "lg_failed";
                    expirePublicPackage(SystemClock.elapsedRealtime());
                    a.render();
                });
    }

    void close() {
        discardPublicPackage();
        retryPassphrase.clear();
        passphrase = "";
        if (connected) message = a.networkBusy ? "lg_failed" : "lg_reconnect";
        disconnect();
    }

    private void disconnect() {
        connected = false;
        sessionHostKey = null;
        version = "";
        LgInstall transport = client;
        client = null;
        if (transport != null) transport.close();
    }

    void stop() {
        if (a.networkBusy && a.page.equals("lg-setup")) {
            a.cancelNetwork();
            message = downloading ? "tv_public_cancelled" : "lg_failed";
            downloading = false;
            connected = false;
        }
        close();
    }
}
