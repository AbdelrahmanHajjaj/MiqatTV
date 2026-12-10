package tv.miqat.companion;

import android.content.Context;
import android.util.Log;
import org.json.JSONException;
import org.json.JSONObject;
import tv.miqat.companion.lan.*;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/** One explicitly scanned window. It cannot apply launcher settings. */
final class PairRequest {
    private static final String TAG = "MiqatPairRequest";
    final Endpoint endpoint;
    final int protocolVersion;
    String certificate;
    final String token,nonce,code;
    LanClient client;
    private final LanConfig config;
    private final Phones store;
    PairRequest(String qr,Context context,Phones store)throws IOException,JSONException,URISyntaxException,GeneralSecurityException {
        this.store=store;config=new LanConfig(context);
        if(qr.getBytes(StandardCharsets.UTF_8).length>config.maxQrBytes)throw new IllegalArgumentException("QR too large");
        boolean debug=(context.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0;
        if(PairingQr.isCompact(qr)){
            PairingQr.Data compact=PairingQr.decode(qr);
            endpoint=new Endpoint(compact.url,compact.pin,config.port,debug);
            certificate="";token=compact.token;protocolVersion=compact.protocolVersion;
        }else{
            JSONObject value=Json.read(qr);
            int version=value.getInt("version");
            if(!Json.string(value,"type").equals("miqat-tv-pair") || !(value.get("version") instanceof Number)
                || value.getDouble("version")!=version || version!=1&&version!=2)
                throw new IllegalArgumentException("Unsupported pairing QR");
            if(version==1)Json.keys(value,"type","version","url","pin","certificate","token");
            else Json.keys(value,"type","version","url","pin","token");
            endpoint=new Endpoint(Json.string(value,"url"),Json.string(value,"pin"),config.port,debug);
            certificate=version==1?Json.string(value,"certificate"):"";token=Json.string(value,"token");protocolVersion=1;
            if(version==1&&certificate.isEmpty())throw new IllegalArgumentException("Missing pairing certificate");
        }
        if(!Pairing.tokenShape(token))throw new IllegalArgumentException("Invalid pairing window");
        byte[] random=new byte[32];new SecureRandom().nextBytes(random);nonce=Base64.getUrlEncoder().withoutPadding().encodeToString(random);code=Pairing.code(token,nonce);
        if(!certificate.isEmpty())client=new LanClient(endpoint,config,certificate);
    }
    void requireCompatible()throws LanClient.ProtocolMismatch {
        if(protocolVersion!=config.version)throw new LanClient.ProtocolMismatch(config.version,protocolVersion);
    }
    private synchronized void ensureClient()throws Exception {
        requireCompatible();
        if(client==null){String fetched=LanClient.certificate(endpoint,config);LanClient checked=new LanClient(endpoint,config,fetched);certificate=fetched;client=checked;}
    }
    /** Rescanning a known identity may repair its address; existing credentials still have to authenticate. */
    Phones.Phone reconnect()throws Exception {
        for (Phones.Phone known : store.read()) {
            if (!known.pin.equals(endpoint.pin)) continue;
            certificate = known.certificate;
            client = new LanClient(endpoint, config, certificate);
            if (known.pending) {
                requireCompatible();
                Phones.Phone moved = new Phones.Phone(endpoint.url, known.pin, certificate, known.id, known.secret,
                        known.name, known.profile, true);
                boolean deniedGrant = acknowledge(moved, client);
                LanClient.Result info = client.call("GET", "/v1/info", null, moved.credential());
                if (info.status == 403 && deniedGrant) return null;
                return confirm(moved, client, store, info);
            }
            LanClient.Result info = client.pairedIdentity(known.credential(), known.profile);
            if (info.status == 403) return null;
            if (info.body.getInt("protocol") != protocolVersion) throw new IOException("Scanned TV protocol changed");
            return store.update(known, current -> current.url.equals(endpoint.url) ? current :
                    new Phones.Phone(endpoint.url, current.pin, current.certificate, current.id, current.secret,
                            current.name, current.profile, false));
        }
        requireCompatible();
        return null;
    }
    void request(String name)throws Exception {
        ensureClient();
        LanClient.Result result=client.call("POST","/v2/pair",new JSONObject().put("token",token).put("nonce",nonce).put("name",name),null);
        if(result.status!=200 || !Json.string(result.body,"state").equals("pending") || !Json.string(result.body,"code").equals(code))throw new java.io.IOException("Pair request not accepted");
    }
    Phones.Phone poll()throws Exception {
        ensureClient();
        LanClient.Result result=client.call("POST","/v2/pair-status",new JSONObject().put("token",token).put("nonce",nonce),null);
        if(result.status!=200)throw new IOException("Pairing window closed");
        String state=Json.string(result.body,"state");if(state.equals("pending"))return null;
        if(!state.equals("approved"))throw new java.io.IOException("Invalid pairing state");
        Phones.Phone granted=new Phones.Phone(endpoint.url,endpoint.pin,certificate,Json.string(result.body,"id"),Json.string(result.body,"secret"),"TV","",true);
        store.put(granted);
        return complete(granted,client,store);
    }
    private static boolean acknowledge(Phones.Phone phone,LanClient client)throws Exception {
        try { return client.call("POST","/v2/pair-complete",new JSONObject(),phone.credential()).status==403; }
        catch(LanClient.ProtocolMismatch mismatch) { throw mismatch; }
        catch(IOException uncertain) { Log.w(TAG,"Pair acknowledgement lost",uncertain);return false; }
    }
    static Phones.Phone complete(Phones.Phone phone,LanClient client,Phones store)throws Exception {
        if(phone.pending)acknowledge(phone,client);
        return confirm(phone,client,store,client.call("GET","/v1/info",null,phone.credential()));
    }
    private static Phones.Phone confirm(Phones.Phone phone,LanClient client,Phones store,LanClient.Result info)throws Exception {
        if(info.status!=200)throw new java.io.IOException("Pair completion not confirmed");
        Object declared=info.body.opt("protocol");
        if(!(declared instanceof Number)||((Number)declared).doubleValue()!=client.protocolVersion())throw new IOException("Invalid TV identity");
        String profile=Json.string(info.body,"profile");
        if(!profile.equals("android")&&!profile.equals("lg"))throw new IOException("Unsupported TV platform");
        String name=Json.string(info.body,"name").trim();
        String learned=name.isEmpty()?"TV":name.substring(0,Math.min(name.length(),60));
        return store.update(phone,current->{
            if(!current.pending&&current.url.equals(phone.url)&&current.profile.equals(profile))return current;
            return new Phones.Phone(phone.url,phone.pin,phone.certificate,current.id,current.secret,
                current.name.equals("TV")?learned:current.name,profile,false);
        });
    }
}
