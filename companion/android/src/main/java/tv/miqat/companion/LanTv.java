package tv.miqat.companion;

import android.content.Context;

import android.util.Log;
import org.json.JSONArray;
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
    volatile String grantKey;
    Phones.Phone phone;
    volatile boolean online;
    volatile boolean needsRefresh = true;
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
    private LanClient.Remote advertisement;
    volatile String peerMessage;
    private JSONArray controls = new JSONArray();
    private List<SettingSpec> specs = new ArrayList<>();
    private SettingsSnapshot last = new SettingsSnapshot(Collections.emptyMap());
    boolean customAdhanSync;
    List<String> customSlots = Collections.emptyList();

    LanTv(Context context, Phones store, Phones.Phone phone, Catalog canonical) throws Exception {
        this(context, store, phone, canonical, new LanConfig(context));
    }

    LanTv(Context context, Phones store, Phones.Phone phone, Catalog canonical, LanConfig config) {
        this.config = config;
        this.context = context.getApplicationContext();
        this.canonical = canonical;
        this.store = store;
        this.phone = phone;
        key = "tv-" + phone.pin;
        grantKey = phone.grantKey();
    }

    private synchronized LanClient client() throws Exception {
        if (client != null) return client;
        client = client(phone);
        return client;
    }

    private LanClient client(Phones.Phone phone) throws Exception {
        return client(context, config, phone);
    }

    private static LanClient client(Context context, LanConfig config, Phones.Phone phone) throws Exception {
        boolean debug =
                (context.getApplicationInfo().flags
                                & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)
                        != 0;
        return new LanClient(
                        new Endpoint(phone.url, phone.pin, config.port, debug),
                        config,
                        phone.certificate);
    }

    static String verifySetupTarget(Context context, Phones store, String pin, String host, String profile, String grant) throws Exception {
        Phones.Phone saved = savedSetupTarget(store, pin, host, profile, grant);
        var peer = client(context, new LanConfig(context), saved).pairedIdentity(saved.credential(), profile);
        savedSetupTarget(store, pin, host, profile, grant);
        return peer.version();
    }

    static Phones.Phone savedSetupTarget(Phones store, String pin, String host, String profile, String grant) throws Exception {
        for (Phones.Phone saved : store.read()) {
            if (saved.pin.equals(pin) && !saved.pending && saved.profile.equals(profile)
                    && host.equals(java.net.URI.create(saved.url).getHost()) && Pairing.equal(saved.grantKey(), grant)) return saved;
        }
        throw new LanClient.PairingRejected("Saved TV pairing or address changed");
    }

    static boolean isPairingRejected(Exception error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof LanClient.PairingRejected || cause instanceof java.security.cert.CertificateException
                    || cause instanceof javax.net.ssl.SSLPeerUnverifiedException) return true;
        }
        return false;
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

    private String credential() throws Exception {
        for (Phones.Phone saved : store.read()) {
            if (saved.pin.equals(phone.pin) && saved.url.equals(phone.url) && Pairing.equal(saved.credential(), phone.credential())
                    && (saved.profile.equals(phone.profile) || phone.pending && phone.profile.isEmpty() && !saved.pending)) {
                phone = saved;
                return saved.credential();
            }
        }
        throw new LanClient.PairingRejected("Saved TV pairing changed");
    }

    private void failed(Exception error) {
        online = false;
        needsRefresh = true;
        peerMessage = null;
        if (error instanceof LanClient.ProtocolMismatch mismatch)
            peerMessage = mismatch.messageKey;
        else if (isPairingRejected(error)) peerMessage = "pairing_rejected";
        if (peerMessage != null) clearRemote();
    }

    private void clearRemote() {
        advertisement = null;
        remote = new JSONObject();
    }

    private String currentCredential() throws Exception {
        int peer = client().pairedVersion(credential(), phone.profile);
        if (peer != config.version) throw new LanClient.ProtocolMismatch(config.version, peer);
        peerMessage = null;
        return credential();
    }

    synchronized boolean syncRecording(String id, java.io.File recording, java.util.function.IntConsumer progress) throws Exception {
        boolean fajr = id.equals("reminders.fajr-voice");
        if (!customAdhanSync || !(fajr || id.equals("reminders.voice"))) return false;
        try {
            LanClient.Result result = client().recording(fajr, recording, currentCredential(), progress).paired();
            return result.status == 200 && result.body.optString("status").equals("saved");
        } catch (Exception failure) {
            failed(failure);
            throw failure;
        }
    }

    @Override
    public synchronized boolean connect() {
        try {
            String grant = credential();
            PairRequest.Recovery result = PairRequest.retry(phone, store,
                    (candidate, stage) -> PairRequest.recover(candidate, stage,
                            candidate.samePairing(phone) ? client() : client(candidate), store, candidate.url, config.version, 0));
            phone = result.confirmed();
            boolean changed = !Pairing.equal(grant, phone.credential());
            if (client != result.client() || changed || result.version() != config.version) clearRemote();
            client = result.client();
            if (changed) grantKey = phone.grantKey();
            int peer = result.version();
            peerMessage = peer == config.version ? null : CompanionProtocol.INSTANCE.updateMessage(config.version, peer, true);
            if (peerMessage != null) needsRefresh = true;
            online = true;
            return true;
        } catch (Exception unavailable) {
            Log.w(TAG, "TV unavailable", unavailable);
            failed(unavailable);
            return false;
        }
    }

    @Override
    public synchronized SettingsSnapshot read() {
        try {
            LanClient.Result result = client().call("GET", "/v1/settings", null, currentCredential()).paired();
            if (result.status != 200) throw new IOException("Settings unavailable");
            SettingsSnapshot snapshot = accept(result.body);
            online = true;
            needsRefresh = false;
            return snapshot;
        } catch (Exception failure) {
            failed(failure);
            throw new IllegalStateException("TV settings unavailable", failure);
        }
    }

    synchronized String installedVersion() throws Exception {
        return client().pairedIdentity(credential(), phone.profile).version();
    }

    synchronized boolean ensureRemoteConnection() { return !phone.pending && !store.hasStage(phone) || connect(); }

    synchronized JSONObject readRemote() throws Exception {
        refreshRemote(false);
        return remote;
    }

    private LanClient.Remote refreshRemote(boolean stopping) throws Exception {
        try {
            LanClient.Remote verified = client().pairedRemote(credential(), phone.profile);
            peerMessage = verified.version == config.version ? null : CompanionProtocol.INSTANCE.updateMessage(config.version, verified.version, true);
            if (peerMessage != null) needsRefresh = true;
            LanClient.Result result;
            try {
                result = verified.read();
            } catch (LanClient.InventoryUnavailable unavailable) {
                online = false;
                needsRefresh = true;
                JSONArray stops = new JSONArray();
                JSONArray previous = remote.optJSONArray("commands");
                for (int i = 0; previous != null && i < previous.length(); i++) {
                    String id = previous.getString(i);
                    if (verified.canReuse(advertisement, id)) stops.put(id);
                }
                remote = new JSONObject().put("commands", stops);
                if (!stopping || stops.length() == 0) throw unavailable;
                Log.w(TAG, "TV inventory unavailable for advertised stop", unavailable);
                return verified;
            }
            advertisement = null;
            if (result.status == 404) {
                remote =
                        new JSONObject()
                                .put("commands", new JSONArray())
                                .put("inputs", new JSONArray());
                online = true;
                remoteUncertain = false;
                return verified;
            }
            if (result.status != 200) throw new IOException("Remote unavailable");
            JSONArray commands = result.body.getJSONArray("commands"),
                    inputs = result.body.getJSONArray("inputs");
            Set<String> seen = new HashSet<>();
            JSONArray supported = new JSONArray();
            for (int i = 0; i < commands.length(); i++) {
                if (!(commands.get(i) instanceof String id) || !LanConfig.validCommandId(id) || !seen.add(id))
                    throw new IOException("Invalid command capability");
                if (config.commands.contains(id)) supported.put(id);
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
            advertisement = verified;
            online = true;
            remoteUncertain = false;
            return verified;
        } catch (Exception error) {
            if (!(error instanceof LanClient.InventoryUnavailable)) advertisement = null;
            failed(error);
            throw error;
        }
    }

    synchronized JSONObject command(String id, String value) throws Exception {
        boolean stopping = CompanionProtocol.INSTANCE.isStopCommand(id);
        boolean update = (id.equals("about.check-updates") || id.equals("about.update-staging")) && phone.profile.equals("android");
        if (!stopping && !update && (!online || remoteUncertain))
            throw new IllegalStateException("Refresh remote first");
        LanClient.Remote verified = refreshRemote(stopping);
        boolean offered = false;
        JSONArray commands = remote.optJSONArray("commands");
        if (commands != null)
            for (int i = 0; i < commands.length(); i++)
                if (id.equals(commands.getString(i))) offered = true;
        if (update && !offered) return Json.object("status", "unavailable");
        if (!offered || !config.acceptsCommand(id, value))
            throw new IllegalArgumentException("Unsupported command");
        if (!value.isEmpty()) {
            boolean input = false;
            JSONArray inputs = remote.getJSONArray("inputs");
            for (int i = 0; i < inputs.length(); i++)
                if (value.equals(inputs.getJSONObject(i).getString("value"))) input = true;
            if (!input) throw new IllegalArgumentException("Unknown input");
        }
        if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException("Command cancelled");
        try {
            credential();
            LanClient.Result result =
                    verified.command(new JSONObject().put("id", id).put("value", value));
            if (result.status == 404) clearRemote();
            if (result.status != 200) throw new IOException("Command result not confirmed");
            String status = Json.string(result.body, "status");
            if (!Arrays.asList("accepted", "busy", "unavailable", "uncertain").contains(status))
                throw new IOException("Invalid command result");
            remoteUncertain = status.equals("uncertain");
            return result.body;
        } catch (Exception error) {
            Log.w(TAG, "TV command failed", error);
            failed(error);
            if (peerMessage != null) throw error;
            remoteUncertain = true;
            return Json.object("status", "uncertain");
        }
    }

    void restore(String cache) {
        try {
            accept(Json.read(cache));
        } catch (Exception invalid) {
            Log.w(TAG, "TV settings snapshot invalid: " + invalid.getClass().getSimpleName());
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
                .put("profile", phone.profile)
                .put("systemLanguage", systemLanguage)
                .put("systemClock", systemClock)
                .put("customPalette", customPalette)
                .put("controls", controls)
                .put("values", new JSONObject(last.getValues()))
                .toString();
    }

    private SettingsSnapshot accept(JSONObject reply) throws Exception {
        String profile = Json.string(reply, "profile");
        if (!profile.equals(phone.profile)) throw new IOException("TV platform changed");
        JSONArray offered = reply.getJSONArray("controls");
        JSONObject values = reply.getJSONObject("values");
        List<SettingSpec> parsed = Catalog.specs(offered);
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
        for (SettingSpec spec : parsed) {
            String value = Json.string(values, spec.getId());
            if (!spec.getId().equals("prayer.facing") || !value.equals("-1")) spec.validate(value);
            next.put(spec.getId(), value);
        }
        if (next.size() != values.length()) throw new IOException("Unsupported settings payload");
        systemLanguage = Json.string(reply, "systemLanguage");
        Object clock = profile.equals("lg") ? reply.opt("systemClock") : null;
        systemClock = "12".equals(clock) || "24".equals(clock) ? (String) clock : null;
        customPalette = profile.equals("lg") && "custom".equals(next.get("appearance.theme"))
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

    private JSONObject previewPalette(JSONObject palette) throws org.json.JSONException {
        if (palette == null) return null;
        List<String> roles = PhoneData.texts(canonical.data.getJSONArray("themeKeys"));
        if (palette.length() != roles.size()) return null;
        Map<String, String> colors = new LinkedHashMap<>();
        for (String role : roles) {
            if (!(palette.opt(role) instanceof String color)) return null;
            colors.put(role, color);
        }
        return ThemePalette.INSTANCE.completePalette(roles, colors) ? palette : null;
    }

    @Override
    public synchronized SaveResult apply(
            Map<String, String> expected, Map<String, String> changes) {
        if (!online || needsRefresh) throw new IllegalStateException("Refresh settings first");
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
                    client().call("POST", client().postRoute("settings"), request, currentCredential()).paired();
            if (result.status != 200) throw new IOException("Write outcome not confirmed");
            String status = Json.string(result.body, "status");
            if (!Arrays.asList("saved", "conflict", "busy", "uncertain").contains(status))
                throw new IOException("Unknown write result");
            SettingsSnapshot actual = accept(result.body);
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
        } catch (Exception uncertain) {
            Log.w(TAG, "TV settings save uncertain", uncertain);
            failed(uncertain);
            if (peerMessage != null) throw new IllegalStateException("Pairing cannot save settings", uncertain);
            return new SaveResult("uncertain", last, Collections.emptyList());
        }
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
                                        current.pending));
        return phone;
    }
}
