package tv.miqat.companion.lan;

import android.os.SystemClock;
import java.util.Locale;
import java.util.function.IntConsumer;
import org.json.JSONObject;
import tv.miqat.core.CompanionProtocol;

public final class PairingRoutes implements TlsServer.Handler {
    public interface Settings {
        JSONObject info()throws Exception;
        JSONObject read()throws Exception;
        JSONObject apply(JSONObject expected,JSONObject changes,boolean compatible)throws Exception;
        default JSONObject remote()throws Exception{return new JSONObject().put("commands",new org.json.JSONArray()).put("inputs",new org.json.JSONArray());}
        default JSONObject command(String id,String value)throws Exception{return Json.object("status","unavailable");}
        default JSONObject recording(boolean fajr, java.io.InputStream data, int length,boolean compatible)throws Exception {
            if(!compatible)throw new IllegalArgumentException("Unsupported recording");
            return Json.object("status","unavailable");
        }
    }
    private final Pairing pairing;
    private final Settings settings;
    private final LanConfig config;
    private final IntConsumer onProtocolMismatch;
    public PairingRoutes(Pairing pairing,Settings settings,LanConfig config,IntConsumer onProtocolMismatch){
        this.pairing=pairing;this.settings=settings;this.config=config;this.onProtocolMismatch=onProtocolMismatch;
    }

    @Override public TlsServer.Response handle(Http.Request request)throws Exception {
        boolean post=request.method.equals("POST");
        String action=request.action;
        boolean discovery=!post&&(action.equals("info")||action.equals("remote")||action.equals("settings"));
        String declared=request.headers.get(CompanionProtocol.HEADER.toLowerCase(Locale.ROOT));
        int peer=CompanionProtocol.INSTANCE.requestVersion(request.routeVersion,declared,discovery);
        if(peer==0)throw new IllegalArgumentException("Invalid companion protocol");
        JSONObject body=post&&request.recording==null?Json.read(request.body):new JSONObject();
        long now=SystemClock.elapsedRealtime();
        if(post&&action.equals("pair")) {
            Json.keys(body,"token","name","nonce");
            String token=Json.string(body,"token"),name=Json.string(body,"name"),nonce=Json.string(body,"nonce");
            if(peer!=config.version){
                pairing.checkRequest(token,name,nonce,now);
                return refused(peer);
            }
            Pairing.Pending pending=pairing.request(token,name,nonce,now);
            return success(new JSONObject().put("state","pending").put("code",pending.code));
        }
        if(post&&action.equals("pair-status")) {
            Json.keys(body,"token","nonce");
            Pairing.Grant grant=pairing.poll(Json.string(body,"token"),Json.string(body,"nonce"),now);
            if(peer!=config.version)return refused(peer);
            JSONObject result=Json.object("state",grant==null?"pending":"approved");
            if(grant!=null)result.put("id",grant.id).put("secret",grant.secret);
            return success(result);
        }

        String authorization=request.headers.get("authorization");
        if(authorization==null||!authorization.matches("Bearer [A-Za-z0-9_-]{43}\\.[A-Za-z0-9_-]{43}"))throw new SecurityException();
        String id=authorization.substring(7,50),secret=authorization.substring(51);
        if(post&&action.equals("pair-complete")) {
            Json.keys(body);
            if(peer!=config.version){
                pairing.checkGrant(id,secret,now);
                return refused(peer);
            }
            pairing.finish(id,secret,now);
            return success(Json.object("state","paired"));
        }
        if(!pairing.authenticate(id,secret))throw new SecurityException();
        if(discovery){
            if(action.equals("info")){
                JSONObject identity=settings.info();
                if(peer!=config.version)onProtocolMismatch.accept(peer);
                return success(identity);
            }
            if(peer!=config.version)return refused(peer);
            if(action.equals("remote"))return success(settings.remote());
            return success(settings.read());
        }
        if(request.recording!=null){
            JSONObject result=settings.recording(action.equals("adhan-fajr"),request.recording,request.recordingLength,peer==config.version);
            return negotiated(peer,result,id,secret);
        }
        if(post&&action.equals("command")){
            Json.keys(body,"id","value");
            String command=Json.string(body,"id"),value=Json.string(body,"value");
            if(!config.acceptsCommand(command,value))
                throw new IllegalArgumentException("Invalid remote command");
            if(peer!=config.version)return refused(peer);
            return success(settings.command(command,value));
        }
        if(post&&action.equals("settings")){
            Json.keys(body,"expected","changes");
            JSONObject expected=body.getJSONObject("expected"),changes=body.getJSONObject("changes");
            if(changes.length()==0)throw new IllegalArgumentException("No changes");
            return negotiated(peer,settings.apply(expected,changes,peer==config.version),id,secret);
        }
        return new TlsServer.Response(404,"{\"error\":\"unknown\"}");
    }

    private TlsServer.Response negotiated(int peer,JSONObject result,String id,String secret)throws Exception {
        if(peer==config.version)return success(result);
        if(!pairing.authenticate(id,secret))throw new SecurityException();
        return refused(peer);
    }

    private TlsServer.Response success(JSONObject result){
        return new TlsServer.Response(200,result.toString(),config.version);
    }

    private TlsServer.Response refused(int peer)throws Exception {
        onProtocolMismatch.accept(peer);
        return new TlsServer.Response(409,Json.object("error","protocol-mismatch").toString(),config.version);
    }
}
