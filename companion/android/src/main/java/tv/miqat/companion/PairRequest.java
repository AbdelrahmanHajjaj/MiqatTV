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
import java.util.concurrent.FutureTask;

/** One explicitly scanned window. It cannot apply launcher settings. */
final class PairRequest {
    private static final String TAG = "MiqatPairRequest";
    final Endpoint endpoint;
    String certificate;
    final String token,nonce,code;
    LanClient client;
    private final LanConfig config;
    private final Phones store;
    private Phones.Phone original;
    private FutureTask<Void> submission;
    private FutureTask<Phones.Phone> approval;
    PairRequest(String qr,Context context,Phones store)throws Exception {
        this.store=store;config=new LanConfig(context);
        if(qr.getBytes(StandardCharsets.UTF_8).length>config.maxQrBytes)throw new IllegalArgumentException("QR too large");
        PairingQr.Data compact=qr.startsWith("MIQ3:")?PairingQr.decode(qr):null;
        JSONObject value=compact==null?Json.read(qr):new JSONObject().put("type","miqat-tv-pair").put("version",3).put("url",compact.url).put("pin",compact.pin).put("token",compact.token);
        int version=value.getInt("version");
        if(compact==null&&version!=1&&version!=2)throw new IllegalArgumentException("Compact QR required for schema 3");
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
    synchronized Phones.Phone reconnect()throws Exception {
        for(Phones.Phone known:store.read())if(known.pin.equals(endpoint.pin)) {
            certificate=known.certificate;client=new LanClient(endpoint,config,certificate);
            original = known;
            for (boolean replacement : new boolean[]{true, false}) {
                Phones.Phone candidate = store.recovery(known, replacement);
                if (candidate == null) continue;
                Confirmed recovered = recover(candidate, client, store, endpoint.url, config.version, CompanionProtocol.LEGACY_VERSION);
                if (recovered != null) return recovered.phone();
            }
            return null;
        }
        original = null;
        return null;
    }
    synchronized void request(String name)throws Exception {
        if (submission == null) submission = new FutureTask<>(() -> { submit(name); return null; });
        submission.run();
        submission.get();
    }
    private void submit(String name)throws Exception {
        if (config.version != CompanionProtocol.LEGACY_VERSION)
            throw new LanClient.ProtocolMismatch(config.version, CompanionProtocol.LEGACY_VERSION);
        ensureClient();
        LanClient.Result result=client.call("POST","/v1/pair",new JSONObject().put("token",token).put("nonce",nonce).put("name",name),null);
        if(result.status!=200 || !Json.string(result.body,"state").equals("pending") || !Json.string(result.body,"code").equals(code))throw new java.io.IOException("Pair request not accepted");
    }
    synchronized Phones.Phone poll()throws Exception {
        if (approval == null) approval = new FutureTask<>(this::pollWindow);
        approval.run();
        Phones.Phone result = approval.get();
        if (result == null) approval = null;
        return result;
    }
    private Phones.Phone pollWindow()throws Exception {
        ensureClient();
        LanClient.Result result=client.call("POST","/v1/pair-status",new JSONObject().put("token",token).put("nonce",nonce),null);
        if(result.status!=200)throw new IOException("Pairing window closed");
        String state=Json.string(result.body,"state");if(state.equals("pending"))return null;
        if(!state.equals("approved"))throw new java.io.IOException("Invalid pairing state");
        Phones.Phone granted=new Phones.Phone(endpoint.url,endpoint.pin,certificate,Json.string(result.body,"id"),Json.string(result.body,"secret"),"TV","",true,config.version);
        Phones.Phone saved = store.putPending(original, granted);
        Confirmed confirmed = recover(saved, client, store, endpoint.url, config.version, config.version);
        if (confirmed == null) throw new LanClient.PairingRejected("Pair completion refused");
        return confirmed.phone();
    }
    record Confirmed(Phones.Phone phone, int version) {}

    static Confirmed recover(Phones.Phone phone, LanClient client, Phones store, String url, int local, int scanned) throws Exception {
        LanClient.Result info = client.identity(phone.credential());
        if (info.status == 403 && CompanionProtocol.INSTANCE.canCompletePendingGrant(local, phone.pending, phone.pendingProtocol, scanned)) {
            if (!phone.samePairing(store.update(phone, current -> current)))
                throw new IllegalStateException("Saved TV pairing changed");
            boolean refused = false;
            try {
                int status = client.call("POST", client.postRoute("pair-complete"), new JSONObject(), phone.credential()).status;
                refused = status == 401 || status == 403;
            } catch (LanClient.ProtocolMismatch mismatch) {
                throw mismatch;
            } catch (IOException uncertain) {
                Log.w(TAG, "Pair acknowledgement lost", PhoneFailure.redact(uncertain));
            }
            info = client.identity(phone.credential());
            if (!refused && (info.status == 401 || info.status == 403))
                throw new IOException("TV has not confirmed its pending grant");
        }
        if (info.status == 403 || info.status == 401) {
            store.discardReplacement(phone);
            return null;
        }
        if (info.status != 200) throw new IOException("TV identity unavailable");
        int version = info.body.getInt("protocol");
        if (scanned != 0 && version != scanned) throw new IOException("Scanned TV protocol changed");
        String profile = Json.string(info.body, "profile");
        if (!profile.equals(phone.profile) && !(phone.pending && phone.profile.isEmpty())) {
            if (store.discardReplacement(phone)) return null;
            throw new LanClient.PairingRejected("TV platform changed");
        }
        String name = Json.string(info.body, "name").trim();
        Phones.Phone saved = store.update(phone, current -> {
            if (!current.pending && current.url.equals(url) && current.profile.equals(profile)) return current;
            if (!phone.samePairing(current)) throw new IllegalStateException("Saved TV pairing changed");
            return new Phones.Phone(url, current.pin, current.certificate, current.id, current.secret,
                    current.profile.isEmpty() && current.name.equals("TV") ? name.substring(0, Math.min(60, name.length())) : current.name, profile, false);
        });
        return new Confirmed(saved, version);
    }
}
