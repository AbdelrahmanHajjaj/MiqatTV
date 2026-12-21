package tv.miqat.companion;

import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;
import org.json.JSONObject;
import tv.miqat.companion.lan.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Supplier;

/** Owned phone emulator against an Android app or native LG fixture. No physical camera/remote/TV evidence. */
@SuppressWarnings("deprecation")
final class LiveUiCheck {
    private static final long UI_TIMEOUT_MS = 25_000;
    static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    static void until(Callable<Boolean> condition) throws Exception {
        until(condition, () -> "Phone integration timed out");
    }

    static void until(Callable<Boolean> condition, Supplier<String> timeoutMessage) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + UI_TIMEOUT_MS;
        while (!condition.call()) {
            if (SystemClock.elapsedRealtime() >= deadline) throw new AssertionError(timeoutMessage.get());
            SystemClock.sleep(50);
        }
    }
    static void untilUi(Instrumentation test,Callable<Boolean> condition)throws Exception {
        until(()->{boolean[] value={false};Throwable[] failure={null};test.runOnMainSync(()->{try{value[0]=condition.call();}catch(Throwable error){failure[0]=error;}});if(failure[0]!=null)throw new AssertionError(failure[0]);return value[0];});
    }
    static void returnFromSettings(Instrumentation test, MainActivity phone) throws Exception {
        PhoneUiCheck.on(test, () -> phone.startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)));
        untilUi(test, () -> !phone.phoneForeground);
        var automation = test.getUiAutomation();
        until(() -> {
            var window = automation.getRootInActiveWindow();
            if (window == null) return false;
            try {
                return "com.android.settings".equals(String.valueOf(window.getPackageName()));
            } finally {
                window.recycle();
            }
        }, () -> "Android Settings did not take focus");
        automation.waitForIdle(300, 5000);
        key(test, android.view.KeyEvent.KEYCODE_BACK);
        untilUi(test, () -> phone.phoneForeground && phone.hasWindowFocus());
    }
    static void key(Instrumentation test, int code) {
        long down = SystemClock.uptimeMillis();
        android.app.UiAutomation input = test.getUiAutomation();
        // UiAutomation waits for window surface operations before dispatching input.
        check(input.injectInputEvent(new android.view.KeyEvent(down, down,
                android.view.KeyEvent.ACTION_DOWN, code, 0), true), "Key down was not injected");
        check(input.injectInputEvent(new android.view.KeyEvent(down, SystemClock.uptimeMillis(),
                android.view.KeyEvent.ACTION_UP, code, 0), true), "Key up was not injected");
    }
    static MainActivity launch(Instrumentation test) throws Exception {
        android.content.Context c = test.getTargetContext();
        PhoneRuntimeCheck.shell(test, "input keyevent KEYCODE_WAKEUP");
        PhoneRuntimeCheck.shell(test, "wm dismiss-keyguard");
        PhoneRuntimeCheck.await(
                test,
                () ->
                        c.getSystemService(android.os.PowerManager.class).isInteractive()
                                && !c.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked(),
                5000,
                "Unlock the owned emulator before opening the test UI");
        Instrumentation.ActivityMonitor monitor =
                test.addMonitor(MainActivity.class.getName(), null, false);
        MainActivity a;
        try {
            // Own a new fixture task; launcher reuse does not notify ActivityMonitor.
            PhoneRuntimeCheck.shell(test, "am start --activity-multiple-task -n tv.miqat.companion/.MainActivity");
            a = (MainActivity) test.waitForMonitorWithTimeout(monitor, UI_TIMEOUT_MS);
            CompanionCheck.check(a != null, "Fixture activity did not open after unlock");
            try {
                MainActivity first = a;
                PhoneRuntimeCheck.await(test, () -> first.hasWindowFocus() || first.isDestroyed(),
                        5000, "Fixture activity did not gain window focus");
                // A configuration change can replace the first activity during a language switch.
                if (first.isDestroyed()) {
                    MainActivity replacement = (MainActivity) test.waitForMonitorWithTimeout(monitor, UI_TIMEOUT_MS);
                    CompanionCheck.check(replacement != null, "Fixture activity was destroyed without replacement");
                    a = replacement;
                    PhoneRuntimeCheck.await(test, a::hasWindowFocus, 5000, "Replacement did not gain window focus");
                }
            } catch (AssertionError failure) {
                throw new AssertionError("Fixture focus: active=" + PhoneRuntimeCheck.activePackage(test)
                        + ", dialog=" + focusDialog(test)
                        + ", foreground=" + a.phoneForeground + ", destroyed=" + a.isDestroyed()
                        + ", interactive=" + c.getSystemService(android.os.PowerManager.class).isInteractive()
                        + ", locked=" + c.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked(), failure);
            }
            return a;
        } finally {
            test.removeMonitor(monitor);
        }
    }

    static void confirmDialog(Instrumentation test, String message, String label) throws Exception {
        var automation = test.getUiAutomation();
        var service = automation.getServiceInfo();
        service.flags |= android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        automation.setServiceInfo(service);
        until(() -> {
            var root = automation.getRootInActiveWindow();
            if (root == null) return false;
            var text = PhonePresentationCheck.find(root, message, false);
            var button = PhonePresentationCheck.find(root, "android:id/button1", true);
            try {
                return test.getTargetContext().getPackageName().equals(String.valueOf(root.getPackageName()))
                        && text != null && message.equals(String.valueOf(text.getText())) && button != null && button.isEnabled()
                        && label.equalsIgnoreCase(String.valueOf(button.getText()))
                        && button.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK);
            } finally {
                if (button != null) button.recycle();
                if (text != null) text.recycle();
                root.recycle();
            }
        }, () -> "Expected dialog was not confirmed. Active dialog: " + focusDialog(test));
    }

    private static String focusDialog(Instrumentation test) {
        android.view.accessibility.AccessibilityNodeInfo root = test.getUiAutomation().getRootInActiveWindow();
        if (root == null) return "none";
        try {
            StringBuilder text = new StringBuilder();
            for (String id : new String[] {"android:id/alertTitle", "android:id/message"}) {
                for (android.view.accessibility.AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByViewId(id)) {
                    if (node.getText() != null) text.append(node.getText()).append("; ");
                    node.recycle();
                }
            }
            return text.toString();
        } finally {
            root.recycle();
        }
    }

    static void click(Instrumentation test,MainActivity a,String tag){test.runOnMainSync(()->{View control=a.getWindow().getDecorView().findViewWithTag(tag);check(control!=null&&control.isEnabled(),"Missing enabled phone control: "+tag);control.performClick();});}
    private static void lgPreview(Instrumentation test, MainActivity a, int color, String clock) throws Exception {
        test.runOnMainSync(() -> a.settingsUi.openSection("appearance"));
        untilUi(test, () -> a.body.findViewWithTag("appearance-preview").getWidth() > 0);
        PhoneUiCheck.on(test, () -> {
            View preview = a.body.findViewWithTag("appearance-preview");
            Bitmap pixels = Bitmap.createBitmap(preview.getWidth(), preview.getHeight(), Bitmap.Config.ARGB_8888);
            java.util.List<String> labels = new java.util.ArrayList<>();
            preview.draw(new Canvas(pixels) {
                @Override public void drawText(String text, float x, float y, Paint paint) {
                    labels.add(text);
                    super.drawText(text, x, y, paint);
                }
            });
            check(labels.contains(clock), "LG preview clock " + labels);
            check(pixels.getPixel(preview.getWidth()/2, preview.getHeight()/5) == color, "LG preview palette");
        });
    }

    static void run(Instrumentation test,String expectedProfile)throws Exception {
        check(android.os.Build.HARDWARE.contains("ranchu")||android.os.Build.FINGERPRINT.contains("generic"),"Owned emulator only");
        android.content.Context context=test.getTargetContext();Phones store=new Phones(context);check(store.read().isEmpty(),"Fresh companion emulator trust required");
        File qrFile=new File(context.getFilesDir(),"companion-live-qr.json"),ready=new File(context.getFilesDir(),"companion-ui-offline-ready"),go=new File(context.getFilesDir(),"companion-ui-offline-go");
        check(!ready.exists()&&!go.exists(),"No stale bridge phase may be reused");
        String qr=new String(Files.readAllBytes(qrFile.toPath()),StandardCharsets.UTF_8);String pin=PairingQr.isCompact(qr)?PairingQr.decode(qr).pin:Json.string(Json.read(qr),"pin");
        MainActivity[] current={null};String previous=context.getSharedPreferences("companion",0).getString("language","system");
        String previousName=context.getSharedPreferences("companion",0).getString("phone-name",null);
        try {
            context.getSharedPreferences("companion",0).edit().putString("language","en").putString("phone-name","Companion integration fixture").commit();
            MainActivity a=launch(test);current[0]=a;test.runOnMainSync(()->a.pairingUi.beginPairing(qr));
            untilUi(test,()->a.real()!=null&&!a.networkBusy&&a.page.equals("overview"));
            check(a.settingsUi.snapshot==null&&a.real().needsRefresh,"Pairing must not read/upload settings");
            Phones.Phone phone=store.read().get(0);check(!phone.pending&&phone.pin.equals(pin),"Encrypted confirmed grant");
            check(phone.profile.equals(expectedProfile),"Actual paired platform matches the integration target");
            LanConfig config=new LanConfig(context);LanClient verifier=new LanClient(new Endpoint(phone.url,phone.pin,config.port,true),config,phone.certificate);
            JSONObject initial=verifier.call("GET","/v1/settings",null,phone.credential()).body.getJSONObject("values");
            check(initial.getString("display.size").equals("100"),"Actual TV host prerequisites");
            if (expectedProfile.equals("android")) {
                click(test, a, "tv.updates");
                click(test, a, "tv.update.queue");
                untilUi(test, () -> !a.networkBusy);
                test.runOnMainSync(() -> {
                    android.widget.TextView status = a.body.findViewWithTag("tv.update.status");
                    check(status != null && a.t("tv_update_queued").contentEquals(status.getText()), "TV did not accept the queued update");
                });
                key(test, android.view.KeyEvent.KEYCODE_BACK);
                untilUi(test, () -> a.page.equals("overview"));
            }
            test.runOnMainSync(()->{a.settingsUi.readSettings();a.page="settings";a.render();});untilUi(test,()->!a.networkBusy&&a.settingsUi.editable());
            check(a.backend().getSpecs().size()==a.settingsUi.snapshot.getValues().size(),"Full actual settings inventory");
            if(expectedProfile.equals("android"))check(!a.settingsUi.spec("favourites.order").getOptions().contains("quran"),"Actual app IDs replace demo apps");
            else {
                check(!a.catalog.control(a.profile(),"device.remote").getBoolean("available")&&!a.settingsUi.snapshot.getValues().containsKey("favourites.order"),"LG actual capabilities exclude unsupported Android editors");
                check(a.settingsUi.snapshot.getValues().get("reminders.volume").equals("25"),"LG reads the native fixture value instead of demo defaults");
                test.runOnMainSync(()->a.settingsUi.openSection("reminders"));click(test,a,"reminders.volume.plus");
                untilUi(test,()->!a.networkBusy&&a.settingsUi.snapshot.getValues().get("reminders.volume").equals("30"));
                check(verifier.call("GET","/v1/settings",null,phone.credential()).body.getJSONObject("values").getString("reminders.volume").equals("30"),"LG volume uses the shared 5% editor and real adapter");
            }
            test.runOnMainSync(()->a.settingsUi.openSection("display"));click(test,a,"display.size.plus");
            untilUi(test,()->!a.networkBusy&&a.settingsUi.snapshot.getValues().get("display.size").equals("110"));
            check(verifier.call("GET","/v1/settings",null,phone.credential()).body.getJSONObject("values").getString("display.size").equals("110"),"Phone saved to real TV preference adapter");
            if (expectedProfile.equals("android")) {
                check(initial.getString("prayer.location").equals("cairo") && initial.getString("prayer.method").equals("city-default")
                        && initial.getString("prayer.asr").equals("hanafi") && initial.getString("prayer.hijri").equals("0"),
                        "Android TV host starts with Cairo calculation settings");
                PhoneStore savedPhone = PhoneStore.read(context);
                String syncKey = "sync-categories-" + a.real().key;
                try {
                    PhoneStore makkah = savedPhone.changed(Map.of("prayer.location-ready", "true", "prayer.location", "makkah",
                            "prayer.latitude", "21.3891", "prayer.longitude", "39.8579",
                            "prayer.method", "UMM_AL_QURA", "prayer.asr", "shafi"));
                    makkah.save(context);
                    test.runOnMainSync(() -> { a.section = ""; a.render(); });
                    click(test, a, "tv.sync-phone");
                    click(test, a, "tv.sync.calculation");
                    click(test, a, "tv.sync.offsets");
                    click(test, a, "tv.sync.now");
                    untilUi(test, () -> !a.networkBusy && "makkah".equals(a.settingsUi.snapshot.getValues().get("prayer.location")));
                    JSONObject synced = verifier.call("GET","/v1/settings",null,phone.credential()).body.getJSONObject("values");
                    check(synced.getString("prayer.method").equals("city-default") && synced.getString("prayer.asr").equals("hanafi"),
                            "Location-only sync keeps City default and keeps the selected TV Asr school");
                    JSONObject reset = verifier.call("POST", verifier.postRoute("settings"), new JSONObject().put("expected", synced)
                            .put("changes", Json.object("prayer.location", "cairo").put("prayer.asr", "hanafi")), phone.credential()).body;
                    JSONObject cairo = reset.getJSONObject("values");
                    check(reset.getString("status").equals("saved") && cairo.getString("prayer.location").equals("cairo")
                            && cairo.getString("prayer.method").equals("city-default") && cairo.getString("prayer.asr").equals("hanafi")
                            && cairo.getString("prayer.hijri").equals("0"), "Restore the Cairo TV calculation settings");

                    makkah.changed(Map.of("prayer.method", "EGYPTIAN", "prayer.asr", "hanafi", "prayer.hijri-offset", "0")).save(context);
                    click(test, a, "tv.sync.calculation");
                    click(test, a, "tv.sync.now");
                    untilUi(test, () -> !a.networkBusy && "makkah".equals(a.settingsUi.snapshot.getValues().get("prayer.location")));
                    synced = verifier.call("GET", "/v1/settings", null, phone.credential()).body.getJSONObject("values");
                    check(synced.getString("prayer.location").equals("makkah") && synced.getString("prayer.method").equals("EGYPTIAN")
                            && synced.getString("prayer.asr").equals("hanafi") && synced.getString("prayer.hijri").equals("0"),
                            "Location and Calculation sync preserves a phone method that matched the old city recommendation");
                    makkah.changed(Map.of("prayer.method", "city-default")).save(context);
                    click(test, a, "tv.sync.now");
                    untilUi(test, () -> !a.networkBusy && "city-default".equals(a.settingsUi.values().get("prayer.method")));
                    for (boolean arabic : new boolean[]{false, true}) {
                        test.runOnMainSync(() -> {
                            a.ar = arabic;
                            a.settingsUi.openSection("display");
                        });
                        for (String digits : new String[]{"western", "auto"}) {
                            click(test, a, "display.digits.option." + digits);
                            untilUi(test, () -> !a.networkBusy && digits.equals(a.settingsUi.values().get("display.digits")));
                        }
                        test.runOnMainSync(() -> a.settingsUi.openSection("prayer"));
                        for (String method : new String[]{"EGYPTIAN", "city-default"}) {
                            test.runOnMainSync(() -> {
                                android.widget.AutoCompleteTextView field = a.body.findViewWithTag("prayer.method.dropdown");
                                check(field.isEnabled() && field.getText().toString().equals(a.settingsUi.display("prayer.method",
                                        a.settingsUi.values().get("prayer.method"))), "Stored method in the paired editor");
                                a.settingsUi.selectChoice("prayer.method", method);
                            });
                            untilUi(test, () -> !a.networkBusy && method.equals(a.settingsUi.values().get("prayer.method")));
                        }
                        JSONObject read = verifier.call("GET", "/v1/settings", null, phone.credential()).body.getJSONObject("values");
                        check(read.getString("prayer.method").equals("city-default") && read.getString("display.digits").equals("auto"),
                                "Paired choices survive a fresh read");
                    }
                    test.runOnMainSync(() -> a.ar = false);
                } finally {
                    savedPhone.save(context);
                    context.getSharedPreferences("companion",0).edit().remove(syncKey).apply();
                }
            } else {
                PhoneStore savedPhone = PhoneStore.read(context);
                try {
                    savedPhone.changed(Map.of("prayer.location-ready", "true", "prayer.location", "london",
                            "prayer.latitude", "51.5074", "prayer.longitude", "-0.1278",
                            "prayer.method", "MUSLIM_WORLD_LEAGUE", "call.fajr.offset", "6")).save(context);
                    test.runOnMainSync(() -> { a.section = ""; a.render(); });
                    click(test, a, "tv.sync-phone");
                    click(test, a, "tv.sync.now");
                    untilUi(test, () -> !a.networkBusy && "6".equals(a.settingsUi.snapshot.getValues().get("offsets.fajr")));
                    JSONObject synced = verifier.call("GET","/v1/settings",null,phone.credential()).body.getJSONObject("values");
                    check(synced.getString("prayer.location").equals("london") && synced.getString("offsets.fajr").equals("6")
                            && synced.getString("display.size").equals("110"), "Confirmed sync copies prayer settings and keeps TV appearance");
                } finally { savedPhone.save(context); }
            }
            test.runOnMainSync(()->a.settingsUi.openSection("appearance"));click(test,a,"appearance.theme.next");
            untilUi(test,()->!a.networkBusy&&a.settingsUi.snapshot.getValues().get("appearance.theme").equals("aurora"));
            check(verifier.call("GET","/v1/settings",null,phone.credential()).body.getJSONObject("values").getString("appearance.theme").equals("aurora"),"Appearance selection confirmed immediately by actual TV");
            test.runOnMainSync(()->check(a.getWindow().getDecorView().findViewWithTag("appearance.apply")==null
                    &&a.getWindow().getDecorView().findViewWithTag("appearance.cancel")==null,"Immediate TV appearance has no Apply/Cancel footer"));
            if (expectedProfile.equals("lg")) {
                test.runOnMainSync(() -> a.settingsUi.openSection("display"));
                for (String id : new String[]{"display.language", "display.clock"}) {
                    click(test, a, id + ".option.system");
                    untilUi(test, () -> !a.networkBusy && "system".equals(a.settingsUi.values().get(id)));
                }
                test.runOnMainSync(() -> a.settingsUi.openSection("appearance"));
                click(test, a, "appearance.background.next");
                untilUi(test, () -> !a.networkBusy && "theme".equals(a.settingsUi.values().get("appearance.background")));
                test.runOnMainSync(() -> a.settingsUi.selectChoice("appearance.theme", "custom"));
                untilUi(test, () -> !a.networkBusy && "custom".equals(a.settingsUi.values().get("appearance.theme")));
                lgPreview(test, a, 0xff010203, "٢:٣٠ م");
            }
            String savedTheme=a.settingsUi.snapshot.getValues().get("appearance.theme");
            JSONObject confirmed=verifier.call("GET","/v1/settings",null,phone.credential()).body.getJSONObject("values");
            test.runOnMainSync(a.settingsUi::readSettings);untilUi(test,()->!a.networkBusy);
            check(a.settingsUi.snapshot.getValues().get("appearance.theme").equals(savedTheme),"Refresh retained confirmed appearance");
            check(MainActivity.decode(confirmed.toString()).equals(MainActivity.decode(verifier.call("GET","/v1/settings",null,phone.credential()).body.getJSONObject("values").toString())),"Refresh never rewrites appearance");
            Instrumentation.ActivityMonitor monitor=test.addMonitor(MainActivity.class.getName(),null,false);
            try {
                test.runOnMainSync(a::recreate);until(()->monitor.getLastActivity()!=null);MainActivity recreated=(MainActivity)monitor.getLastActivity();current[0]=recreated;
                untilUi(test,()->recreated.body!=null&&recreated.settingsUi.snapshot!=null);
                check(recreated.settingsUi.snapshot.getValues().get("appearance.theme").equals(savedTheme)&&!recreated.settingsUi.editable(),"Recreation preserves confirmed appearance and requires refreshed settings");
            }finally{test.removeMonitor(monitor);}
            Map<String,String> before=MainActivity.decode(verifier.call("GET","/v1/settings",null,phone.credential()).body.getJSONObject("values").toString());
            check(current[0].real().connect(),"Known phone reconnects");
            check(before.equals(MainActivity.decode(verifier.call("GET","/v1/settings",null,phone.credential()).body.getJSONObject("values").toString())),"Reconnect never uploads cached settings/draft");
            check(ready.createNewFile(),"Offline phase marker");until(go::exists);MainActivity live=current[0];
            test.runOnMainSync(()->{live.section="display";live.settingsUi.readSettings();});untilUi(test,()->!live.networkBusy);
            check(!live.settingsUi.editable()&&live.settingsUi.snapshot.getValues().get("display.size").equals("110"),"Actual transport loss retains stale settings");
            test.runOnMainSync(()->check(!live.body.findViewWithTag("display.size.plus").isEnabled(),"Stale controls are read-only"));
            test.runOnMainSync(live::finish);context.getSharedPreferences("companion",0).edit().putString("language","ar").commit();
            MainActivity arabic=launch(test);current[0]=arabic;test.runOnMainSync(()->{arabic.selected=2;arabic.page="settings";arabic.section="display";arabic.settingsUi.readSettings();});untilUi(test,()->!arabic.networkBusy);
            check(arabic.ar&&!arabic.settingsUi.editable()&&arabic.settingsUi.snapshot.getValues().get("display.size").equals("110"),"Arabic restart retains actual TV cache without upload");
            check(arabic.body.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL,"Real TV phone UI keeps RTL");
            if (expectedProfile.equals("lg")) {
                lgPreview(test, arabic, 0xff010203, "٢:٣٠ م");
                JSONObject cache = Json.read(arabic.real().cache());
                int base = android.graphics.Color.parseColor(arabic.catalog.data.getJSONObject("colors").getString("lapis-900"));
                for (Object format : new Object[]{"24", 12, null}) {
                    JSONObject palette = cache.optJSONObject("customPalette");
                    cache.put("customPalette", format == null ? null : palette.put("gold-400", "red"));
                    arabic.real().restore(cache.put("systemClock", format).toString());
                    check("custom".equals(arabic.real().cached().getValues().get("appearance.theme")), "Keep LG settings");
                    lgPreview(test, arabic, base, "١٤:٣٠");
                }
            }
        }finally {
            if(current[0]!=null){MainActivity close=current[0];test.runOnMainSync(close::finish);test.waitForIdleSync();check(close.io.awaitTermination(10,java.util.concurrent.TimeUnit.SECONDS),"Phone fixture IO stopped before cleanup");}
            java.util.List<Phones.Phone> records=store.read();if(records.size()==1&&records.get(0).pin.equals(pin))context.deleteFile("paired-tvs.bin");
            android.content.SharedPreferences.Editor restore=context.getSharedPreferences("companion",0).edit().putString("language",previous).remove("cache-tv-"+pin);
            if(previousName==null)restore.remove("phone-name");else restore.putString("phone-name",previousName);restore.apply();
            qrFile.delete();ready.delete();go.delete();
        }
    }
}
