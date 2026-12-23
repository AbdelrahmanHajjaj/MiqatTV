package tv.miqat.home;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.widget.ImageView;
import com.google.zxing.RGBLuminanceSource;
import org.json.JSONObject;
import tv.miqat.companion.lan.*;
import tv.miqat.companion.qr.QrScan;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeoutException;
import java.io.*;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Loopback TLS and real shell preferences on an explicitly selected owned emulator, never a physical TV. */
final class CompanionDeviceCheck {
    static void phase(Instrumentation test,String text){Bundle b=new Bundle();b.putString("stream",text+"\n");test.sendStatus(0,b);}
    static void check(boolean value,String why){if(!value)throw new AssertionError(why);}
    static void until(Callable<Boolean> condition)throws Exception {
        long end=SystemClock.elapsedRealtime()+12000;while(!condition.call()&&SystemClock.elapsedRealtime()<end)SystemClock.sleep(50);
        check(condition.call(),"Timed out waiting for owned emulator state");
    }
    static PairingActivity launch(Instrumentation test)throws Exception {
        PairingActivity activity=(PairingActivity)test.startActivitySync(new Intent(test.getTargetContext(),PairingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        CompanionApplication app=(CompanionApplication)activity.getApplication();until(()->activity.hasWindowFocus()&&app.pairing!=null);
        test.runOnMainSync(activity::build);return activity;
    }
    static void click(Instrumentation test,PairingActivity activity,String tag) {
        test.runOnMainSync(()->{activity.onTick();View control=activity.root.findViewWithTag(tag);check(control!=null&&control.isFocusable(),"Missing real TV control: "+tag);control.performClick();});
    }
    private static void checkOrder(Instrumentation test,PairingActivity activity)throws Exception {
        JSONObject layout=UiContractDeviceCheck.layout(test);test.runOnMainSync(activity::onTick);test.waitForIdleSync();
        UiContractDeviceCheck.onMain(test,()->UiContractDeviceCheck.checkOrder("pairing",new LinkedHashSet<>(UiContractDeviceCheck.controls(activity.root)),layout));
    }
    static View phone(View view,String id) {
        if(id.equals(view.getTag(R.id.pairing_phone_id)))return view;
        if(view instanceof android.view.ViewGroup){android.view.ViewGroup group=(android.view.ViewGroup)view;for(int i=0;i<group.getChildCount();i++){View found=phone(group.getChildAt(i),id);if(found!=null)return found;}}
        return null;
    }
    static void revoke(Instrumentation test,PairingActivity activity,String id) {
        test.runOnMainSync(()->{activity.onTick();View control=phone(activity.root,id);check(control!=null,"Fixture phone revoke binding");control.performClick();});
    }
    private static void reply(Instrumentation test, CompanionApplication app, SSLSocketFactory sockets, int peer,
            String action, JSONObject json, String grant, int status, String notice) throws Exception {
        Callable<Void> request = () -> {
            boolean truncated = json == null && status == 400;
            String body = json == null ? "\u0001" : json.toString();
            int length = body.getBytes(StandardCharsets.UTF_8).length + (truncated ? 1 : 0);
            try (java.net.Socket transport = new java.net.Socket("127.0.0.1", app.config.port);
                 SSLSocket socket = (SSLSocket) sockets.createSocket(transport, "127.0.0.1", app.config.port, true)) {
                socket.setSoTimeout(app.config.timeoutMillis);
                String headers = "POST /v" + peer + "/" + action + " HTTP/1.1\r\nHost: 127.0.0.1\r\n"
                    + (peer == 1 ? "" : "Miqat-Protocol: " + peer + "\r\n")
                    + (grant == null ? "" : "Authorization: Bearer " + grant + "\r\n")
                    + "Content-Type: " + (json == null ? "application/octet-stream" : "application/json") + "\r\nContent-Length: " + length + "\r\n\r\n";
                socket.getOutputStream().write((headers + body).getBytes(StandardCharsets.UTF_8));
                if (truncated) transport.shutdownOutput();
                BufferedReader response = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                check(("HTTP/1.1 " + status + " Result").equals(response.readLine()), "HTTP status for " + action);
                if (status == 409 || status == 200) {
                    boolean version = false;
                    for (String line; !(line = response.readLine()).isEmpty();)
                        version |= line.equalsIgnoreCase("Miqat-Protocol: " + app.config.version);
                    String expected = status == 409 ? "{\"error\":\"protocol-mismatch\"}" : "{\"status\":\"busy\"}";
                    check(version && expected.equals(response.readLine()), "Versioned response for " + action);
                }
            }
            return null;
        };
        if ("".equals(notice)) request.call();
        else observeNotice(test, request, notice, action);
    }
    @SuppressWarnings("deprecation")
    private static void observeNotice(Instrumentation test, Callable<Void> call, String notice, String action) throws Exception {
        FutureTask<Void> request = new FutureTask<>(call);
        UiAutomation automation = test.getUiAutomation();
        try {
            AccessibilityEvent event = automation.executeAndWaitForEvent(request,
                e -> e.getEventType() == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED
                    && android.text.TextUtils.equals(test.getTargetContext().getPackageName(),e.getPackageName())
                    && String.valueOf(e.getClassName()).startsWith("android.widget.Toast"), notice == null ? 1200 : 5000);
            try {
                check(notice != null && event.getText().stream().anyMatch(notice::contentEquals), "Localized update instruction for " + action);
            } finally { event.recycle(); }
        } catch (TimeoutException timeout) {
            if (notice != null) throw timeout;
        } finally { request.get(); }
    }
    static Set<String> bindings(Instrumentation test)throws Exception {
        Set<String> bound=new LinkedHashSet<>();PairingActivity activity=launch(test);CompanionApplication app=(CompanionApplication)activity.getApplication();
        SharedPreferences prefs=Prefs.of(activity);boolean hadScale=prefs.contains("ui_scale");int savedScale=Prefs.uiScale(activity);
        String clientId=null;
        try {
            click(test,activity,"pairing.open");bound.add("pairing.open");
            try{until(()->{if(app.failed)throw new AssertionError("TV secure connection initialization",app.failure);return !app.token.isEmpty();});}
            catch(AssertionError error){throw new AssertionError("Pairing state: foreground="+app.foreground+", listening="+app.listening()+", focused="+activity.hasWindowFocus(),error);}
            test.runOnMainSync(activity::build);
            for(int scale:new int[]{80,100,150}) {
                check(Prefs.of(activity).edit().putInt("ui_scale",scale).commit(),"Pairing size fixture");
                test.runOnMainSync(()->{activity.loadSettings(null);activity.build();});test.waitForIdleSync();SystemClock.sleep(100);
                test.runOnMainSync(()->{
                    View image=activity.root.findViewWithTag("pairing.qr");android.graphics.Rect visible=new android.graphics.Rect();
                    check(image!=null&&image.getGlobalVisibleRect(visible),"QR is visible at "+scale);
                    int[] at=new int[2];image.getLocationOnScreen(at);float sx=1,sy=1;
                    for(View view=image;view!=null;view=view.getParent() instanceof View?(View)view.getParent():null){sx*=view.getScaleX();sy*=view.getScaleY();}
                    check(Math.abs(visible.width()-image.getWidth()*sx)<=2&&Math.abs(visible.height()-image.getHeight()*sy)<=2,"Full QR/quiet zone remains visible at "+scale);
                    android.widget.ScrollView scroll=null;for(int i=0;i<activity.root.getChildCount();i++)if(activity.root.getChildAt(i) instanceof android.widget.ScrollView)scroll=(android.widget.ScrollView)activity.root.getChildAt(i);
                    android.graphics.Rect controls=new android.graphics.Rect();check(scroll!=null&&scroll.getGlobalVisibleRect(controls)&&!android.graphics.Rect.intersects(visible,controls),"QR does not overlap pairing controls at "+scale);
                });
            }
            check(Prefs.of(activity).edit().putInt("ui_scale",100).commit(),"Restore pairing size");test.runOnMainSync(()->{activity.loadSettings(null);activity.build();});test.waitForIdleSync();
            Bitmap[] bitmap={null};test.runOnMainSync(()->{ImageView image=activity.root.findViewWithTag("pairing.qr");check(image!=null,"Rendered QR");bitmap[0]=((BitmapDrawable)image.getDrawable()).getBitmap();});
            int[] pixels=new int[bitmap[0].getWidth()*bitmap[0].getHeight()];bitmap[0].getPixels(pixels,0,bitmap[0].getWidth(),0,0,bitmap[0].getWidth(),bitmap[0].getHeight());
            int width=bitmap[0].getWidth(),height=bitmap[0].getHeight();byte[] frame=Arrays.copyOf(new RGBLuminanceSource(width,height,pixels).getMatrix(),width*height*3/2);
            String rawQr=QrScan.decode(QrScan.reader(),frame,width,height);check(rawQr!=null,"Phone scanner reads the pairing QR");
            PairingQr.Data decoded=PairingQr.decode(rawQr);
            check(decoded.protocolVersion==app.config.version,"QR advertises this TV protocol");
            check(decoded.pin.equals(app.identity.pin)&&decoded.token.equals(app.token),"QR carries this TV's live identity/window");
            new Endpoint(decoded.url,decoded.pin,app.config.port,false);
            Endpoint bootstrap=new Endpoint("https://127.0.0.1:"+app.config.port,app.identity.pin,app.config.port,true);
            new LanClient(bootstrap,app.config,LanClient.certificate(bootstrap,app.config));
            checkOrder(test,activity);
            click(test,activity,"pairing.cancel");bound.add("pairing.cancel");until(()->!app.pairing.isOpen(SystemClock.elapsedRealtime()));
            test.runOnMainSync(()->{app.failed=true;activity.build();});
            checkOrder(test,activity);
            click(test,activity,"pairing.open");until(()->!app.token.isEmpty());String token=app.token,nonce=app.pairing.token();
            check(!app.failed,"Failed connection exposes an explicit retry");
            app.pairing.request(token,"Fixture phone",nonce,SystemClock.elapsedRealtime());
            checkOrder(test,activity);
            click(test,activity,"pairing.reject");bound.add("pairing.reject");until(()->!app.pairing.isOpen(SystemClock.elapsedRealtime()));
            click(test,activity,"pairing.open");until(()->!app.token.isEmpty());String nextToken=app.token;
            app.pairing.request(nextToken,"Fixture phone",nonce,SystemClock.elapsedRealtime());
            click(test,activity,"pairing.approve");bound.add("pairing.approve");until(()->app.pairing.poll(nextToken,nonce,SystemClock.elapsedRealtime())!=null);
            test.runOnMainSync(()->{activity.onTick();check(activity.root.findViewWithTag("pairing.approve")==null&&activity.root.findViewWithTag("pairing.cancel")!=null,"Approval shows waiting/completion state");});
            checkOrder(test,activity);
            Pairing.Grant grant=app.pairing.poll(nextToken,nonce,SystemClock.elapsedRealtime());clientId=grant.id;app.pairing.finish(grant.id,grant.secret,SystemClock.elapsedRealtime());
            checkOrder(test,activity);
            revoke(test,activity,clientId);bound.add("pairing.revoke");String revoked=clientId;until(()->app.pairing.clients().stream().noneMatch(c->c.id.equals(revoked)));clientId=null;
            check(!app.pairing.authenticate(grant.id,grant.secret),"TV revocation applied");
            return bound;
        } finally {
            if(clientId!=null){String id=clientId;for(Pairing.Client client:app.pairing.clients())if(client.id.equals(id))app.pairing.revoke(id);}
            SharedPreferences.Editor restore=prefs.edit();if(hadScale)restore.putInt("ui_scale",savedScale);else restore.remove("ui_scale");
            check(restore.commit(),"Restore original pairing size");
            test.runOnMainSync(activity::finish);test.waitForIdleSync();
        }
    }
    static void run(Instrumentation test) {
        Bundle result=new Bundle();int code=0;SharedPreferences prefs=Prefs.of(test.getTargetContext());Map<String,?> saved=prefs.getAll();
        PairingActivity activity=null;String clientId=null;CompanionApplication app=null;LanConfig shipped=null;
        try {
            check(android.os.Build.HARDWARE.contains("ranchu") || android.os.Build.FINGERPRINT.contains("generic"),"This check is restricted to an owned emulator");
            phase(test,"Pairing bindings");
            for(String language:new String[]{"en","ar"}) {
                check(prefs.edit().putString("locale",language).commit(),"Language prerequisite");
                Set<String> bound=bindings(test);check(bound.size()==5,"All pairing actions have real bindings");
            }
            check(prefs.edit().putString("theme","mihrab").putInt("home_side",0).putInt("ui_scale",100).putString("digits","auto").putBoolean("quick_labels",false).putInt("prayer_offset_2",3).commit(),"Settings prerequisites");
            phase(test,"Actual settings host");
            activity=launch(test);app=(CompanionApplication)activity.getApplication();CompanionApplication host=app;
            check(app.pairing.clients().isEmpty(),"No existing emulator trust may be replaced");app.open();until(()->!host.token.isEmpty());
            LanClient compatible=new LanClient(new Endpoint("https://127.0.0.1:"+app.config.port,app.identity.pin,app.config.port,true),app.config,app.identity.encodedCertificate());
            java.lang.reflect.Field factory=LanClient.class.getDeclaredField("factory");factory.setAccessible(true);
            SSLSocketFactory sockets=(SSLSocketFactory)factory.get(compatible);
            try(SSLSocket socket=(SSLSocket)sockets.createSocket("127.0.0.1",app.config.port)) {
                socket.setSoTimeout(app.config.timeoutMillis);socket.setEnabledProtocols(new String[]{"TLSv1.2"});socket.startHandshake();
                check(socket.getSession().getProtocol().equals("TLSv1.2"),"TLS 1.2 works with the pinned standard trust anchor");
            }
            String nonce=app.pairing.token();
            Map<String,?> beforePair=prefs.getAll();
            JSONObject attempt=Json.object("name","Version fixture").put("nonce",nonce).put("token",app.pairing.token());
            reply(test,app,sockets,1,"pair",attempt,null,403,null);
            reply(test,app,sockets,1,"pair",attempt.put("token",app.token),null,409,"حدّث ميقات على هاتفك");
            check(app.pairing.pending(SystemClock.elapsedRealtime())==null,"Mismatch leaves the pairing window available");
            click(test,activity,"pairing.cancel");click(test,activity,"pairing.open");until(()->!host.token.isEmpty());
            String token=app.token;
            check(compatible.call("POST",compatible.postRoute("pair"),new JSONObject().put("token",token).put("nonce",nonce).put("name","Round-trip fixture"),null).status==200,"Pair request");
            click(test,activity,"pairing.approve");until(()->host.pairing.poll(token,nonce,SystemClock.elapsedRealtime())!=null);
            JSONObject poll=Json.object("token",token).put("nonce",app.pairing.token());
            reply(test,app,sockets,1,"pair-status",poll,null,403,null);
            reply(test,app,sockets,1,"pair-status",poll.put("nonce",nonce),null,409,"حدّث ميقات على هاتفك");
            JSONObject grant=compatible.call("POST",compatible.postRoute("pair-status"),poll,null).body;
            clientId=grant.getString("id");String credential=clientId+"."+grant.getString("secret");
            reply(test,app,sockets,1,"pair-complete",new JSONObject(),clientId+"."+app.pairing.token(),403,null);
            reply(test,app,sockets,1,"pair-complete",new JSONObject(),credential,409,"");
            check(app.pairing.clients().isEmpty() && !app.pairing.authenticate(clientId,grant.getString("secret")),"Mismatched completion preserves the pending grant");
            check(compatible.identity(credential).status==403,"Pending grant denied by the matching TV before completion");
            check(compatible.call("POST",compatible.postRoute("pair-complete"),new JSONObject(),credential).status==200,"Pair completion");
            check(compatible.pairedVersion(credential,"android")==2,"Authenticated v2 pairing");
            phase(test,"Existing grant on a v1 TV");
            PairingActivity pairedTv=activity;test.runOnMainSync(pairedTv::finish);
            until(()->!host.foreground&&!host.listening());
            shipped=host.config;
            host.config=new LanConfig(LanConfig.read(host).put("version",1));
            activity=launch(test);until(host::listening);
            LanClient client=new LanClient(new Endpoint("https://127.0.0.1:"+host.config.port,host.identity.pin,host.config.port,true),host.config,host.identity.encodedCertificate());
            reply(test,app,sockets,2,"adhan-fajr",null,credential,400,null);
            check(client.call("GET","/v1/info",null,credential).status==200,"Authenticated reconnect");
            check(prefs.getAll().equals(beforePair),"Pair/connect never writes settings");
            check(client.call("GET","/v1/remote",null,null).status==403,"Remote capabilities require authentication");
            check(client.call("POST","/v1/command",Json.object("id","device.home").put("value",""),null).status==403,"Commands require authentication");
            phase(test,"Authenticated Remote capabilities");
            JSONObject remote=client.call("GET","/v1/remote",null,credential).body;
            check(remote.getJSONArray("commands").toString().contains("device.home")&&remote.has("inputs"),"Real shell command/input discovery");
            LanClient updater=client;String phoneGrant=credential;
            for(String update:new String[]{"about.check-updates","about.update-staging"}) {
                check(remote.getJSONArray("commands").toString().contains("\""+update+"\""),"Sideloaded TV offers paired updates");
                check(client.call("POST","/v1/command",Json.object("id",update).put("value",""),null).status==403,"TV updates require pairing");
                check(client.call("POST","/v1/command",Json.object("id",update).put("value","custom.apk"),credential).status==400,
                        "A paired phone cannot choose an update source");
            }
            check(remote.getJSONObject("update").getString("state").equals("idle"),"Rejected update started work");
            check(client.call("POST","/v1/command",Json.object("id","about.check-updates").put("value",""),credential).body.getString("status").equals("accepted"),"Update the TV now");
            until(()->host.activity() instanceof AboutActivity);
            until(()->!updater.call("GET","/v1/remote",null,phoneGrant).body.getJSONObject("update").getString("state").equals("idle"));
            android.app.Activity about=host.activity();
            test.runOnMainSync(about::finish);
            until(()->host.activity() instanceof PairingActivity && host.activity().hasWindowFocus());
            host.getSystemService(android.app.job.JobScheduler.class).cancel(tv.miqat.companion.about.UpdateJob.MANUAL);
            tv.miqat.companion.about.UpdateStatus.set(tv.miqat.companion.about.UpdateStatus.State.IDLE);
            check(client.call("POST","/v1/command",Json.object("id","pairing.approve").put("value",""),credential).status==400,"Remote cannot approve pairing");
            check(client.call("POST","/v1/command",Json.object("id","device.inputs").put("value","not-a-discovered-input"),credential).body.getString("status").equals("unavailable"),"Only discovered inputs may launch");
            phase(test,"Home command");
            check(client.call("POST","/v1/command",Json.object("id","device.home").put("value",""),credential).body.getString("status").equals("accepted"),"Authenticated Home command");
            until(()->host.activity() instanceof MainActivity);
            check(prefs.getAll().equals(beforePair),"Remote Home never changes settings");
            android.app.Activity home=host.activity();test.runOnMainSync(home::finish);
            until(()->host.activity() instanceof PairingActivity&&host.activity().hasWindowFocus());
            activity=(PairingActivity)host.activity();until(host::listening);
            check(client.call("POST","/v1/command",Json.object("id","device.inputs").put("value",""),credential).body.getString("status").equals("accepted"),"Authenticated input chooser");
            until(()->host.activity() instanceof InputsActivity);
            android.app.Activity chooser=host.activity();test.runOnMainSync(chooser::finish);until(()->host.activity() instanceof PairingActivity);
            check(client.call("POST","/v1/command",Json.object("id","tests.cancel").put("value",""),credential).body.getString("status").equals("accepted"),"Preview Stop is safe while idle");
            phase(test,"Preview command");
            check(prefs.edit().remove(Prefs.SCHEDULED_ALERTS).putInt("test_prayer", PrayerDay.ASR).putInt(Prefs.ADHAN_VOLUME, 0).commit(), "Silent paired Asr preview with existing settings");
            JSONObject prior = client.call("GET","/v1/settings",null,credential).body.getJSONObject("values");
            check("true".equals(prior.getString("reminders.enabled")), "The v1 master reflects the default on existing TVs");
            JSONObject paused = client.call("POST","/v1/settings",new JSONObject().put("expected",prior)
                .put("changes",Json.object("reminders.enabled","false")),credential).body;
            check("saved".equals(paused.getString("status")) && !Prefs.scheduledAlerts(app), "A paired phone pauses scheduled alerts");
            check(client.call("POST","/v1/command",Json.object("id","tests.adhan-short").put("value",""),credential).body.getString("status").equals("accepted"),"Companion preview accepted");
            until(()->host.activity() instanceof AdhanPreviewActivity);
            check(host.activity().getIntent().getIntExtra("prayer",-1)==PrayerDay.ASR,"Paired preview follows the TV test prayer");
            check("adhan".equals(client.call("GET","/v1/remote",null,credential).body.getJSONObject("media").getString("kind")),
                "The paired preview appears as remote Adhan media");
            check(client.call("POST","/v1/command",Json.object("id","device.home").put("value",""),credential).body.getString("status").equals("busy"),"Active adhan owns navigation");
            check(client.call("POST","/v1/command",Json.object("id","tests.cancel").put("value",""),credential).body.getString("status").equals("accepted"),"Explicit preview Stop accepted");
            until(()->host.activity() instanceof PairingActivity);


            phase(test,"Settings/lifecycle/revocation");
            check(prefs.edit().putString("city","cairo").remove("method").commit(),"Native City default fixture");
            JSONObject snapshot=client.call("GET","/v1/settings",null,credential).body,base=snapshot.getJSONObject("values");
            check("false".equals(base.getString("reminders.enabled")), "Explicit preview preserves the paused schedule");
            check(base.getString("display.digits").equals(Screen.loadText(app).ar?"eastern":"western"),"Automatic projects the current script for v1 phones");
            check(base.getString("prayer.method").equals("EGYPTIAN"),"Paired comparison sees the concrete city method");
            check(client.call("POST","/v1/settings",new JSONObject().put("expected",base).put("changes",Json.object("prayer.method","city-default")),credential).status==400,"Android v1 accepts concrete methods only");
            check(base.getString("display.size").equals("100"),"Actual settings read");
            check(base.getString("display.bar-timeout").equals(String.valueOf(Prefs.dockTimeout(app))),"Native prayer bar timeout is offered");
            check(client.call("POST","/v1/settings",new JSONObject().put("expected",base).put("changes",Json.object("display.bar-timeout","20")),credential).body.getString("status").equals("saved")
                && Prefs.dockTimeout(app)==20,"Companion saves the native prayer bar timeout");
            base=client.call("GET","/v1/settings",null,credential).body.getJSONObject("values");
            check(base.getString("display.bar-timeout").equals("20") && client.call("POST","/v1/settings",new JSONObject().put("expected",base).put("changes",Json.object("display.bar-timeout","15")),credential).status==400
                && Prefs.dockTimeout(app)==20,"Only catalog prayer bar timeouts are accepted");
            check(base.getString("prayer.zone").equals(Prefs.zoneChoice(app)),"Paired time zone matches the native choice");
            check(client.call("POST","/v1/settings",new JSONObject().put("expected",base).put("changes",Json.object("prayer.zone","345")),credential).body.getString("status").equals("saved")
                &&Prefs.zone(app).getRawOffset()==345*60000,"Paired quarter-hour offset reaches the native prayer clock");
            base=client.call("GET","/v1/settings",null,credential).body.getJSONObject("values");
            check(base.getString("prayer.zone").equals("345")&&client.call("POST","/v1/settings",new JSONObject().put("expected",base).put("changes",Json.object("prayer.zone","346")),credential).status==400,"Paired zone rejects non-catalog offsets");
            check(base.getString("appearance.mihrab-opacity").equals("85"),"New opacity default is offered");
            check(client.call("POST","/v1/settings",new JSONObject().put("expected",base).put("changes",Json.object("appearance.mihrab-opacity","70")),credential).body.getString("status").equals("saved")&&Prefs.of(app).getInt("mihrab_opacity",0)==70,"Opacity persists through actual companion adapter");
            base=client.call("GET","/v1/settings",null,credential).body.getJSONObject("values");
            check("auto".equals(prefs.getString("digits","")),"An unrelated paired edit preserves automatic digits");
            for(String mode:new String[]{"eastern","western"}) {
                JSONObject reply=client.call("POST","/v1/settings",new JSONObject().put("expected",base)
                    .put("changes",Json.object("display.digits",mode)),credential).body;
                check("saved".equals(reply.getString("status"))&&mode.equals(prefs.getString("digits","")),"Paired phones still save "+mode);
                base=reply.getJSONObject("values");
                check(mode.equals(base.getString("display.digits")),"Explicit digits round-trip through v1");
            }
            check(client.call("POST","/v1/settings",new JSONObject().put("expected",base).put("changes",Json.object("appearance.mihrab-opacity","86")),credential).status==400,"Off-step opacity rejected");
            check(client.call("POST","/v1/settings",new JSONObject().put("expected",base).put("changes",Json.object("reminders.volume","71")),credential).status==400,"Off-step Adhan volume rejected");
            check(client.call("POST","/v1/settings",new JSONObject().put("expected",base).put("changes",Json.object("reminders.volume","70")),credential).body.getString("status").equals("saved")
                &&Prefs.adhanVolume(app)==70,"Adhan volume updates the same preference as the native row");
            base=client.call("GET","/v1/settings",null,credential).body.getJSONObject("values");

            JSONObject edit=new JSONObject().put("expected",base).put("changes",Json.object("display.size","110"));
            check(client.call("POST","/v1/settings",edit,credential).body.getString("status").equals("saved")&&Prefs.uiScale(app)==110,"Actual settings apply");
            check(client.call("POST","/v1/settings",edit,credential).body.getString("status").equals("conflict")&&Prefs.uiScale(app)==110,"Stale edit rejected");
            base=client.call("GET","/v1/settings",null,credential).body.getJSONObject("values");
            check(prefs.edit().putBoolean("quick_labels",true).commit(),"Concurrent unrelated TV edit");
            check(client.call("POST","/v1/settings",new JSONObject().put("expected",base).put("changes",Json.object("display.size","120")),credential).body.getString("status").equals("saved"),"Independent patch saves");
            check(Prefs.quickLabels(app)&&Prefs.prayerOffset(app,2)==3&&!prefs.contains("method"),"Unrelated TV settings and City default preserved");
            check(!CustomAdhan.active(app,false),"Recording test requires a disposable TV profile");
            java.io.File audio=java.io.File.createTempFile("sync-audio-", ".mp3",app.getCacheDir());
            try {
                try(java.io.InputStream in=app.getAssets().open("adhan/almalki.mp3")){
                    java.nio.file.Files.copy(in,audio.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                FutureTask<Void> overlap=new FutureTask<>(()->{
                    for(String slot:new String[]{"adhan-default","adhan-fajr"})reply(test,host,sockets,2,slot,null,credential,200,null);
                    return null;
                });
                try(InputStream first=new FileInputStream(audio){
                    @Override public int read(byte[] bytes,int offset,int length)throws IOException {
                        overlap.run();
                        return super.read(bytes,offset,length);
                    }
                }){
                    java.lang.reflect.Field settings=CompanionApplication.class.getDeclaredField("settings");
                    settings.setAccessible(true);
                    check(((CompanionSettings)settings.get(host)).recording(false,first,(int)audio.length(),false)==null,"Incompatible recording stays unsaved");
                    overlap.get(2,java.util.concurrent.TimeUnit.SECONDS);
                }
                String unauthorized=credential.substring(0,credential.length()-1)+(credential.endsWith("A")?"B":"A");
                try {
                    check(client.recording(false,audio,unauthorized).status==403,"Unapproved upload is denied");
                } catch(java.io.IOException closedBeforeBody) {
                    // The TV may close the TLS connection while the rejected sender is still writing.
                }
                check(!CustomAdhan.active(app,false),"Only an approved phone can upload audio");
                java.util.List<Integer> transfer = new java.util.ArrayList<>();
                check(client.recording(false,audio,credential,transfer::add).body.getString("status").equals("saved"),
                    "An approved phone can store a playable recording");
                check(transfer.size() > 1 && transfer.get(0) < 100
                    && transfer.get(transfer.size() - 1) == 100
                    && transfer.equals(transfer.stream().distinct().sorted().collect(java.util.stream.Collectors.toList())),
                    "Recording progress follows the actual bytes sent");
                check(java.nio.file.Files.size(CustomAdhan.file(app,false).toPath())==audio.length()
                    && client.call("GET","/v1/settings",null,credential).body.getBoolean("customAdhanDefault"),
                    "The uploaded recording is the active general Adhan");
                java.nio.file.Files.write(audio.toPath(),new byte[]{1,2,3,4});
                check(client.recording(false,audio,credential).status>=400
                    && java.nio.file.Files.size(CustomAdhan.file(app,false).toPath())>4,
                    "Invalid recording leaves the previous audio in use");
                JSONObject current=client.call("GET","/v1/settings",null,credential).body.getJSONObject("values");
                check(client.call("POST","/v1/settings",new JSONObject().put("expected",current)
                    .put("changes",Json.object("reminders.voice",current.getString("reminders.voice"))),credential)
                    .body.getString("status").equals("saved")&&!CustomAdhan.active(app,false),
                    "Choosing a bundled voice switches away from the uploaded recording");
            } finally {
                java.nio.file.Files.deleteIfExists(audio.toPath());
                CustomAdhan.clear(app,false);
            }
            base=client.call("GET","/v1/settings",null,credential).body.getJSONObject("values");prefs.edit().putInt("home_side",1).commit();
            check(client.call("POST","/v1/settings",new JSONObject().put("expected",base).put("changes",Json.object("appearance.background","solid")),credential).body.getString("status").equals("conflict"),"Appearance group conflict");
            check(client.call("POST","/v1/settings",new JSONObject().put("expected",base).put("changes",Json.object("display.size","111")),credential).status==400&&Prefs.uiScale(app)==120,"Invalid numeric boundary cannot change storage");
            check(prefs.edit().putString("background", "theme").remove("lighting").commit(), "Use the theme's background and lighting");
            base = client.call("GET", "/v1/settings", null, credential).body.getJSONObject("values");
            JSONObject custom = Json.object("appearance.theme", "custom")
                .put("appearance.custom-theme", "{\"version\":1,\"background\":\"solid\",\"lighting\":35.0}");
            JSONObject applied = client.call("POST", "/v1/settings", new JSONObject().put("expected", base).put("changes", custom), credential).body;
            check("saved".equals(applied.getString("status")), "A paired phone can apply a custom theme with integral decimal lighting");
            JSONObject reloaded = client.call("GET", "/v1/settings", null, credential).body.getJSONObject("values");
            String savedTheme = prefs.getString("theme_json", "");
            check("custom".equals(reloaded.getString("appearance.theme"))
                && savedTheme.equals(reloaded.getString("appearance.custom-theme")), "The paired phone reads the saved custom theme");
            check(Integer.valueOf(35).equals(ThemeSpec.checked(savedTheme).getLighting()), "Saved lighting is accepted by the native theme reader");
            Appearance.Style style = Appearance.style(app, Appearance.saved(app), prefs.getInt("lighting", -1));
            check(style.lighting == 35 && "solid".equals(style.mode), "The native appearance loads the paired custom theme from storage");
            String strictTheme = "{\n  \"lighting\" : 40, \"background\" : \"solid\", \"version\" : 1\n}";
            custom.put("appearance.custom-theme", strictTheme);
            applied = client.call("POST", "/v1/settings", new JSONObject().put("expected", reloaded).put("changes", custom), credential).body;
            check("saved".equals(applied.getString("status")), "A paired phone can apply a theme with integer tokens");
            reloaded = client.call("GET", "/v1/settings", null, credential).body.getJSONObject("values");
            check("custom".equals(reloaded.getString("appearance.theme"))
                && strictTheme.equals(reloaded.getString("appearance.custom-theme"))
                && strictTheme.equals(prefs.getString("theme_json", "")),
                "A fresh read preserves the submitted theme text for paired phones comparing the original value");
            test.getTargetContext().startActivity(new Intent(test.getContext(), UiContractAppFixture.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_HISTORY));
            until(()->!host.foreground&&!host.listening());
            PairingActivity closing=activity;test.runOnMainSync(closing::finish);activity=null;
            try{client.call("GET","/v1/info",null,credential);throw new AssertionError("Listener survived app backgrounding");}catch(java.io.IOException expected){}
            host.config=shipped;
            check(prefs.edit().putString("locale","en").commit(),"English version fixture");
            activity=launch(test);until(host::listening);
            base=compatible.call("GET","/v1/settings",null,credential).body.getJSONObject("values");
            check(base.getString("prayer.method").equals("city-default")&&base.getString("display.digits").equals("western"),
                "Upgraded TV reports the stored choices");
            check(compatible.call("POST","/v2/settings",new JSONObject().put("expected",base).put("changes",Json.object("prayer.location","makkah")),credential).body.getString("status").equals("saved"),"City apply");
            check(Prefs.city(app).id.equals("makkah")&&Prefs.method(app)==PrayerMethod.UMM_AL_QURA&&Prefs.prayerOffset(app,2)==3,"TV owns dependent defaults");
            base=compatible.call("GET","/v1/settings",null,credential).body.getJSONObject("values");
            check(!prefs.contains("method")&&base.getString("prayer.method").equals("city-default"),"Paired city change preserves City default");
            check(prefs.edit().putString("city","cairo").putString("madhab","hanafi").commit(),"City default with a selected Asr school");
            base=compatible.call("GET","/v1/settings",null,credential).body.getJSONObject("values");
            JSONObject locationSync=Json.object("prayer.location","makkah").put("prayer.method",base.getString("prayer.method"))
                .put("prayer.asr",base.getString("prayer.asr"));
            JSONObject synced=compatible.call("POST","/v2/settings",new JSONObject().put("expected",base).put("changes",locationSync),credential).body;
            base=synced.getJSONObject("values");
            check(synced.getString("status").equals("saved")&&base.getString("prayer.location").equals("makkah")
                &&base.getString("prayer.method").equals("city-default")&&!prefs.contains("method")
                &&base.getString("prayer.asr").equals("hanafi"),"Location-only sync follows the city recommendation and keeps the TV Asr school");
            check(compatible.call("POST","/v2/settings",new JSONObject().put("expected",base).put("changes",Json.object("prayer.method","UMM_AL_QURA")),credential).body.getString("status").equals("saved")
                &&"UMM_AL_QURA".equals(prefs.getString("method",null)),"Explicit paired write overrides City default even when the recommendation matches");
            check(prefs.edit().putString("city","cairo").putString("method","EGYPTIAN").commit(),"Fixed TV method fixture");
            base=compatible.call("GET","/v1/settings",null,credential).body.getJSONObject("values");
            JSONObject fixed=Json.object("prayer.location","makkah").put("prayer.method","EGYPTIAN").put("prayer.asr","hanafi");
            check(compatible.call("POST","/v2/settings",new JSONObject().put("expected",base).put("changes",fixed),credential).body.getString("status").equals("saved")
                &&Prefs.city(app).id.equals("makkah")&&"EGYPTIAN".equals(prefs.getString("method",null)),"Location-only sync keeps a fixed TV method");
            check(prefs.edit().putString("city","cairo").remove("method").putString("madhab","shafi").commit(),"City default calculation sync fixture");
            base=compatible.call("GET","/v1/settings",null,credential).body.getJSONObject("values");
            check(compatible.call("POST","/v2/settings",new JSONObject().put("expected",base).put("changes",fixed),credential).body.getString("status").equals("saved")
                &&"EGYPTIAN".equals(prefs.getString("method",null))&&Prefs.madhab(app)==com.batoulapps.adhan.Madhab.HANAFI,
                "Paired city and Asr change applies the supplied calculation settings");
            check(prefs.edit().putString("city","cairo").remove("method").putInt("hijri_offset",0).commit(),"City default with a Hijri adjustment sync fixture");
            base=compatible.call("GET","/v1/settings",null,credential).body.getJSONObject("values");
            JSONObject calculationSync=Json.object("prayer.location","makkah").put("prayer.method","EGYPTIAN")
                .put("prayer.asr",base.getString("prayer.asr")).put("prayer.hijri","1");
            synced=compatible.call("POST","/v2/settings",new JSONObject().put("expected",base).put("changes",calculationSync),credential).body;
            base=synced.getJSONObject("values");
            check(synced.getString("status").equals("saved")&&base.getString("prayer.location").equals("makkah")
                &&base.getString("prayer.method").equals("EGYPTIAN")&&"EGYPTIAN".equals(prefs.getString("method",null))
                &&base.getString("prayer.asr").equals("hanafi")&&base.getString("prayer.hijri").equals("1"),
                "Paired city and Hijri change applies the supplied calculation settings");
            check(prefs.edit().putString("city","cairo").remove("method").putInt("hijri_offset",0).commit(),"City default with unchanged Hijri fixture");
            base=compatible.call("GET","/v1/settings",null,credential).body.getJSONObject("values");
            JSONObject matchingCalculation=Json.object("prayer.location","makkah").put("prayer.method","EGYPTIAN")
                .put("prayer.asr",base.getString("prayer.asr")).put("prayer.hijri",base.getString("prayer.hijri"));
            JSONObject matchingEdit=new JSONObject().put("expected",base).put("changes",matchingCalculation);
            check(prefs.edit().putInt("hijri_offset",1).commit(),"Concurrent Hijri edit");
            JSONObject conflict=compatible.call("POST","/v2/settings",matchingEdit,credential).body;
            check(conflict.getString("status").equals("conflict")&&conflict.getJSONArray("conflicts").getString(0).equals("prayer.hijri")
                &&Prefs.city(app).id.equals("cairo")&&!prefs.contains("method")&&Prefs.hijriOffset(app)==1,"A stale Hijri baseline cannot fix the method or change the city");
            check(prefs.edit().putInt("hijri_offset",0).commit(),"Restore the matching Hijri value");
            synced=compatible.call("POST","/v2/settings",matchingEdit,credential).body;
            base=synced.getJSONObject("values");
            check(synced.getString("status").equals("saved")&&base.getString("prayer.location").equals("makkah")
                &&"EGYPTIAN".equals(prefs.getString("method",null))&&base.getString("prayer.hijri").equals("0"),
                "Explicit calculation with an unchanged Hijri offset");
            check(prefs.edit().putString("city","cairo").remove("method").commit(),"City default with explicit sync method fixture");
            base=compatible.call("GET","/v1/settings",null,credential).body.getJSONObject("values");
            JSONObject overrides=Json.object("prayer.location","makkah").put("prayer.method","KARACHI").put("prayer.asr","hanafi");
            check(compatible.call("POST","/v2/settings",new JSONObject().put("expected",base).put("changes",overrides),credential).body.getString("status").equals("saved")
                &&Prefs.method(app)==PrayerMethod.KARACHI,"Paired city and method patch honors explicit overrides");
            base=compatible.call("GET","/v1/settings",null,credential).body.getJSONObject("values");
            check(compatible.call("POST","/v2/settings",new JSONObject().put("expected",base).put("changes",Json.object("prayer.location","cairo")),credential).body.getString("status").equals("saved")
                &&Prefs.method(app)==PrayerMethod.KARACHI&&Prefs.madhab(app)==com.batoulapps.adhan.Madhab.HANAFI,"City-only edits preserve both choices");
            base=compatible.call("GET","/v1/settings",null,credential).body.getJSONObject("values");
            JSONObject defaults=Json.object("prayer.method","city-default").put("display.digits","auto");
            synced=compatible.call("POST","/v2/settings",new JSONObject().put("expected",base).put("changes",defaults),credential).body;
            check("saved".equals(synced.getString("status"))&&!prefs.contains("method")&&Prefs.method(app)==PrayerMethod.EGYPTIAN
                &&"auto".equals(prefs.getString("digits",null))&&Prefs.prayerOffset(app,2)==3&&Prefs.quickLabels(app),"Restore both automatic choices");
            base=compatible.call("GET","/v1/settings",null,credential).body.getJSONObject("values");
            check("city-default".equals(base.getString("prayer.method"))&&"auto".equals(base.getString("display.digits")),"Read stored choices");
            Map<String,?> beforeMismatch=prefs.getAll();
            JSONObject update=Json.object("expected",Json.object("display.size","120")).put("changes",Json.object("display.size","100"));
            reply(test,host,sockets,1,"settings",Json.object("changes",Json.object("display.size","100")),credential,400,null);
            reply(test,host,sockets,1,"settings",new JSONObject(update.toString()).put("changes",Json.object("display.size","large")),credential,400,null);
            UpdateVisitDeviceCheck.cover(test,activity);
            try { reply(test,host,sockets,1,"settings",update,credential,409,null); }
            finally { DeviceTestSettings.shell(test,"input keyevent KEYCODE_BACK");until(activity::hasWindowFocus); }
            long pairingRevision=host.pairing.revision(SystemClock.elapsedRealtime());
            android.app.Activity buttons=test.startActivitySync(new Intent(host,RemoteButtonsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                until(()->host.pairing.revision(SystemClock.elapsedRealtime())!=pairingRevision);
                reply(test,host,sockets,1,"settings",update,credential,409,"Update Miqat on your phone");
            } finally { test.runOnMainSync(buttons::finish);test.waitForIdleSync(); }
            check(beforeMismatch.equals(prefs.getAll()),"Incompatible sync preserves TV settings");
            PairingActivity paired=activity;
            for(int scale:new int[]{80,100,150}) {
                click(test,paired,"pairing.open");until(()->!host.token.isEmpty());click(test,paired,"pairing.cancel");
                check(prefs.edit().putInt("ui_scale",scale).commit(),"Paired screen size");
                test.runOnMainSync(()->{paired.loadSettings(null);paired.build();});test.waitForIdleSync();
                FutureTask<View> capture=new FutureTask<>(paired::getCurrentFocus);
                test.runOnMainSync(capture);
                View focused=capture.get();
                test.runOnMainSync(()->check(focused!=null&&("pairing.open".equals(focused.getTag())||"pairing.revoke".equals(focused.getTag())),"Paired control has focus at "+scale));
                observeNotice(test,()->{
                    check(client.pairedVersion(credential,"android")==2,"Existing grant discovers the updated TV");
                    return null;
                },"Update Miqat on your phone","info");
                test.runOnMainSync(()->check(paired.hasWindowFocus()&&paired.getCurrentFocus()==focused,"Update notice preserves D-pad focus at "+scale));
            }
            revoke(test,activity,clientId);until(()->host.pairing.clients().isEmpty());clientId=null;
            reply(test,host,sockets,1,"settings",update,credential,403,null);
            check(client.call("GET","/v1/settings",null,credential).status==403,"Revocation protects real settings");
            result.putString("stream","PASS: bilingual TV pairing controls, QR decode and scoped protocol mismatch notices; real pinned-TLS settings read/apply, defaults, conflicts, preservation, foreground-only listener and revocation (owned TV emulator)\n");code=-1;
        } catch(Throwable error){result.putString("stream",android.util.Log.getStackTraceString(error));}
        finally {
            if(shipped!=null)app.config=shipped;
            if(app!=null&&clientId!=null)try{app.pairing.revoke(clientId);}catch(Exception ignored){}
            if(activity!=null){PairingActivity close=activity;test.runOnMainSync(close::finish);}
            SharedPreferences.Editor restore=prefs.edit().clear();
            for(Map.Entry<String,?> entry:saved.entrySet()){Object v=entry.getValue();String k=entry.getKey();if(v instanceof String)restore.putString(k,(String)v);else if(v instanceof Integer)restore.putInt(k,(Integer)v);else if(v instanceof Boolean)restore.putBoolean(k,(Boolean)v);else if(v instanceof Long)restore.putLong(k,(Long)v);else if(v instanceof Float)restore.putFloat(k,(Float)v);}
            restore.commit();
        }
        test.finish(code,result);
    }
    /** Bounded second-emulator host; fixture approval is injected through the TV UI, never a LAN route. */
    static void host(Instrumentation test) {
        Bundle result=new Bundle();int code=0;PairingActivity activity=null;CompanionApplication app=null;
        SharedPreferences prefs=Prefs.of(test.getTargetContext());Map<String,?> saved=prefs.getAll();
        java.io.File qr=new java.io.File(test.getTargetContext().getFilesDir(),"companion-host-qr.json"),stop=new java.io.File(test.getTargetContext().getFilesDir(),"companion-host-stop");
        android.app.job.JobScheduler jobs=test.getTargetContext().getSystemService(android.app.job.JobScheduler.class);
        int updateJob=tv.miqat.companion.about.UpdateJob.MANUAL;
        boolean empty=jobs.getPendingJob(updateJob)==null;
        try {
            check(empty,"Host requires an empty update queue");
            check(android.os.Build.HARDWARE.contains("ranchu") || android.os.Build.FINGERPRINT.contains("generic"),"Emulator host only");
            check(!qr.exists()&&!stop.exists(),"No stale host fixture may be replaced");
            check(prefs.edit().putString("locale","en").putInt("ui_scale",100).putInt("home_side",0).putString("theme","mihrab")
                .putString("city","cairo").remove("method").putString("madhab","hanafi").putInt("hijri_offset",0).commit(),"Host prerequisites");
            activity=launch(test);app=(CompanionApplication)activity.getApplication();CompanionApplication ready=app;
            check(app.pairing.clients().isEmpty(),"Host requires fresh emulator trust");app.open();until(()->!ready.token.isEmpty());
            JSONObject payload=new JSONObject().put("type","miqat-tv-pair").put("version",app.config.qrVersion).put("protocolVersion",app.config.version).put("url",app.endpoint()).put("pin",app.identity.pin)
                .put("token",app.token);
            try(java.io.FileOutputStream out=new java.io.FileOutputStream(qr)){out.write(payload.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));out.getFD().sync();}
            Bundle status=new Bundle();status.putString("stream","READY: owned TV emulator host; fixture-only approval; 180-second maximum\n");test.sendStatus(0,status);
            long deadline=SystemClock.elapsedRealtime()+180000;
            while(SystemClock.elapsedRealtime()<deadline&&!stop.exists()) {
                Pairing.Pending pending=app.pairing.pending(SystemClock.elapsedRealtime());
                if(pending!=null&&pending.name.equals("Companion integration fixture")&&!app.pairing.approved(SystemClock.elapsedRealtime()))click(test,activity,"pairing.approve");
                SystemClock.sleep(150);
            }
            check(stop.exists(),"Phone bridge check did not finish within the bounded host window");
            check(app.activity()==activity && activity.hasWindowFocus(),"TV pairing screen lost focus during the paired update");
            result.putString("stream","PASS: owned-emulator TV host completed; fixture approval was injected, not physical remote acceptance\n");code=-1;
        }catch(Throwable failure){result.putString("stream",android.util.Log.getStackTraceString(failure));}
        finally {
            if(app!=null&&app.pairing!=null)try{for(Pairing.Client client:app.pairing.clients())if(client.name.equals("Companion integration fixture"))app.pairing.revoke(client.id);app.cancel();}catch(Exception cleanup){code=0;result.putString("stream","Host credential cleanup failed\n");}
            if(activity!=null){PairingActivity close=activity;test.runOnMainSync(close::finish);}
            if(empty)jobs.cancel(updateJob);
            qr.delete();stop.delete();SharedPreferences.Editor restore=prefs.edit().clear();
            for(Map.Entry<String,?> entry:saved.entrySet()){Object v=entry.getValue();String k=entry.getKey();if(v instanceof String)restore.putString(k,(String)v);else if(v instanceof Integer)restore.putInt(k,(Integer)v);else if(v instanceof Boolean)restore.putBoolean(k,(Boolean)v);else if(v instanceof Long)restore.putLong(k,(Long)v);else if(v instanceof Float)restore.putFloat(k,(Float)v);}
            if(!restore.commit()){code=0;result.putString("stream","Host preferences could not be restored\n");}
        }
        test.finish(code,result);
    }
}
