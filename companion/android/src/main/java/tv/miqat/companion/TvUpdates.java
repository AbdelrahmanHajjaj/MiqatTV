package tv.miqat.companion;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.widget.TextView;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.text.NumberFormat;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;
import tv.miqat.core.WebOsRelease;
import tv.miqat.installer.PublicRelease;

/** Foreground update flow for the currently paired TV. No setup steps run during an update. */
final class TvUpdates {
    private static final String TAG = "MiqatTvUpdates";
    interface Transfer { File download(File directory, PublicRelease.Progress progress) throws IOException; }
    interface Releases { Update latest(String channel) throws IOException; }
    record Update(String version, String tag, Transfer transfer) {}
    private record Check(String installed, Update available) {}
    record Installation(String version, boolean updated, LgSetup.Download retry) {
        void discard() { if (retry != null) retry.discard(); }
    }
    private record Retry(LanTv target, String host, String hostKey, String grant, String channel, LgSetup.Download download) {}
    interface ConfirmedInstall { String install(LgPackage pkg) throws Exception; }
    private interface LgWork<T> { T run(LgInstall transport) throws Exception; }

    private final MainActivity a;
    private final LgCredentials lgCredentials;
    private final AndroidTvUpdateFiles androidFiles;
    private final AndroidTvUpdateNow androidNow;
    private final Releases releases;
    private final Handler expiry = new Handler(Looper.getMainLooper());
    private final Runnable expire = () -> expireRetry(SystemClock.elapsedRealtime());
    private Retry retry;
    private boolean installAttempted;
    private final AtomicReference<LgInstall> lgTransport = new AtomicReference<>();
    private String channel = "production";
    private String targetGrant;
    private String status = "";
    private Check result;
    private LanTv setupTarget;
    private LanTv repairTarget;
    private int identityCheckGeneration;
    private TextView progress;

    TvUpdates(MainActivity activity) {
        this(activity, channel -> {
            PublicRelease.Asset asset = PublicRelease.latest(true, channel);
            return new Update(asset.version(), asset.tag, asset::download);
        });
    }

    TvUpdates(MainActivity activity, Releases releases) {
        a = activity;
        this.releases = releases;
        androidFiles = new AndroidTvUpdateFiles(activity);
        androidNow = new AndroidTvUpdateNow(activity);
        lgCredentials = new LgCredentials(a.prefs());
    }

    void open() {
        LanTv target = a.real();
        targetGrant = target == null ? null : target.grantKey;
        clearCheck();
        androidFiles.clear();
        androidNow.reset();
        a.navigate("updates");
        if (target != null && target.phone.profile.equals("lg")) check();
    }

    void backFromGuide(String selectedChannel, String grant) {
        if (!channel.equals(selectedChannel) || !java.util.Objects.equals(targetGrant, grant)) {
            targetGrant = grant;
            channel = selectedChannel;
            clearCheck();
        }
        a.navigate("updates");
    }

    void save(android.os.Bundle state) {
        androidFiles.save(state);
        state.putString("update-channel", channel);
        state.putString("update-target-grant", targetGrant);
    }

    void restore(android.os.Bundle state) {
        androidFiles.restore(state);
        targetGrant = state.getString("update-target-grant");
        channel = "staging".equals(state.getString("update-channel")) ? "staging" : "production";
    }

    void fileResult(int request, int result, android.content.Intent data) {
        androidFiles.result(request, result, data);
    }

    void leave() {
        discardRetry();
        androidFiles.clear();
        androidNow.reset();
    }

    /** The installer may have changed the TV's version. */
    void installerClosed() {
        androidNow.reset();
        if (a.page.equals("updates")) a.render();
    }

    private void discardRetry() {
        if (retry == null) return;
        expiry.removeCallbacks(expire);
        retry.download().discard();
        retry = null;
    }

    void expireRetry(long now) {
        if (retry != null && retry.download().staged().remainingMillis(now) == 0) discardRetry();
    }

    private boolean retryMatches(LanTv target) {
        return target != null && retry.target() == target && "lg".equals(target.phone.profile) && channel.equals(retry.channel())
                && retry.grant().equals(targetGrant) && retry.grant().equals(target.grantKey)
                && retry.host().equals(URI.create(target.phone.url).getHost())
                && retry.hostKey().equals(savedLgPin(retry.host()));
    }

    private void openSetup(LanTv target) {
        if (a.real() != target || !a.page.equals("updates")) return;
        expireRetry(SystemClock.elapsedRealtime());
        if (retry != null && !retryMatches(target)) discardRetry();
        Retry handoff = retry;
        expiry.removeCallbacks(expire);
        retry = null;
        a.tvSetup.openPlatform(target.phone.profile, target.phone, channel, false);
        if (handoff != null) a.lgSetup.retryDownload(handoff.download(), handoff.hostKey());
        else if (installAttempted) a.lgSetup.waitForDownload();
    }

    private void clearCheck() {
        discardRetry();
        installAttempted = false;
        setupTarget = null;
        repairTarget = null;
        result = null;
        status = "";
    }

    void openApps() {
        LanTv target = a.real();
        if (target == null || !target.phone.profile.equals("android") || a.networkBusy) return;
        a.startActivityForResult(management(a, target), TvSetup.REQUEST_MANAGE_APPS);
    }

    static android.content.Intent management(MainActivity a, LanTv target) {
        Phones.Phone selected = target.phone;
        return new android.content.Intent(a, SetupActivity.class)
                .putExtra("manage-tv-apps", URI.create(selected.url).getHost())
                .putExtra("manage-pin", selected.pin)
                .putExtra("manage-grant", target.grantKey);
    }

    void render() {
        LanTv target = a.real();
        if (retry != null && !retryMatches(target)) discardRetry();
        if (target == null) return;
        boolean androidTv = "android".equals(target.phone.profile);
        if (androidTv) androidNow.render(target, channel);
        else if (result == null) a.views.numberedSteps(a.body, a.t("tv_lg_paired_steps"), "setup.instruction");
        a.views.segmentedChoices(a.body, "updates.channel", Arrays.asList(
                new Choices.Option("production", a.t("tv_channel_production")),
                new Choices.Option("staging", a.t("tv_channel_staging"))), channel, value -> {
            if (a.networkBusy || androidNow.running() || channel.equals(value)) return;
            channel = value;
            if (androidTv) {
                androidFiles.clear();
                a.render();
            } else check();
        });
        if (androidTv) {
            androidNow.action(target);
            androidFiles.render(channel);
            return;
        }
        if (result != null && !result.installed().isEmpty()) a.body.addView(a.views.text("Miqat " + result.installed(), 16, a.ink));
        if (!status.isEmpty()) {
            TextView message = a.views.text(a.t(status), 15, a.accent);
            message.setTag("tv.update.status");
            message.setBackground(a.views.panel(18));
            message.setPadding(a.views.dp(14), a.views.dp(12), a.views.dp(14), a.views.dp(12));
            a.body.addView(message);
        }
        progress = a.views.text(a.networkBusy ? a.t(a.networkMessage) : "", 14, a.muted);
        progress.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        if (a.networkBusy) a.views.card(a.body).addView(progress);
        a.views.button(a.body, a.t("aboutCheckUpdates"), this::check).setTag("tv.update.check");
        if (target == setupTarget) {
            a.views.button(a.body, a.t("tv_setup"), () -> authenticate(target,
                    () -> openSetup(target)))
                    .setTag("tv.update.setup");
        } else if (target == repairTarget) {
            a.views.button(a.body, a.t("scan_qr"), () -> a.navigate("pair")).setTag("tv.update.repair");
        }
        Check checked = result;
        if (checked != null && checked.available() != null) {
            a.views.primaryAction(a.body, a.t("tv_update_from_phone"), () -> confirm(checked))
                    .setTag("tv.update.install");
        }
    }

    boolean checkingIdentity() {
        return a.networkBusy && a.page.equals("updates") && a.networkGeneration == identityCheckGeneration;
    }

    private void check() {
        LanTv target = a.real();
        if (target == null || !"lg".equals(target.phone.profile) || a.networkBusy) return;
        clearCheck();
        a.networkMessage = "aboutCheckingUpdates";
        identityCheckGeneration = a.networkGeneration + 1;
        authenticate(target, () -> checkAuthenticated(target));
    }

    private void authenticate(LanTv target, Runnable next) {
        String host = URI.create(target.phone.url).getHost();
        String grant = targetGrant;
        a.network(() -> {
            verify(target, host, grant);
            return host;
        }, verified -> {
            if (a.real() != target || !a.page.equals("updates")) return;
            if (!target.grantKey.equals(grant)) {
                a.navigate("pair");
                return;
            }
            next.run();
        }, failure -> {
            if (a.real() != target || !a.page.equals("updates")) return;
            boolean rejected = LanTv.isPairingRejected(failure);
            if (retry != null && (rejected || !retryMatches(target))) discardRetry();
            setupTarget = retry == null ? null : target;
            repairTarget = rejected ? target : null;
            result = null;
            status = "disconnected";
            a.render();
        });
    }

    private void checkAuthenticated(LanTv target) {
        String host = URI.create(target.phone.url).getHost();
        String lgPin = savedLgPin(host);
        if (lgPin.isEmpty() || !lgCredentials.has(host)) {
            setupTarget = target;
            status = "tv_update_lg_setup";
            a.render();
            return;
        }
        String chosenChannel = channel;
        String grant = targetGrant;
        a.networkMessage = "aboutCheckingUpdates";
        a.network(() -> {
            Update release;
            try {
                release = releases.latest(chosenChannel);
            } catch (PublicRelease.Unavailable unavailable) {
                Log.w(TAG, "Public release unavailable", unavailable);
                release = null;
            }
            Update candidate = release;
            LanTv.savedSetupTarget(a.phones, target.phone.pin, host, "lg", grant);
            return withLg(host, lgPin, transport -> {
                String installed = transport.installedVersion();
                if (installed.isEmpty()) throw new IOException("Miqat is missing from the paired LG TV");
                return new Check(installed, candidate != null
                        && WebOsRelease.INSTANCE.canInstallPackage(installed, candidate.version(), true) ? candidate : null);
            });
        }, checked -> {
            if (a.real() != target || !a.page.equals("updates") || !chosenChannel.equals(channel)) return;
            result = checked;
            status = checked.available() == null ? "aboutNoUpdate" : "aboutNewUpdate";
            a.render();
        }, error -> {
            if (a.real() != target || !a.page.equals("updates") || !chosenChannel.equals(channel)) return;
            if (LanTv.isPairingRejected(error)) {
                a.navigate("pair");
                return;
            }
            setupTarget = target;
            failed();
        });
    }

    private void confirm(Check checked) {
        LanTv target = a.real();
        if (target == null || checked != result) return;
        String chosenChannel = channel;
        a.views.dialog().setTitle(a.t("aboutInstallUpdate"))
                .setMessage(target.phone.name + "\nMiqat " + checked.available().version())
                .setNegativeButton(a.t("cancel"), null)
                .setPositiveButton(a.t("aboutInstallUpdate"), (dialog, which) -> install(target, checked, chosenChannel))
                .show();
    }

    static Installation installConfirmedLg(File cache, String tag, boolean staging, Callable<String> installed,
            LgPublicDownload.Transfer download, ConfirmedInstall install) throws Exception {
        LgSetup.Download staged = LgSetup.stagePublicPackage(installed, tag, staging, cache, download);
        if (staged.selected() == null) return new Installation(staged.installed(), false, null);
        boolean retain = staged.reconnect();
        try {
            if (!retain) {
                if (!staged.staged().matches() || staged.staged().remainingMillis(SystemClock.elapsedRealtime()) == 0)
                    throw new IOException("Verified LG package changed or expired");
                try {
                    return new Installation(install.install(staged.selected()), true, null);
                } catch (LgInstall.OperationUnconfirmed | LgInstall.VersionReadFailed interrupted) {
                    Log.w(TAG, "LG installation was not confirmed; reconnect before retrying", interrupted);
                    retain = true;
                }
            }
            return new Installation(null, false, staged);
        } finally {
            if (!retain) staged.discard();
        }
    }

    private void install(LanTv target, Check checked, String chosenChannel) {
        if (a.real() != target || checked != result || !chosenChannel.equals(channel) || a.networkBusy) return;
        if (!"lg".equals(target.phone.profile)) return;
        installAttempted = true;
        String host = URI.create(target.phone.url).getHost();
        String lgPin = savedLgPin(host);
        String grant = targetGrant;
        Update update = checked.available();
        a.networkMessage = "aboutCheckingUpdates";
        int generation = a.networkGeneration + 1;
        a.network(() -> {
            int[] last = {-1};
            PublicRelease.Progress receiving = (done, total) -> {
                int percent = (int) (100 * done / total);
                if (last[0] == percent) return;
                last[0] = percent;
                progress(generation, "tv_public_downloading", percent);
            };
            verify(target, host, grant);
            return withLg(host, lgPin, transport -> installConfirmedLg(a.getCacheDir(), update.tag(), "staging".equals(chosenChannel), () -> {
                requireSelection(target, checked, chosenChannel, generation);
                String installed = transport.installedVersion();
                requireSelection(target, checked, chosenChannel, generation);
                return installed;
            }, directory -> update.transfer().download(directory, receiving), pkg -> {
                LgInstall.UpdateCheck paired = () -> {
                    String version = verify(target, host, grant);
                    requireSelection(target, checked, chosenChannel, generation);
                    return version;
                };
                paired.verify();
                transport.install(pkg, paired, (stage, percent) -> progress(generation, stage.label, percent));
                return pkg.version;
            }));
        }, completed -> {
            if (a.real() != target || !a.page.equals("updates") || !chosenChannel.equals(channel) || result != checked
                    || !grant.equals(target.grantKey) || !host.equals(URI.create(target.phone.url).getHost())
                    || !lgPin.equals(savedLgPin(host))) {
                completed.discard();
                return;
            }
            if (completed.retry() != null) {
                discardRetry();
                retry = new Retry(target, host, lgPin, grant, chosenChannel, completed.retry());
                long now = SystemClock.elapsedRealtime();
                long remaining = retry.download().staged().remainingMillis(now);
                if (remaining == 0) expireRetry(now);
                else expiry.postDelayed(expire, remaining);
                setupTarget = target;
                failed();
                return;
            }
            result = new Check(completed.version(), null);
            status = completed.updated() ? "tv_update_installed" : "aboutNoUpdate";
            a.render();
        }, error -> {
            if (a.real() != target || !a.page.equals("updates") || !chosenChannel.equals(channel) || result != checked) return;
            if (LanTv.isPairingRejected(error)) {
                a.navigate("pair");
                return;
            }
            authenticate(target, () -> {
                setupTarget = target;
                failed();
            });
        }, Installation::discard);
    }

    private void requireSelection(LanTv target, Check checked, String chosenChannel, int generation) throws Exception {
        requireActive();
        FutureTask<Boolean> selected = new FutureTask<>(() -> a.networkGeneration == generation && a.networkBusy
                && a.page.equals("updates") && a.real() == target && result == checked && channel.equals(chosenChannel));
        a.runOnUiThread(selected);
        if (!selected.get()) throw new InterruptedException("TV update selection changed");
    }

    private <T> T withLg(String host, String pin, LgWork<T> work) throws Exception {
        try (LgInstall transport = new LgInstall()) {
            requireActive();
            if (!lgTransport.compareAndSet(null, transport)) throw new IOException("Another LG update connection is active");
            try {
                requireActive();
                lgCredentials.connectSaved(transport, host, pin);
                requireActive();
                return work.run(transport);
            } finally {
                lgTransport.compareAndSet(transport, null);
            }
        }
    }

    private String verify(LanTv target, String host, String grant) throws Exception {
        requireActive();
        String version = LgPublicDownload.verifyPeer(a, target.phone.pin, host, grant);
        requireActive();
        return version;
    }

    private static void requireActive() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }

    private String savedLgPin(String host) { return a.prefs().getString("lg-key-" + host, ""); }

    private void failed() {
        result = null;
        status = "tv_update_lg_failed";
        a.render();
    }

    private void progress(int generation, String label, int percent) {
        a.runOnUiThread(() -> {
            if (a.networkGeneration != generation || !a.networkBusy || a.isDestroyed() || progress == null) return;
            progress.setText(percent < 0 ? a.t(label) : String.join(" · ", a.t(label), NumberFormat
                    .getPercentInstance(a.ar ? Locale.forLanguageTag("ar") : Locale.ENGLISH)
                    .format(percent / 100d)));
        });
    }

    void stop() {
        discardRetry();
        androidNow.pause();
        if (!a.page.equals("updates") || !a.networkBusy) return;
        if (a.real() != null && "android".equals(a.real().phone.profile)) {
            androidFiles.interrupted();
            a.cancelNetwork();
            return;
        }
        a.cancelNetwork();
        LgInstall transport = lgTransport.getAndSet(null);
        if (transport != null) transport.close();
        status = "tv_update_interrupted";
        result = null;
    }
}
