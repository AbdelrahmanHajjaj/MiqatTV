package tv.miqat.companion;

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
import tv.miqat.companion.about.AboutUpdates;
import tv.miqat.companion.core.AndroidPackageUpdate;
import tv.miqat.core.WebOsRelease;
import tv.miqat.installer.PairedAndroidUpdate;
import tv.miqat.installer.PublicRelease;

/** Foreground update flow for the currently paired TV. No setup steps run during an update. */
final class TvUpdates {
    private static final String TAG = "MiqatTvUpdates";
    private record Update(String version, long code, PublicRelease.Asset release, File local) {}
    private record Check(String installed, Update available) {}
    record Installation(String version, boolean updated) {}
    private interface LgWork<T> { T run(LgInstall transport) throws Exception; }

    private final MainActivity a;
    private final LgCredentials lgCredentials;
    private final AtomicReference<LgInstall> lgTransport = new AtomicReference<>();
    private String channel = "production";
    private String localTargetPin;
    private String localSource;
    private String status = "";
    private Check result;
    private LanTv setupTarget;
    private int identityCheckGeneration;
    private TextView progress;

    TvUpdates(MainActivity activity) {
        a = activity;
        lgCredentials = new LgCredentials(a.prefs());
    }

    static long androidVersionCode(PublicRelease.Asset asset) throws IOException, org.json.JSONException {
        return asset.staging ? asset.stagingAndroidCode() : AboutUpdates.androidTvCode(asset.tag);
    }

    void open() {
        localSource = null;
        localTargetPin = null;
        openSelectedSource();
    }

    void backFromGuide(String selectedChannel) {
        if (!channel.equals(selectedChannel)) {
            channel = selectedChannel;
            clearCheck();
        }
        a.navigate("updates");
    }

    void afterSetup(android.content.Intent data) {
        LanTv target = a.real();
        if (data == null || target == null || !a.page.equals("tv-setup") || !target.phone.profile.equals("android")
                || !target.phone.pin.equals(data.getStringExtra(SetupActivity.EXTRA_PAIRED_PIN))
                || !URI.create(target.phone.url).getHost().equals(data.getStringExtra(SetupActivity.EXTRA_SETUP_HOST))) {
            a.navigate("pair");
            return;
        }
        localSource = data.getStringExtra(SetupActivity.EXTRA_LOCAL_SOURCE);
        localTargetPin = localSource == null ? null : target.phone.pin;
        channel = "staging".equals(data.getStringExtra("release-channel")) ? "staging" : "production";
        openSelectedSource();
    }

    void save(android.os.Bundle state) {
        state.putString("update-local-target", localTargetPin);
        state.putString("update-local-source", localSource);
        state.putString("update-channel", channel);
    }

    void restore(android.os.Bundle state) {
        localTargetPin = state.getString("update-local-target");
        localSource = state.getString("update-local-source");
        channel = "staging".equals(state.getString("update-channel")) ? "staging" : "production";
    }

    private void openSelectedSource() {
        clearCheck();
        a.navigate("updates");
        check();
    }

    private void clearCheck() {
        setupTarget = null;
        result = null;
        status = "";
    }

    void openApps() {
        LanTv target = a.real();
        if (target == null || !target.phone.profile.equals("android") || a.networkBusy) return;
        String host = URI.create(target.phone.url).getHost();
        a.network(() -> {
            verify(target, host);
            return host;
        }, verified -> {
            if (a.real() != target || a.isFinishing()) return;
            a.startActivityForResult(new android.content.Intent(a, SetupActivity.class).putExtra("manage-tv-apps", verified)
                    .putExtra(SetupActivity.EXTRA_PAIRED_PIN, target.phone.pin), SetupActivity.REQUEST_SETUP);
        }, () -> a.notice("disconnected"));
    }

    void render() {
        if (localTargetPin != null) a.body.addView(a.views.text(a.t("tv_local"), 15, a.ink));
        else a.views.segmentedChoices(a.body, "updates.channel", Arrays.asList(
                new Choices.Option("production", a.t("tv_channel_production")),
                new Choices.Option("staging", a.t("tv_channel_staging"))), channel, value -> {
            if (a.networkBusy || channel.equals(value)) return;
            channel = value;
            check();
        });
        if (result != null && !result.installed().isEmpty()) a.body.addView(a.views.text("Miqat " + result.installed(), 16, a.ink));
        if (!status.isEmpty()) a.body.addView(a.views.text(a.t(status), 15, a.accent));
        progress = a.views.text(a.networkBusy ? a.t(a.networkMessage) : "", 14, a.muted);
        progress.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        if (a.networkBusy) a.body.addView(progress);
        a.views.button(a.body, a.t("aboutCheckUpdates"), this::check).setTag("tv.update.check");
        LanTv target = a.real();
        if (target != null && target == setupTarget) {
            a.views.button(a.body, a.t("tv_setup"), () -> authenticate(target,
                    () -> a.tvSetup.openPlatform(target.phone.profile, target.phone, channel, localSource != null)))
                    .setTag("tv.update.setup");
        } else if (status.equals("disconnected")) {
            a.views.button(a.body, a.t("scan_qr"), () -> a.pairingUi.openRepair(target.phone.pin)).setTag("tv.update.repair");
        }
        Check checked = result;
        if (checked != null && checked.available() != null) {
            a.views.button(a.body, a.t("aboutInstallUpdate"), () -> confirm(checked))
                    .setTag("tv.update.install");
        }
    }

    boolean checkingIdentity() {
        return a.networkBusy && a.page.equals("updates") && a.networkGeneration == identityCheckGeneration;
    }

    private void check() {
        LanTv target = a.real();
        if (target == null || a.networkBusy) return;
        clearCheck();
        a.networkMessage = "aboutCheckingUpdates";
        identityCheckGeneration = a.networkGeneration + 1;
        authenticate(target, () -> checkAuthenticated(target));
    }

    private void authenticate(LanTv target, Runnable next) {
        String host = URI.create(target.phone.url).getHost();
        a.network(() -> {
            verify(target, host);
            return host;
        }, verified -> {
            if (a.real() == target && a.page.equals("updates")) next.run();
        }, () -> {
            if (a.real() != target || !a.page.equals("updates")) return;
            setupTarget = null;
            result = null;
            status = "disconnected";
            a.render();
        });
    }

    private void checkAuthenticated(LanTv target) {
        boolean lg = target.phone.profile.equals("lg");
        String host = URI.create(target.phone.url).getHost();
        String previousHost = previousAndroidHost();
        String lgPin = savedLgPin(host);
        if (lg ? lgPin.isEmpty() || !lgCredentials.has(host)
                : !PairedAndroidUpdate.remembered(a, host, target.phone.pin, previousHost)) {
            setupTarget = target;
            status = lg ? "tv_update_lg_setup" : "tv_update_android_setup";
            a.render();
            return;
        }
        if (localTargetPin != null && !localTargetPin.equals(target.phone.pin)) {
            a.navigate("pair");
            return;
        }
        String selectedLocal = localSource;
        String chosenChannel = channel;
        a.networkMessage = "aboutCheckingUpdates";
        a.network(() -> {
            Update candidate;
            if (selectedLocal != null) {
                File local = PairedAndroidUpdate.localPackage(a, selectedLocal);
                PairedAndroidUpdate.Version archive = PairedAndroidUpdate.archiveVersion(a, local);
                candidate = new Update(archive.name(), archive.code(), null, local);
            } else {
                try {
                    PublicRelease.Asset asset = PublicRelease.latest(lg, chosenChannel);
                    long code = lg ? 0 : androidVersionCode(asset);
                    candidate = new Update(asset.version(), code, asset, null);
                } catch (PublicRelease.Unavailable unavailable) {
                    Log.w(TAG, "Public release unavailable", unavailable);
                    candidate = null;
                }
            }
            if (lg) {
                return withLg(host, lgPin, transport -> {
                    String installed = transport.installedVersion();
                    if (installed.isEmpty()) throw new IOException("Miqat is missing from the paired LG TV");
                    return new Check(installed, candidate != null
                            && WebOsRelease.INSTANCE.canInstallPackage(installed, candidate.version(), true) ? candidate : null);
                });
            }
            try (PairedAndroidUpdate transport = new PairedAndroidUpdate(a, host, target.phone.pin, previousHost)) {
                PairedAndroidUpdate.Version installed = transport.version();
                return new Check(installed.name(), candidate != null
                        && AndroidPackageUpdate.INSTANCE.available(installed.code(), candidate.code()) ? candidate : null);
            }
        }, checked -> {
            if (a.real() != target || !a.page.equals("updates") || !chosenChannel.equals(channel)) return;
            result = checked;
            status = checked.available() == null ? "aboutNoUpdate" : "aboutNewUpdate";
            a.render();
        }, () -> {
            if (a.real() == target && a.page.equals("updates") && chosenChannel.equals(channel)) {
                setupTarget = target;
                failed(lg);
            }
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

    static Installation installConfirmedLg(File cache, String tag, Callable<String> installed,
            LgPackage.Transfer download, LgPackage.Use<String> install) throws Exception {
        LgPackage.Checked<String> checked = LgPackage.withPublicPackage(cache, tag, installed, download, install);
        return checked.value() == null ? new Installation(checked.installed(), false) : new Installation(checked.value(), true);
    }

    private void install(LanTv target, Check checked, String chosenChannel) {
        if (a.real() != target || checked != result || !chosenChannel.equals(channel) || a.networkBusy) return;
        boolean lg = target.phone.profile.equals("lg");
        String host = URI.create(target.phone.url).getHost();
        String previousHost = previousAndroidHost();
        String lgPin = savedLgPin(host);
        Update update = checked.available();
        a.networkMessage = lg ? "aboutCheckingUpdates" : update.local() == null ? "tv_public_downloading" : "lg_sending";
        int generation = a.networkGeneration + 1;
        a.network(() -> {
            int[] last = {-1};
            PublicRelease.Progress receiving = (done, total) -> {
                int percent = (int) (100 * done / total);
                if (last[0] == percent) return;
                last[0] = percent;
                progress(generation, "tv_public_downloading", percent);
            };
            if (lg) {
                verify(target, host);
                return withLg(host, lgPin, transport -> installConfirmedLg(a.getCacheDir(), update.release().tag, () -> {
                    requireSelection(target, checked, chosenChannel, generation);
                    String installed = transport.installedVersion();
                    requireSelection(target, checked, chosenChannel, generation);
                    return installed;
                }, directory -> update.release().download(directory, receiving), pkg -> {
                    verify(target, host);
                    requireSelection(target, checked, chosenChannel, generation);
                    transport.install(pkg, true, (stage, percent) -> progress(generation, stage.label, percent));
                    return pkg.version;
                }));
            }
            File file = update.local() != null ? update.local() : update.release().download(a.getCacheDir(), receiving);
            verify(target, host);
            try (PairedAndroidUpdate transport = new PairedAndroidUpdate(a, host, target.phone.pin, previousHost)) {
                transport.install(a, file, new PairedAndroidUpdate.Version(update.version(), update.code()),
                        percent -> progress(generation, "lg_sending", percent));
            }
            return new Installation(update.version(), true);
        }, completed -> {
            if (a.real() != target || !a.page.equals("updates") || !chosenChannel.equals(channel) || result != checked) return;
            result = new Check(completed.version(), null);
            status = completed.updated() ? "tv_update_installed" : "aboutNoUpdate";
            a.render();
        }, () -> {
            if (a.real() != target || !a.page.equals("updates") || !chosenChannel.equals(channel) || result != checked) return;
            authenticate(target, () -> {
                setupTarget = target;
                failed(lg);
            });
        });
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

    private void verify(LanTv target, String host) throws Exception {
        requireActive();
        LanTv.verifySetupTarget(a, a.phones, target.phone.pin, host, target.phone.profile);
        requireActive();
    }

    private static void requireActive() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }

    private String savedLgPin(String host) { return a.prefs().getString("lg-key-" + host, ""); }

    private String previousAndroidHost() {
        return a.getSharedPreferences("SetupActivity", MainActivity.MODE_PRIVATE).getString("last_tv", "");
    }

    private void failed(boolean lg) {
        result = null;
        status = lg ? "tv_update_lg_failed" : "tv_update_android_failed";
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
        if (!a.page.equals("updates") || !a.networkBusy) return;
        a.cancelNetwork();
        LgInstall transport = lgTransport.getAndSet(null);
        if (transport != null) transport.close();
        status = "tv_update_interrupted";
        result = null;
    }
}
