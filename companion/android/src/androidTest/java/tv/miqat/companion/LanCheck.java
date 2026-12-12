package tv.miqat.companion;

import android.content.Context;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import tv.miqat.companion.lan.*;
import tv.miqat.core.CompanionProtocol;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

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

    private static void checkLgUpdateDuringDownload(java.io.File cache) throws Exception {
        for (String installed : List.of("1.2.0", "1.3.0", "")) {
            TvUpdates.Installation result = TvUpdates.installConfirmedLg(cache, "v1.2.0", () -> installed,
                    directory -> { throw new AssertionError("An ineligible confirmed LG release must not download"); },
                    pkg -> { throw new AssertionError("An ineligible confirmed LG release must not install"); });
            check(!result.updated() && result.version().equals(installed));
        }
        for (boolean direct : List.of(false, true)) {
            for (String after : List.of("1.2.0", "1.3.0", "", "disconnected")) {
                AtomicReference<String> installed = new AtomicReference<>("1.0.0");
                AtomicReference<java.nio.file.Path> downloaded = new AtomicReference<>();
                List<String> reads = new ArrayList<>();
                java.util.concurrent.Callable<String> liveVersion = () -> {
                    String current = installed.get();
                    reads.add(current);
                    if (current.equals("disconnected")) throw new java.io.EOFException("LG session ended");
                    return current;
                };
                LgPackage.Transfer transfer = directory -> {
                    installed.set(after);
                    downloaded.set(Files.createFile(directory.toPath().resolve("fixture.ipk")));
                    return downloaded.get().toFile();
                };
                try {
                    if (direct) {
                        TvUpdates.Installation result = TvUpdates.installConfirmedLg(cache, "v1.2.0", liveVersion, transfer,
                                pkg -> { throw new AssertionError("A stale confirmed LG release must not install"); });
                        check(!result.updated() && result.version().equals(after));
                    } else {
                        LgSetup.Download result = LgSetup.stagePublicPackage(liveVersion, "v1.2.0", false, cache, transfer);
                        check(result.selected() == null && result.status().equals("aboutNoUpdate") && result.installed().equals(after));
                    }
                    check(!after.equals("disconnected"));
                } catch (java.io.EOFException ended) {
                    check(after.equals("disconnected"));
                } finally {
                    java.nio.file.Path file = downloaded.get();
                    check(file != null && !Files.exists(file) && !Files.exists(file.getParent()));
                    check(reads.equals(List.of("1.0.0", after)));
                }
            }
        }
    }

    static void check(boolean value) {
        if (!value) throw new AssertionError();
    }

    static void rejects(Task task) throws Exception {
        try {
            task.run();
        } catch (Exception expected) {
            return;
        }
        throw new AssertionError("Accepted invalid input");
    }

    private static void expectMismatch(int peerVersion, Task task) throws Exception {
        try {
            task.run();
        } catch (LanClient.ProtocolMismatch mismatch) {
            check(mismatch.peerVersion == peerVersion);
            String update = peerVersion == 1 ? "pairProtocolUpdate" : "pairPhoneProtocolUpdate";
            check(update.equals(LanTv.protocolUpdateMessage(mismatch, "pair_failed")));
            return;
        }
        throw new AssertionError("Expected a typed protocol mismatch");
    }

    private static void expectUnconfirmed(Task task) throws Exception {
        try {
            task.run();
        } catch (java.io.IOException error) {
            if (!"Invalid TV protocol response".equals(error.getMessage())) throw error;
            return;
        }
        throw new AssertionError("Accepted an unconfirmed TV protocol");
    }

    private static void rawReply(LanClient client, LanConfig config, String methodAndPath,
            String headers, JSONObject body, int status, boolean mismatched) throws Exception {
        java.lang.reflect.Field field = LanClient.class.getDeclaredField("factory");
        field.setAccessible(true);
        SSLSocketFactory factory = (SSLSocketFactory) field.get(client);
        try (SSLSocket socket = (SSLSocket) factory.createSocket("127.0.0.1", config.port)) {
            socket.setSoTimeout(config.timeoutMillis);
            byte[] json = body == null ? new byte[0] : body.toString().getBytes(StandardCharsets.UTF_8);
            String framing = body == null ? "" : "Content-Type: application/json\r\nContent-Length: " + json.length + "\r\n";
            socket.getOutputStream().write((methodAndPath + " HTTP/1.1\r\nHost: 127.0.0.1\r\n"
                    + headers + framing + "\r\n").getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().write(json);
            socket.getOutputStream().flush();
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            java.io.InputStream input = socket.getInputStream();
            byte[] buffer = new byte[512];
            for (int n; (n = input.read(buffer)) != -1;) {
                check(bytes.size() + n <= config.maxResponseBytes);
                bytes.write(buffer, 0, n);
            }
            String reply = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            int separator = reply.indexOf("\r\n\r\n");
            check(separator > 0 && reply.startsWith("HTTP/1.1 " + status + " "));
            String responseHeader = reply.substring(0, separator);
            check(responseHeader.contains("\r\n" + CompanionProtocol.HEADER + ": " + config.version) == mismatched);
            JSONObject result = Json.read(reply.substring(separator + 4));
            check(mismatched == CompanionProtocol.MISMATCH_ERROR.equals(result.opt("error")));
            if (mismatched) check(result.length() == 1);
        }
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
        Pairing pairing =
                new Pairing(
                        new Pairing.Store() {
                            public List<Pairing.Client> read() {
                                return new ArrayList<>(saved);
                            }

                            public void write(List<Pairing.Client> clients) {
                                saved.clear();
                                saved.addAll(clients);
                            }
                        },
                        config.pairWindowMillis,
                        config.maxPhones);
        java.util.concurrent.CountDownLatch
                remoteStarted = new java.util.concurrent.CountDownLatch(1),
                remoteRelease = new java.util.concurrent.CountDownLatch(1),
                updateIdentityStarted = new java.util.concurrent.CountDownLatch(1),
                syncStarted = new java.util.concurrent.CountDownLatch(1),
                syncRelease = new java.util.concurrent.CountDownLatch(1);
        boolean[] delayRemote = {false};
        AtomicReference<HeldIdentity> heldIdentity = new AtomicReference<>();
        java.util.concurrent.atomic.AtomicBoolean rejectSync = new java.util.concurrent.atomic.AtomicBoolean();
        int[] reads = {0}, writes = {0}, commands = {0};
        String[] setting = {"100"};
        AtomicReference<String> activeTheme = new AtomicReference<>();
        AtomicReference<String> storedTheme = new AtomicReference<>(STORED_THEME);
        boolean[] uncertain = {false}, dropAck = {false}, dropCommand = {false}, dropThemeReply = {false};
        AtomicInteger fixtureVersion = new AtomicInteger(config.version);
        java.lang.reflect.Constructor<TlsServer.Response> versionedResponse = TlsServer.Response.class
                .getDeclaredConstructor(int.class, String.class, int.class);
        versionedResponse.setAccessible(true);
        List<Integer> incompatible = java.util.Collections.synchronizedList(new ArrayList<>());
        AtomicReference<String> lgTheme = new AtomicReference<>();
        AtomicReference<Object> lgClock = new AtomicReference<>("12");
        AtomicReference<JSONObject> lgPalette = new AtomicReference<>();
        Catalog lgCatalog = new Catalog(context);
        org.json.JSONArray lgControls = new org.json.JSONArray()
                .put(lgCatalog.control("lg", "appearance.theme"))
                .put(lgCatalog.control("lg", "display.clock"));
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
                                        .put("profile", lgTheme.get() == null ? "android" : "lg")
                                        .put("name", "Fixture TV")
                                        .put("systemLanguage", "en");
                            }

                            public JSONObject read() throws Exception {
                                reads[0]++;
                                return snapshot();
                            }

                            private JSONObject snapshot() throws Exception {
                                String lgSelection = lgTheme.get();
                                if (lgSelection != null) return new JSONObject()
                                        .put("values", Json.object("appearance.theme", lgSelection).put("display.clock", "system"))
                                        .put("controls", lgControls).put("profile", "lg").put("systemLanguage", "en")
                                        .put("systemClock", lgClock.get())
                                        .put("customPalette", lgSelection.equals("custom") ? lgPalette.get() : null);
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
                                        .put("commands", new org.json.JSONArray(config.commands))
                                        .put("inputs", new org.json.JSONArray());
                            }

                            public JSONObject command(String id, String value) throws Exception {
                                if (!config.commands.contains(id) || !value.isEmpty())
                                    throw new IllegalArgumentException();
                                commands[0]++;
                                return Json.object("status", "accepted");
                            }

                            public JSONObject apply(JSONObject expected, JSONObject changes)
                                    throws Exception {
                                if (lgTheme.get() != null) {
                                    if (expected.length() != 2 || changes.length() != 1
                                            || !Json.string(expected, "display.clock").equals("system")
                                            || !Json.string(expected, "appearance.theme").equals(lgTheme.get())
                                            || !Json.string(changes, "appearance.theme").equals("custom"))
                                        throw new IllegalArgumentException("Unexpected LG theme edit");
                                    lgTheme.set("custom");
                                    return snapshot().put("status", "saved").put("conflicts", new org.json.JSONArray());
                                }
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
                        }, config, incompatible::add);
        String url = "https://127.0.0.1:" + config.port;
        LanClient client =
                new LanClient(
                        new Endpoint(url, identity.pin, config.port, true),
                        config,
                        identity.encodedCertificate());
        List<String> requests = Collections.synchronizedList(new ArrayList<>());
        AtomicReference<HeldPairReply> pairingRotation = new AtomicReference<>();
        AtomicReference<String> pairedBearer = new AtomicReference<>();
        AtomicReference<Pairing.Grant> competingCompletion = new AtomicReference<>();
        AtomicReference<String> legacyAction = new AtomicReference<>();
        AtomicReference<String> legacyInput = new AtomicReference<>();
        Map<String, TlsServer.Response> legacyReplies = Collections.synchronizedMap(new java.util.HashMap<>());
        try (TlsServer server =
                        new TlsServer(
                                identity,
                                config,
                                request -> {
                                    requests.add(request.method + " " + request.path);
                                    if (request.path.equals("/v1/info")) {
                                        HeldIdentity waiting = heldIdentity.getAndSet(null);
                                        if (waiting != null) waiting.hold();
                                    }
                                    int peerVersion = fixtureVersion.get();
                                    if (peerVersion == CompanionProtocol.LEGACY_VERSION
                                            && "1".equals(request.headers.get("miqat-protocol"))) {
                                        String bearer = pairedBearer.get();
                                        if (bearer == null || !bearer.equals(request.headers.get("authorization")))
                                            return new TlsServer.Response(403, "{\"error\":\"denied\"}");
                                        if (request.method.equals("GET") && request.path.equals("/v1/remote")) {
                                            JSONArray offered = new JSONArray().put("device.home").put("future.action");
                                            String action = legacyAction.get(), input = legacyInput.get();
                                            if (action != null) offered.put(action);
                                            JSONArray inputs = new JSONArray();
                                            if (input != null) {
                                                offered.put("device.inputs");
                                                inputs.put(Json.object("value", input).put("label", input));
                                            }
                                            return new TlsServer.Response(200, new JSONObject().put("commands", offered)
                                                    .put("inputs", inputs).toString());
                                        }
                                        if (request.method.equals("POST") && request.path.equals("/v1/command")) {
                                            JSONObject command = Json.read(request.body);
                                            String id = command.getString("id");
                                            if ("device.inputs".equals(id)) {
                                                check(command.getString("value").equals(legacyInput.getAndSet(null)));
                                                commands[0]++;
                                                return new TlsServer.Response(200, Json.object("status", "unavailable").toString());
                                            }
                                            check(("device.home".equals(id) || id.equals(legacyAction.get())) && command.getString("value").isEmpty());
                                            commands[0]++;
                                            String status = legacyAction.get() != null && id.equals("device.home") ? "uncertain" : "accepted";
                                            return new TlsServer.Response(200, Json.object("status", status).toString());
                                        }
                                    }
                                    if (peerVersion != config.version && request.method.equals("POST"))
                                        return new TlsServer.Response(400, "{\"error\":\"invalid\"}");
                                    if (request.path.equals("/v2/pair-complete")) {
                                        Pairing.Grant competing = competingCompletion.getAndSet(null);
                                        if (competing != null) pairing.finish(competing.id, competing.secret, SystemClock.elapsedRealtime());
                                    }
                                    TlsServer.Response response = routes.handle(request);
                                    HeldPairReply held = pairingRotation.get();
                                    if (held != null) held.observe(request, response);
                                    if (peerVersion == CompanionProtocol.LEGACY_VERSION && response.status == 200) {
                                        TlsServer.Response override = legacyReplies.get(request.path);
                                        if (override != null) return override;
                                        JSONObject body = Json.read(response.json);
                                        if (request.action.equals("info")) body.put("protocol", peerVersion);
                                        return new TlsServer.Response(200, body.toString());
                                    }
                                    if (peerVersion > config.version && response.status == 200)
                                        return versionedResponse.newInstance(CompanionProtocol.MISMATCH_STATUS,
                                                Json.object("error", CompanionProtocol.MISMATCH_ERROR).toString(), peerVersion);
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
            String oldPair = "POST /v1/pair";
            rawReply(client, config, oldPair, "",
                    new JSONObject(request.toString()).put("token", pairing.token()), 403, false);
            rawReply(client, config, "POST /v2/pair", "Miqat-Protocol: 02\r\n", request, 400, false);
            rawReply(client, config, oldPair, "",
                    new JSONObject(request.toString()).put("name", "bad\nname"), 400, false);
            check(incompatible.isEmpty());
            rawReply(client, config, oldPair, "", request, 409, true);
            check(incompatible.equals(Arrays.asList(1)) && pairing.pending(SystemClock.elapsedRealtime()) == null);
            rejects(() -> client.call("POST", "/v1/pair", request, null));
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
            String bearer = "Authorization: Bearer " + credential + "\r\n";
            rawReply(client, config, "POST /v1/pair-status", "",
                    new JSONObject(poll.toString()).put("nonce", pairing.token()), 403, false);
            rawReply(client, config, "POST /v1/pair-status", "", poll, 409, true);
            rawReply(client, config, "POST /v1/pair-complete", bearer, new JSONObject(), 409, true);
            check(incompatible.equals(Arrays.asList(1, 1, 1)) && pairing.clients().isEmpty());
            check(client.call("GET", "/v1/settings", null, credential).status == 403);
            check(
                    client.call("POST", "/v2/pair-complete", new JSONObject(), credential).status
                            == 200);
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
            rawReply(client, config, "GET /v1/settings", "", null, 403, false);
            rawReply(client, config, "GET /v1/settings", bearer, null, 409, true);
            rawReply(client, config, "POST /v1/settings", bearer, edit, 409, true);
            rawReply(client, config, "POST /v3/settings", bearer + "Miqat-Protocol: 3\r\n", edit, 409, true);
            rawReply(client, config, "POST /v1/adhan-default",
                    bearer + "Content-Type: application/octet-stream\r\nContent-Length: 128\r\n", null, 409, true);
            check(incompatible.equals(Arrays.asList(1, 1, 1, 1, 1, 3, 1)) && reads[0] == 1 && writes[0] == 0);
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
            requests.clear();
            check(client.call("GET", "/v1/settings", null, credential).status == 200);
            check(requests.equals(Collections.singletonList("GET /v1/settings")));
            fixtureVersion.set(CompanionProtocol.LEGACY_VERSION);
            try {
                for (String path : new String[]{"/v1/info", "/v1/settings", "/v1/remote"}) {
                    requests.clear();
                    expectMismatch(1, () -> client.call("GET", path, null, credential));
                    check(requests.equals(path.equals("/v1/info") ? Collections.singletonList("GET /v1/info")
                            : Arrays.asList("GET " + path, "GET /v1/info")));
                }
                legacyReplies.put("/v1/info", new TlsServer.Response(200,
                        Json.object("protocol", config.version).put("profile", "android").put("name", "Fixture TV").toString()));
                requests.clear();
                expectUnconfirmed(() -> client.call("GET", "/v1/settings", null, credential));
                check(requests.equals(Arrays.asList("GET /v1/settings", "GET /v1/info")));
                legacyReplies.put("/v1/info", new TlsServer.Response(403, "{\"error\":\"denied\"}"));
                requests.clear();
                expectUnconfirmed(() -> client.call("GET", "/v1/remote", null, credential));
                check(requests.equals(Arrays.asList("GET /v1/remote", "GET /v1/info")));
                legacyReplies.put("/v1/settings", new TlsServer.Response(200,
                        "{\"profile\":\"android\",\"systemLanguage\":\"en\",\"controls\":[0],\"values\":{}}"));
                legacyReplies.put("/v1/remote", new TlsServer.Response(200, "{\"commands\":[0],\"inputs\":[]}"));
                for (String path : Arrays.asList("/v1/settings", "/v1/remote")) {
                    requests.clear();
                    expectUnconfirmed(() -> client.call("GET", path, null, credential));
                    check(requests.equals(Collections.singletonList("GET " + path)));
                }
                requests.clear();
                check(client.call("POST", "/v2/settings", edit, credential).status == 400 && writes[0] == 1);
                check(client.call("GET", "/v1/info", null, null).status == 403);
                check(requests.equals(Arrays.asList("POST /v2/settings", "GET /v1/info")));
            } finally {
                legacyReplies.clear();
                fixtureVersion.set(config.version);
            }
            check(
                    client.call("GET", "/v1/settings", null, id + "." + pairing.token()).status
                            == 403);
            pairing.revoke(id);
            check(client.call("GET", "/v1/settings", null, credential).status == 403);
            check(client.call("POST", "/v2/pair-status", poll, null).status == 403);
            fixture.verify(identity, url, pairing);
            String recoverWindow = pairing.open(SystemClock.elapsedRealtime()), recoverNonce = pairing.token();
            pairing.request(recoverWindow, "Stored pending grant fixture", recoverNonce, SystemClock.elapsedRealtime());
            pairing.approve(recoverNonce, SystemClock.elapsedRealtime());
            Pairing.Grant recoverGrant = pairing.poll(recoverWindow, recoverNonce, SystemClock.elapsedRealtime());
            Phones.Phone uncommitted = new Phones.Phone(url, identity.pin, identity.encodedCertificate(),
                    recoverGrant.id, recoverGrant.secret, "TV", "", true, config.version);
            fixture.store.put(uncommitted);
            check(!pairing.authenticate(recoverGrant.id, recoverGrant.secret));
            requests.clear();
            Phones.Phone savedPending = fixture.store.read().get(0);
            check(savedPending.pendingProtocol == config.version);
            LanTv recovered = new LanTv(context, fixture.store, savedPending, catalog);
            competingCompletion.set(recoverGrant);
            check(recovered.connect() && !recovered.phone.pending && fixture.store.read().size() == 1);
            check(requests.equals(Arrays.asList("GET /v1/info", "POST /v2/pair-complete", "GET /v1/info")));
            check(pairing.clients().size() == 1 && pairing.authenticate(recoverGrant.id, recoverGrant.secret));
            pairing.revoke(recoverGrant.id);
            fixture.store.remove(recovered.phone);
            fixtureVersion.set(CompanionProtocol.LEGACY_VERSION);
            try {
                checkLegacyPending(context, fixture, pairing, identity, url, catalog, requests);
            } finally {
                fixtureVersion.set(config.version);
            }
            String rotationQr = PairingQr.encode(url, identity.pin, pairing.open(SystemClock.elapsedRealtime()), config.version);
            checkPairingRotation(test, fixture, pairing, rotationQr, requests, pairingRotation);
            String window = pairing.open(SystemClock.elapsedRealtime());
            JSONObject oldCompact = legacyPairingCode(url, identity.pin, window);
            String qr = new JSONObject(oldCompact.toString()).put("version", 1)
                    .put("certificate", identity.encodedCertificate()).toString();
            checkQrFrames(qr);
            check(ScanActivity.recognizesQr(oldCompact.toString()));
            int requestsBeforeScan = requests.size();
            PairRequest oldAdvertisement = new PairRequest(oldCompact.toString(), context, fixture.store);
            expectMismatch(1, () -> oldAdvertisement.request("Legacy advertisement fixture"));
            expectMismatch(1, oldAdvertisement::reconnect);
            PairRequest futureAdvertisement = new PairRequest(
                    PairingQr.encode(url, identity.pin, window, 3), context, fixture.store);
            expectMismatch(3, () -> futureAdvertisement.request("Future advertisement fixture"));
            expectMismatch(3, futureAdvertisement::reconnect);
            check(requests.size() == requestsBeforeScan && oldAdvertisement.client == null
                    && futureAdvertisement.client == null);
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
                    compactRequest.protocolVersion == config.version
                            && compactRequest.client == null
                            && compactRequest.reconnect() == null
                            && compactRequest.client == null);
            check(reads[0] == beforeBootstrapReads && writes[0] == beforeBootstrapWrites);
            rejects(() ->
                    LanClient.certificate(
                            new Endpoint(url, Pairing.hash("wrong-identity"), config.port, true),
                            config));
            expectMismatch(1, new PairRequest(qr, context, fixture.store)::requireCompatible);
            PairRequest phoneRequest = compactRequest;
            check(phoneRequest.reconnect() == null);
            phoneRequest.request("Phone fixture");
            check(phoneRequest.certificate.equals(identity.encodedCertificate()));
            check(phoneRequest.poll() == null);
            check(pairing.clients().isEmpty());
            pairing.approve(phoneRequest.nonce, SystemClock.elapsedRealtime());
            dropAck[0] = true;
            requests.clear();
            try {
                phoneRequest.poll();
            } catch (Exception lostReply) {
            } // Recover the grant from encrypted storage, never resend settings.
            check(
                    requests.equals(
                            java.util.Arrays.asList(
                                    "POST /v2/pair-status", "GET /v1/info", "POST /v2/pair-complete", "GET /v1/info")));
            check(fixture.store.read().size() == 1);
            Phones.Phone pending = fixture.store.read().get(0);
            check(pairing.authenticate(pending.id, pending.secret));
            LanTv adapter = new LanTv(context, fixture.store, pending, new Catalog(context));
            int writesBefore = writes[0];
            requests.clear();
            check(
                    adapter.connect()
                            && !adapter.phone.pending
                            && writes[0] == writesBefore
                            && adapter.needsRefresh);
            check(requests.equals(Collections.singletonList("GET /v1/info")));
            setting[0] = "100";
            adapter.read();
            check(!adapter.needsRefresh);
            JSONObject modern = new JSONObject(adapter.cache());
            check(modern.getInt("protocolVersion") == config.version);
            JSONObject unversioned = new JSONObject(modern.toString());
            unversioned.remove("protocolVersion");
            adapter.restore(unversioned.toString());
            check(!adapter.cached().getValues().isEmpty() && adapter.snapshotProtocol() == 0);
            rejects(() -> adapter.apply(adapter.cached().getValues(),
                    java.util.Collections.singletonMap("display.size", "110")));
            check(writes[0] == writesBefore && new JSONObject(adapter.cache()).getInt("protocolVersion") == 0);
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
            pairedBearer.set("Bearer " + adapter.phone.credential());
            fixtureVersion.set(CompanionProtocol.LEGACY_VERSION);
            try {
                try {
                    adapter.read();
                    throw new AssertionError("Legacy settings became editable");
                } catch (LanTv.ProtocolMismatch mismatch) {
                    check(adapter.protocolMismatch() && adapter.needsRefresh && adapter.remoteUncertain
                            && !adapter.online && adapter.remote.length() == 0);
                    check("pairProtocolUpdate".equals(adapter.protocolUpdateMessage()));
                }
                rejects(() -> adapter.apply(adapter.cached().getValues(),
                        java.util.Collections.singletonMap("display.size", "110")));
                rejects(() -> adapter.command("tests.cancel", ""));
                requests.clear();
                LanTv upgradedPhone = new LanTv(context, fixture.store, fixture.store.read().get(0), catalog);
                upgradedPhone.restore(adapter.cache());
                check(upgradedPhone.connect() && upgradedPhone.online && upgradedPhone.phone.id.equals(pending.id));
                check(upgradedPhone.snapshotProtocol() == config.version && upgradedPhone.needsRefresh);
                JSONObject previousRemote = upgradedPhone.readRemote();
                check(previousRemote.getJSONArray("commands").length() == 1);
                upgradedPhone.verifyIdentity();
                check(requests.equals(Arrays.asList("GET /v1/info", "GET /v1/info", "GET /v1/remote", "GET /v1/info")));
                requests.clear();
                check("accepted".equals(upgradedPhone.command("device.home", "").getString("status")));
                check(requests.equals(Arrays.asList("GET /v1/info", "GET /v1/remote", "POST /v1/command")));
                requests.clear();
                rejects(() -> upgradedPhone.command("future.action", ""));
                rejects(() -> upgradedPhone.command("radio.play", ""));
                rejects(() -> upgradedPhone.apply(upgradedPhone.cached().getValues(), Collections.singletonMap("display.size", "110")));
                check(requests.equals(Arrays.asList("GET /v1/info", "GET /v1/remote", "GET /v1/info", "GET /v1/remote")));
                legacyAction.set("radio.play");
                legacyInput.set("HDMI_1");
                JSONObject offered = upgradedPhone.readRemote();
                check(offered.getJSONArray("commands").toString().contains("radio.play")
                        && "HDMI_1".equals(offered.getJSONArray("inputs").getJSONObject(0).getString("value")));
                legacyAction.set(null);
                requests.clear();
                check("unavailable".equals(upgradedPhone.command("radio.play", "").getString("status")));
                legacyInput.set("HDMI_2");
                check("unavailable".equals(upgradedPhone.command("device.inputs", "HDMI_1").getString("status")));
                check(requests.equals(Arrays.asList("GET /v1/info", "GET /v1/remote", "GET /v1/info", "GET /v1/remote")));
                legacyInput.set(null);
                String cachedSettings = upgradedPhone.cache();
                check(modern.toString().equals(cachedSettings));
                LanTv restarted = new LanTv(context, fixture.store, fixture.store.read().get(0), catalog);
                for (int snapshotVersion : new int[]{CompanionProtocol.LEGACY_VERSION, config.version}) {
                    JSONObject versioned = new JSONObject(cachedSettings).put("protocolVersion", snapshotVersion).put("systemClock", "24");
                    restarted.restore(versioned.toString());
                    String restoredCache = restarted.cache();
                    check(restarted.connect() && restarted.needsRefresh);
                    restarted.readRemote();
                    check(restarted.cache().equals(restoredCache) && restarted.snapshotProtocol() == snapshotVersion
                            && "24".equals(restarted.systemClock));
                    rejects(() -> restarted.apply(restarted.cached().getValues(), Collections.singletonMap("display.size", "110")));
                }
                for (String stop : new String[]{"radio.stop", "tests.cancel"}) {
                    legacyAction.set(stop);
                    upgradedPhone.readRemote();
                    check("uncertain".equals(upgradedPhone.command("device.home", "").getString("status")));
                    requests.clear();
                    check("accepted".equals(upgradedPhone.command(stop, "").getString("status")));
                    check(requests.equals(Arrays.asList("GET /v1/info", "GET /v1/remote", "POST /v1/command")));
                    check("uncertain".equals(upgradedPhone.command("device.home", "").getString("status")));
                    legacyAction.set(null);
                    requests.clear();
                    check("unavailable".equals(upgradedPhone.command(stop, "").getString("status")));
                    check(requests.equals(Arrays.asList("GET /v1/info", "GET /v1/remote")));
                }
                check(writes[0] == writesBefore && fixture.store.read().get(0).id.equals(pending.id));
            } finally {
                fixtureVersion.set(config.version);
            }
            check(adapter.connect() && !adapter.protocolMismatch() && adapter.needsRefresh);
            adapter.read();
            adapter.readRemote();
            checkMismatchUi(test, fixture, adapter.phone, oldCompact.toString(), config.version, fixtureVersion, requests, legacyInput, heldIdentity);
            check(writes[0] == writesBefore);
            check(adapter.command("device.home", "").getString("status").equals("accepted"));
            dropCommand[0] = true;
            check(adapter.command("device.home", "").getString("status").equals("uncertain"));
            int executed = commands[0];
            check(adapter.connect());
            rejects(() -> adapter.command("device.home", ""));
            adapter.readRemote();
            check(commands[0] == executed && !adapter.remoteUncertain);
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
                heldIdentity.set(new HeldIdentity(updateIdentityStarted, remoteRelease));
                PhoneUiCheck.on(test, () -> {
                    check(activity.remoteUi.remoteLoading && !activity.networkBusy);
                    activity.body.findViewWithTag("tv.updates").performClick();
                });
                check(updateIdentityStarted.await(5, java.util.concurrent.TimeUnit.SECONDS));
                test.runOnMainSync(() -> {
                    try {
                        android.view.View toolbar = activity.getWindow().getDecorView();
                        android.view.View back = toolbar.findViewWithTag("navigation.back");
                        check(activity.page.equals("updates") && activity.networkBusy && activity.remoteUi.remoteLoading
                                && back.isEnabled() && toolbar.findViewWithTag("tv-nav.settings").isEnabled()
                                && activity.body.findViewWithTag("tv.update.setup") == null
                                && activity.body.findViewWithTag("tv.update.install") == null);
                        back.performClick();
                        check(activity.page.equals("overview") && !activity.networkBusy && activity.remoteUi.remoteLoading);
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
                LiveUiCheck.until(() -> ((java.util.concurrent.ThreadPoolExecutor) activity.io).getActiveCount() == 0);
                LiveUiCheck.untilUi(test, () -> !activity.remoteUi.remoteLoading);
                PhoneUiCheck.on(test, () -> check(activity.page.equals("tvs") && !activity.networkBusy
                        && activity.body.findViewWithTag(activity.real().key + ".forget") != null
                        && activity.body.findViewWithTag("tv.update.setup") == null
                        && activity.body.findViewWithTag("tv.update.install") == null));
                checkSyncTimeline(test, activity, setting, uncertain, rejectSync, syncStarted, syncRelease, capture);
                checkThemeRecovery(test, activity, activeTheme, storedTheme, writes);
                checkLgCustomTheme(test, activity, pairing, config.version, lgTheme, lgClock, lgPalette,
                        Catalog.specs(lgControls).get(0).getOptions());
                LanTv pairedLg = activity.real();
                check("lg".equals(pairedLg.phone.profile) && !pairedLg.phone.id.equals(pending.id)
                        && pairing.authenticate(pairedLg.phone.id, pairedLg.phone.secret));
                test.runOnMainSync(() -> activity.tvListUi.forgetTv(pairedLg));
                LiveUiCheck.untilUi(test, () -> !activity.networkBusy && activity.lanTvs.isEmpty());
                check(fixture.store.read().isEmpty());
                pairing.revoke(pairedLg.phone.id);
                check(!pairing.authenticate(pairedLg.phone.id, pairedLg.phone.secret) && !pairedLg.connect());
            } finally {
                remoteRelease.countDown();
                test.runOnMainSync(activity::finish);
                check(activity.io.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS));
            }
            check(!pairing.authenticate(pending.id, pending.secret) && !adapter.connect());
        }
    }

    private static JSONObject legacyPairingCode(String url, String pin, String token) throws org.json.JSONException {
        return new JSONObject().put("type", "miqat-tv-pair").put("version", 2).put("url", url).put("pin", pin).put("token", token);
    }

    private static void checkLegacyPending(Context context, PhoneFixture fixture, Pairing pairing, TlsIdentity identity,
            String url, Catalog catalog, List<String> requests) throws Exception {
        String window = pairing.open(SystemClock.elapsedRealtime()), nonce = pairing.token();
        pairing.request(window, "Interrupted pairing fixture", nonce, SystemClock.elapsedRealtime());
        pairing.approve(nonce, SystemClock.elapsedRealtime());
        Pairing.Grant grant = pairing.poll(window, nonce, SystemClock.elapsedRealtime());
        Phones.Phone pending = new Phones.Phone(url, identity.pin, identity.encodedCertificate(),
                grant.id, grant.secret, "TV", "", true);
        fixture.store.put(pending);
        Phones.Phone saved = fixture.store.read().get(0);
        check(saved.pending && saved.pendingProtocol == CompanionProtocol.NO_VERSION && !saved.json().has("pendingProtocol"));
        String qr = legacyPairingCode(url, identity.pin, window).toString();
        PairRequest rescan = new PairRequest(qr, context, fixture.store);
        LanTv tv = new LanTv(context, fixture.store, saved, catalog);
        byte[] before = Files.readAllBytes(fixture.file.toPath());
        requests.clear();
        check(!tv.connect() && rescan.reconnect() == null);
        expectMismatch(CompanionProtocol.LEGACY_VERSION, () -> rescan.request("Interrupted pairing fixture"));
        check(requests.equals(Arrays.asList("GET /v1/info", "GET /v1/info"))
                && Arrays.equals(before, Files.readAllBytes(fixture.file.toPath()))
                && !pairing.authenticate(grant.id, grant.secret));
        pairing.finish(grant.id, grant.secret, SystemClock.elapsedRealtime());
        requests.clear();
        check(tv.connect() && tv.protocolMismatch() && !tv.phone.pending && tv.phone.profile.equals("android")
                && tv.phone.credential().equals(saved.credential()) && "Fixture TV".equals(tv.phone.name));
        check(requests.equals(Collections.singletonList("GET /v1/info")));
        String oldUrl = url.replace("127.0.0.1", "127.0.0.2");
        check(!oldUrl.equals(url));
        fixture.store.remove(tv.phone);
        Phones.Phone stale = new Phones.Phone(oldUrl, saved.pin, saved.certificate, saved.id, saved.secret, "Living room", "lg", true);
        fixture.store.put(stale);
        before = Files.readAllBytes(fixture.file.toPath());
        requests.clear();
        rejects(rescan::reconnect);
        check(requests.equals(Collections.singletonList("GET /v1/info"))
                && Arrays.equals(before, Files.readAllBytes(fixture.file.toPath())));
        Phones.Phone pendingMove = new Phones.Phone(oldUrl, saved.pin, saved.certificate, saved.id, saved.secret, "Living room", "", true);
        fixture.store.put(pendingMove);
        requests.clear();
        Phones.Phone moved = rescan.reconnect();
        check(moved != null && !moved.pending && moved.url.equals(url) && moved.credential().equals(saved.credential())
                && moved.name.equals("Living room") && moved.profile.equals("android")
                && fixture.store.read().get(0).url.equals(url) && requests.equals(Collections.singletonList("GET /v1/info")));
        fixture.store.update(moved, current -> new Phones.Phone(url, current.pin, current.certificate, current.id,
                current.secret, "Renamed TV", current.profile, false));
        PairRequest.Confirmed sameRepair = PairRequest.recover(pendingMove, rescan.client, fixture.store, url, CompanionProtocol.LEGACY_VERSION);
        check(sameRepair != null && sameRepair.phone().name.equals("Renamed TV"));
        String newUrl = url.replace("127.0.0.1", "127.0.0.3");
        Phones.Phone newest = fixture.store.update(moved, current -> new Phones.Phone(newUrl, current.pin, current.certificate,
                current.id, current.secret, current.name, current.profile, false));
        byte[] newerVault = Files.readAllBytes(fixture.file.toPath());
        requests.clear();
        rejects(() -> PairRequest.recover(pendingMove, rescan.client, fixture.store, url, CompanionProtocol.LEGACY_VERSION));
        check(newest.url.equals(fixture.store.read().get(0).url) && Arrays.equals(newerVault, Files.readAllBytes(fixture.file.toPath()))
                && requests.equals(Collections.singletonList("GET /v1/info")));
        pairing.revoke(grant.id);
        fixture.store.remove(newest);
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
            PhoneUiCheck.check(ui.isPending("appearance.custom-theme"), "The saved theme draft must restore before it is submitted");
            ui.commitPending();
        });
        LiveUiCheck.untilUi(test, () -> !activity.networkBusy && activity.real().needsRefresh);
        PhoneUiCheck.check(writes[0] == before + 1, "The fixture did not receive the palette and Custom selection");
        LiveUiCheck.confirmDialog(test, activity.t("uncertain"), activity.t("done"));
        LiveUiCheck.untilUi(test, activity::hasWindowFocus);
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

    private static final class HeldPairReply {
        final java.util.concurrent.CountDownLatch accepted = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch polled = new java.util.concurrent.CountDownLatch(1);
        final AtomicReference<String> firstPollNonce = new AtomicReference<>();

        void observe(Http.Request request, TlsServer.Response response) throws Exception {
            if (response.status != 200) return;
            if (request.path.equals("/v2/pair")) {
                accepted.countDown();
                if (!release.await(5, java.util.concurrent.TimeUnit.SECONDS))
                    throw new java.io.IOException("Pair response was not released after recreation");
            } else if (request.path.equals("/v2/pair-status")) {
                firstPollNonce.compareAndSet(null, Json.string(Json.read(request.body), "nonce"));
                polled.countDown();
            }
        }
    }

    private static void checkPairingRotation(android.app.Instrumentation test, PhoneFixture fixture, Pairing pairing,
            String qr, List<String> requests, AtomicReference<HeldPairReply> heldReply) throws Exception {
        check(new Phones(test.getTargetContext()).read().isEmpty() && fixture.store.read().isEmpty());
        MainActivity original = LiveUiCheck.launch(test);
        MainActivity current = original;
        HeldPairReply exchange = new HeldPairReply();
        requests.clear();
        heldReply.set(exchange);
        try {
            PhoneUiCheck.on(test, () -> {
                original.phones = fixture.store;
                original.pairingUi.beginPairing(qr);
            });
            PhoneUiCheck.check(exchange.accepted.await(6, java.util.concurrent.TimeUnit.SECONDS),
                    "TV did not accept the original pair request");
            Pairing.Pending pending = pairing.pending(SystemClock.elapsedRealtime());
            check(pending != null && requests.equals(Collections.singletonList("POST /v2/pair"))
                    && pairing.clients().isEmpty());
            android.app.Instrumentation.ActivityMonitor monitor = test.addMonitor(MainActivity.class.getName(), null, false);
            try {
                test.runOnMainSync(original::recreate);
                MainActivity next = (MainActivity) test.waitForMonitorWithTimeout(monitor, 3500);
                PhoneUiCheck.check(next != null && next != original, "Pairing Activity did not recreate");
                current = next;
                PhoneUiCheck.on(test, () -> {
                    next.phones = fixture.store;
                    PhoneUiCheck.check(original.isDestroyed() && next.networkBusy && next.page.equals("pair")
                                    && next.pairingUi.pairState.equals("requesting")
                                    && next.body.findViewWithTag("pair.progress") != null,
                            "Recreated Activity lost the pending pair request");
                });
                check(requests.equals(Collections.singletonList("POST /v2/pair")));
                exchange.release.countDown();
                LiveUiCheck.untilUi(test, () -> next.pairingUi.pairState.equals("waiting") && !next.networkBusy
                        && next.body.findViewWithTag("pair.code") instanceof android.widget.TextView code
                        && pending.code.contentEquals(code.getText()));
                PhoneUiCheck.check(exchange.polled.await(5, java.util.concurrent.TimeUnit.SECONDS)
                                && pending.nonce.equals(exchange.firstPollNonce.get()) && pairing.clients().isEmpty()
                                && fixture.store.read().isEmpty(),
                        "Polling after recreation did not retain the accepted request nonce and wait for approval");
                pairing.approve(pending.nonce, SystemClock.elapsedRealtime());
                LiveUiCheck.untilUi(test, () -> next.page.equals("overview") && !next.networkBusy && next.real() != null);
                List<Phones.Phone> stored = fixture.store.read();
                check(stored.size() == 1 && !stored.get(0).pending
                        && pairing.clients().size() == 1 && pairing.authenticate(stored.get(0).id, stored.get(0).secret));
                synchronized (requests) {
                    check(Collections.frequency(requests, "POST /v2/pair") == 1
                            && Collections.frequency(requests, "POST /v2/pair-complete") == 1
                            && !requests.contains("POST /v1/pair"));
                }
            } finally {
                test.removeMonitor(monitor);
            }
        } finally {
            exchange.release.countDown();
            heldReply.set(null);
            pairing.close();
            MainActivity activity = current;
            PhoneUiCheck.on(test, activity::finish);
            check(activity.io.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS));
            for (Pairing.Client client : pairing.clients()) pairing.revoke(client.id);
            for (Phones.Phone phone : fixture.store.read()) fixture.store.remove(phone);
        }
    }

    private static void checkMismatchUi(android.app.Instrumentation test, PhoneFixture fixture,
            Phones.Phone phone, String legacyQr, int currentVersion, AtomicInteger fixtureVersion, List<String> requests,
            AtomicReference<String> legacyInput, AtomicReference<HeldIdentity> heldIdentity) throws Exception {
        Context context = test.getTargetContext();
        PhoneUiCheck.check(new Phones(context).read().isEmpty(), "Mismatch UI requires an unused emulator phone vault");
        android.content.SharedPreferences prefs = context.getSharedPreferences("companion", 0);
        String cacheKey = "cache-tv-" + phone.pin;
        String savedLanguage = prefs.getString("language", null), savedCache = prefs.getString(cacheKey, null);
        android.content.SharedPreferences installs = context.getSharedPreferences("android-tv-installation", Context.MODE_PRIVATE);
        String otherPin = "d".repeat(64);
        String oldAddress = phone.url.replace("127.0.0.1", "127.0.0.2");
        check(!oldAddress.equals(phone.url));
        Phones.Phone other = new Phones.Phone(oldAddress, otherPin, phone.certificate,
                "I".repeat(43), "S".repeat(43), "Other fixture TV", "android", false);
        String serialKey = "paired-serial-" + otherPin, hostKey = "paired-host-" + otherPin, portKey = "paired-port-" + otherPin;
        String predecessorKey = "repair-pairing-" + phone.pin;
        check(!phone.pin.equals(otherPin) && !installs.contains(serialKey) && !installs.contains(hostKey)
                && !installs.contains(portKey) && !installs.contains(predecessorKey));
        check(installs.edit().putString(serialKey, "OTHER_TV").putString(hostKey, java.net.URI.create(phone.url).getHost())
                .putInt(portKey, 5050).commit());
        try {
            fixture.store.put(other);
            for (String language : new String[]{"en", "ar"}) {
                check(prefs.edit().putString("language", language).commit());
                MainActivity activity = LiveUiCheck.launch(test);
                try {
                    Phones.Phone stale = fixture.store.update(phone, saved -> new Phones.Phone(oldAddress, saved.pin, saved.certificate,
                            saved.id, saved.secret, saved.name, saved.profile, saved.pending));
                    fixtureVersion.set(CompanionProtocol.LEGACY_VERSION);
                    int beforeRepair = requests.size();
                    PhoneUiCheck.on(test, () -> {
                        activity.phones = fixture.store;
                        activity.lanTvs.clear();
                        try {
                            activity.addPhone(stale);
                            activity.addPhone(other);
                        } catch (Exception failure) {
                            throw new IllegalStateException("Could not attach fixture TV", failure);
                        }
                        activity.selected = 3;
                        activity.pairingUi.openRepair(otherPin);
                        PhoneUiCheck.check(otherPin.equals(activity.pairingUi.repairPin), "Repair starts on the other saved TV");
                        activity.pairingUi.beginPairing(legacyQr);
                    });
                    LiveUiCheck.untilUi(test, () -> !activity.networkBusy && !activity.remoteUi.remoteLoading
                            && activity.page.equals("overview") && activity.remoteUi.commandOffered("device.home"));
                    Phones.Phone repaired = fixture.store.read().get(0);
                    PhoneUiCheck.check(!installs.contains(predecessorKey) && installs.getInt(portKey, 0) == 5050,
                            "Scanning an already paired TV cannot nominate the other saved TV as its predecessor");
                    PhoneUiCheck.check(repaired.url.equals(phone.url) && repaired.pin.equals(stale.pin)
                                    && repaired.certificate.equals(stale.certificate) && repaired.credential().equals(stale.credential())
                                    && repaired.name.equals(stale.name) && repaired.profile.equals(stale.profile) && !repaired.pending,
                            "Scanning the relocated v1 TV restores its address and preserves the saved pairing");
                    PairRequest.Confirmed installerTarget = LanTv.verifySetupTarget(context, fixture.store, phone.pin,
                            java.net.URI.create(phone.url).getHost(), "android");
                    PhoneUiCheck.check(installerTarget.version() == CompanionProtocol.LEGACY_VERSION
                                    && installerTarget.phone().pin.equals(repaired.pin)
                                    && installerTarget.phone().credential().equals(repaired.credential()),
                            "The installer must receive the protocol authenticated by the selected Android TV grant");
                    synchronized (requests) {
                        PhoneUiCheck.check(requests.size() > beforeRepair && requests.subList(beforeRepair, requests.size()).stream()
                                        .allMatch(path -> path.equals("GET /v1/info") || path.equals("GET /v1/remote")),
                                "Repairing the saved TV reads its identity without requesting a new grant");
                    }
                    LiveUiCheck.click(test, activity, "tv-nav.settings");
                    LiveUiCheck.untilUi(test, () -> !activity.networkBusy && activity.page.equals("settings")
                            && hasText(activity.body, activity.t("pairProtocolUpdate")));
                    LiveUiCheck.key(test, android.view.KeyEvent.KEYCODE_BACK);
                    LiveUiCheck.untilUi(test, () -> activity.page.equals("overview") && !activity.remoteUi.remoteLoading
                            && activity.remoteUi.commandOffered("device.home"));
                    PhoneUiCheck.on(test, () -> PhoneUiCheck.check(activity.body.findViewWithTag("device.home").isEnabled(),
                            "Back from Settings restores the paired older TV's working Home control"));
                    for (int peerVersion : new int[]{CompanionProtocol.LEGACY_VERSION, currentVersion + 1}) {
                        fixtureVersion.set(currentVersion);
                        PhoneUiCheck.on(test, () -> {
                            activity.page = "settings";
                            activity.section = "display";
                            activity.settingsUi.readSettings();
                        });
                        LiveUiCheck.untilUi(test, () -> !activity.networkBusy && activity.settingsUi.editable());
                        PhoneUiCheck.on(test, () -> {
                            android.view.View size = activity.body.findViewWithTag("display.size.plus");
                            PhoneUiCheck.check(size != null && size.isEnabled(), "Current TV settings start editable");
                        });
                        Map<String, ?> beforePrefs = prefs.getAll();
                        byte[] beforeCredentials = Files.readAllBytes(fixture.file.toPath());
                        int firstRequest = requests.size();
                        boolean arabic = language.equals("ar");
                        String update = peerVersion < currentVersion
                                ? (arabic ? "حدّث ميقات على تلفازك" : "Update Miqat on your TV")
                                : (arabic ? "حدّث ميقات على هاتفك" : "Update Miqat on your phone");
                        fixtureVersion.set(peerVersion);
                        PhoneUiCheck.on(test, activity.settingsUi::readSettings);
                        LiveUiCheck.untilUi(test, () -> !activity.networkBusy && hasText(activity.body, update));
                        PhoneUiCheck.on(test, () -> {
                            android.view.View size = activity.body.findViewWithTag("display.size.plus");
                            PhoneUiCheck.check(activity.body.getLayoutDirection() == (arabic
                                    ? android.view.View.LAYOUT_DIRECTION_RTL : android.view.View.LAYOUT_DIRECTION_LTR),
                                    "Mismatch settings keep the chosen layout direction");
                            PhoneUiCheck.check(!activity.settingsUi.editable() && size != null && !size.isEnabled(),
                                    "Mismatch keeps cached settings read-only");
                            activity.tab("overview");
                        });
                        boolean compatibleRemote = peerVersion == CompanionProtocol.LEGACY_VERSION;
                        LiveUiCheck.untilUi(test, () -> !activity.remoteUi.remoteLoading
                                && (compatibleRemote ? activity.remoteUi.commandOffered("device.home") : hasText(activity.body, update)));
                        PhoneUiCheck.on(test, () -> {
                            PhoneUiCheck.check(activity.body.findViewWithTag("tv.updates") != null,
                                    "The paired TV retains its update action");
                            if (compatibleRemote) {
                                android.view.View home = activity.body.findViewWithTag("device.home");
                                PhoneUiCheck.check(home != null && home.isEnabled() && !activity.remoteUi.commandOffered("radio.play"),
                                        "The old TV enables its advertised Home action");
                            } else {
                                for (String tag : new String[]{"device.home", "device.inputs", "radio.stop", "tests.cancel"})
                                    PhoneUiCheck.check(activity.body.findViewWithTag(tag) == null,
                                            "Unknown protocol hides remote control " + tag);
                            }
                        });
                        synchronized (requests) {
                            PhoneUiCheck.check(firstRequest < requests.size()
                                            && requests.subList(firstRequest, requests.size()).stream()
                                                    .allMatch(request -> request.startsWith("GET /v1/")),
                                    "Mismatch uses read-only discovery");
                        }
                        PhoneUiCheck.check(beforePrefs.equals(prefs.getAll())
                                        && Arrays.equals(beforeCredentials, Files.readAllBytes(fixture.file.toPath())),
                                "Mismatch keeps phone preferences and encrypted credentials unchanged");
                        if (compatibleRemote) checkWithdrawnInput(test, activity, requests, legacyInput);
                        String host = java.net.URI.create(phone.url).getHost();
                        String lastHost = activity.getSharedPreferences("SetupActivity", Context.MODE_PRIVATE).getString("last_tv", "");
                        PhoneUiCheck.check(!tv.miqat.installer.PairedAndroidUpdate.remembered(activity, host, phone.pin, lastHost),
                                "Update navigation requires the fixture TV to have no saved installation connection");
                        AtomicReference<android.content.Intent> installer = new AtomicReference<>();
                        AtomicInteger setupResult = new AtomicInteger(android.app.Activity.RESULT_CANCELED);
                        android.app.Instrumentation.ActivityMonitor monitor = new android.app.Instrumentation.ActivityMonitor() {
                            @Override public android.app.Instrumentation.ActivityResult onStartActivity(android.content.Intent intent) {
                                if (intent.getComponent() == null || !SetupActivity.class.getName().equals(intent.getComponent().getClassName())) return null;
                                installer.set(intent);
                                int result = setupResult.get();
                                android.content.Intent data = result == SetupActivity.RESULT_UPDATE_CONNECTION
                                        ? new android.content.Intent()
                                                .putExtra(SetupActivity.EXTRA_SETUP_HOST, intent.getStringExtra(SetupActivity.EXTRA_SETUP_HOST))
                                                .putExtra(SetupActivity.EXTRA_PAIRED_PIN, intent.getStringExtra(SetupActivity.EXTRA_PAIRED_PIN))
                                                .putExtra("release-channel", intent.getStringExtra("release-channel"))
                                        : null;
                                if (data != null && intent.getBooleanExtra("choose-local", false))
                                    data.putExtra(SetupActivity.EXTRA_LOCAL_SOURCE, "00000000-0000-0000-0000-000000000001.apk");
                                return new android.app.Instrumentation.ActivityResult(result, data);
                            }
                        };
                        test.addMonitor(monitor);
                        try {
                            if (compatibleRemote) {
                                LiveUiCheck.click(test, activity, "tv.cleanup");
                                LiveUiCheck.untilUi(test, () -> installer.get() != null && activity.page.equals("overview")
                                        && activity.body.findViewWithTag("tv.cleanup").isEnabled());
                                installer.set(null);
                                setupResult.set(SetupActivity.RESULT_REPAIR_PAIRING);
                                LiveUiCheck.click(test, activity, "tv.cleanup");
                                LiveUiCheck.untilUi(test, () -> activity.page.equals("pair")
                                        && activity.getWindow().getDecorView().findViewWithTag("pair.scan") != null);
                                android.content.Intent manage = installer.getAndSet(null);
                                PhoneUiCheck.check(manage != null && host.equals(manage.getStringExtra("manage-tv-apps"))
                                                && phone.pin.equals(manage.getStringExtra(SetupActivity.EXTRA_PAIRED_PIN)),
                                        "Manage TV Apps must return to pairing for the selected TV");
                                setupResult.set(android.app.Activity.RESULT_CANCELED);
                                PhoneUiCheck.on(test, () -> activity.navigate("overview"));
                            }
                            PhoneUiCheck.on(test, () -> activity.body.findViewWithTag("tv.updates").performClick());
                            if (compatibleRemote) {
                                LiveUiCheck.untilUi(test, () -> !activity.networkBusy && activity.body.findViewWithTag("tv.update.setup") != null);
                                LiveUiCheck.click(test, activity, "updates.channel.production");
                                checkGuideBack(test, activity, "tv-setup", true);
                                openVerifiedSetup(test, activity, "tv-setup");
                                PhoneUiCheck.on(test, () -> PhoneUiCheck.check(
                                        activity.body.findViewWithTag("setup.channel.staging").isSelected(),
                                        "Paired setup must open with the channel selected on Check for Updates"));
                                fixture.store.update(phone, saved -> stale);
                                try {
                                    PhoneUiCheck.on(test, () -> activity.getWindow().getDecorView().findViewWithTag("setup.continue").performClick());
                                    LiveUiCheck.untilUi(test, () -> !activity.networkBusy && activity.page.equals("pair"));
                                    PhoneUiCheck.check(installer.get() == null, "An address change after verification requires a rescan");
                                } finally {
                                    fixture.store.update(stale, saved -> phone);
                                }
                                PhoneUiCheck.on(test, activity.tvUpdates::open);
                                checkSetupIdentityBeforeNavigation(test, activity, heldIdentity, "tv.update.setup", () ->
                                        PhoneUiCheck.check(activity.page.equals("updates")
                                                        && activity.body.findViewWithTag("setup.instruction.1") == null,
                                                "The TV must be verified before the phone shows its Settings directions"));
                                LiveUiCheck.untilUi(test, () -> activity.page.equals("tv-setup")
                                        && activity.body.findViewWithTag("setup.instruction.1") != null);
                                PhoneUiCheck.on(test, () -> {
                                    checkGuide(activity, "tv_android_paired_steps");
                                    activity.body.findViewWithTag("setup.advanced").performClick();
                                    checkGuide(activity, "tv_android_paired_steps");
                                    PhoneUiCheck.check(activity.body.findViewWithTag("setup.local").isEnabled()
                                                    && activity.getWindow().getDecorView().findViewWithTag("setup.continue") == null,
                                            "Paired local setup continues through the file picker");
                                    activity.body.findViewWithTag("setup.advanced").performClick();
                                });
                                for (String action : new String[]{"setup.continue", "setup.local"}) {
                                    boolean local = action.equals("setup.local");
                                    if (local) LiveUiCheck.click(test, activity, "setup.advanced");
                                    checkSetupIdentityBeforeNavigation(test, activity, heldIdentity, action, () ->
                                            PhoneUiCheck.check(installer.get() == null && activity.page.equals("tv-setup")
                                                            && !activity.body.findViewWithTag("setup.advanced").isEnabled(),
                                                    "The guide waits for the selected TV before opening " + action));
                                    LiveUiCheck.untilUi(test, () -> installer.get() != null && activity.page.equals("tv-setup")
                                            && activity.body.findViewWithTag("setup.advanced").isEnabled());
                                    android.content.Intent canceled = installer.getAndSet(null);
                                    PhoneUiCheck.check(host.equals(canceled.getStringExtra(SetupActivity.EXTRA_SETUP_HOST))
                                                    && phone.pin.equals(canceled.getStringExtra(SetupActivity.EXTRA_PAIRED_PIN))
                                                    && "staging".equals(canceled.getStringExtra("release-channel"))
                                                    && local == canceled.getBooleanExtra("choose-local", false),
                                            "The canceled installer receives the selected TV, channel and package source");
                                    PhoneUiCheck.on(test, () -> PhoneUiCheck.check(
                                            activity.getWindow().getDecorView().findViewWithTag(action).isEnabled(),
                                            "Cancel returns to the same enabled package action"));
                                }
                                LiveUiCheck.click(test, activity, "setup.advanced");
                                int beforeConnection = requests.size();
                                setupResult.set(SetupActivity.RESULT_UPDATE_CONNECTION);
                                LiveUiCheck.click(test, activity, "setup.continue");
                                LiveUiCheck.untilUi(test, () -> activity.page.equals("updates") && !activity.networkBusy
                                        && activity.body.findViewWithTag("tv.update.setup") != null);
                                PhoneUiCheck.on(test, () -> PhoneUiCheck.check(
                                        phone.pin.equals(activity.real().phone.pin)
                                                && activity.body.findViewWithTag("updates.channel.staging").isSelected()
                                                && activity.body.findViewWithTag("tv.update.check").isEnabled()
                                                && activity.body.findViewWithTag("tv.update.install") == null,
                                        "A verified public connection returns to the selected TV and channel without starting installation"));
                                synchronized (requests) {
                                    PhoneUiCheck.check(requests.subList(beforeConnection, requests.size()).equals(
                                                    Arrays.asList("GET /v1/info", "GET /v1/info")),
                                            "Returning from a verified connection rechecks the TV without pairing or sending changes");
                                }
                                openVerifiedSetup(test, activity, "tv-setup");
                                LiveUiCheck.click(test, activity, "setup.advanced");
                                LiveUiCheck.click(test, activity, "setup.local");
                                LiveUiCheck.untilUi(test, () -> !activity.networkBusy && activity.page.equals("updates")
                                        && hasText(activity.body, activity.t("tv_local"))
                                        && activity.body.findViewWithTag("tv.update.setup") != null);
                                checkGuideBack(test, activity, "tv-setup", false);
                                LiveUiCheck.click(test, activity, "navigation.back");
                                LiveUiCheck.click(test, activity, "tv.updates");
                                LiveUiCheck.untilUi(test, () -> !activity.networkBusy && activity.page.equals("updates")
                                        && activity.body.findViewWithTag("tv.update.setup") != null);
                                PhoneUiCheck.on(test, () -> PhoneUiCheck.check(
                                        activity.body.findViewWithTag("updates.channel.staging").isSelected()
                                                && activity.body.findViewWithTag("tv.update.install") == null,
                                        "The next public update check keeps the channel from the local APK handoff"));
                            } else {
                                LiveUiCheck.untilUi(test, () -> !activity.networkBusy && activity.body.findViewWithTag("tv.update.repair") != null);
                                PhoneUiCheck.on(test, () -> {
                                    PhoneUiCheck.check(activity.body.findViewWithTag("tv.update.setup") == null
                                                    && activity.body.findViewWithTag("tv.update.install") == null,
                                            "Unconfirmed identity keeps paired setup and installation unavailable");
                                    activity.body.findViewWithTag("tv.update.repair").performClick();
                                    PhoneUiCheck.check(activity.page.equals("pair") && activity.getWindow().getDecorView().findViewWithTag("pair.scan") != null
                                                    && phone.pin.equals(activity.pairingUi.repairPin) && installer.get() == null,
                                            "Repair opens the normal QR scanner for the selected Android TV");
                                });
                            }
                        } finally {
                            test.removeMonitor(monitor);
                        }
                    }
                } finally {
                    fixtureVersion.set(currentVersion);
                    test.runOnMainSync(activity::finish);
                    check(activity.io.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS));
                }
            }
        } finally {
            fixture.store.remove(other);
            check(installs.edit().remove(serialKey).remove(hostKey).remove(portKey).remove(predecessorKey).commit());
            check(prefs.edit().putString("language", savedLanguage).putString(cacheKey, savedCache).commit());
        }
        android.os.Bundle result = new android.os.Bundle();
        result.putString("stream", "PASS: English and Arabic paired TV updates, compatible remote actions and read-only incompatible settings\n");
        test.sendStatus(0, result);
    }

    private static void checkWithdrawnInput(android.app.Instrumentation test, MainActivity activity,
            List<String> requests, AtomicReference<String> input) throws Exception {
        input.set("HDMI_1");
        PhoneUiCheck.on(test, activity.remoteUi::readRemote);
        LiveUiCheck.untilUi(test, () -> !activity.remoteUi.remoteLoading && activity.remoteUi.commandOffered("device.inputs"));
        int before = requests.size();
        PhoneUiCheck.on(test, () -> activity.remoteUi.sendCommand("device.inputs", "HDMI_1"));
        LiveUiCheck.untilUi(test, () -> !activity.networkBusy && !activity.remoteUi.commandOffered("device.inputs"));
        synchronized (requests) {
            PhoneUiCheck.check(requests.subList(before, requests.size()).equals(Arrays.asList(
                            "GET /v1/info", "GET /v1/remote", "POST /v1/command", "GET /v1/info", "GET /v1/remote")),
                    "The unavailable HDMI command refreshes the advertised inputs once without resending");
        }
    }

    private record HeldIdentity(CountDownLatch started, CountDownLatch release) {
        void hold() throws InterruptedException, java.io.IOException {
            started.countDown();
            if (!release.await(10, TimeUnit.SECONDS)) throw new java.io.IOException("TV identity fixture timed out");
        }
    }

    private static void checkSetupIdentityBeforeNavigation(android.app.Instrumentation test, MainActivity activity,
            AtomicReference<HeldIdentity> heldIdentity, String tag, Runnable whileWaiting) throws Exception {
        LiveUiCheck.untilUi(test, () -> !activity.networkBusy && activity.getWindow().getDecorView().findViewWithTag(tag) != null);
        HeldIdentity waiting = new HeldIdentity(new CountDownLatch(1), new CountDownLatch(1));
        check(heldIdentity.compareAndSet(null, waiting));
        try {
            PhoneUiCheck.on(test, () -> check(activity.getWindow().getDecorView().findViewWithTag(tag).performClick()));
            PhoneUiCheck.check(waiting.started().await(5, TimeUnit.SECONDS), "Expected a selected-TV identity check for " + tag);
            PhoneUiCheck.on(test, whileWaiting);
        } finally {
            waiting.release().countDown();
            heldIdentity.compareAndSet(waiting, null);
        }
    }

    private static void openVerifiedSetup(android.app.Instrumentation test, MainActivity activity, String page) throws Exception {
        LiveUiCheck.untilUi(test, () -> !activity.networkBusy && activity.body.findViewWithTag("tv.update.setup") != null);
        PhoneUiCheck.on(test, () -> activity.body.findViewWithTag("tv.update.setup").performClick());
        LiveUiCheck.untilUi(test, () -> !activity.networkBusy && activity.page.equals(page)
                && activity.body.findViewWithTag("setup.instruction.1") != null);
    }

    private static void checkGuideBack(android.app.Instrumentation test, MainActivity activity, String page, boolean changeChannel) throws Exception {
        android.os.Bundle source = new android.os.Bundle();
        PhoneUiCheck.on(test, () -> activity.tvUpdates.save(source));
        String channel = source.getString("update-channel");
        String local = source.getString("update-local-source");
        String pin = activity.real().phone.pin;
        openVerifiedSetup(test, activity, page);
        PhoneUiCheck.on(test, () -> PhoneUiCheck.check(local == null
                        ? activity.body.findViewWithTag("setup.channel." + channel).isSelected()
                        : activity.body.findViewWithTag("setup.local") != null,
                "The verified setup guide must use the selected update source"));
        if (changeChannel) {
            PhoneUiCheck.check(local == null && "production".equals(channel), "The public guide starts on Production");
            LiveUiCheck.click(test, activity, "setup.channel.staging");
        }
        String expectedChannel = changeChannel ? "staging" : channel;
        java.util.function.Supplier<String> diagnostic = () -> guideBackState(test, activity);
        PhoneRuntimeCheck.await(test, () -> activity.isForegroundPhoneActivity() && activity.hasWindowFocus(),
                5000, diagnostic);
        int networkGeneration = activity.networkGeneration;
        if (activity.ar) LiveUiCheck.key(test, android.view.KeyEvent.KEYCODE_BACK);
        else LiveUiCheck.click(test, activity, "navigation.back");
        PhoneRuntimeCheck.await(test, () -> activity.page.equals("updates") && !activity.networkBusy, 5000, diagnostic);
        PhoneUiCheck.on(test, () -> {
            PhoneUiCheck.check(activity.networkGeneration == networkGeneration, "Back started another network request");
            android.os.Bundle returned = new android.os.Bundle();
            activity.tvUpdates.save(returned);
            PhoneUiCheck.check(activity.real() != null && pin.equals(activity.real().phone.pin)
                            && activity.body.findViewWithTag("tv.update.check").isEnabled()
                            && expectedChannel.equals(returned.getString("update-channel"))
                            && java.util.Objects.equals(local, returned.getString("update-local-source"))
                            && java.util.Objects.equals(source.getString("update-local-target"), returned.getString("update-local-target"))
                            && (local == null ? activity.body.findViewWithTag("updates.channel." + expectedChannel).isSelected()
                                    : hasText(activity.body, activity.t("tv_local"))),
                    "Back must keep the selected TV, package source and release channel in Updates");
            if (changeChannel) PhoneUiCheck.check(activity.body.findViewWithTag("tv.update.setup") == null
                            && activity.body.findViewWithTag("tv.update.install") == null
                            && !hasText(activity.body, activity.t(page.equals("lg-setup") ? "tv_update_lg_setup" : "tv_update_android_setup")),
                    "Results from Production must be cleared before checking Staging");
        });
        if (changeChannel) {
            LiveUiCheck.click(test, activity, "tv.update.check");
            LiveUiCheck.untilUi(test, () -> !activity.networkBusy && activity.body.findViewWithTag("tv.update.setup") != null);
        }
    }

    private static String guideBackState(android.app.Instrumentation test, MainActivity activity) {
        String[] state = new String[1];
        test.runOnMainSync(() -> {
            android.view.View focus = activity.getCurrentFocus();
            state[0] = "Setup Back: page=" + activity.page + ", foreground=" + activity.isForegroundPhoneActivity()
                    + ", windowFocus=" + activity.hasWindowFocus() + ", focusedTag=" + (focus == null ? null : focus.getTag())
                    + ", networkBusy=" + activity.networkBusy;
        });
        return state[0] + ", activePackage=" + PhoneRuntimeCheck.activePackage(test);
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
            LiveUiCheck.untilUi(test, () -> hasText(activity.body, activity.t("tv_sync_writing")));
            PhoneUiCheck.on(test, () -> {
                android.widget.TextView percent = activity.body.findViewWithTag("tv.sync.percent");
                check(!percent.getText().toString().equals(activity.phoneUi.digits("100%")));
                android.view.View title = activity.body.findViewWithTag("tv.sync.progress-title");
                PhoneUiCheck.check(title.getWidth() >= activity.views.dp(80),
                        "Overall progress left no room for its heading");
                check(hasText(activity.body, activity.t("tv_sync_unavailable")));
            });
            PhoneUiCheck.capture(test, activity, "sync-active", capture);
            release.countDown();
            LiveUiCheck.untilUi(test, () -> !activity.networkBusy);
            PhoneUiCheck.on(test, () -> check(hasText(activity.body, activity.t("tv_sync_tv_busy"))));
            PhoneUiCheck.capture(test, activity, "sync-failure", capture);
            check(setting[0].equals("100"));
            rejectSync.set(false);
            LiveUiCheck.click(test, activity, "tv.sync.now");
            LiveUiCheck.untilUi(test, () -> !activity.networkBusy);
            PhoneUiCheck.on(test, () -> {
                android.widget.TextView percent = activity.body.findViewWithTag("tv.sync.percent");
                check(percent.getText().toString().equals(activity.phoneUi.digits("100%")));
                check(hasText(activity.body, activity.t("tv_sync_partial_item")));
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

    private static void checkGuide(MainActivity activity, String key) {
        String[] steps = activity.t(key).split("\n");
        for (int i = 0; i < steps.length; i++) {
            android.view.View row = activity.body.findViewWithTag("setup.instruction." + (i + 1));
            String instruction = steps[i].substring(steps[i].indexOf(' ') + 1);
            PhoneUiCheck.check(row != null && hasText(row, instruction), "Missing visible setup instruction for " + key);
        }
        PhoneUiCheck.check(activity.body.findViewWithTag("setup.instruction." + (steps.length + 1)) == null,
                "Unexpected additional instructions for " + key);
    }

    private static boolean hasText(android.view.View view, String note) {
        if (view instanceof android.widget.TextView text && note.contentEquals(text.getText())) return true;
        if (view instanceof android.view.ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++)
                if (hasText(group.getChildAt(i), note)) return true;
        return false;
    }

    private static void checkLgCustomTheme(android.app.Instrumentation test, MainActivity activity, Pairing pairing, int version,
            AtomicReference<String> lgTheme, AtomicReference<Object> lgClock, AtomicReference<JSONObject> lgPalette,
            List<String> choices) throws Exception {
        int custom = choices.indexOf("custom");
        check(custom >= 0 && choices.size() > 1);
        String original = choices.get(custom == 0 ? 1 : custom - 1);
        Phones.Phone previous = activity.real().phone;
        check("android".equals(previous.profile) && pairing.authenticate(previous.id, previous.secret));
        PhoneUiCheck.on(test, () -> activity.tvListUi.forgetTv(activity.real()));
        LiveUiCheck.untilUi(test, () -> !activity.networkBusy && activity.lanTvs.isEmpty());
        pairing.revoke(previous.id);
        check(!pairing.authenticate(previous.id, previous.secret));
        lgTheme.set(original);
        String qr = PairingQr.encode(previous.url, previous.pin, pairing.open(SystemClock.elapsedRealtime()), version);
        PairRequest request = new PairRequest(qr, activity, activity.phones);
        request.request("LG fixture phone");
        pairing.approve(request.nonce, SystemClock.elapsedRealtime());
        Phones.Phone paired = request.poll();
        Phones.Phone saved = activity.phones.read().get(0);
        check(paired != null && saved.id.equals(paired.id) && !saved.id.equals(previous.id)
                && saved.profile.equals("lg") && !saved.pending);
        PhoneUiCheck.on(test, () -> activity.pairingUi.paired(saved));
        LiveUiCheck.untilUi(test, () -> !activity.networkBusy && !activity.remoteUi.remoteLoading);
        android.content.SharedPreferences preferences = activity.prefs();
        String lastHost = preferences.getString("lg-host", null);
        try {
            check(preferences.edit().putString("lg-host", "192.0.2.2").commit());
            PhoneUiCheck.on(test, activity.tvUpdates::open);
            LiveUiCheck.untilUi(test, () -> !activity.networkBusy && activity.body.findViewWithTag("tv.update.setup") != null);
            LiveUiCheck.click(test, activity, "updates.channel.production");
            checkGuideBack(test, activity, "lg-setup", true);
            checkLgGuideBackInOtherLanguage(test, activity, saved);
            openVerifiedSetup(test, activity, "lg-setup");
            checkLgUpdateDuringDownload(activity.getCacheDir());
            for (String tag : List.of("v1.2.0", "v1.2.0-staging.1")) {
                for (String installed : List.of("1.2", "1.2.1", "")) {
                    LgSetup.Download noUpdate = LgSetup.stagePublicPackage(() -> installed, tag, true, activity.getCacheDir(), directory -> {
                        throw new AssertionError("An ineligible LG package must not start a transfer");
                    });
                    check(noUpdate.selected() == null && noUpdate.status().equals("aboutNoUpdate"));
                }
            }
            PhoneUiCheck.on(test, () -> {
                checkGuide(activity, "tv_lg_paired_steps");
                PhoneUiCheck.check(!activity.lgSetup.offersInstall("1.2", "1.2.0")
                                && !activity.lgSetup.offersInstall("1.2.10", "1.2.9")
                                && !activity.lgSetup.offersInstall("", "1.3")
                                && activity.lgSetup.offersInstall("1.2", "1.3"),
                        "Paired LG setup offers installation only for a newer version");
                android.widget.EditText phrase = activity.body.findViewWithTag("lg.passphrase");
                android.view.View connect = activity.getWindow().getDecorView().findViewWithTag("lg.connect");
                PhoneUiCheck.check(phrase != null && phrase.isEnabled() && connect != null && connect.isEnabled(),
                        "Paired LG setup accepts the Developer Mode passphrase before Connect");
                android.widget.EditText address = activity.body.findViewWithTag("lg.host");
                PhoneUiCheck.check(address != null && !address.isEnabled()
                                && java.net.URI.create(saved.url).getHost().contentEquals(address.getText()),
                        "LG setup uses the selected TV even when another address was previously saved");
                phrase.setText("fixture-only");
                activity.body.findViewWithTag("setup.advanced").performClick();
                android.widget.EditText localPhrase = activity.body.findViewWithTag("lg.passphrase");
                checkGuide(activity, "tv_lg_paired_steps");
                PhoneUiCheck.check("fixture-only".contentEquals(localPhrase.getText())
                                && activity.body.findViewWithTag("setup.local").isEnabled()
                                && !activity.getWindow().getDecorView().findViewWithTag("lg.connect").isEnabled(),
                        "Paired LG local setup keeps the entered phrase while the user chooses a package");
                activity.body.findViewWithTag("setup.advanced").performClick();
            });
        } finally {
            check(preferences.edit().putString("lg-host", lastHost).commit());
        }
        PhoneUiCheck.on(test, () -> {
            activity.page = "settings";
            activity.section = "appearance";
            activity.settingsUi.readSettings();
        });
        LiveUiCheck.untilUi(test, () -> activity.settingsUi.editable() && activity.real().phone.profile.equals("lg")
                && original.equals(activity.settingsUi.snapshot.getValues().get("appearance.theme"))
                && lgPreviewClock(activity, "12", true));
        JSONObject base = activity.catalog.data.getJSONObject("colors");
        JSONArray roles = activity.catalog.data.getJSONArray("themeKeys");
        JSONObject palette = new JSONObject();
        for (int i = 0; i < roles.length(); i++) {
            String role = roles.getString(i);
            palette.put(role, base.getString(role));
        }
        String savedGround = "#112237";
        palette.put("lapis-900", savedGround);
        int customGround = android.graphics.Color.parseColor(savedGround);
        int baseGround = android.graphics.Color.parseColor(base.getString("lapis-900"));
        check(customGround != baseGround);
        lgPalette.set(palette);
        lgClock.set("24");
        LiveUiCheck.click(test, activity, "appearance.theme." + (custom == 0 ? "previous" : "next"));
        LiveUiCheck.untilUi(test, () -> activity.settingsUi.editable()
                && "custom".equals(activity.settingsUi.snapshot.getValues().get("appearance.theme"))
                && lgPreviewClock(activity, "24", false) && lgPreviewGround(activity, customGround));
        PhoneUiCheck.on(test, () -> check(activity.settingsUi.editor == null && !activity.settingsUi.hasPending()
                && !activity.settingsUi.snapshot.getValues().containsKey("appearance.custom-theme")
                && !activity.settingsUi.snapshot.getValues().containsKey("customPalette")));
        check("custom".equals(lgTheme.get()));
        PhoneUiCheck.on(test, () -> activity.settingsUi.readSettings());
        LiveUiCheck.untilUi(test, () -> activity.settingsUi.editable() && lgPreviewGround(activity, customGround));

        LanTv restored = new LanTv(activity, activity.phones, activity.real().phone, activity.catalog);
        String cached = activity.real().cache();
        JSONObject legacy = Json.read(cached).put("protocolVersion", CompanionProtocol.LEGACY_VERSION);
        restored.restore(legacy.toString());
        check(restored.snapshotProtocol() == CompanionProtocol.LEGACY_VERSION && restored.needsRefresh
                && "24".equals(restored.systemClock) && savedGround.equals(restored.customPalette.getString("lapis-900")));
        restored.restore(cached);
        check("24".equals(restored.systemClock) && "system".equals(restored.cached().getValues().get("display.clock")));
        check(restored.customPalette != null && savedGround.equals(restored.customPalette.getString("lapis-900")));
        JSONObject older = Json.read(cached);
        older.remove("protocolVersion");
        restored.restore(older.toString());
        check(restored.snapshotProtocol() == 0 && restored.systemClock == null && restored.customPalette == null);
        for (Object unavailable : new Object[] {12, null}) {
            lgClock.set(unavailable);
            lgPalette.set(unavailable == null ? null : new JSONObject(palette.toString()).put("lapis-900", "#FFFFFF"));
            PhoneUiCheck.on(test, () -> activity.settingsUi.readSettings());
            LiveUiCheck.untilUi(test, () -> activity.settingsUi.editable() && lgPreviewClock(activity, null, false)
                    && activity.real().customPalette == null && lgPreviewGround(activity, baseGround));
        }
    }

    private static void checkLgGuideBackInOtherLanguage(android.app.Instrumentation test, MainActivity caller,
            Phones.Phone paired) throws Exception {
        android.content.SharedPreferences prefs = caller.prefs();
        String previous = prefs.getString("language", null);
        try {
            check(prefs.edit().putString("language", caller.ar ? "en" : "ar").commit());
            MainActivity other = LiveUiCheck.launch(test);
            try {
                PhoneUiCheck.on(test, () -> {
                    check(other.ar != caller.ar);
                    other.phones = caller.phones;
                    other.pairingUi.paired(paired);
                });
                LiveUiCheck.untilUi(test, () -> !other.networkBusy && !other.remoteUi.remoteLoading);
                PhoneUiCheck.on(test, other.tvUpdates::open);
                LiveUiCheck.untilUi(test, () -> !other.networkBusy && other.body.findViewWithTag("tv.update.setup") != null);
                LiveUiCheck.click(test, other, "updates.channel.staging");
                checkGuideBack(test, other, "lg-setup", false);
            } finally {
                PhoneUiCheck.on(test, other::finish);
                LiveUiCheck.untilUi(test, caller::hasWindowFocus);
            }
        } finally {
            check(prefs.edit().putString("language", previous).commit());
        }
    }

    private static boolean lgPreviewGround(MainActivity activity, int expected) {
        HomePreview preview = activity.body.findViewWithTag("appearance-preview");
        if (preview == null || preview.getWidth() <= 0 || preview.getHeight() <= 0) return false;
        android.graphics.Bitmap pixel = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888);
        try {
            android.graphics.Canvas canvas = new android.graphics.Canvas(pixel);
            canvas.translate(-preview.getWidth() / 20f, -preview.getHeight() / 12f);
            preview.draw(canvas);
            return pixel.getPixel(0, 0) == expected;
        } finally {
            pixel.recycle();
        }
    }

    private static boolean lgPreviewClock(MainActivity activity, String format, boolean twelveHour) {
        HomePreview preview = activity.body.findViewWithTag("appearance-preview");
        return preview != null && preview.isShown() && preview.twelveHourClock == twelveHour
                && java.util.Objects.equals(activity.real().systemClock, format)
                && "system".equals(activity.settingsUi.snapshot.getValues().get("display.clock"));
    }

    static void checkStyledQr(Context context, String actualQr) throws Exception {
        List<String> samples = new ArrayList<>();
        samples.add(actualQr);
        int protocolVersion = PairingQr.decode(actualQr).protocolVersion;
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
                                    .encodeToString(token),
                            protocolVersion));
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
