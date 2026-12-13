package tv.miqat.companion;

import android.content.Context;

import android.util.Log;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import tv.miqat.companion.core.*;
import tv.miqat.companion.lan.*;
import tv.miqat.core.CompanionProtocol;
import tv.miqat.core.ThemePalette;

import java.io.IOException;
import java.util.*;

/** Blocking adapter called only by the phone's IO worker. It never writes from connect/read. */
final class LanTv implements TvSettings {
    private static final String TAG = "MiqatLanTv";
    final String key;
    Phones.Phone phone;
    volatile boolean online;
    volatile boolean needsRefresh = true;
    private volatile int incompatiblePeerVersion;
    String systemLanguage = "";
    String systemClock;
    JSONObject customPalette;
    JSONObject remote = new JSONObject();
    boolean remoteUncertain;
    private final Catalog canonical;
    private final Phones store;
    private final Context context;
    private final LanConfig config;
    private LanClient client;
    private LanClient.Remote remoteConnection;
    private volatile int snapshotProtocol;
    private JSONArray controls = new JSONArray();
    private List<SettingSpec> specs = new ArrayList<>();
    private SettingsSnapshot last = new SettingsSnapshot(Collections.emptyMap());
    boolean customAdhanSync;
    List<String> customSlots = Collections.emptyList();

    LanTv(Context context, Phones store, Phones.Phone phone, Catalog canonical) throws Exception {
        this.context = context.getApplicationContext();
        config = new LanConfig(context);
        this.canonical = canonical;
        this.store = store;
        this.phone = phone;
        key = "tv-" + phone.pin;
    }

    private synchronized LanClient client() throws Exception {
        if (client == null) client = client(context, config, phone);
        return client;
    }

    private static LanClient client(Context context, LanConfig config, Phones.Phone phone) throws Exception {
        boolean debug =
                (context.getApplicationInfo().flags
                                & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)
                        != 0;
        return new LanClient(new Endpoint(phone.url, phone.pin, config.port, debug), config, phone.certificate);
    }

    static PairRequest.Confirmed verifySetupTarget(Context context, Phones store, String pin, String host, String profile) throws Exception {
        Phones.Phone saved = savedSetupTarget(store, pin, host, profile);
        int version = client(context, new LanConfig(context), saved).pairedVersion(saved.credential(), profile);
        Phones.Phone current = savedSetupTarget(store, pin, host, profile);
        if (!Pairing.equal(saved.credential(), current.credential())) throw new LanClient.PairingRejected("Saved TV grant changed");
        return new PairRequest.Confirmed(current, version);
    }

    static Phones.Phone savedSetupTarget(Phones store, String pin, String host, String profile) throws Exception {
        for (Phones.Phone saved : store.read()) {
            if (saved.pin.equals(pin) && !saved.pending && saved.profile.equals(profile)
                    && host.equals(java.net.URI.create(saved.url).getHost())) return saved;
        }
        throw new LanClient.PairingRejected("Saved TV pairing or address changed");
    }

    @Override
    public List<SettingSpec> getSpecs() {
        return specs;
    }

    JSONArray controls() {
        return controls;
    }

    SettingsSnapshot cached() {
        return last;
    }

    static final class ProtocolMismatch extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        ProtocolMismatch(LanClient.ProtocolMismatch mismatch) {
            super("TV companion protocol differs", mismatch);
        }
    }

    static boolean isPairingRejected(Exception error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof LanClient.PairingRejected || cause instanceof java.security.cert.CertificateException
                    || cause instanceof javax.net.ssl.SSLPeerUnverifiedException) return true;
        }
        return false;
    }

    static boolean isProtocolMismatch(Exception error) {
        return error instanceof LanClient.ProtocolMismatch || error instanceof ProtocolMismatch;
    }

    static String protocolUpdateMessage(Exception error, String fallback) {
        Throwable cause = error instanceof ProtocolMismatch ? error.getCause() : error;
        if (!(cause instanceof LanClient.ProtocolMismatch mismatch)) return fallback;
        return CompanionProtocol.INSTANCE.updateMessage(mismatch.localVersion, mismatch.peerVersion, true);
    }

    boolean protocolMismatch() {
        return incompatiblePeerVersion != CompanionProtocol.NO_VERSION;
    }

    String protocolUpdateMessage() {
        int peer = incompatiblePeerVersion;
        return peer == CompanionProtocol.NO_VERSION ? null
                : CompanionProtocol.INSTANCE.updateMessage(config.version, peer, true);
    }

    private ProtocolMismatch incompatible(LanClient.ProtocolMismatch mismatch) {
        online = false;
        needsRefresh = true;
        remote = new JSONObject();
        remoteConnection = null;
        remoteUncertain = true;
        customAdhanSync = false;
        customSlots = Collections.emptyList();
        incompatiblePeerVersion = mismatch.peerVersion;
        return new ProtocolMismatch(mismatch);
    }

    int snapshotProtocol() {
        return snapshotProtocol;
    }

    boolean currentSnapshot() {
        return snapshotProtocol == config.version;
    }

    boolean syncRecording(String id, java.io.File recording, java.util.function.IntConsumer progress) throws Exception {
        boolean fajr = id.equals("reminders.fajr-voice");
        requireWritable();
        if (!customAdhanSync || !(fajr || id.equals("reminders.voice"))) return false;
        try {
            LanClient.Result result = client().recording(fajr, recording, phone.credential(), progress);
            return result.status == 200 && result.body.optString("status").equals("saved");
        } catch (LanClient.ProtocolMismatch mismatch) {
            throw incompatible(mismatch);
        }
    }

    @Override
    public synchronized boolean connect() {
        try {
            int peer = verifyIdentity();
            if (peer != config.version) {
                incompatiblePeerVersion = peer;
                needsRefresh = true;
                remoteConnection = null;
                remote = new JSONObject();
            } else {
                incompatiblePeerVersion = CompanionProtocol.NO_VERSION;
            }
            online = true;
            return true;
        } catch (LanClient.ProtocolMismatch mismatch) {
            throw incompatible(mismatch);
        } catch (Exception unavailable) {
            Log.w(TAG, "TV unavailable", unavailable);
            online = false;
            needsRefresh = true;
            return false;
        }
    }

    @Override
    public synchronized SettingsSnapshot read() {
        try {
            LanClient.Result result = client().call("GET", "/v1/settings", null, phone.credential());
            if (result.status != 200) throw new IOException("Settings unavailable");
            SettingsSnapshot snapshot = accept(result.body, true);
            snapshotProtocol = config.version;
            incompatiblePeerVersion = CompanionProtocol.NO_VERSION;
            online = true;
            needsRefresh = false;
            return snapshot;
        } catch (LanClient.ProtocolMismatch mismatch) {
            throw incompatible(mismatch);
        } catch (Exception failure) {
            online = false;
            needsRefresh = true;
            throw new IllegalStateException("TV settings unavailable", failure);
        }
    }

    synchronized int verifyIdentity() throws Exception {
        if (phone.pending) {
            PairRequest.Confirmed confirmed = PairRequest.recover(phone, client(), store, phone.url, CompanionProtocol.NO_VERSION);
            if (confirmed == null) throw new IOException("Pair completion not confirmed");
            phone = confirmed.phone();
            return confirmed.version();
        }
        return client().pairedVersion(phone.credential(), phone.profile);
    }

    private synchronized LanClient.Remote pairedRemote() throws Exception {
        if (phone.pending) verifyIdentity();
        return client().pairedRemote(phone.credential(), phone.profile);
    }

    synchronized JSONObject readRemote() throws Exception {
        return readRemote("");
    }

    private JSONObject readRemote(String advertisedStop) throws Exception {
        try {
            LanClient.Remote verified = pairedRemote();
            if (!verified.current()) {
                needsRefresh = true;
                customAdhanSync = false;
                customSlots = Collections.emptyList();
            }
            LanClient.Result result;
            LanClient.Remote previous = remoteConnection;
            remoteConnection = null;
            try {
                result = verified.read();
            } catch (LanClient.InventoryUnavailable unavailable) {
                online = false;
                needsRefresh = true;
                remoteConnection = previous;
                if (!verified.canUseAdvertisement(previous, advertisedStop)) throw unavailable;
                Log.w(TAG, "Using previously advertised stop after TV inventory refresh failed", unavailable);
                return remote;
            }
            if (result.status == 404) {
                remote =
                        new JSONObject()
                                .put("commands", new JSONArray())
                                .put("inputs", new JSONArray());
                incompatiblePeerVersion = CompanionProtocol.NO_VERSION;
                online = true;
                remoteUncertain = false;
                return remote;
            }
            if (result.status != 200) throw new IOException("Remote unavailable");
            JSONArray commands = result.body.getJSONArray("commands"),
                    inputs = result.body.getJSONArray("inputs");
            Set<String> allowed = new HashSet<>(), seen = new HashSet<>();
            JSONArray source = canonical.data.getJSONArray("commands");
            for (int i = 0; i < source.length(); i++) allowed.add(source.getString(i));
            JSONArray supported = new JSONArray();
            for (int i = 0; i < commands.length(); i++) {
                if (!(commands.get(i) instanceof String id) || !CompanionProtocol.INSTANCE.validCommandId(id) || !seen.add(id))
                    throw new IOException("Invalid command capability");
                if (allowed.contains(id)) supported.put(id);
            }
            seen.clear();
            if (inputs.length() > 128) throw new IOException("Invalid input inventory");
            for (int i = 0; i < inputs.length(); i++) {
                JSONObject input = inputs.getJSONObject(i);
                String value = Json.string(input, "value"), label = Json.string(input, "label");
                if (value.isEmpty()
                        || value.length() > 2048
                        || label.isEmpty()
                        || label.length() > 255
                        || !seen.add(value)) throw new IOException("Invalid TV input");
            }
            remote = result.body.put("commands", supported);
            remoteConnection = verified;
            incompatiblePeerVersion = CompanionProtocol.NO_VERSION;
            online = true;
            remoteUncertain = false;
            return remote;
        } catch (LanClient.ProtocolMismatch mismatch) {
            throw incompatible(mismatch);
        } catch (Exception error) {
            if (isPairingRejected(error)) {
                remoteConnection = null;
                remote = new JSONObject();
            }
            online = false;
            needsRefresh = true;
            throw error;
        }
    }

    private boolean offersCommand(String id, String value) throws JSONException {
        JSONArray commands = remote.optJSONArray("commands");
        if (commands == null) return false;
        for (int i = 0; i < commands.length(); i++) {
            if (!id.equals(commands.getString(i))) continue;
            if (value.isEmpty()) return true;
            JSONArray inputs = remote.getJSONArray("inputs");
            for (int j = 0; j < inputs.length(); j++)
                if (value.equals(inputs.getJSONObject(j).getString("value"))) return true;
            return false;
        }
        return false;
    }

    synchronized JSONObject command(String id, String value) throws Exception {
        boolean stopping = CompanionProtocol.INSTANCE.isStopCommand(id);
        if (protocolMismatch() || !stopping && (!online || remoteUncertain || remoteConnection == null))
            throw new IllegalStateException("Refresh remote first");
        boolean previouslyOffered = offersCommand(id, value);
        readRemote(previouslyOffered && value.isEmpty() ? id : "");
        if (!CompanionProtocol.INSTANCE.acceptsCommandValue(id, value)) throw new IllegalArgumentException("Invalid command value");
        if (remoteConnection == null || !offersCommand(id, value)) {
            if (previouslyOffered) return Json.object("status", "unavailable");
            throw new IllegalArgumentException("Unsupported command or input");
        }
        try {
            LanClient.Result result =
                    remoteConnection.command(new JSONObject().put("id", id).put("value", value));
            if (result.status != 200) throw new IOException("Command result not confirmed");
            String status = Json.string(result.body, "status");
            if (!Arrays.asList("accepted", "busy", "unavailable", "uncertain").contains(status))
                throw new IOException("Invalid command result");
            remoteUncertain = status.equals("uncertain");
            return result.body;
        } catch (LanClient.ProtocolMismatch mismatch) {
            throw incompatible(mismatch);
        } catch (Exception error) {
            Log.w(TAG, "TV settings refresh failed", error);
            online = false;
            needsRefresh = true;
            remoteUncertain = true;
            return Json.object("status", "uncertain");
        }
    }

    void restore(String cache) {
        snapshotProtocol = 0;
        try {
            JSONObject reply = Json.read(cache);
            Object protocol = reply.opt("protocolVersion");
            int version = CompanionProtocol.NO_VERSION;
            if (protocol instanceof Number number) {
                if (number.doubleValue() == config.version) version = config.version;
                else if (number.doubleValue() == CompanionProtocol.LEGACY_VERSION) version = CompanionProtocol.LEGACY_VERSION;
            }
            accept(reply, version != CompanionProtocol.NO_VERSION);
            snapshotProtocol = version;
        } catch (IOException | JSONException | IllegalArgumentException | IllegalStateException invalid) {
            Log.w(TAG, "TV settings snapshot invalid", PhoneFailure.redact(invalid));
            controls = new JSONArray();
            specs = new ArrayList<>();
            systemClock = null;
            customPalette = null;
            last = new SettingsSnapshot(Collections.emptyMap());
        }
        needsRefresh = true;
    }

    String cache() throws Exception {
        return new JSONObject()
                .put("protocolVersion", snapshotProtocol)
                .put("profile", phone.profile)
                .put("systemLanguage", systemLanguage)
                .put("systemClock", systemClock)
                .put("customPalette", customPalette)
                .put("controls", controls)
                .put("values", new JSONObject(last.getValues()))
                .toString();
    }

    private SettingsSnapshot accept(JSONObject reply, boolean currentProtocol) throws IOException, JSONException {
        String profile = Json.string(reply, "profile");
        if (!profile.equals(phone.profile)) throw new IOException("TV platform changed");
        JSONArray offered = reply.getJSONArray("controls");
        JSONObject values = reply.getJSONObject("values");
        Set<String> ids = new HashSet<>();
        Map<String, String> next = new LinkedHashMap<>();
        for (int i = 0; i < offered.length(); i++) {
            JSONObject control = offered.getJSONObject(i);
            String id = Json.string(control, "id");
            if (!id.matches("[a-z]+(?:\\.[a-z][a-z0-9-]*)+") || !ids.add(id))
                throw new IOException("Invalid settings catalog");
            if (!(control.get("available") instanceof Boolean))
                throw new IOException("Invalid capability");
            boolean remote = id.startsWith("remote."), apps = id.equals("favourites.order");
            JSONObject template = canonical.control(profile, remote ? "remote.settings" : id);
            for (String field : new String[] {"kind", "section", "save"})
                if (!Json.string(control, field).equals(template.getString(field)))
                    throw new IOException("Invalid setting contract");
            if (!control.optString("route").equals(template.optString("route"))
                    || control.optInt("maximum") != template.optInt("maximum"))
                throw new IOException("Invalid setting contract");
            if (remote
                    && !id.matches(
                            "remote\\.(settings-shortcut|settings|input|tv|red|green|yellow|blue|key-[0-9]+)"))
                throw new IOException("Unknown remote key");
            JSONObject title = control.getJSONObject("title");
            Json.string(title, "ar");
            Json.string(title, "en");
            JSONArray options = control.getJSONArray("options");
            Set<String> optionIds = new HashSet<>();
            Set<String> allowed = new HashSet<>();
            JSONArray choices = template.getJSONArray("options");
            for (int j = 0; j < choices.length(); j++)
                allowed.add(choices.getJSONObject(j).getString("value"));
            for (int j = 0; j < options.length(); j++) {
                JSONObject option = options.getJSONObject(j);
                String value = Json.string(option, "value");
                if (!optionIds.add(value)
                        || !(allowed.contains(value)
                                || Catalog.retiredVoice(id, value)
                                || (remote || apps)
                                        && value.length() <= 255
                                        && value.matches(
                                                "[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")))
                    throw new IOException("Invalid choice");
                Json.string(option, "ar");
                Json.string(option, "en");
            }
        }
        List<SettingSpec> parsed = Catalog.specs(offered);
        for (SettingSpec spec : parsed) {
            String value = Json.string(values, spec.getId());
            if (!spec.getId().equals("prayer.facing") || !value.equals("-1")) spec.validate(value);
            next.put(spec.getId(), value);
        }
        if (next.size() != values.length()) throw new IOException("Unsupported settings payload");
        systemLanguage = Json.string(reply, "systemLanguage");
        Object format = currentProtocol ? reply.opt("systemClock") : null;
        systemClock = "12".equals(format) || "24".equals(format) ? (String) format : null;
        customPalette = currentProtocol && profile.equals("lg") && "custom".equals(next.get("appearance.theme"))
                ? previewPalette(reply.optJSONObject("customPalette")) : null;
        customAdhanSync = profile.equals("android") && reply.optBoolean("customAdhanSync", false);
        List<String> recordings = new ArrayList<>();
        if (customAdhanSync && reply.optBoolean("customAdhanDefault", false)) recordings.add("reminders.voice");
        if (customAdhanSync && reply.optBoolean("customAdhanFajr", false)) recordings.add("reminders.fajr-voice");
        customSlots = recordings;
        controls = offered;
        specs = parsed;
        last = new SettingsSnapshot(next);
        return last;
    }

    private JSONObject previewPalette(JSONObject palette) throws JSONException {
        if (palette == null) return null;
        JSONArray keys = canonical.data.getJSONArray("themeKeys");
        List<String> roles = new ArrayList<>();
        Map<String, String> colors = new LinkedHashMap<>();
        for (int i = 0; i < keys.length(); i++) {
            String role = keys.getString(i);
            if (!(palette.opt(role) instanceof String color)) return null;
            roles.add(role);
            colors.put(role, color);
        }
        return palette.length() == roles.size() && ThemePalette.INSTANCE.completePalette(roles, colors)
                ? palette : null;
    }

    @Override
    public synchronized SaveResult apply(
            Map<String, String> expected, Map<String, String> changes) {
        requireWritable();
        for (Map.Entry<String, String> edit : changes.entrySet()) {
            SettingSpec found = null;
            for (SettingSpec spec : specs) if (spec.getId().equals(edit.getKey())) found = spec;
            if (found == null) throw new IllegalArgumentException("Unknown setting");
            found.validate(edit.getValue());
        }
        try {
            JSONObject request =
                    new JSONObject()
                            .put("expected", new JSONObject(expected))
                            .put("changes", new JSONObject(changes));
            LanClient.Result result =
                    client().call("POST", "/v2/settings", request, phone.credential());
            if (result.status != 200) throw new IOException("Write outcome not confirmed");
            String status = Json.string(result.body, "status");
            if (!Arrays.asList("saved", "conflict", "busy", "uncertain").contains(status))
                throw new IOException("Unknown write result");
            SettingsSnapshot actual = accept(result.body, true);
            List<String> conflicts = new ArrayList<>();
            JSONArray list = result.body.getJSONArray("conflicts");
            for (int i = 0; i < list.length(); i++) {
                Object id = list.get(i);
                if (!(id instanceof String) || !actual.getValues().containsKey((String) id))
                    throw new IOException("Unknown conflict");
                conflicts.add((String) id);
            }
            if (status.equals("uncertain")) needsRefresh = true;
            return new SaveResult(status, actual, conflicts);
        } catch (LanClient.ProtocolMismatch mismatch) {
            throw incompatible(mismatch);
        } catch (Exception uncertain) {
            Log.w(TAG, "TV settings save uncertain", uncertain);
            online = false;
            needsRefresh = true;
            return new SaveResult("uncertain", last, Collections.emptyList());
        }
    }

    private void requireWritable() {
        if (!online || needsRefresh || protocolMismatch() || !currentSnapshot())
            throw new IllegalStateException("Refresh settings first");
    }

    synchronized Phones.Phone rename(String name) throws Exception {
        phone =
                store.update(
                        phone,
                        current ->
                                new Phones.Phone(
                                        current.url,
                                        current.pin,
                                        current.certificate,
                                        current.id,
                                        current.secret,
                                        name,
                                        current.profile,
                                        current.pending,
                                        current.pendingProtocol));
        return phone;
    }
}
