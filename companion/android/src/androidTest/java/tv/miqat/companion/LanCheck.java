package tv.miqat.companion;

import android.content.Context;
import android.os.SystemClock;

import org.json.JSONObject;

import tv.miqat.companion.lan.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Real loopback TLS on the owned emulator; fixture settings and direct approval are not TV
 * acceptance.
 */
final class LanCheck {
    private static final String EDITED_THEME =
            "{\"version\":1,\"colors\":{\"gold-400\":\"#D7A84B\",\"lapis-900\":\"#07152D\"},\"lighting\":35.0}";
    private static final String STORED_THEME =
            "{\"lighting\":35,\"colors\":{\"lapis-900\":\"#07152D\",\"gold-400\":\"#D7A84B\"},\"version\":1}";

    interface Task {
        void run() throws Exception;
    }

    static void check(boolean value) {
        if (!value) throw new AssertionError();
    }

    static Exception rejects(Task task) throws Exception {
        try {
            task.run();
        } catch (Exception expected) {
            return expected;
        }
        throw new AssertionError("Accepted invalid input");
    }

    @SuppressWarnings("try")
    static void run(android.app.Instrumentation test, boolean capture) throws Exception {
        Context context = test.getTargetContext();
        LanConfig config = new LanConfig(context);
        for (String text :
                new String[] {
                    "{'a':1}",
                    "{a:1}",
                    "{\"a\":1,\"a\":2}",
                    "{\"a\":NaN}",
                    "{\"a\":true,}",
                    "{} {}",
                    "[]"
                }) rejects(() -> Json.read(text));
        check(Json.string(Json.read("{\"name\":\"هاتف\"}"), "name").equals("هاتف"));
        rejects(() -> Json.string(Json.read("{\"a\":1}"), "a"));
        rejects(() -> Json.keys(Json.read("{\"x\":1}"), "allowed"));
        String zero = "0".repeat(64);
        for (String url :
                new String[] {
                    "http://192.168.1.2:45761",
                    "https://8.8.8.8:45761",
                    "https://192.168.01.2:45761",
                    "https://tv.local:45761",
                    "https://192.168.1.2:80",
                    "https://user@192.168.1.2:45761",
                    "https://192.168.1.2:45761/",
                    "https://192.168.1.2:45761?q=a"
                }) rejects(() -> new Endpoint(url, zero, config.port, false));
        new Endpoint("https://192.168.1.2:45761", zero, config.port, false);
        rejects(() -> new Endpoint("https://127.0.0.1:45761", zero, config.port, false));
        TlsIdentity identity = new TlsIdentity();
        check(identity.pin.equals(new TlsIdentity().pin));
        List<Pairing.Client> saved = new ArrayList<>();
        var failGrantWrite = new java.util.concurrent.atomic.AtomicBoolean();
        Pairing pairing =
                new Pairing(
                        new Pairing.Store() {
                            public List<Pairing.Client> read() {
                                return new ArrayList<>(saved);
                            }

                            public void write(List<Pairing.Client> clients) throws java.io.IOException {
                                if (failGrantWrite.getAndSet(false)) throw new java.io.IOException("Grant storage unavailable");
                                saved.clear();
                                saved.addAll(clients);
                            }
                        },
                        config.pairWindowMillis,
                        config.maxPhones);
        java.util.concurrent.CountDownLatch
                remoteStarted = new java.util.concurrent.CountDownLatch(1),
                remoteRelease = new java.util.concurrent.CountDownLatch(1),
                syncStarted = new java.util.concurrent.CountDownLatch(1),
                syncRelease = new java.util.concurrent.CountDownLatch(1);
        boolean[] delayRemote = {false};
        AtomicReference<TlsServer.Response> inventoryError = new AtomicReference<>();
        AtomicReference<String> commandStatus = new AtomicReference<>("accepted");
        AtomicReference<List<String>> offeredActions = new AtomicReference<>(new ArrayList<>(config.commands));
        java.util.concurrent.atomic.AtomicBoolean rejectSync = new java.util.concurrent.atomic.AtomicBoolean();
        int[] reads = {0}, writes = {0}, commands = {0};
        String[] setting = {"100"};
        AtomicReference<String> profile = new AtomicReference<>("android");
        AtomicReference<String> activeTheme = new AtomicReference<>();
        AtomicReference<String> storedTheme = new AtomicReference<>(STORED_THEME);
        boolean[] uncertain = {false}, dropAck = {false}, dropCommand = {false}, dropThemeReply = {false};
        org.json.JSONArray controls =
                new org.json.JSONArray()
                        .put(
                                new JSONObject()
                                        .put("id", "display.size")
                                        .put("kind", "number")
                                        .put("section", "display")
                                        .put(
                                                "title",
                                                new JSONObject()
                                                        .put("ar", "الحجم")
                                                        .put("en", "Size"))
                                        .put("options", new org.json.JSONArray())
                                        .put("available", true)
                                        .put("save", "immediate")
                                        .put("default", "100"));
        Catalog catalog = new Catalog(context);
        PairingRoutes routes =
                new PairingRoutes(
                        pairing,
                        new PairingRoutes.Settings() {
                            public JSONObject info() throws Exception {
                                return new JSONObject()
                                        .put("protocol", config.version)
                                        .put("profile", profile.get())
                                        .put("name", "Fixture TV")
                                        .put("systemLanguage", "en");
                            }

                            public JSONObject read() throws Exception {
                                reads[0]++;
                                return snapshot();
                            }

                            private JSONObject snapshot() throws Exception {
                                JSONObject values = Json.object("display.size", setting[0]);
                                org.json.JSONArray offered = controls;
                                String theme = activeTheme.get();
                                if (theme != null) {
                                    values.put("appearance.custom-theme", storedTheme.get())
                                            .put("appearance.theme", theme)
                                            .put("appearance.background", "theme");
                                    offered = new org.json.JSONArray(controls.toString())
                                            .put(catalog.control("android", "appearance.custom-theme"))
                                            .put(catalog.control("android", "appearance.theme"))
                                            .put(catalog.control("android", "appearance.background"));
                                }
                                return new JSONObject()
                                        .put("values", values)
                                        .put("controls", offered)
                                        .put("profile", "android")
                                        .put("systemLanguage", "en");
                            }

                            public JSONObject remote() throws Exception {
                                if (delayRemote[0]) {
                                    remoteStarted.countDown();
                                    if (!remoteRelease.await(
                                            10, java.util.concurrent.TimeUnit.SECONDS))
                                        throw new java.io.IOException("Remote fixture timed out");
                                }
                                return new JSONObject()
                                        .put("commands", new org.json.JSONArray(offeredActions.get()))
                                        .put("inputs", new org.json.JSONArray());
                            }

                            public JSONObject command(String id, String value) throws Exception {
                                if (!config.commands.contains(id) || !value.isEmpty())
                                    throw new IllegalArgumentException();
                                commands[0]++;
                                return Json.object("status", commandStatus.get());
                            }

                            public JSONObject apply(JSONObject expected, JSONObject changes, boolean compatible)
                                    throws Exception {
                                if (!compatible) throw new AssertionError("Expected compatible settings");
                                if (rejectSync.get()) {
                                    syncStarted.countDown();
                                    if (!syncRelease.await(5, java.util.concurrent.TimeUnit.SECONDS))
                                        throw new java.io.IOException("Sync fixture timed out");
                                    return snapshot().put("status", "busy").put("conflicts", new org.json.JSONArray());
                                }
                                if (changes.has("appearance.custom-theme")) {
                                    if (!EDITED_THEME.equals(Json.string(changes, "appearance.custom-theme"))
                                            || !"custom".equals(Json.string(changes, "appearance.theme")))
                                        throw new IllegalArgumentException("Expected the full custom theme change");
                                    writes[0]++;
                                    dropThemeReply[0] = true;
                                    return snapshot().put("status", "uncertain").put("conflicts", new org.json.JSONArray());
                                }
                                if (!Json.string(expected, "display.size").equals(setting[0]))
                                    return Json.object("status", "conflict");
                                String next = Json.string(changes, "display.size");
                                if (!next.equals("110")) throw new IllegalArgumentException();
                                writes[0]++;
                                setting[0] = next;
                                if (uncertain[0])
                                    throw new java.io.IOException(
                                            "Fixture lost reply after applying");
                                return snapshot().put("status", "saved").put("conflicts", new org.json.JSONArray());
                            }
                        }, config, peer -> { throw new AssertionError("Unexpected protocol mismatch"); });
        String url = "https://127.0.0.1:" + config.port;
        LanClient client =
                new LanClient(
                        new Endpoint(url, identity.pin, config.port, true),
                        config,
                        identity.encodedCertificate());
        List<String> requests = Collections.synchronizedList(new ArrayList<>());
        AtomicReference<Task> afterInfo = new AtomicReference<>();
        AtomicReference<String> legacyGrant = new AtomicReference<>();
        AtomicReference<HeldPairing> held = new AtomicReference<>();
        try (TlsServer server =
                        new TlsServer(
                                identity,
                                config,
                                request -> {
                                    requests.add(request.path);
                                    if (request.path.equals("/v2/pair-complete") && "lg".equals(profile.get()) && !pairing.approved(SystemClock.elapsedRealtime()))
                                        return new TlsServer.Response(400, "{\"error\":\"invalid\"}");
                                    HeldPairing exchanging = held.get();
                                    if (exchanging != null && request.path.equals("/v2/pair-status"))
                                        exchanging.waitForRecreation(exchanging.polling, exchanging.releasePoll);
                                    if (exchanging != null && request.path.equals("/v1/info")
                                            && exchanging.holdReconnect.compareAndSet(true, false))
                                        exchanging.waitForRecreation(exchanging.reconnecting, exchanging.releaseReconnect);
                                    String accepted = legacyGrant.get();
                                    TlsServer.Response response;
                                    if (request.path.equals("/v1/info") && accepted != null) {
                                        if (accepted.isEmpty()) return null;
                                        response = accepted.equals(request.headers.get("authorization"))
                                                ? new TlsServer.Response(200, "{\"protocol\":1,\"profile\":\"android\",\"name\":\"TV\"}")
                                                : new TlsServer.Response(403, "{\"error\":\"denied\"}");
                                    } else response = routes.handle(request);
                                    if (request.path.equals("/v1/remote") && response.status == 200 && inventoryError.get() != null)
                                        return inventoryError.get();
                                    Task hook = request.path.equals("/v1/info") ? afterInfo.getAndSet(null) : null;
                                    if (hook != null) hook.run();
                                    if (request.path.equals("/v1/info") && profile.get() == null) return null;
                                    if (exchanging != null && request.path.equals("/v2/pair-complete"))
                                        exchanging.waitForRecreation(exchanging.committed, exchanging.releaseCommit);
                                    if (exchanging != null && request.path.equals("/v2/pair"))
                                        exchanging.waitForRecreation(exchanging.requested, exchanging.releaseRequest);
                                    if (dropAck[0] && request.path.equals("/v2/pair-complete")) {
                                        dropAck[0] = false;
                                        return null;
                                    } // Deliberately close after persisting the acknowledgement.
                                    if (dropCommand[0] && request.path.equals("/v2/command")) {
                                        dropCommand[0] = false;
                                        return null;
                                    }
                                    if (dropThemeReply[0] && request.method.equals("POST")
                                            && request.path.equals("/v2/settings")) {
                                        dropThemeReply[0] = false;
                                        return null;
                                    }
                                    return response;
                                },
                                true);
                PhoneFixture fixture = new PhoneFixture(context)) {
            check(client.call("GET", "/v1/info", null, null).status == 403);
            check(
                    client.call(
                                                    "POST",
                                                    "/v2/command",
                                                    Json.object("id", "device.home")
                                                            .put("value", ""),
                                                    null)
                                            .status
                                    == 403
                            && commands[0] == 0);
            rejects(() ->
                    new LanClient(
                            new Endpoint(url, zero, config.port, true),
                            config,
                            identity.encodedCertificate()));
            String token = pairing.open(SystemClock.elapsedRealtime()), nonce = pairing.token();
            JSONObject request =
                    new JSONObject()
                            .put("token", token)
                            .put("name", "هاتف تجريبي")
                            .put("nonce", nonce);
            LanClient.Result result = client.call("POST", "/v2/pair", request, null);
            check(
                    result.status == 200
                            && result.body.getString("code").equals(Pairing.code(token, nonce)));
            JSONObject poll = new JSONObject().put("token", token).put("nonce", nonce);
            check(
                    client.call("POST", "/v2/pair-status", poll, null)
                            .body
                            .getString("state")
                            .equals("pending"));
            pairing.approve(nonce, SystemClock.elapsedRealtime());
            result = client.call("POST", "/v2/pair-status", poll, null);
            check(result.status == 200);
            String id = result.body.getString("id"),
                    secret = result.body.getString("secret"),
                    credential = id + "." + secret;
            check(client.call("GET", "/v1/settings", null, credential).status == 403);
            Phones.Phone oldPending = new Phones.Phone(url, identity.pin, identity.encodedCertificate(),
                    id, secret, "Living room", "", true);
            fixture.store.put(oldPending);
            LanConfig candidate = new LanConfig(LanConfig.read(context).put("version", 2));
            requests.clear();
            check(!new LanTv(context, fixture.store, oldPending, catalog, candidate).connect()
                    && requests.equals(Collections.singletonList("/v1/info")));
            requests.clear();
            fixture.store.remove(oldPending);
            fixture.store.putPending(null, oldPending.withPendingProtocol(config.version));
            LanTv resumed = new LanTv(context, fixture.store, fixture.store.read().get(0), catalog);
            check(resumed.connect() && !resumed.phone.pending && resumed.phone.name.equals("Living room")
                    && requests.equals(Arrays.asList("/v1/info", "/v2/pair-complete", "/v1/info")));
            resumed.readRemote();
            fixture.store.remove(resumed.phone);
            check(
                    client.call("GET", "/v1/info", null, credential)
                            .body
                            .getString("profile")
                            .equals("android"));
            check(reads[0] == 0 && writes[0] == 0);
            check(
                    client.call("GET", "/v1/remote", null, credential)
                                    .body
                                    .getJSONArray("commands")
                                    .length()
                            == config.commands.size());
            check(
                    client.call(
                                    "POST",
                                    "/v2/command",
                                    Json.object("id", "device.home").put("value", ""),
                                    credential)
                            .body
                            .getString("status")
                            .equals("accepted"));
            check(
                    client.call(
                                            "POST",
                                            "/v2/command",
                                            Json.object("id", "pairing.approve").put("value", ""),
                                            credential)
                                    .status
                            == 400);
            check(commands[0] == 1 && reads[0] == 0 && writes[0] == 0);
            check(
                    client.call("GET", "/v1/settings", null, credential)
                            .body
                            .getJSONObject("values")
                            .getString("display.size")
                            .equals("100"));
            JSONObject edit =
                    new JSONObject()
                            .put("expected", Json.object("display.size", "100"))
                            .put("changes", Json.object("display.size", "110"));
            check(
                    client.call("POST", "/v2/settings", edit, credential)
                            .body
                            .getString("status")
                            .equals("saved"));
            check(
                    client.call("POST", "/v2/settings", edit, credential)
                            .body
                            .getString("status")
                            .equals("conflict"));
            check(reads[0] == 1 && writes[0] == 1 && setting[0].equals("110"));
            check(client.call("POST", "/v2/approve", new JSONObject(), credential).status == 404);
            check(
                    client.call("GET", "/v1/settings", null, id + "." + pairing.token()).status
                            == 403);
            pairing.revoke(id);
            check(client.call("GET", "/v1/settings", null, credential).status == 403);
            check(client.call("POST", "/v2/pair-status", poll, null).status == 403);
            fixture.verify(identity, url, pairing);
            checkPairingRotation(test, fixture, pairing, identity, url, requests, held);
            String window = pairing.open(SystemClock.elapsedRealtime());
            String qr =
                    new JSONObject()
                            .put("type", "miqat-tv-pair")
                            .put("version", 1)
                            .put("url", url)
                            .put("pin", identity.pin)
                            .put("certificate", identity.encodedCertificate())
                            .put("token", window)
                            .toString();
            checkQrFrames(qr);
            JSONObject oldCompact = new JSONObject(qr).put("version", 2);
            oldCompact.remove("certificate");
            check(ScanActivity.recognizesQr(oldCompact.toString()));
            PairRequest forgotten = new PairRequest(oldCompact.toString(), context, fixture.store);
            check(forgotten.reconnect() == null);
            check("pairProtocolUpdate".equals(forgotten.failureMessage(rejects(() -> forgotten.request("Phone fixture")))));
            PairRequest future = new PairRequest(PairingQr.encode(url, identity.pin, window, 3), context, fixture.store);
            check("pairPhoneProtocolUpdate".equals(future.failureMessage(rejects(future::reconnect))));
            rejects(() -> future.request("Phone fixture"));
            check(pairing.pending(SystemClock.elapsedRealtime()) == null);
            String compact = PairingQr.encode(url, identity.pin, window, config.version);
            check(compact.length() == 113 && compact.length() < qr.length() / 2);
            checkQrFrames(compact);
            checkStyledQr(context, compact);
            check(ScanActivity.recognizesQr(compact) && ScanActivity.recognizesQr(qr));
            check(
                    !ScanActivity.recognizesQr("https://example.invalid")
                            && !ScanActivity.recognizesQr("{}"));
            int beforeBootstrapReads = reads[0], beforeBootstrapWrites = writes[0];
            PairRequest compactRequest = new PairRequest(compact, context, fixture.store);
            check(
                    compactRequest.client == null
                            && compactRequest.reconnect() == null
                            && compactRequest.client == null);
            check(reads[0] == beforeBootstrapReads && writes[0] == beforeBootstrapWrites);
            rejects(() ->
                    LanClient.certificate(
                            new Endpoint(url, Pairing.hash("wrong-identity"), config.port, true),
                            config));
            new PairRequest(qr, context, fixture.store);
            PairRequest phoneRequest = compactRequest;
            check(phoneRequest.reconnect() == null);
            phoneRequest.request("Phone fixture");
            check(phoneRequest.certificate.equals(identity.encodedCertificate()));
            check(phoneRequest.poll() == null);
            check(pairing.clients().isEmpty());
            pairing.approve(phoneRequest.nonce, SystemClock.elapsedRealtime());
            dropAck[0] = true;
            requests.clear();
            check(!phoneRequest.poll().pending);
            check(
                    requests.equals(
                            java.util.Arrays.asList(
                                    "/v2/pair-status", "/v1/info", "/v2/pair-complete", "/v1/info")));
            check(fixture.store.read().size() == 1);
            Phones.Phone pending = fixture.store.read().get(0);
            check(pairing.authenticate(pending.id, pending.secret));
            legacyGrant.set("");
            for (Phones.Phone record : Arrays.asList(oldPending, pending)) {
                fixture.store.put(record);
                check("pair_failed".equals(forgotten.failureMessage(rejects(forgotten::reconnect))));
            }
            fixture.store.putPending(pending, oldPending.withPendingProtocol(1));
            check("pair_failed".equals(forgotten.failureMessage(rejects(forgotten::reconnect))));
            legacyGrant.set("Bearer " + pairing.token());
            Exception refused = rejects(forgotten::reconnect);
            check(refused instanceof LanClient.PairingRejected);
            check("pairProtocolUpdate".equals(forgotten.failureMessage(new java.util.concurrent.ExecutionException(refused))));
            check("pair_failed".equals(compactRequest.failureMessage(refused)));
            afterInfo.set(() -> legacyGrant.set(""));
            check("pair_failed".equals(forgotten.failureMessage(rejects(forgotten::reconnect))));
            legacyGrant.set("Bearer " + oldPending.credential());
            check(oldPending.credential().equals(forgotten.reconnect().credential()));
            fixture.store.put(pending);
            fixture.store.putPending(pending, oldPending.withPendingProtocol(1));
            check(new LanTv(context, fixture.store, pending, catalog).connect());
            legacyGrant.set(null);
            fixture.store.put(pending);
            checkAddressRepair(context, fixture, compact, pending, pairing, requests, afterInfo, catalog);
            Phones.Phone awaiting = new Phones.Phone(url, pending.pin, pending.certificate, pending.id, pending.secret, pending.name, "", true);
            LanTv adapter = new LanTv(context, fixture.store, awaiting, catalog);
            int writesBefore = writes[0];
            check(
                    adapter.connect()
                            && !adapter.phone.pending
                            && writes[0] == writesBefore
                            && adapter.needsRefresh);
            setting[0] = "100";
            adapter.read();
            check(!adapter.needsRefresh);
            JSONObject modern = new JSONObject(adapter.cache());
            PeerVersionCheck.run(context, identity, adapter.phone, catalog, modern.toString());
            JSONObject retired = new JSONObject(modern.toString());
            JSONObject voice =
                    new JSONObject(
                            catalog.control("android", "reminders.voice").toString());
            voice.getJSONArray("options")
                    .put(Json.object("value", "alafasy").put("en", "Retired").put("ar", "متوقف"));
            retired.getJSONArray("controls").put(voice);
            retired.getJSONObject("values").put("reminders.voice", "alafasy");
            adapter.restore(retired.toString());
            check(
                    adapter.cached().getValues().get("reminders.voice").equals("alafasy")
                            && adapter.needsRefresh
                            && writes[0] == writesBefore);
            JSONObject invalid = new JSONObject(retired.toString());
            invalid.getJSONArray("controls")
                    .getJSONObject(1)
                    .getJSONArray("options")
                    .put(Json.object("value", "unknown-voice").put("en", "Bad").put("ar", "خطأ"));
            adapter.restore(invalid.toString());
            check(adapter.cached().getValues().isEmpty());
            adapter.restore(modern.toString());
            adapter.read();

            adapter.readRemote();
            check(adapter.command("device.home", "").getString("status").equals("accepted"));
            dropCommand[0] = true;
            check(adapter.command("device.home", "").getString("status").equals("uncertain"));
            check(adapter.remote.getJSONArray("commands").toString().contains("\"radio.stop\""));
            int executed = commands[0];
            check(adapter.connect());
            rejects(() -> adapter.command("device.home", ""));
            adapter.readRemote();
            check(commands[0] == executed && !adapter.remoteUncertain);
            TlsServer.Response busy = new TlsServer.Response(503, "{}");
            profile.set(null);
            rejects(adapter::readRemote);
            profile.set("android");
            String available = adapter.remote.getJSONArray("commands").toString();
            check(available.contains("\"radio.stop\"") && available.contains("\"tests.cancel\""));
            requests.clear();
            inventoryError.set(busy);
            rejects(() -> adapter.command("radio.stop", ""));
            check(requests.equals(Arrays.asList("/v1/info", "/v1/remote")) && commands[0] == executed);
            requests.clear();
            inventoryError.set(null);
            check(adapter.command("radio.stop", "").getString("status").equals("accepted"));
            executed++;
            check(requests.equals(Arrays.asList("/v1/info", "/v1/remote", "/v2/command")) && commands[0] == executed);
            for (String stop : Arrays.asList("radio.stop", "tests.cancel")) {
                requests.clear();
                inventoryError.set(busy);
                rejects(adapter::readRemote);
                check(adapter.command(stop, "").getString("status").equals("accepted"));
                check(requests.equals(Arrays.asList("/v1/info", "/v1/remote", "/v1/info", "/v1/remote", "/v2/command")));
                check(adapter.remote.getJSONArray("commands").length() == 2);
                rejects(() -> adapter.command("radio.play", ""));
                rejects(() -> adapter.command("tests.adhan-short", ""));
                executed++;
                check(Collections.frequency(requests, "/v2/command") == 1 && commands[0] == executed);
                inventoryError.set(null);
                offeredActions.set(Collections.singletonList(stop.equals("radio.stop") ? "tests.cancel" : "radio.stop"));
                rejects(() -> adapter.command(stop, ""));
                inventoryError.set(busy);
                rejects(() -> adapter.command(stop, ""));
                check(Collections.frequency(requests, "/v2/command") == 1);
                check(adapter.remote.getJSONArray("commands").length() == 1);
                offeredActions.set(new ArrayList<>(config.commands));
                inventoryError.set(null);
                adapter.readRemote();
            }
            for (int status : new int[]{401, 403, 404, 409}) {
                requests.clear();
                inventoryError.set(new TlsServer.Response(status, "{}"));
                rejects(() -> adapter.command("radio.stop", ""));
                if (status == 401 || status == 403) check(adapter.remote.length() == 0);
                else check(adapter.remote.getJSONArray("commands").toString().equals(available));
                inventoryError.set(busy);
                rejects(() -> adapter.command("tests.cancel", ""));
                check(adapter.remote.getJSONArray("commands").length() == 0);
                check(!requests.contains("/v2/command") && commands[0] == executed);
                inventoryError.set(null);
                adapter.readRemote();
            }
            requests.clear();
            dropCommand[0] = true;
            inventoryError.set(busy);
            check(adapter.command("radio.stop", "").getString("status").equals("uncertain"));
            inventoryError.set(null);
            check(adapter.connect());
            adapter.readRemote();
            check(Collections.frequency(requests, "/v2/command") == 1 && commands[0] == executed + 1);
            adapter.read();
            uncertain[0] = true;
            tv.miqat.companion.core.SaveResult outcome =
                    adapter.apply(
                            java.util.Collections.singletonMap("display.size", "100"),
                            java.util.Collections.singletonMap("display.size", "110"));
            check(
                    outcome.getStatus().equals("uncertain")
                            && adapter.needsRefresh
                            && setting[0].equals("110"));
            int written = writes[0];
            rejects(() ->
                    adapter.apply(
                            java.util.Collections.singletonMap("display.size", "100"),
                            java.util.Collections.singletonMap("display.size", "110")));
            check(adapter.connect() && adapter.needsRefresh && writes[0] == written);
            check(
                    adapter.read().getValues().get("display.size").equals("110")
                            && !adapter.needsRefresh
                            && writes[0] == written);
            check(phoneRequest.reconnect() != null && writes[0] == written);
            MainActivity activity = LiveUiCheck.launch(test);
            Throwable[] uiFailure = {null};
            delayRemote[0] = true;
            try {
                test.runOnMainSync(() -> {
                    try {
                        android.widget.LinearLayout retiredRow = activity.views.column();
                        android.widget.LinearLayout title = activity.views.horizontal(retiredRow);
                        title.addView(activity.views.text(activity.title(voice), 16, activity.ink));
                        Choices.add(
                                activity,
                                retiredRow,
                                voice,
                                Catalog.specs(new org.json.JSONArray().put(voice)).get(0),
                                "alafasy");
                        android.widget.AutoCompleteTextView retiredPicker =
                                retiredRow.findViewWithTag("reminders.voice.dropdown");
                        check(
                                retiredPicker != null
                                        && retiredPicker.getAdapter().getCount()
                                                == voice.getJSONArray("options").length() - 1);
                        for (int i = 0; i < retiredPicker.getAdapter().getCount(); i++)
                            check(
                                    !((Choices.Option) retiredPicker.getAdapter().getItem(i))
                                            .value.equals("alafasy"));
                        activity.phones = fixture.store;
                        activity.lanTvs.clear();
                        activity.addPhone(adapter.phone);
                        activity.selected = 2;
                        activity.real().online = true;
                        activity.page = "overview";
                        activity.remoteUi.readRemote();
                    } catch (Throwable error) {
                        uiFailure[0] = error;
                    }
                });
                if (uiFailure[0] != null) throw new AssertionError(uiFailure[0]);
                check(remoteStarted.await(5, java.util.concurrent.TimeUnit.SECONDS));
                test.runOnMainSync(() -> {
                    try {
                        check(activity.remoteUi.remoteLoading && !activity.networkBusy);
                        activity.body.findViewWithTag("tv.updates").performClick();
                        check(activity.page.equals("updates") && !activity.networkBusy
                                && activity.body.findViewWithTag("tv.update.install") == null);
                        activity.back();
                        check(
                                activity.getWindow()
                                        .getDecorView()
                                        .findViewWithTag("tv-nav.settings")
                                        .isEnabled());
                        activity.tab("tvs");
                        check(activity.page.equals("tvs"));
                        check(
                                activity.body.findViewWithTag(activity.real().key + ".forget")
                                        != null);
                    } catch (Throwable error) {
                        uiFailure[0] = error;
                    }
                });
                if (uiFailure[0] != null) throw new AssertionError(uiFailure[0]);
                remoteRelease.countDown();
                LiveUiCheck.untilUi(test, () -> !activity.remoteUi.remoteLoading);
                boolean originalLanguage = activity.ar;
                for (boolean arabic : new boolean[]{false, true}) {
                    PhoneUiCheck.on(test, () -> {
                        activity.ar = arabic;
                        activity.page = "overview";
                        activity.remoteUi.readRemote();
                    });
                    LiveUiCheck.untilUi(test, () -> !activity.remoteUi.remoteLoading && activity.real().online);
                    requests.clear();
                    afterInfo.set(() -> legacyGrant.set(""));
                    LiveUiCheck.click(test, activity, "radio.play");
                    LiveUiCheck.untilUi(test, () -> !activity.networkBusy && !activity.real().online);
                    legacyGrant.set(null);
                    check(requests.equals(Arrays.asList("/v1/info", "/v1/remote", "/v2/command", "/v1/info")));
                    PhoneUiCheck.on(test, () -> {
                        android.view.View stop = activity.body.findViewWithTag("radio.stop");
                        check(stop != null && stop.isEnabled());
                        activity.remoteUi.readRemote();
                    });
                    LiveUiCheck.untilUi(test, () -> !activity.remoteUi.remoteLoading && activity.real().online);
                    inventoryError.set(busy);
                    PhoneUiCheck.on(test, activity.remoteUi::readRemote);
                    LiveUiCheck.untilUi(test, () -> !activity.remoteUi.remoteLoading && !activity.real().online);
                    requests.clear();
                    commandStatus.set(arabic ? "unavailable" : "accepted");
                    PhoneUiCheck.on(test, () -> {
                        check(!activity.body.findViewWithTag("radio.play").isEnabled());
                        check(!activity.body.findViewWithTag("tests.adhan-short").isEnabled());
                        android.view.View stop = activity.body.findViewWithTag(arabic ? "tests.cancel" : "radio.stop");
                        check(stop.isEnabled() && stop.performClick());
                    });
                    LiveUiCheck.untilUi(test, () -> !activity.networkBusy);
                    check(requests.equals(Arrays.asList("/v1/info", "/v1/remote", "/v2/command", "/v1/info", "/v1/remote")));
                    inventoryError.set(null);
                }
                commandStatus.set("accepted");
                PhoneUiCheck.on(test, () -> {
                    activity.ar = originalLanguage;
                    activity.remoteUi.readRemote();
                });
                LiveUiCheck.untilUi(test, () -> !activity.remoteUi.remoteLoading && activity.real().online);
                checkSyncTimeline(test, activity, setting, uncertain, rejectSync, syncStarted, syncRelease, capture);
                checkThemeRecovery(test, activity, activeTheme, storedTheme, writes);
                test.runOnMainSync(() -> activity.tvListUi.forgetTv(activity.real()));
                LiveUiCheck.untilUi(test, () -> !activity.networkBusy && activity.lanTvs.isEmpty());
                check(fixture.store.read().isEmpty());
            } finally {
                remoteRelease.countDown();
                test.runOnMainSync(activity::finish);
                check(activity.io.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS));
            }
            pairing.revoke(pending.id);
            check(!adapter.connect());
            fixture.store.put(awaiting);
            LanTv expired = new LanTv(context, fixture.store, awaiting, catalog);
            check(!expired.connect() && "pairing_rejected".equals(expired.peerMessage));
            String movedUrl = url.replace("127.0.0.1", "127.0.0.2");
            Phones.Phone original = resumed.phone;
            fixture.store.put(original);
            Phones.Phone obsolete = fixture.store.putPending(original, awaiting.withPendingProtocol(config.version));
            for (String platform : Arrays.asList("lg", "android")) {
                profile.set(platform.equals("android") ? null : platform);
                if (platform.equals("android")) {
                    damageReplacement(fixture, original, pairing);
                    failGrantWrite.set(true);
                }
                String newQr = PairingQr.encode(movedUrl, identity.pin, pairing.open(SystemClock.elapsedRealtime()), 2);
                PairRequest repair = new PairRequest(newQr, context, fixture.store);
                requests.clear();
                check(repair.reconnect() == null);
                repair.request("Phone fixture");
                if (platform.equals("lg")) check(obsolete.samePairing(fixture.store.recovery(original, true))
                        && requests.equals(Arrays.asList("/v1/info", "/v1/info", "/v2/pair-complete", "/v1/info", "/v2/pair")));
                check(repair.poll() == null);
                pairing.approve(repair.nonce, SystemClock.elapsedRealtime());
                rejects(repair::poll);
                Phones fresh = new Phones(fixture.isolated);
                check(sameRecord(fresh.read().get(0), original) && fresh.hasStage(original) && !obsolete.samePairing(fresh.recovery(original, true)));
                if (platform.equals("lg")) continue;
                check(!new LanTv(context, fresh, original, catalog).connect());
                profile.set("android");
                requests.clear();
                check(resumed.online && resumed.ensureRemoteConnection() && resumed.remote.length() == 0);
                inventoryError.set(busy);
                rejects(() -> resumed.command("tests.cancel", ""));
                inventoryError.set(null);
                check(resumed.readRemote().has("commands") && !requests.contains("/v2/pair-complete") && !requests.contains("/v2/command"));
                Phones.Phone approved = fresh.read().get(0);
                check(!approved.pending && !approved.credential().equals(original.credential()) && approved.url.equals(movedUrl)
                        && approved.name.equals(original.name) && pairing.authenticate(approved.id, approved.secret)
                        && fixture.store.read().size() == 1);
            }
        }
    }

    private static void checkAddressRepair(Context context, PhoneFixture fixture, String qr, Phones.Phone saved,
            Pairing pairing, List<String> requests, AtomicReference<Task> afterInfo, Catalog catalog) throws Exception {
        String movedFrom = saved.url.replace("127.0.0.1", "127.0.0.2");
        Phones.Phone other = new Phones.Phone(saved.url, Pairing.hash("other TV"), saved.certificate,
                pairing.token(), pairing.token(), "Other room", "lg", false);
        fixture.store.put(other);
        fixture.store.remove(saved);
        PairRequest rescan = new PairRequest(qr, context, fixture.store);
        for (boolean pending : new boolean[] {true, false}) {
            Phones.Phone wrong = new Phones.Phone(movedFrom, saved.pin, saved.certificate, saved.id, saved.secret,
                    "Living room", "lg", pending);
            fixture.store.put(wrong);
            requests.clear();
            rejects(rescan::reconnect);
            check(requests.equals(Collections.singletonList("/v1/info"))
                    && fixture.store.read().get(1).url.equals(movedFrom));
            Phones.Phone stale = new Phones.Phone(movedFrom, saved.pin, saved.certificate, saved.id, saved.secret,
                    "Living room", pending ? "" : "android", pending);
            fixture.store.put(stale);
            requests.clear();
            Phones.Phone moved = rescan.reconnect();
            check(requests.equals(Collections.singletonList("/v1/info")) && !moved.pending
                    && moved.credential().equals(saved.credential()) && moved.url.equals(saved.url)
                    && moved.profile.equals("android") && moved.name.equals("Living room"));
            fixture.store.remove(moved);
        }
        fixture.store.put(saved);
        Phones.Phone replacement = new Phones.Phone(movedFrom, saved.pin, saved.certificate, saved.id,
                pairing.token(), "Recently paired", saved.profile, true, 1);
        afterInfo.set(() -> fixture.store.put(replacement));
        rejects(rescan::reconnect);
        List<Phones.Phone> records = fixture.store.read();
        check(records.size() == 2 && sameRecord(records.get(0), other) && sameRecord(records.get(1), replacement));
        fixture.store.put(saved);
        damageReplacement(fixture, other, pairing);
        Phones reopened = new Phones(fixture.isolated);
        records = reopened.read();
        check(!new LanTv(context, reopened, records.get(0), catalog).connect()
                && new LanTv(context, reopened, records.get(1), catalog).connect());
        fixture.store.remove(other);
        fixture.store.putPending(saved, replacement);
        Phones.Phone rescanned = rescan.reconnect();
        LanTv listed = new LanTv(context, reopened, saved, catalog);
        check(saved.samePairing(rescanned) && listed.connect() && listed.readRemote().has("commands") && saved.samePairing(listed.phone));
        damageReplacement(fixture, saved, pairing);
        check(new LanTv(context, reopened, saved, catalog).connect());
    }

    private static void damageReplacement(PhoneFixture fixture, Phones.Phone saved, Pairing pairing) throws Exception {
        if (!fixture.store.hasStage(saved)) fixture.store.putPending(saved, new Phones.Phone(saved.url, saved.pin, saved.certificate,
                pairing.token(), pairing.token(), saved.name, saved.profile, true, 1));
        var stages = new java.io.File(fixture.directory, "paired-tv-pending").listFiles();
        check(stages != null && stages.length == 1);
        java.nio.file.Files.write(stages[0].toPath(), new byte[]{0});
    }

    private static boolean sameRecord(Phones.Phone actual, Phones.Phone expected) throws Exception {
        return actual.json().toString().equals(expected.json().toString());
    }

    private static final class HeldPairing {
        final CountDownLatch requested = new CountDownLatch(1), releaseRequest = new CountDownLatch(1);
        final CountDownLatch polling = new CountDownLatch(1), releasePoll = new CountDownLatch(1);
        final CountDownLatch committed = new CountDownLatch(1), releaseCommit = new CountDownLatch(1);
        final CountDownLatch reconnecting = new CountDownLatch(1), releaseReconnect = new CountDownLatch(1);
        final java.util.concurrent.atomic.AtomicBoolean holdReconnect = new java.util.concurrent.atomic.AtomicBoolean();

        void waitForRecreation(CountDownLatch reached, CountDownLatch resume) throws Exception {
            reached.countDown();
            if (!resume.await(5, TimeUnit.SECONDS)) throw new java.io.IOException("Pairing recreation timed out");
        }
    }

    private static MainActivity recreatePairing(android.app.Instrumentation test, MainActivity current, Phones store) {
        android.app.Instrumentation.ActivityMonitor monitor = test.addMonitor(MainActivity.class.getName(), null, false);
        try {
            test.runOnMainSync(current::recreate);
            MainActivity next = (MainActivity) test.waitForMonitorWithTimeout(monitor, 3500);
            check(next != null && next != current);
            test.runOnMainSync(() -> next.phones = store);
            return next;
        } finally {
            test.removeMonitor(monitor);
        }
    }

    private static void checkPairingRotation(android.app.Instrumentation test, PhoneFixture fixture, Pairing pairing,
            TlsIdentity identity, String url, List<String> requests, AtomicReference<HeldPairing> held) throws Exception {
        String qr = PairingQr.encode(url, identity.pin, pairing.open(SystemClock.elapsedRealtime()), 2);
        MainActivity original = LiveUiCheck.launch(test), current = original;
        HeldPairing exchange = new HeldPairing();
        held.set(exchange);
        requests.clear();
        try {
            PhoneAlarms.open(test.getTargetContext()).send();
            LiveUiCheck.untilUi(test, () -> original.getIntent().getBooleanExtra("prayer-home", false)
                    && original.page.equals("prayers"));
            PhoneUiCheck.on(test, () -> {
                original.phones = fixture.store;
                original.pairingUi.beginPairing(qr);
            });
            check(exchange.requested.await(6, TimeUnit.SECONDS));
            Pairing.Pending pending = pairing.pending(SystemClock.elapsedRealtime());
            current = recreatePairing(test, original, fixture.store);
            MainActivity waiting = current;
            PhoneUiCheck.on(test, () -> CompanionCheck.check(waiting.page.equals("pair"),
                    "Recreating the notification-launched activity during QR pairing reopened " + waiting.page));
            exchange.releaseRequest.countDown();
            LiveUiCheck.untilUi(test, () -> waiting.body.findViewWithTag("pair.code") instanceof android.widget.TextView code
                    && pending.code.contentEquals(code.getText()));
            check(exchange.polling.await(6, TimeUnit.SECONDS));
            current = recreatePairing(test, waiting, fixture.store);
            MainActivity approving = current;
            PhoneUiCheck.on(test, () -> check(approving.body.findViewWithTag("pair.code") instanceof android.widget.TextView code
                    && pending.code.contentEquals(code.getText())));
            check(pairing.clients().isEmpty() && fixture.store.read().isEmpty());
            pairing.approve(pending.nonce, SystemClock.elapsedRealtime());
            exchange.releasePoll.countDown();
            check(exchange.committed.await(6, TimeUnit.SECONDS));
            current = recreatePairing(test, approving, fixture.store);
            MainActivity resumed = current;
            exchange.releaseCommit.countDown();
            LiveUiCheck.untilUi(test, () -> resumed.page.equals("overview") && resumed.real() != null
                    && !resumed.networkBusy && !resumed.remoteUi.remoteLoading);
            Phones.Phone saved = fixture.store.read().get(0);
            List<String> observed = new ArrayList<>(requests);
            check(!saved.pending && pairing.authenticate(saved.id, saved.secret)
                    && Collections.frequency(observed, "/v2/pair") == 1
                    && Collections.frequency(observed, "/v2/pair-status") == 1
                    && Collections.frequency(observed, "/v2/pair-complete") == 1);
            Phones installed = new Phones(test.getTargetContext());
            check(installed.read().stream().noneMatch(phone -> phone.pin.equals(saved.pin)));
            installed.put(saved);
            String tileTag = "tv." + resumed.real().key;
            try {
                exchange.holdReconnect.set(true);
                PhoneUiCheck.on(test, () -> resumed.pairingUi.beginPairing(qr));
                check(exchange.reconnecting.await(6, TimeUnit.SECONDS));
                current = recreatePairing(test, resumed, installed);
                MainActivity list = current;
                LiveUiCheck.untilUi(test, () -> list.page.equals("pair") && list.networkBusy);
                LiveUiCheck.key(test, android.view.KeyEvent.KEYCODE_BACK);
                exchange.releaseReconnect.countDown();
                LiveUiCheck.untilUi(test, () -> {
                    android.view.View tile = list.body.findViewWithTag(tileTag);
                    return list.page.equals("tvs") && tile != null
                            && tile.getContentDescription().toString().endsWith(", " + list.t("connected"));
                });
                var preferences = list.prefs();
                String language = preferences.getString("language", null);
                try {
                    for (String lang : new String[]{"en", "ar"}) {
                        preferences.edit().putString("language", lang).apply();
                        current = recreatePairing(test, current, installed);
                        MainActivity phone = current;
                        PhoneUiCheck.on(test, () -> phone.tab("tvs"));
                        LiveUiCheck.untilUi(test, () -> phone.lanTvs.stream().anyMatch(tv -> tv.phone.pin.equals(saved.pin) && tv.online));
                        PhoneUiCheck.on(test, () -> phone.body.findViewWithTag(tileTag).performClick());
                        LiveUiCheck.untilUi(test, () -> !phone.networkBusy && !phone.remoteUi.remoteLoading);
                        check(phone.ar == lang.equals("ar"));
                        InstallationCheck.changedGrant(test, phone, () -> {
                            pairing.revoke(phone.real().phone.id);
                            long now = SystemClock.elapsedRealtime();
                            String window = pairing.open(now), nonce = pairing.token();
                            pairing.request(window, "Replacement", nonce, now);
                            pairing.approve(nonce, now);
                            Pairing.Grant next = pairing.poll(window, nonce, now);
                            pairing.finish(next.id, next.secret, now);
                            installed.put(new Phones.Phone(url, saved.pin, saved.certificate, next.id, next.secret,
                                    saved.name, saved.profile, false));
                        });
                        Phones.Phone next = installed.read().stream().filter(p -> p.pin.equals(saved.pin)).findFirst().get();
                        check(pairing.authenticate(next.id, next.secret));
                        PhoneUiCheck.on(test, () -> phone.pairingUi.paired(next));
                        LiveUiCheck.untilUi(test, () -> !phone.networkBusy && !phone.remoteUi.remoteLoading);
                        check(phone.page.equals("overview") && phone.real().phone.samePairing(next));
                    }
                } finally {
                    preferences.edit().putString("language", language).apply();
                }
            } finally {
                exchange.releaseReconnect.countDown();
                for (Phones.Phone record : installed.read()) if (record.pin.equals(saved.pin)) {
                    pairing.revoke(record.id);
                    installed.remove(record);
                }
            }
            fixture.store.remove(saved);
        } finally {
            exchange.releaseRequest.countDown();
            exchange.releasePoll.countDown();
            exchange.releaseCommit.countDown();
            held.set(null);
            test.runOnMainSync(current::finish);
            check(current.io.awaitTermination(10, TimeUnit.SECONDS));
        }
    }

    private static void checkThemeRecovery(android.app.Instrumentation test, MainActivity activity,
            AtomicReference<String> activeTheme, AtomicReference<String> storedTheme, int[] writes) throws Exception {
        TvSettingsUi ui = activity.settingsUi;
        activeTheme.set("mihrab");
        PhoneUiCheck.on(test, () -> {
            activity.section = "appearance";
            ui.readSettings();
        });
        LiveUiCheck.untilUi(test, ui::editable);
        int before = writes[0];
        PhoneUiCheck.on(test, () -> {
            android.os.Bundle edit = new android.os.Bundle();
            ui.saveState(edit);
            edit.putString("pending-id", "appearance.custom-theme");
            edit.putString("pending-value", EDITED_THEME);
            edit.putString("pending-base", MainActivity.encode(ui.snapshot.getValues()));
            ui.restore(edit);
            ui.commitPending();
        });
        LiveUiCheck.untilUi(test, () -> !activity.networkBusy && activity.real().needsRefresh);
        PhoneUiCheck.check(writes[0] == before + 1, "The fixture did not receive the palette and Custom selection");
        PhoneUiCheck.on(test, ui::readSettings);
        LiveUiCheck.untilUi(test, ui::editable);
        PhoneUiCheck.on(test, () -> PhoneUiCheck.check(ui.isPending("appearance.custom-theme")
                        && "mihrab".equals(ui.snapshot.getValues().get("appearance.theme"))
                        && STORED_THEME.equals(ui.snapshot.getValues().get("appearance.custom-theme")),
                "A matching stored palette with a built-in theme active must keep the edit pending"));
        String legacyTheme = STORED_THEME.replace("\"lighting\":35", "\"lighting\":35.0");
        storedTheme.set(legacyTheme);
        activeTheme.set("custom");
        PhoneUiCheck.on(test, ui::readSettings);
        LiveUiCheck.untilUi(test, ui::editable);
        PhoneUiCheck.on(test, () -> PhoneUiCheck.check(ui.isPending("appearance.custom-theme")
                        && "custom".equals(ui.snapshot.getValues().get("appearance.theme"))
                        && legacyTheme.equals(ui.snapshot.getValues().get("appearance.custom-theme")),
                "Legacy decimal lighting with Custom active must keep the edit pending"));
        storedTheme.set(STORED_THEME);
        PhoneUiCheck.on(test, ui::readSettings);
        LiveUiCheck.untilUi(test, ui::editable);
        PhoneUiCheck.on(test, () -> PhoneUiCheck.check(!ui.hasPending()
                        && "custom".equals(ui.snapshot.getValues().get("appearance.theme"))
                        && STORED_THEME.equals(ui.snapshot.getValues().get("appearance.custom-theme")),
                "An equivalent readback with Custom active must clear the edit"));
        PhoneUiCheck.check(writes[0] == before + 1, "Refreshing a theme edit must not replay the write");
    }

    private static void checkSyncTimeline(android.app.Instrumentation test, MainActivity activity,
            String[] setting, boolean[] uncertain, java.util.concurrent.atomic.AtomicBoolean rejectSync,
            java.util.concurrent.CountDownLatch started, java.util.concurrent.CountDownLatch release,
            boolean capture) throws Exception {
        PhoneStore original = PhoneStore.read(activity);
        String key = "sync-categories-" + activity.real().key;
        java.util.Set<String> saved = activity.prefs().getStringSet(key, null);
        try {
            setting[0] = "100";
            uncertain[0] = false;
            original.changed(java.util.Map.of("display.size", "110")).save(activity);
            activity.prefs().edit().putStringSet(key, java.util.Set.of("display", "location")).commit();
            PhoneUiCheck.on(test, () -> {
                activity.page = "settings";
                activity.section = "sync";
                activity.render();
                android.view.View option = activity.body.findViewWithTag("tv.sync.display");
                check(option.getPaddingStart() >= activity.views.dp(16)
                        && option.getPaddingEnd() >= activity.views.dp(16));
            });
            PhoneUiCheck.capture(test, activity, "sync-selection", capture);
            rejectSync.set(true);
            LiveUiCheck.click(test, activity, "tv.sync.now");
            check(started.await(4, java.util.concurrent.TimeUnit.SECONDS));
            LiveUiCheck.untilUi(test, () -> hasSyncNote(activity.body, activity.t("tv_sync_writing")));
            PhoneUiCheck.onMain(test, () -> {
                android.widget.TextView percent = activity.body.findViewWithTag("tv.sync.percent");
                check(!percent.getText().toString().equals(activity.phoneUi.digits("100%")));
                android.view.View title = activity.body.findViewWithTag("tv.sync.progress-title");
                PhoneUiCheck.check(title.getWidth() >= activity.views.dp(80),
                        "Overall progress left no room for its heading");
                check(hasSyncNote(activity.body, activity.t("tv_sync_unavailable")));
            });
            PhoneUiCheck.capture(test, activity, "sync-active", capture);
            release.countDown();
            LiveUiCheck.untilUi(test, () -> !activity.networkBusy);
            PhoneUiCheck.on(test, () -> check(hasSyncNote(activity.body, activity.t("tv_sync_tv_busy"))));
            PhoneUiCheck.capture(test, activity, "sync-failure", capture);
            check(setting[0].equals("100"));
            rejectSync.set(false);
            LiveUiCheck.click(test, activity, "tv.sync.now");
            LiveUiCheck.untilUi(test, () -> !activity.networkBusy);
            PhoneUiCheck.on(test, () -> {
                android.widget.TextView percent = activity.body.findViewWithTag("tv.sync.percent");
                check(percent.getText().toString().equals(activity.phoneUi.digits("100%")));
                check(hasSyncNote(activity.body, activity.t("tv_sync_partial_item")));
            });
            check(setting[0].equals("110"));
            PhoneUiCheck.capture(test, activity, "sync-result", capture);
        } finally {
            release.countDown();
            rejectSync.set(false);
            original.save(activity);
            if (saved == null) activity.prefs().edit().remove(key).commit();
            else activity.prefs().edit().putStringSet(key, saved).commit();
        }
    }

    private static boolean hasSyncNote(android.view.View view, String note) {
        if (view instanceof android.widget.TextView text && note.contentEquals(text.getText())) return true;
        if (view instanceof android.view.ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++)
                if (hasSyncNote(group.getChildAt(i), note)) return true;
        return false;
    }

    static void checkStyledQr(Context context, String actualQr) throws Exception {
        List<String> samples = new ArrayList<>();
        samples.add(actualQr);
        for (int i = 0; i < 8; i++) {
            byte[] pin =
                    java.security.MessageDigest.getInstance("SHA-256")
                            .digest(("pin" + i).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            byte[] token =
                    java.security.MessageDigest.getInstance("SHA-256")
                            .digest(
                                    ("token" + i)
                                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : pin) hex.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
            samples.add(
                    PairingQr.encode(
                            "https://192.168.50." + (i + 1) + ":45761",
                            hex.toString(),
                            java.util.Base64.getUrlEncoder()
                                    .withoutPadding()
                                    .encodeToString(token), 2));
        }
        JSONObject themes = new Catalog(context).data.getJSONObject("themes");
        for (String qr : samples)
            for (String theme : new String[] {"mihrab", "mosaic", "brass", "rose", "cinema"})
                for (int size : new int[] {220, 280, 400}) {
                    JSONObject colors = themes.getJSONObject(theme).getJSONObject("colors");
                    int[] palette = new int[5];
                    String[] keys = {"lapis-900", "lapis-700", "gold-400", "plaster-100"};
                    for (int i = 0; i < 4; i++)
                        palette[i] = android.graphics.Color.parseColor(colors.getString(keys[i]));
                    palette[4] =
                            android.graphics.Color.parseColor(
                                    themes.getJSONObject("mihrab")
                                            .getJSONObject("colors")
                                            .getString("plaster-100"));
                    android.graphics.Bitmap image =
                            tv.miqat.companion.qr.QrImage.create(context, qr, size, palette);
                    if (qr.equals(actualQr) && size == 400)
                        try (java.io.FileOutputStream out =
                                new java.io.FileOutputStream(
                                        new java.io.File(
                                                context.getExternalFilesDir(null),
                                                "qr-" + theme + ".png"))) {
                            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
                        }
                    int[] pixels = new int[size * size];
                    image.getPixels(pixels, 0, size, 0, 0, size, size);
                    image.recycle();
                    byte[] frame = new byte[size * size * 3 / 2];
                    java.util.Arrays.fill(frame, (byte) 128);
                    for (int i = 0; i < pixels.length; i++) {
                        int c = pixels[i];
                        frame[i] =
                                (byte)
                                        ((android.graphics.Color.red(c) * 299
                                                        + android.graphics.Color.green(c) * 587
                                                        + android.graphics.Color.blue(c) * 114)
                                                / 1000);
                    }
                    com.google.zxing.MultiFormatReader decoder = tv.miqat.companion.qr.QrScan.reader();
                    for (int turn = 0; turn < 4; turn++) {
                        if (!qr.equals(tv.miqat.companion.qr.QrScan.decode(decoder, frame, size, size)))
                            throw new AssertionError(
                                    "Styled QR "
                                            + theme
                                            + "/"
                                            + size
                                            + "/"
                                            + turn
                                            + " sample "
                                            + samples.indexOf(qr));
                        byte[] rotated = frame.clone();
                        for (int y = 0; y < size; y++)
                            for (int x = 0; x < size; x++)
                                rotated[x * size + size - 1 - y] = frame[y * size + x];
                        frame = rotated;
                    }
                }
    }

    static void checkQrFrames(String qr) throws Exception {
        int size = 512;
        com.google.zxing.common.BitMatrix matrix =
                new com.google.zxing.MultiFormatWriter()
                        .encode(qr, com.google.zxing.BarcodeFormat.QR_CODE, size, size);
        byte[] frame = new byte[size * size * 3 / 2];
        java.util.Arrays.fill(frame, (byte) 128);
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++)
                frame[y * size + x] = (byte) (matrix.get(x, y) ? 16 : 235);
        com.google.zxing.MultiFormatReader decoder = tv.miqat.companion.qr.QrScan.reader();
        for (int turn = 0; turn < 4; turn++) {
            check(qr.equals(tv.miqat.companion.qr.QrScan.decode(decoder, frame, size, size)));
            byte[] rotated = frame.clone();
            for (int y = 0; y < size; y++)
                for (int x = 0; x < size; x++)
                    rotated[x * size + size - 1 - y] = frame[y * size + x];
            frame = rotated;
        }
        check(tv.miqat.companion.qr.QrScan.decode(decoder, new byte[2], size, size) == null);
    }
}
