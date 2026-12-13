package tv.miqat.home;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.util.Log;
import android.widget.Toast;
import tv.miqat.companion.lan.*;
import tv.miqat.core.CompanionProtocol;
import java.net.Inet4Address;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Foreground activities own LAN availability; no service, wake lock or scheduler is added. */
public final class CompanionApplication extends Application implements Application.ActivityLifecycleCallbacks, tv.miqat.companion.about.UpdateJob.Preferences {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Object serverLock=new Object();
    volatile boolean foreground,failed;
    volatile Exception failure;
    volatile Pairing pairing;
    volatile TlsIdentity identity;
    volatile LanConfig config;
    volatile String token="";
    private volatile boolean pairingPage;
    private final java.util.Set<Activity> pairingPages=new java.util.HashSet<>();
    private volatile long generation;
    private volatile TlsServer server;
    private CompanionSettings settings;
    private Activity resumed;
    private int started;
    static final long PROTOCOL_NOTICE_COOLDOWN_MS=10_000;
    private final Map<String,Long> protocolNotices=new HashMap<>();
    private Toast protocolNotice;

    @Override public boolean automaticUpdatesEnabled() {
        return Prefs.of(this).getBoolean(AboutActivity.AUTO_UPDATES, false);
    }

    @Override public void onCreate() {
        super.onCreate();registerActivityLifecycleCallbacks(this);
        registerActivityLifecycleCallbacks(new tv.miqat.companion.about.UpdateVisits());
        worker.execute(()->{try{initialize();refresh();}catch(Exception error){Log.w("MiqatCompanion","Companion task failed",error);unavailable(error);}});
    }
    private void initialize()throws Exception {
        if(config==null)config=new LanConfig(this);
        if(pairing==null)pairing=new Pairing(new TrustStore(this),config.pairWindowMillis,config.maxPhones);
    }
    private void refresh()throws Exception {
        if(!foreground || pairing==null || !pairingPage && pairing.clients().isEmpty()){closeServer();return;}
        if(server!=null)return;
        if(identity==null)identity=new TlsIdentity();
        if(settings==null)settings=new CompanionSettings(this);
        if(!foreground)return;
        PairingRoutes routes=new PairingRoutes(pairing,settings,config,this::phoneProtocolMismatch);
        synchronized(serverLock) {
            if(foreground && server==null)server=new TlsServer(identity,config,request->{
                if(!foreground)throw new SecurityException();return routes.handle(request);
            },(getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0);
        }
    }
    private void closeServer(){synchronized(serverLock){if(server!=null){server.close();server=null;}}}
    boolean listening(){return server!=null;}
    private void unavailable(Exception error){failure=error;failed=true;}
    private void phoneProtocolMismatch(int peerVersion) {
        long request=generation;
        main.post(()->{
            if(!foreground||request!=generation||!(resumed instanceof Screen))return;
            String update=CompanionProtocol.INSTANCE.updateMessage(config.version,peerVersion,false);
            if(!claimProtocolNotice(protocolNotices,update,SystemClock.elapsedRealtime()))return;
            if(protocolNotice!=null)protocolNotice.cancel();
            Text text=Screen.loadText(resumed);
            String message="pairProtocolUpdate".equals(update)?text.pairProtocolUpdate():text.pairPhoneProtocolUpdate();
            protocolNotice=Toast.makeText(resumed,message,Toast.LENGTH_SHORT);
            protocolNotice.show();
        });
    }
    static boolean claimProtocolNotice(Map<String,Long> notices,String update,long now) {
        Long lastShown=notices.get(update);
        if(lastShown!=null&&now-lastShown<PROTOCOL_NOTICE_COOLDOWN_MS)return false;
        notices.put(update,now);
        return true;
    }
    private void resetProtocolNotice() {
        protocolNotices.clear();
        if(protocolNotice!=null){protocolNotice.cancel();protocolNotice=null;}
    }
    void open() {
        long request=++generation;failed=false;
        main.post(()->{if(request==generation)resetProtocolNotice();});
        worker.execute(()->{
            try{initialize();refresh();if(request==generation && foreground && pairingPage && server!=null)token=pairing.open(SystemClock.elapsedRealtime());}
            catch(Exception error){Log.w("MiqatCompanion","Companion task failed",error);unavailable(error);}
        });
    }
    void cancel(){generation++;token="";Pairing ready=pairing;if(ready!=null)ready.close();worker.execute(()->{try{refresh();}catch(Exception error){Log.w("MiqatCompanion","Companion task failed",error);unavailable(error);}});}
    void approve(String nonce){failed=false;worker.execute(()->{try{if(foreground && pairingPage)pairing.approve(nonce,SystemClock.elapsedRealtime());}catch(Exception error){Log.w("MiqatCompanion","Companion task failed",error);unavailable(error);}});}
    void reject(String nonce){failed=false;worker.execute(()->{try{if(foreground && pairingPage){pairing.reject(nonce,SystemClock.elapsedRealtime());token="";}}catch(Exception error){Log.w("MiqatCompanion","Companion task failed",error);unavailable(error);}});}
    void revoke(String id){failed=false;worker.execute(()->{try{if(foreground && pairingPage)pairing.revoke(id);}catch(Exception error){Log.w("MiqatCompanion","Companion task failed",error);unavailable(error);}});}
    boolean busy(){return !foreground || !(resumed instanceof Screen) || !resumed.hasWindowFocus() || resumed instanceof NowActivity || ((Screen)resumed).companionEditing();}
    Activity activity(){return resumed;}
    void refreshScreen(){if(resumed instanceof Screen){Screen screen=(Screen)resumed;screen.loadSettings(null);screen.build();}}
    String endpoint() {
        try {
            ConnectivityManager manager=getSystemService(ConnectivityManager.class);
            LinkProperties properties=manager==null?null:manager.getLinkProperties(manager.getActiveNetwork());
            if(properties!=null && config!=null)for(LinkAddress address:properties.getLinkAddresses())
                if(address.getAddress() instanceof Inet4Address && address.getAddress().isSiteLocalAddress())return "https://"+address.getAddress().getHostAddress()+":"+config.port;
        }catch(SecurityException failure){Log.w("MiqatCompanion","Network address is unavailable",failure);}
        return "";
    }
    @Override public void onActivityStarted(Activity activity){
        started++;foreground=true;if(activity instanceof PairingActivity)pairingPages.add(activity);pairingPage=!pairingPages.isEmpty();
        worker.execute(()->{try{initialize();refresh();}catch(Exception error){Log.w("MiqatCompanion","Companion task failed",error);unavailable(error);}});
    }
    @Override public void onActivityStopped(Activity activity){
        if(pairingPages.remove(activity)&&pairingPages.isEmpty()){pairingPage=false;cancel();}
        if(--started==0){foreground=false;generation++;token="";resetProtocolNotice();if(pairing!=null)pairing.close();closeServer();}
    }
    @Override public void onActivityResumed(Activity activity){resumed=activity;}
    @Override public void onActivityPaused(Activity activity){if(resumed==activity)resumed=null;}
    @Override public void onActivityCreated(Activity activity,Bundle state){}
    @Override public void onActivitySaveInstanceState(Activity activity,Bundle state){}
    @Override public void onActivityDestroyed(Activity activity){}
}
