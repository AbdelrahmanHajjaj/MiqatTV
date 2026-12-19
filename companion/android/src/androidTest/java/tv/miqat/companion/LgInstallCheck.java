package tv.miqat.companion;

import android.app.Instrumentation;
import android.content.SharedPreferences;
import android.net.Uri;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.URL;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Paired only with check-lg-install.cjs on the host, never a physical TV. */
@SuppressWarnings("deprecation")
final class LgInstallCheck {
    static void run(Instrumentation test)throws Exception {
        for(String bad:new String[]{"127.0.0.1","example.com","192.168.1.2;reboot","192.168.01.2","256.1.2.3","8.8.8.8"})
            LanCheck.rejects(()->LgInstall.host(bad));
        CompanionCheck.check(LgInstall.frames("{\"returnValue\":true,\"text\":\"}\\\"{\",\"a\":[{}]}\n{\"returnValue\":false}").size()==2,"LG JSON frames");
        LanCheck.rejects(()->LgInstall.frames("[]"));
        LanCheck.rejects(()->LgInstall.frames("{\"a\":"+new String(new char[40]).replace("\0","[")+"0"));
        String host="10.0.2.2",pin="";
        try(LgInstall probe=new LgInstall()) {
            try{probe.connect(host,"",new byte[0]);throw new AssertionError("Unknown host accepted");}
            catch(LgInstall.Trust trust){pin=trust.key;}
        }
        final String expected=pin;
        SharedPreferences prefs = test.getTargetContext().getSharedPreferences("lg-credential-fixture", 0);
        LgCredentials credentials = new LgCredentials(prefs);
        byte[] remembered = password();
        byte[] privateKey = LgInstall.downloadKey(host);
        try {
            credentials.save(host, expected, remembered, privateKey);
            CompanionCheck.check(new LgCredentials(prefs).has(host), "Remembered LG passphrase missing");
            CompanionCheck.check(!credentials.has("10.0.2.3"), "Passphrase offered for a different TV");
            CompanionCheck.check(!prefs.getAll().toString().contains(new String(remembered, StandardCharsets.UTF_8)),
                    "LG passphrase persisted in plaintext");
            CompanionCheck.check(!prefs.getAll().toString().contains("PRIVATE KEY"), "LG key persisted in plaintext");
            LanCheck.rejects(() -> credentials.read(host, "changed host key"));
            Arrays.fill(remembered, (byte) 0);
            remembered = new LgCredentials(prefs).read(host, expected);
            CompanionCheck.check(Arrays.equals(remembered, password()), "Remembered passphrase did not reopen");
        } finally {
            Arrays.fill(privateKey, (byte) 0);
            credentials.forget(host);
        }
        CompanionCheck.check(!credentials.has(host) && !prefs.contains("lg-private-" + host),
                "Forget left saved LG credentials");
        try(LgInstall wrong=new LgInstall()) {
            LanCheck.rejects(()->wrong.connect(host,Base64.getEncoder().encodeToString(new byte[64]),password()));
        }
        try(LgInstall wrongPhrase=new LgInstall()) {LanCheck.rejects(()->wrongPhrase.connect(host,expected,"wrong".getBytes(StandardCharsets.UTF_8)));}
        File fixture=new File(test.getTargetContext().getCacheDir(),"lg-wire-fixture.ipk");
        HttpURLConnection download=(HttpURLConnection)new URL("http://10.0.2.2:9991/fixture.ipk").openConnection();
        download.setConnectTimeout(10000);download.setReadTimeout(10000);download.setInstanceFollowRedirects(false);
        try(InputStream in=download.getInputStream();OutputStream out=new FileOutputStream(fixture)) {
            byte[] b=new byte[65536];int n;long count=0;
            while((n=in.read(b))!=-1){count+=n;if(count>LgPackage.MAX_BYTES)throw new IOException("Fixture too big");out.write(b,0,n);}
        }finally{download.disconnect();}
        CommandClock clock = new CommandClock();
        try(LgInstall tv=new LgInstall(clock)) {
            tv.connect(host,expected,remembered);
            CompanionCheck.check(tv.installedVersion().equals("0.2.0"),"Initial installed version");
            LgPackage pkg=LgPackage.read(fixture);
            checkReleaseTransfer(fixture, pkg.version);
            checkVersionReplies(tv, clock, fixture, pkg.version);
            armFixture("transfer/stall");
            TvUpdates.Installation stalled = TvUpdates.installConfirmedLg(fixture.getParentFile(), "v" + pkg.version, false,
                    tv::installedVersion, directory -> Files.copy(fixture.toPath(), directory.toPath().resolve("update.ipk")).toFile(),
                    candidate -> {
                        tv.install(candidate, () -> "0.2.0", (stage, percent) -> {
                            if (stage == LgInstall.Stage.CHECK_TRANSFER) clock.expireAfterProbe = tv;
                        });
                        throw new AssertionError("An unanswered checksum must block installation");
                    });
            try {
                CompanionCheck.check(!stalled.updated() && stalled.retry() != null && stalled.retry().staged().matches()
                        && tv.installedVersion().equals("0.2.0"), "A checksum timeout on live SSH must retain the verified IPK");
            } finally {
                stalled.discard();
            }
            LanCheck.rejects(() -> tv.install(pkg, () -> pkg.version, (stage, percent) ->
                    CompanionCheck.check(stage != LgInstall.Stage.INSTALL, "The paired app and SSH versions disagree")));
            List<LgInstall.Stage> failedStages = Collections.synchronizedList(new ArrayList<>());
            AtomicBoolean verified = new AtomicBoolean();
            LanCheck.rejects(() -> tv.install(pkg, () -> {
                if (verified.getAndSet(true)) {
                    try {
                        tv.install(LgPackage.read(fixture), () -> "0.2.0", (stage, percent) -> { });
                        throw new AssertionError("A competing update installed during the last pairing check");
                    } catch (LgInstall.OperationUnconfirmed busy) {
                        android.util.Log.i("LgInstallCheck", "Competing update stopped", busy);
                    }
                }
                return "0.2.0";
            }, (stage, percent) -> failedStages.add(stage)));
            CompanionCheck.check(!failedStages.contains(LgInstall.Stage.CHECK_VERSION),
                    "Refused install reached version confirmation");
            CompanionCheck.check(tv.installedVersion().equals("0.2.0"),"Failed install changed version");
            List<Integer> sent = Collections.synchronizedList(new ArrayList<>());
            List<LgInstall.Stage> stages = Collections.synchronizedList(new ArrayList<>());
            TvUpdates.Installation completed = TvUpdates.installConfirmedLg(fixture.getParentFile(), "v" + pkg.version, false,
                    tv::installedVersion, directory -> java.nio.file.Files.copy(fixture.toPath(),
                            directory.toPath().resolve("update.ipk")).toFile(), candidate -> {
                        tv.install(candidate, () -> "0.2.0", (stage, percent) -> {
                            if (stage == LgInstall.Stage.SEND) sent.add(percent);
                            if (stages.isEmpty() || stages.get(stages.size() - 1) != stage) stages.add(stage);
                        });
                        return candidate.version;
                    });
            CompanionCheck.check(completed.updated() && completed.version().equals(pkg.version), "Reported confirmed LG update");
            CompanionCheck.check(sent.size() > 2 && sent.get(0) == 0 && sent.get(sent.size() - 1) == 100,
                    "LG transfer must report intermediate percentages and completion");
            for (int i = 1; i < sent.size(); i++)
                CompanionCheck.check(sent.get(i) > sent.get(i - 1), "LG transfer percent went backward");
            CompanionCheck.check(stages.equals(Arrays.asList(LgInstall.Stage.SEND, LgInstall.Stage.CHECK_TRANSFER,
                    LgInstall.Stage.INSTALL, LgInstall.Stage.CHECK_VERSION)), "LG install stages out of order");
            CompanionCheck.check(tv.installedVersion().equals(pkg.version),"Installed version not verified");
            List<LgInstall.Stage> repeatedStages = new ArrayList<>();
            LanCheck.rejects(() -> tv.install(pkg, () -> "0.2.0", (stage, percent) -> repeatedStages.add(stage)));
            CompanionCheck.check(repeatedStages.isEmpty(), "A paired update must reject an equal IPK before sending it");
            tv.launch();
            verifyRemembered(test, host, fixture, LgInstall.fingerprint(expected));
        }finally{if(fixture.exists()&&!fixture.delete())throw new IOException("Cannot clean fixture");}
    }

    private static final class CommandClock implements java.util.function.LongSupplier {
        private long offset;
        private LgInstall expireAfterProbe;

        @Override public long getAsLong() {
            long now = System.nanoTime() + offset;
            if (expireAfterProbe != null) {
                LgInstall session = expireAfterProbe;
                expireAfterProbe = null;
                // SSH delivers both channels in order. The probe completes after any partial reply arrives.
                try {
                    CompanionCheck.check(session.installedVersion().equals("0.2.0"), "LG SSH probe version");
                } catch (IOException | com.jcraft.jsch.JSchException | org.json.JSONException failure) {
                    throw new AssertionError("Could not verify the SSH reply reached the phone", failure);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("LG SSH probe interrupted", interrupted);
                }
                offset += java.util.concurrent.TimeUnit.HOURS.toNanos(1);
            }
            return now;
        }
    }

    private static void checkVersionReplies(LgInstall tv, CommandClock clock, File fixture, String version) throws Exception {
        File cache = fixture.getParentFile();
        String tag = "v" + version;
        for (String fault : List.of("silent", "partial", "open")) {
            for (boolean direct : List.of(false, true)) {
                LgPublicDownload.Transfer transfer = directory -> {
                    File verified = Files.copy(fixture.toPath(), directory.toPath().resolve("fixture.ipk")).toFile();
                    if (fault.equals("open")) armFixture("channel/stall");
                    else {
                        armFixture("version/" + fault);
                        clock.expireAfterProbe = tv;
                    }
                    return verified;
                };
                LgSetup.Download retry = direct
                        ? TvUpdates.installConfirmedLg(cache, tag, false, tv::installedVersion, transfer, pkg -> {
                            throw new AssertionError("An incomplete version read must never run Install");
                        }).retry()
                        : LgSetup.stagePublicPackage(tv::installedVersion, tag, false, cache, transfer);
                CompanionCheck.check(retry != null, "A " + fault + " final LG read must retain the verified download");
                try {
                    CompanionCheck.check(retry.reconnect() && retry.installed() == null && retry.staged().matches(),
                            "The final read must require reconnecting with the same verified IPK");
                    CompanionCheck.check(tv.installedVersion().equals("0.2.0"), "An incomplete command must leave SSH working");
                } finally {
                    retry.discard();
                }
            }
        }
        armFixture("channel/refuse");
        try {
            tv.installedVersion();
            throw new AssertionError("A refused channel returned a version");
        } catch (com.jcraft.jsch.JSchException refused) {
            CompanionCheck.check(tv.installedVersion().equals("0.2.0"), "An explicit channel refusal must stay terminal on working SSH");
        }
        for (String fault : List.of("malformed", "oversized", "truncated")) {
            armFixture("version/" + fault);
            try {
                tv.installedVersion();
                throw new AssertionError("LG accepted a " + fault + " reply");
            } catch (IOException invalid) {
                CompanionCheck.check(!(invalid instanceof LgInstall.VersionReadFailed), "A " + fault + " reply is a hard failure");
            }
        }
    }

    private static void checkReleaseTransfer(File fixture, String version) throws Exception {
        File cache = fixture.getParentFile();
        String tag = "v" + version;
        String newer = (Integer.parseInt(version.split("[.]")[0]) + 1) + ".0.0";
        for (boolean direct : List.of(false, true)) {
            for (String after : List.of(version, newer, "", "disconnected")) {
                AtomicReference<String> installed = new AtomicReference<>("0.2.0");
                AtomicReference<java.nio.file.Path> downloaded = new AtomicReference<>();
                List<String> reads = new ArrayList<>();
                java.util.concurrent.Callable<String> liveVersion = () -> {
                    String current = installed.get();
                    reads.add(current);
                    if (current.equals("disconnected")) {
                        EOFException closed = new EOFException("LG session ended");
                        if (direct) throw new LgInstall.VersionReadFailed(closed);
                        throw closed;
                    }
                    return current;
                };
                LgPublicDownload.Transfer transfer = directory -> {
                    installed.set(after);
                    downloaded.set(Files.copy(fixture.toPath(), directory.toPath().resolve("fixture.ipk")));
                    return downloaded.get().toFile();
                };
                try {
                    if (direct) {
                        TvUpdates.Installation result = TvUpdates.installConfirmedLg(cache, tag, false, liveVersion, transfer,
                                pkg -> { throw new AssertionError("A stale confirmed LG release must not install"); });
                        if (after.equals("disconnected")) {
                            LanCheck.check(!result.updated() && result.version() == null && result.retry().reconnect()
                                    && result.retry().selected().file.isFile());
                            result.retry().staged().discard();
                        } else {
                            LanCheck.check(!result.updated() && result.version().equals(after) && result.retry() == null);
                        }
                    } else {
                        LgSetup.Download result = LgSetup.stagePublicPackage(liveVersion, tag, false, cache, transfer);
                        LanCheck.check(result.selected() == null && result.status().equals("aboutNoUpdate") && result.installed().equals(after));
                    }
                    LanCheck.check(direct || !after.equals("disconnected"));
                } catch (IOException ended) {
                    LanCheck.check(!direct && after.equals("disconnected") && ended instanceof EOFException);
                } finally {
                    java.nio.file.Path file = downloaded.get();
                    LanCheck.check(file != null && !Files.exists(file) && !Files.exists(file.getParent()));
                    LanCheck.check(reads.equals(List.of("0.2.0", after)));
                }
            }
        }
        for (boolean incomplete : List.of(true, false)) {
            AtomicReference<java.nio.file.Path> returned = new AtomicReference<>();
            int[] reads = {0};
            try {
                LgSetup.stagePublicPackage(() -> {
                    if (++reads[0] > 1) throw new AssertionError("Unverified package triggered a second TV read");
                    return "0.2.0";
                }, incomplete ? tag : "v" + newer, false, cache, directory -> {
                    java.nio.file.Path path = directory.toPath().resolve("fixture.ipk");
                    returned.set(incomplete ? Files.write(path, new byte[64]) : Files.copy(fixture.toPath(), path));
                    return path.toFile();
                });
                throw new AssertionError("An incomplete or wrong-version package was accepted");
            } catch (IOException invalid) {
                java.nio.file.Path path = returned.get();
                String[] retained = LgGuidePackage.directory(cache).toFile().list();
                LanCheck.check(reads[0] == 1 && path != null && !Files.exists(path) && !Files.exists(path.getParent())
                        && retained != null && retained.length == 0);
            }
        }
    }

    private static void verifyRemembered(Instrumentation test, String host, File fixture, String fingerprint) throws Exception {
        MainActivity phone = LiveUiCheck.launch(test);
        CompanionCheck.check(!LgGuidePackage.directory(phone.getCacheDir()).resolve("fixture-interrupted.ipk").toFile().exists(),
                "Starting a new phone process must remove the previous guide's interrupted package");
        SharedPreferences prefs = phone.prefs();
        String oldHost = prefs.getString("lg-host", null);
        LgCredentials credentials = new LgCredentials(prefs);
        File selected = new File(phone.getCacheDir(), "lg-selected.ipk");
        CompanionCheck.check(!credentials.has(host) && !prefs.contains("lg-key-" + host),
                "LG UI fixture needs a fresh installation identity");
        CompanionCheck.check(!selected.exists(), "LG UI fixture needs an empty package cache");
        try {
            openLocalSetup(test, phone, fixture);
            test.runOnMainSync(() -> {
                ((EditText) phone.body.findViewWithTag("lg.host")).setText(host);
                ((EditText) phone.body.findViewWithTag("lg.passphrase")).setText("miqat-fixture-only");
                phone.body.findViewWithTag("lg.remember").performClick();
                phone.getWindow().getDecorView().findViewWithTag("lg.connect").performClick();
                TextView stage = phone.getWindow().getDecorView().findViewWithTag("lg.progress");
                CompanionCheck.check(stage != null && stage.getText().toString().equals(phone.t("lg_connecting")),
                        "Connecting stage must be visible on the setup screen");
            });
            LiveUiCheck.confirmDialog(test, phone.t("lg_trust_info") + "\n\n" + host + "\n" + fingerprint,
                    phone.t("lg_trust"));
            LiveUiCheck.untilUi(test, () -> !phone.networkBusy && phone.body.findViewWithTag("lg.install") != null);
            CompanionCheck.check(credentials.has(host), "First-time trust did not save the opted-in passphrase");

            openLocalSetup(test, phone, fixture);
            test.runOnMainSync(() -> {
                EditText address = phone.body.findViewWithTag("lg.host");
                EditText phrase = phone.body.findViewWithTag("lg.passphrase");
                Switch remember = phone.body.findViewWithTag("lg.remember");
                CompanionCheck.check(host.contentEquals(address.getText()) && remember.isChecked()
                        && phrase.length() == 0 && phone.t("lg_saved_passphrase").contentEquals(phrase.getHint()),
                        "LG setup must reopen with the saved address and a blank passphrase field");
            });
            LiveUiCheck.click(test, phone, "lg.connect");
            LiveUiCheck.untilUi(test, () -> !phone.networkBusy && phone.body.findViewWithTag("lg.install") != null);
            verifyDownloadReconnect(test, phone, fixture);
            verifyPairedReconnect(test, phone, host, credentials, fixture);
        } finally {
            test.runOnMainSync(phone::finish);
            test.waitForIdleSync();
            credentials.forget(host);
            prefs.edit().putString("lg-host", oldHost).commit();
            if (selected.exists() && !selected.delete()) throw new IOException("Cannot clean selected fixture");
        }
    }

    private static Phones.Phone pairFixture(MainActivity phone, Phones store) throws Exception {
        HttpURLConnection request = (HttpURLConnection) new URL("http://10.0.2.2:9991/fixture.qr").openConnection();
        request.setConnectTimeout(10000);
        request.setReadTimeout(10000);
        request.setInstanceFollowRedirects(false);
        String qr;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(request.getInputStream(), StandardCharsets.US_ASCII))) {
            qr = reader.readLine();
        } finally {
            request.disconnect();
        }
        PairRequest pair = new PairRequest(qr, phone, store);
        pair.request("LG install fixture");
        Phones.Phone saved = pair.poll();
        CompanionCheck.check(saved != null && !saved.pending && "lg".equals(saved.profile), "LG fixture grant was not confirmed");
        return saved;
    }

    private static void verifyPairedReconnect(Instrumentation test, MainActivity phone, String host,
            LgCredentials credentials, File fixture) throws Exception {
        try (PhoneFixture vault = new PhoneFixture(phone)) {
            LanTv direct = new LanTv(phone, vault.store, pairFixture(phone, vault.store), phone.catalog);
            PhoneUiCheck.on(test, () -> {
                phone.lgSetup.close();
                phone.phones = vault.store;
                phone.lanTvs.clear();
                phone.lanTvs.add(direct);
                phone.selected = 2;
            });
            verifyRememberedUpdates(test, phone, direct, fixture, credentials, host);
            vault.store.remove(direct.phone);
            Phones.Phone saved = pairFixture(phone, vault.store);
            LanTv target = new LanTv(phone, vault.store, saved, phone.catalog);
            credentials.clearPassphrase(host);
            PhoneUiCheck.on(test, () -> {
                phone.lanTvs.set(phone.lanTvs.indexOf(direct), target);
                phone.tvSetup.openPlatform("lg", saved, "production", true);
                phone.lgSetup.select(Uri.fromFile(fixture));
            });
            LgSetup guide = phone.lgSetup;
            LiveUiCheck.untilUi(test, () -> !phone.networkBusy && phone.getWindow().getDecorView().findViewWithTag("lg.connect").isEnabled());
            PhoneUiCheck.on(test, () -> {
                assertUnsavedFields(phone, credentials, host);
                ((EditText) phone.body.findViewWithTag("lg.passphrase")).setText("miqat-fixture-only");
            });
            LiveUiCheck.click(test, phone, "lg.connect");
            awaitLgConnected(test, phone);
            android.os.Bundle localPackage = new android.os.Bundle();
            PhoneUiCheck.on(test, () -> {
                guide.save(localPackage);
                guide.source("production", false);
            });
            LgInstall initial = activeSession(guide);
            armFixture("version/disconnect");
            PhoneUiCheck.on(test, () -> guide.startDownload(initial, "production", () ->
                    LgSetup.stagePublicPackage(() -> guide.pairedVersion(initial), "v" + LgPackage.read(fixture).version,
                            false, phone.getCacheDir(), directory -> {
                                throw new AssertionError("The interrupted first version check must not transfer an IPK");
                            })));
            reconnectWithBlankPhrase(test, phone, credentials, host);
            PhoneUiCheck.on(test, () -> CompanionCheck.check(phone.body.findViewWithTag("lg.download") != null
                    && phone.body.findViewWithTag("lg.install") == null, "An interrupted first check must wait for Download"));
            File interrupted = stagePairedRelease(test, phone, target, fixture, "peer-timeout");
            PhoneUiCheck.on(test, () -> guide.expirePublicPackage(android.os.SystemClock.elapsedRealtime()
                    + tv.miqat.core.WebOsRelease.INSTANCE.getPackageRetryWindowMillis()));
            armFixture("version/older");
            reconnectWithBlankPhrase(test, phone, credentials, host);
            PhoneUiCheck.on(test, () -> CompanionCheck.check(!interrupted.exists() && phone.body.findViewWithTag("lg.install") == null
                    && phone.body.findViewWithTag("lg.download") != null, "Expiry while disconnected must wait for an explicit Download"));
            File superseded = stagePairedRelease(test, phone, target, fixture, "disconnect");
            reconnectWithBlankPhrase(test, phone, credentials, host);
            PhoneUiCheck.on(test, () -> CompanionCheck.check(!superseded.exists() && phone.body.findViewWithTag("lg.install") == null,
                    "An equal version on reconnect must discard a release whose final version check was interrupted"));
            LgInstall previous = activeSession(guide);
            File publicPackage = stagePairedRelease(test, phone, target, fixture, "disconnect");
            armFixture("version/older");
            reconnectWithBlankPhrase(test, phone, credentials, host);
            LgInstall retry = activeSession(guide);
            CompanionCheck.check(retry != previous && !retry.installedVersion().isEmpty(), "Blank retry did not open a new paired LG session");
            PhoneUiCheck.on(test, () -> CompanionCheck.check(publicPackage.isFile()
                    && phone.body.findViewWithTag("lg.install") != null,
                    "An older TV must offer the retained public package for manual installation"));
            armFixture("installed/older");
            armFixture("install/disconnect");
            LiveUiCheck.click(test, phone, "lg.install");
            LiveUiCheck.confirmDialog(test, phone.t("lg_install_confirm") + "\nMiqat " + LgPackage.read(fixture).version,
                    phone.t("lg_install"));
            reconnectWithBlankPhrase(test, phone, credentials, host);
            PhoneUiCheck.on(test, () -> CompanionCheck.check(!publicPackage.exists() && phone.body.findViewWithTag("lg.install") == null,
                    "A reconnected TV at the installed version must discard the unconfirmed update"));
            File refused = stagePairedRelease(test, phone, target, fixture, "older");
            armFixture("installed/older");
            armFixture("install/refuse");
            LiveUiCheck.click(test, phone, "lg.install");
            LiveUiCheck.confirmDialog(test, phone.t("lg_install_confirm") + "\nMiqat " + LgPackage.read(fixture).version,
                    phone.t("lg_install"));
            reconnectWithBlankPhrase(test, phone, credentials, host);
            PhoneUiCheck.on(test, () -> CompanionCheck.check(!refused.exists() && phone.body.findViewWithTag("lg.install") == null
                    && phone.body.findViewWithTag("lg.download") != null,
                    "A completed refusal must leave no retry on reconnect to the older TV"));
            armFixture("installed/current");
            File launchPackage = stagePairedRelease(test, phone, target, fixture, "older");
            armFixture("launch/disconnect");
            LiveUiCheck.click(test, phone, "lg.launch");
            armFixture("version/newer");
            reconnectWithBlankPhrase(test, phone, credentials, host);
            PhoneUiCheck.on(test, () -> CompanionCheck.check(!launchPackage.exists() && phone.body.findViewWithTag("lg.install") == null,
                    "A reconnected TV with a newer version must discard the older download"));
            File expiring = stagePairedRelease(test, phone, target, fixture, "older");
            PhoneUiCheck.on(test, () -> {
                guide.expirePublicPackage(android.os.SystemClock.elapsedRealtime() + tv.miqat.core.WebOsRelease.INSTANCE.getPackageRetryWindowMillis());
                CompanionCheck.check(!expiring.exists() && phone.body.findViewWithTag("lg.install") == null
                        && phone.body.findViewWithTag("lg.download") != null, "An expired public package must require a fresh download");
            });
            File backgroundPackage = stagePairedRelease(test, phone, target, fixture, "older");
            LiveUiCheck.returnFromSettings(test, phone);
            PhoneUiCheck.on(test, () -> {
                assertUnsavedFields(phone, credentials, host);
                CompanionCheck.check(!backgroundPackage.exists() && fixture.exists(), "Leaving the app must delete only its staged public package");
                guide.restore(localPackage);
                phone.render();
            });
            LiveUiCheck.click(test, phone, "lg.connect");
            LiveUiCheck.untilUi(test, () -> !phone.networkBusy && phone.getWindow().getDecorView().findViewWithTag("lg.connect") != null);
            PhoneUiCheck.on(test, () -> assertUnsavedFields(phone, credentials, host));
            armFixture("version/older");
            PhoneUiCheck.on(test, () -> ((EditText) phone.body.findViewWithTag("lg.passphrase")).setText("miqat-fixture-only"));
            LiveUiCheck.click(test, phone, "lg.connect");
            awaitLgConnected(test, phone);
            LiveUiCheck.click(test, phone, "lg.install");
            vault.store.remove(saved);
            Phones.Phone replacement = pairFixture(phone, vault.store);
            CompanionCheck.check(replacement.pin.equals(saved.pin) && !replacement.credential().equals(saved.credential()),
                    "The same fixture TV must issue a distinct confirmed grant");
            LiveUiCheck.confirmDialog(test, phone.t("lg_install_confirm") + "\nMiqat " + LgPackage.read(fixture).version,
                    phone.t("lg_install"));
            awaitPairingRepair(test, phone);
            CompanionCheck.check(vault.store.read().get(0).credential().equals(replacement.credential()),
                    "An old Install confirmation must preserve the replacement pairing");

            LanTv replacementTarget = new LanTv(phone, vault.store, replacement, phone.catalog);
            PhoneUiCheck.on(test, () -> {
                phone.lanTvs.set(phone.lanTvs.indexOf(target), replacementTarget);
                phone.tvSetup.openPlatform("lg", replacement, "production", true);
                phone.lgSetup.restore(localPackage);
                phone.render();
                ((EditText) phone.body.findViewWithTag("lg.passphrase")).setText("miqat-fixture-only");
            });
            LiveUiCheck.click(test, phone, "lg.connect");
            awaitLgConnected(test, phone);
            armFixture("pairing/revoke-last");
            LiveUiCheck.click(test, phone, "lg.launch");
            awaitPairingRepair(test, phone);
            CompanionCheck.check(vault.store.read().get(0).credential().equals(replacement.credential()),
                    "Launch must detect a TV-side revocation even with the original grant still saved on the phone");
        }
    }

    private static void awaitPairingRepair(Instrumentation test, MainActivity phone) throws Exception {
        LiveUiCheck.untilUi(test, () -> !phone.networkBusy && phone.page.equals("pair")
                && phone.getWindow().getDecorView().findViewWithTag("pair.scan") != null);
    }

    private enum DirectCase { FINAL_READ, FIRST_READ, PEER_TIMEOUT, INSTALL_REPLY, STARTING, BACKGROUND, CLOSE, CHANGED, SUCCESS, READ_REFUSAL, REFUSAL, REVOKED }

    private static void verifyRememberedUpdates(Instrumentation test, MainActivity phone, LanTv target, File fixture,
            LgCredentials credentials, String host) throws Exception {
        TvUpdates original = phone.tvUpdates;
        String version = LgPackage.read(fixture).version;
        CompanionCheck.check(credentials.has(host), "Direct Updates must use remembered installation credentials");
        try {
            for (DirectCase scenario : DirectCase.values()) {
                armFixture("installed/older");
                java.util.concurrent.atomic.AtomicInteger lookups = new java.util.concurrent.atomic.AtomicInteger();
                java.util.concurrent.atomic.AtomicInteger downloads = new java.util.concurrent.atomic.AtomicInteger();
                PhoneUiCheck.on(test, () -> {
                    phone.tvUpdates = new TvUpdates(phone, channel -> {
                        CompanionCheck.check("production".equals(channel) && lookups.incrementAndGet() == 1,
                                "Reconnecting to a verified LG release must work with the release server offline");
                        return new TvUpdates.Update(version, "v" + version, (directory, progress) -> {
                            CompanionCheck.check(downloads.incrementAndGet() == 1, "The same LG package downloaded twice");
                            File copy = Files.copy(fixture.toPath(), directory.toPath().resolve("fixture.ipk")).toFile();
                            if (scenario == DirectCase.FINAL_READ || scenario == DirectCase.CLOSE || scenario == DirectCase.BACKGROUND)
                                armFixture("version/disconnect");
                            if (scenario == DirectCase.REVOKED) armFixture("transfer/revoke");
                            if (scenario == DirectCase.STARTING) armFixture("install/starting");
                            if (scenario == DirectCase.CHANGED) armFixture("transfer/current");
                            if (scenario == DirectCase.PEER_TIMEOUT) armFixture("pairing/stall");
                            if (scenario == DirectCase.INSTALL_REPLY) armFixture("install/disconnect");
                            if (scenario == DirectCase.READ_REFUSAL) armFixture("version/refuse");
                            if (scenario == DirectCase.REFUSAL) armFixture("install/refuse");
                            return copy;
                        });
                    });
                    phone.tvUpdates.open();
                });
                LiveUiCheck.untilUi(test, () -> !phone.networkBusy && phone.body.findViewWithTag("tv.update.install") != null);
                LiveUiCheck.click(test, phone, "tv.update.install");
                if (scenario == DirectCase.FIRST_READ) armFixture("version/disconnect");
                LiveUiCheck.confirmDialog(test, target.phone.name + "\nMiqat " + version, phone.t("aboutInstallUpdate"));
                if (scenario == DirectCase.REVOKED) awaitPairingRepair(test, phone);
                else LiveUiCheck.untilUi(test, () -> !phone.networkBusy && (phone.body.findViewWithTag("tv.update.setup") != null
                        || phone.body.findViewWithTag("tv.update.status") instanceof android.widget.TextView status && status.getText().toString().equals(phone.t("tv_update_installed"))));
                File[] retained = LgGuidePackage.directory(phone.getCacheDir()).toFile().listFiles((dir, name) -> name.endsWith(".ipk"));
                boolean retry = scenario == DirectCase.FINAL_READ || scenario == DirectCase.PEER_TIMEOUT || scenario == DirectCase.STARTING
                        || scenario == DirectCase.INSTALL_REPLY || scenario == DirectCase.CLOSE || scenario == DirectCase.BACKGROUND;
                CompanionCheck.check(retained != null && retained.length == (retry ? 1 : 0), "Direct LG package ownership: " + scenario);
                if (scenario == DirectCase.FIRST_READ || scenario == DirectCase.BACKGROUND) {
                    if (scenario == DirectCase.BACKGROUND) {
                        LiveUiCheck.returnFromSettings(test, phone);
                        CompanionCheck.check(!retained[0].exists(), "Backgrounding Updates must discard its pending package");
                    }
                    LiveUiCheck.click(test, phone, "tv.update.setup");
                    LiveUiCheck.untilUi(test, () -> !phone.networkBusy && phone.getWindow().getDecorView().findViewWithTag("lg.connect") != null);
                    reconnectOffline(test, phone);
                    PhoneUiCheck.on(test, () -> CompanionCheck.check(phone.body.findViewWithTag("lg.download") != null
                            && phone.body.findViewWithTag("lg.install") == null, "An interrupted direct install must wait for Download"));
                } else if (retry) {
                    File staged = retained[0];
                    CompanionCheck.check(LgPackage.read(staged).version.equals(version), "Direct Updates retained an invalid package");
                    if (scenario == DirectCase.CLOSE) {
                        PhoneUiCheck.on(test, phone::onBackPressed);
                        CompanionCheck.check(!staged.exists(), "Leaving Updates must remove a pending direct LG package");
                    } else {
                        boolean expired = scenario == DirectCase.PEER_TIMEOUT;
                        if (expired) PhoneUiCheck.on(test, () -> phone.tvUpdates.expireRetry(android.os.SystemClock.elapsedRealtime()
                                + tv.miqat.core.WebOsRelease.INSTANCE.getPackageRetryWindowMillis()));
                        LiveUiCheck.click(test, phone, "tv.update.setup");
                        LiveUiCheck.untilUi(test, () -> !phone.networkBusy && phone.getWindow().getDecorView().findViewWithTag("lg.connect") != null);
                        PhoneUiCheck.on(test, () -> CompanionCheck.check(staged.isFile() == !expired && phone.body.findViewWithTag("lg.install") == null,
                                "Switching from Updates to the guide must keep only an unexpired package until explicit reconnect"));
                        if (expired)
                            PhoneUiCheck.on(test, () -> phone.lgSetup.source("staging", false));
                        reconnectOffline(test, phone);
                        if (scenario == DirectCase.STARTING) {
                            for (String state : List.of("pending", "expired")) {
                                if (state.equals("expired")) {
                                    armFixture("reservation/expire");
                                    armFixture("install/expired");
                                }
                                LiveUiCheck.click(test, phone, "lg.install");
                                LiveUiCheck.confirmDialog(test, phone.t("lg_install_confirm") + "\nMiqat " + version, phone.t("lg_install"));
                                LiveUiCheck.untilUi(test, () -> !phone.networkBusy
                                        && phone.getWindow().getDecorView().findViewWithTag("lg.connect") != null);
                                CompanionCheck.check(staged.isFile(), "Lost verified package after " + state + " reservation");
                                reconnectOffline(test, phone);
                            }
                            LiveUiCheck.click(test, phone, "lg.install");
                            LiveUiCheck.confirmDialog(test, phone.t("lg_install_confirm") + "\nMiqat " + version, phone.t("lg_install"));
                            LiveUiCheck.untilUi(test, () -> !phone.networkBusy && !staged.exists());
                        }
                        PhoneUiCheck.on(test, () -> {
                            if (expired)
                                CompanionCheck.check(phone.body.findViewWithTag("lg.download") != null,
                                        "Changing channels after expiry must require explicit Download");
                            if (scenario == DirectCase.FINAL_READ) {
                                CompanionCheck.check(staged.exists() && phone.body.findViewWithTag("lg.install") != null,
                                        "Reconnect to the older TV must offer manual Install");
                                phone.lgSetup.expirePublicPackage(android.os.SystemClock.elapsedRealtime()
                                        + tv.miqat.core.WebOsRelease.INSTANCE.getPackageRetryWindowMillis());
                            }
                            CompanionCheck.check(!staged.exists() && phone.body.findViewWithTag("lg.install") == null,
                                    "Reconnect must remove superseded or installed packages");
                            phone.lgSetup.close();
                        });
                    }
                } else if (scenario != DirectCase.REVOKED) {
                    String expected = scenario == DirectCase.SUCCESS ? "tv_update_installed" : "tv_update_lg_failed";
                    PhoneUiCheck.on(test, () -> CompanionCheck.check(phone.body.findViewWithTag("tv.update.status") instanceof android.widget.TextView status && status.getText().toString().equals(phone.t(expected)),
                            "Direct Updates reported the wrong terminal result: " + scenario));
                }
                CompanionCheck.check(lookups.get() == 1 && downloads.get() == (scenario == DirectCase.FIRST_READ ? 0 : 1),
                        "Direct LG recovery repeated a release request");
            }
        } finally {
            PhoneUiCheck.on(test, () -> { phone.tvUpdates.leave(); phone.tvUpdates = original; });
            armFixture("installed/current");
        }
    }

    private static File stagePairedRelease(Instrumentation test, MainActivity phone, LanTv target, File fixture,
            String finalRead) throws Exception {
        LgSetup guide = phone.lgSetup;
        LgInstall session = activeSession(guide);
        armFixture("version/older");
        boolean peerTimeout = finalRead.equals("peer-timeout");
        LgSetup.Download release = LgSetup.stagePublicPackage(() -> guide.pairedVersion(session), "v" + LgPackage.read(fixture).version,
                false, phone.getCacheDir(), directory -> {
                    File copy = Files.copy(fixture.toPath(), directory.toPath().resolve("fixture.ipk")).toFile();
                    armFixture(peerTimeout ? "pairing/stall" : "version/" + finalRead);
                    return copy;
                });
        boolean dropped = peerTimeout || finalRead.equals("disconnect");
        LanCheck.check(release.selected() != null && release.selected().file.isFile() && release.reconnect() == dropped);
        PhoneUiCheck.on(test, () -> {
            guide.downloadCompleted(session, target, "production", release);
            if (dropped) {
                CompanionCheck.check(release.installed() == null && phone.body.findViewWithTag("lg.install") == null
                        && phone.getWindow().getDecorView().findViewWithTag("lg.connect").isEnabled(),
                        "Losing the paired service or SSH during the final TV version check must require explicit reconnection");
            } else {
                CompanionCheck.check(phone.body.findViewWithTag("lg.install") != null, "Verified public package was not offered");
            }
        });
        return release.selected().file;
    }

    private static void reconnectWithBlankPhrase(Instrumentation test, MainActivity phone, LgCredentials credentials,
            String host) throws Exception {
        LiveUiCheck.untilUi(test, () -> !phone.networkBusy && phone.getWindow().getDecorView().findViewWithTag("lg.connect") != null);
        PhoneUiCheck.on(test, () -> assertUnsavedFields(phone, credentials, host));
        reconnectOffline(test, phone);
    }

    private static void reconnectOffline(Instrumentation test, MainActivity phone) throws Exception {
        ProxySelector original = ProxySelector.getDefault();
        AtomicBoolean publicLookup = new AtomicBoolean();
        ProxySelector.setDefault(new ProxySelector() {
            @Override public List<Proxy> select(URI uri) {
                if ("api.github.com".equals(uri.getHost())) {
                    publicLookup.set(true);
                    throw new UncheckedIOException(new IOException("Release server offline in this fixture"));
                }
                return original == null ? List.of(Proxy.NO_PROXY) : original.select(uri);
            }
            @Override public void connectFailed(URI uri, SocketAddress address, IOException failure) {
                if (original != null) original.connectFailed(uri, address, failure);
            }
        });
        try {
            LiveUiCheck.click(test, phone, "lg.connect");
            awaitLgConnected(test, phone);
            CompanionCheck.check(!publicLookup.get(), "Reconnecting must not contact the release server");
        } finally {
            ProxySelector.setDefault(original);
        }
    }

    private static void assertUnsavedFields(MainActivity phone, LgCredentials credentials, String host) {
        EditText phrase = phone.body.findViewWithTag("lg.passphrase");
        Switch remember = phone.body.findViewWithTag("lg.remember");
        CompanionCheck.check(phrase != null && phrase.length() == 0 && remember != null && !remember.isChecked()
                && !credentials.has(host) && !phone.prefs().contains("lg-private-" + host),
                "Remember off must keep the passphrase field blank and both installation credentials out of storage");
    }

    private static void awaitLgConnected(Instrumentation test, MainActivity phone) throws Exception {
        LiveUiCheck.untilUi(test, () -> !phone.networkBusy && phone.body.findViewWithTag("lg.launch") != null);
    }

    private static LgInstall activeSession(LgSetup guide) throws ReflectiveOperationException {
        java.lang.reflect.Field active = LgSetup.class.getDeclaredField("client");
        active.setAccessible(true);
        return (LgInstall) active.get(guide);
    }

    private static void verifyDownloadReconnect(Instrumentation test, MainActivity phone, File fixture) throws Exception {
        LgSetup guide = phone.lgSetup;
        LgInstall session = activeSession(guide);
        PhoneUiCheck.on(test, () -> guide.source("production", false));
        String tag = "v" + (Integer.parseInt(session.installedVersion().split("[.]")[0]) + 1) + ".0.0";
        try {
            LgSetup.stagePublicPackage(session::installedVersion, tag, false, phone.getCacheDir(), directory -> {
                throw new EOFException("Fixture release transfer interrupted");
            });
            throw new AssertionError("Expected a release download failure");
        } catch (EOFException failure) {
            PhoneUiCheck.on(test, () -> guide.downloadFailed(session, null, "production", failure));
            PhoneUiCheck.on(test, () -> CompanionCheck.check(phone.body.findViewWithTag("lg.download") != null,
                    "Release download failure must offer Download again"));
            CompanionCheck.check(!session.installedVersion().isEmpty(), "Release download failure lost the LG session");
        }
        armFixture("version/refuse");
        try {
            session.installedVersion();
            throw new AssertionError("Expected a live LG service refusal");
        } catch (IOException refusal) {
            CompanionCheck.check(!(refusal instanceof LgInstall.VersionReadFailed), "LG service refusal marked SSH disconnected");
            PhoneUiCheck.on(test, () -> guide.downloadFailed(session, null, "production", refusal));
            CompanionCheck.check(!session.installedVersion().isEmpty(), "LG service refusal closed a working connection");
        }
        armFixture("version/disconnect");
        try {
            LgSetup.stagePublicPackage(session::installedVersion, tag, false, phone.getCacheDir(), directory -> {
                throw new AssertionError("A failed initial TV version read must not start the transfer");
            });
            throw new AssertionError("Expected a failed initial LG version read");
        } catch (LgInstall.VersionReadFailed failure) {
            PhoneUiCheck.on(test, () -> {
                guide.downloadFailed(session, null, "production", failure);
                EditText host = phone.body.findViewWithTag("lg.host");
                CompanionCheck.check(host != null && "10.0.2.2".contentEquals(host.getText())
                        && phone.getWindow().getDecorView().findViewWithTag("lg.connect").isEnabled()
                        && phone.body.findViewWithTag("lg.download") == null
                        && phone.body.findViewWithTag("lg.install") == null,
                        "A lost LG session must return to Connect on the same TV");
                guide.select(Uri.fromFile(fixture));
            });
            LiveUiCheck.untilUi(test, () -> !phone.networkBusy);
            LiveUiCheck.click(test, phone, "lg.connect");
            LiveUiCheck.untilUi(test, () -> !phone.networkBusy && phone.body.findViewWithTag("lg.install") != null);
            PhoneUiCheck.on(test, () -> {
                guide.source("production", false);
                guide.downloadFailed(session, null, "production", failure);
                CompanionCheck.check(phone.getWindow().getDecorView().findViewWithTag("lg.connect") == null,
                        "A late failure from an old session must leave the new LG connection open");
            });
            LgInstall current = activeSession(guide);
            CompanionCheck.check(current != session && !current.installedVersion().isEmpty(),
                    "Reconnect must authorize a fresh working session for the same TV");
        }
    }

    private static void armFixture(String operation) throws IOException {
        HttpURLConnection request = (HttpURLConnection) new URL("http://10.0.2.2:9991/" + operation).openConnection();
        request.setRequestMethod("POST");
        request.setConnectTimeout(10000);
        request.setReadTimeout(10000);
        request.setInstanceFollowRedirects(false);
        try {
            CompanionCheck.check(request.getResponseCode() == HttpURLConnection.HTTP_NO_CONTENT, "Could not arm the LG fixture");
        } finally {
            request.disconnect();
        }
    }

    private static void openLocalSetup(Instrumentation test, MainActivity phone, File fixture) throws Exception {
        test.runOnMainSync(phone.tvSetup::open);
        LiveUiCheck.click(test, phone, "setup.platform.lg");
        LiveUiCheck.click(test, phone, "setup.advanced");
        test.runOnMainSync(() -> phone.lgSetup.select(Uri.fromFile(fixture)));
        LiveUiCheck.untilUi(test, () -> {
            android.view.View connect = phone.getWindow().getDecorView().findViewWithTag("lg.connect");
            return connect != null && connect.isEnabled();
        });
    }

    private static byte[] password(){return "miqat-fixture-only".getBytes(StandardCharsets.UTF_8);}
}
