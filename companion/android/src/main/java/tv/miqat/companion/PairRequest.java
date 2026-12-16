package tv.miqat.companion;

import android.content.Context;
import android.util.Log;
import org.json.JSONObject;
import tv.miqat.companion.lan.*;
import tv.miqat.core.CompanionProtocol;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/** One explicitly scanned window. It cannot apply launcher settings. */
final class PairRequest {
    private static final String TAG = "MiqatPairRequest";
    final Endpoint endpoint;
    String certificate;
    final String token,nonce,code;
    LanClient client;
    private final LanConfig config;
    private final int protocol;
    private final Phones store;
    private Phones.Phone original;
    PairRequest(String qr,Context context,Phones store)throws Exception {
        this.store=store;config=new LanConfig(context);
        if(qr.getBytes(StandardCharsets.UTF_8).length>config.maxQrBytes)throw new IllegalArgumentException("QR too large");
        PairingQr.Data compact=PairingQr.isCompact(qr)?PairingQr.decode(qr):null;
        protocol=compact==null?CompanionProtocol.LEGACY_VERSION:compact.protocolVersion;
        JSONObject value=compact==null?Json.read(qr):new JSONObject().put("type","miqat-tv-pair").put("version",config.qrVersion).put("url",compact.url).put("pin",compact.pin).put("token",compact.token);
        int version=value.getInt("version");
        if(compact==null&&version!=1&&version!=2)throw new IllegalArgumentException("Compact QR required for this schema");
        if(!Json.string(value,"type").equals("miqat-tv-pair") || !(value.get("version") instanceof Number) || value.getDouble("version")!=version || version!=1&&version!=2&&version!=config.qrVersion)
            throw new IllegalArgumentException("Unsupported pairing QR");
        if(version==1)Json.keys(value,"type","version","url","pin","certificate","token");
        else Json.keys(value,"type","version","url","pin","token");
        boolean debug=(context.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0;
        endpoint=new Endpoint(Json.string(value,"url"),Json.string(value,"pin"),config.port,debug);
        certificate=version==1?Json.string(value,"certificate"):"";token=Json.string(value,"token");if(!Pairing.tokenShape(token))throw new IllegalArgumentException("Invalid pairing window");
        byte[] random=new byte[32];new SecureRandom().nextBytes(random);nonce=Base64.getUrlEncoder().withoutPadding().encodeToString(random);code=Pairing.code(token,nonce);
        if(!certificate.isEmpty())client=new LanClient(endpoint,config,certificate);
    }
    private synchronized void ensureClient()throws Exception {
        if(client==null){String fetched=LanClient.certificate(endpoint,config);LanClient checked=new LanClient(endpoint,config,fetched);certificate=fetched;client=checked;}
    }
    /** Rescanning a known identity may repair its address; existing credentials still have to authenticate. */
    Phones.Phone reconnect()throws Exception {
        if (!CompanionProtocol.INSTANCE.supportsPairedRemote(config.version, protocol))
            throw new LanClient.ProtocolMismatch(config.version, protocol);
        for(Phones.Phone known:store.read())if(known.pin.equals(endpoint.pin)) {
            certificate=known.certificate;client=new LanClient(endpoint,config,certificate);
            Recovery result = retry(known, store, (phone, stage) -> recover(phone, stage, client, store, endpoint.url, config.version, protocol));
            original = result.phone();
            return result.version() == 0 ? null : original;
        }
        original = null;
        return null;
    }
    String failureMessage(Throwable error) {
        if (protocol == config.version) return "pair_failed";
        if (error instanceof java.util.concurrent.ExecutionException) error = error.getCause();
        if (error instanceof LanClient.ProtocolMismatch mismatch) return mismatch.messageKey;
        return error instanceof LanClient.PairingRejected
                ? CompanionProtocol.INSTANCE.updateMessage(config.version, protocol, true) : "pair_failed";
    }
    void request(String name)throws Exception {
        if (config.version != protocol)
            throw new LanClient.ProtocolMismatch(config.version, protocol);
        ensureClient();
        LanClient.Result result=client.call("POST",client.postRoute("pair"),new JSONObject().put("token",token).put("nonce",nonce).put("name",name),null);
        if(result.status!=200 || !Json.string(result.body,"state").equals("pending") || !Json.string(result.body,"code").equals(code))throw new java.io.IOException("Pair request not accepted");
    }
    Phones.Phone poll()throws Exception {
        ensureClient();
        LanClient.Result result=client.call("POST",client.postRoute("pair-status"),new JSONObject().put("token",token).put("nonce",nonce),null);
        if(result.status!=200)throw new IOException("Pairing window closed");
        String state=Json.string(result.body,"state");if(state.equals("pending"))return null;
        if(!state.equals("approved"))throw new java.io.IOException("Invalid pairing state");
        Phones.Phone granted=new Phones.Phone(endpoint.url,endpoint.pin,certificate,Json.string(result.body,"id"),Json.string(result.body,"secret"),"TV","",true,config.version);
        Phones.Phone saved = store.putPending(original, granted);
        return recover(saved, original != null, client, store, endpoint.url, config.version, config.version).confirmed();
    }
    interface Attempt { Recovery recover(Phones.Phone phone, boolean staged) throws Exception; }
    static Recovery retry(Phones.Phone saved, Phones store, Attempt attempt) throws Exception {
        Recovery original;
        try {
            original = attempt.recover(store.recovery(saved, false), false);
        } catch (LanClient.PairingRejected refused) {
            Log.w(TAG, "Original grant rejected", PhoneFailure.redact(refused));
            try {
                Phones.Phone stage = store.recovery(saved, true);
                if (stage != null) {
                    Recovery replacement = attempt.recover(stage, true);
                    if (replacement.version() != 0) return replacement;
                }
            } catch (Exception failed) {
                Log.w(TAG, "Replacement grant unavailable", PhoneFailure.redact(failed));
            }
            throw refused;
        }
        Phones.Phone stage = original.version() == 0 ? store.recovery(saved, true) : null;
        return stage == null ? original : attempt.recover(stage, true);
    }
    record Recovery(Phones.Phone phone, int version, LanClient client) {
        Phones.Phone confirmed() throws LanClient.PairingRejected {
            if (version == 0) throw new LanClient.PairingRejected("TV has not confirmed its grant");
            return phone;
        }
    }

    private static LanClient.Result exchange(LanClient client, Phones.Phone phone, boolean acknowledge, boolean optional) throws Exception {
        try {
            return acknowledge ? client.call("POST", client.postRoute("pair-complete"), new JSONObject(), phone.credential())
                    : client.identity(phone.credential());
        } catch (LanClient.ProtocolMismatch | LanClient.PairingRejected mismatch) { throw mismatch; }
        catch (IOException uncertain) {
            if (!optional) throw uncertain;
            Log.w(TAG, "Grant exchange unavailable", PhoneFailure.redact(uncertain));
            return null;
        }
    }
    static Recovery recover(Phones.Phone phone, boolean staged, LanClient client, Phones store, String url, int local, int scanned) throws Exception {
        boolean optional = phone.pending && scanned != 0 || !staged && store.hasStage(phone);
        boolean mixed = scanned != 0 && scanned != local;
        LanClient.Result info = exchange(client, phone, false, optional && !mixed);
        if (mixed && info.paired().status != 200) throw new IOException("TV identity unavailable");
        if (info != null && info.status == 403 && CompanionProtocol.INSTANCE.canCompletePendingGrant(local, phone.pending, phone.pendingProtocol, scanned)) {
            if (!phone.samePairing(store.update(phone, current -> current)))
                throw new IllegalStateException("Saved TV pairing changed");
            LanClient.Result ack = exchange(client, phone, true, true);
            info = exchange(client, phone, false, optional);
            if (staged && ack != null && ack.status >= 200 && ack.status < 300 && info != null && (info.status == 401 || info.status == 403))
                return new Recovery(store.discardReplacement(phone), 0, null);
        }
        if (info == null || info.status == 403 || info.status == 401 || (optional || phone.pending) && info.status != 200)
            return new Recovery(staged ? phone : phone.withPendingProtocol(0), 0, null);
        if (info.status != 200) throw new IOException("TV identity unavailable");
        int version = info.body.getInt("protocol");
        if (scanned != 0 && version != scanned) throw new IOException("Scanned TV protocol changed");
        String profile = Json.string(info.body, "profile");
        if (!profile.equals(phone.profile) && !(phone.pending && phone.profile.isEmpty())) {
            if (mixed || scanned != 0 && !staged) throw new IOException("Scanned TV platform changed");
            if (staged) return new Recovery(phone, 0, null);
            throw new LanClient.PairingRejected("TV platform changed");
        }
        String name = Json.string(info.body, "name").trim();
        Phones.Phone saved = store.update(phone, current -> {
            if (!current.pending && current.url.equals(url) && current.profile.equals(profile)) return current;
            if (!phone.samePairing(current)) throw new IllegalStateException("Saved TV pairing changed");
            return new Phones.Phone(url, current.pin, current.certificate, current.id, current.secret,
                    current.profile.isEmpty() && current.name.equals("TV") ? name.substring(0, Math.min(60, name.length())) : current.name, profile, false);
        });
        return new Recovery(saved, version, client);
    }
}
