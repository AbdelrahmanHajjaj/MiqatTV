package tv.miqat.companion;

import android.app.Instrumentation;
import android.content.SharedPreferences;
import java.util.*;

/** Real Android storage/metadata boundary; never schedules or plays a prayer. */
final class PhoneStoreCheck {
    static void run(Instrumentation test)throws Exception {
        lightMotion(test.getTargetContext());
        android.content.Context context=test.getTargetContext();SharedPreferences prefs=PhoneStore.preferences(context);
        String original=prefs.getString("settings",null);
        Map<String,?> tvSettings=new HashMap<>(context.getSharedPreferences("companion",0).getAll());
        try {
            PhoneStore current=PhoneStore.read(context);
            PhoneStorageLayoutCheck.run(new Catalog(context), current.data.source);
            Map<String,String> edits=new LinkedHashMap<>();edits.put("prayer.latitude","30.0444");edits.put("prayer.longitude","31.2357");
            edits.put("prayer.location-ready","true");edits.put("reminders.enabled","false");edits.put("prayer.zone","Africa/Cairo");
            edits.put("call.fajr.mode","notification");edits.put("call.fajr.before","5");edits.put("call.fajr.after","10");
            PhoneStore changed=current.changed(edits);changed.save(context);PhoneStore saved=PhoneStore.read(context);
            CompanionCheck.check(saved.modes[0]==1&&saved.before[0]==5&&saved.after[0]==10,"Phone prayer settings persisted incorrectly");
            CompanionCheck.check(saved.modes[1]==0&&saved.locationReady&&saved.zone().getID().equals("Africa/Cairo"),"Phone location/sunrise contract");
            CompanionCheck.check(tvSettings.equals(context.getSharedPreferences("companion",0).getAll()),"Phone changes modified TV settings/cache");
            for(Map<String,String> bad:Arrays.asList(Collections.singletonMap("unknown","value"),Collections.singletonMap("prayer.latitude","NaN"),
                Collections.singletonMap("prayer.longitude","181"),Collections.singletonMap("reminders.volume","71"),
                Collections.singletonMap("prayer.zone","Missing/Zone"),Collections.singletonMap("call.fajr.mode","execute")))
                LanCheck.rejects(()->saved.changed(bad));
            customTheme(context, prefs, saved);
            CompanionCheck.check(saved.day(System.currentTimeMillis(),0).times!=null,"Native offline calculation unavailable");
        }finally{
            SharedPreferences.Editor restore=prefs.edit();if(original==null)restore.remove("settings");else restore.putString("settings",original);
            CompanionCheck.check(restore.commit(),"Cannot restore phone settings fixture");
        }
    }

    /** A low-memory phone starts still, says so in its switches, and then keeps what the user picks. */
    static void lightMotion(android.content.Context context) throws Exception {
        SharedPreferences prefs = PhoneStore.preferences(context);
        String original = prefs.getString("settings", null);
        boolean chosen = prefs.contains(PhoneStore.MOTION_CHOSEN);
        java.lang.reflect.Field light = tv.miqat.ui.LightGraphics.class.getDeclaredField("light");
        light.setAccessible(true);
        Object device = tv.miqat.ui.LightGraphics.on(context);
        String sky = "appearance.sky-motion", glow = "appearance.prayer-glow";
        try {
            light.set(null, false);
            PhoneStore.read(context).changed(Map.of(sky, "true", glow, "true")).save(context);
            CompanionCheck.check(prefs.edit().remove(PhoneStore.MOTION_CHOSEN).commit(), "Cannot prepare motion fixture");
            light.set(null, true);
            PhoneStore still = PhoneStore.read(context);
            CompanionCheck.check(still.value(sky).equals("false") && still.value(glow).equals("false"),
                    "A low-memory phone showed motion switches as on");
            still.changed(Map.of(sky, "true")).save(context);
            PhoneStore picked = PhoneStore.read(context);
            CompanionCheck.check(picked.value(sky).equals("true") && picked.value(glow).equals("false"),
                    "A low-memory phone ignored the chosen motion");
        } finally {
            light.set(null, device);
            SharedPreferences.Editor restore = prefs.edit();
            if (original == null) restore.remove("settings");
            else restore.putString("settings", original);
            if (!chosen) restore.remove(PhoneStore.MOTION_CHOSEN);
            CompanionCheck.check(restore.commit(), "Could not restore settings after motion fixture");
        }
    }

    static void updateConsent(android.content.Context context) throws Exception {
        SharedPreferences prefs = PhoneStore.preferences(context);
        String original = prefs.getString("settings", null);
        try {
            PhoneStore current = PhoneStore.read(context);
            Map<String, String> values = new LinkedHashMap<>(current.values);
            values.keySet().retainAll(current.data.idsAt(18));
            values.put("about.auto-updates", "true");
            org.json.JSONObject record = new org.json.JSONObject().put("version", 18)
                    .put("values", new org.json.JSONObject(values));
            CompanionCheck.check(prefs.edit().putString("settings", record.toString()).commit(), "Could not save check-only update fixture");
            PhoneStore migrated = PhoneStore.read(context);
            CompanionCheck.check(migrated.value("about.auto-updates").equals("false"), "Automatic checks granted unattended installation");
            migrated.changed(Map.of("reminders.volume", "0", "appearance.sky-motion", "false",
                    "appearance.prayer-glow", "true")).save(context);
            PhoneStore restored = PhoneStore.read(context);
            CompanionCheck.check(restored.value("appearance.sky-motion").equals("false")
                    && restored.value("appearance.prayer-glow").equals("true"), "Independent motion settings lost");
            org.json.JSONObject saved = new org.json.JSONObject(prefs.getString("settings", ""));
            CompanionCheck.check(saved.getInt("version") == 18
                    && saved.getJSONObject("values").length() == current.data.idsAt(18).size()
                    && !saved.has("installUpdatesAutomatically"),
                    "Saving another setting manufactured installation consent or broke rollback");
            migrated.changed(Map.of("about.auto-updates", "true")).save(context);
            PhoneStore optedIn = PhoneStore.read(context);
            CompanionCheck.check(optedIn.value("about.auto-updates").equals("true"), "New automatic installation consent did not persist");
            saved = new org.json.JSONObject(prefs.getString("settings", ""));
            CompanionCheck.check(saved.getBoolean("installUpdatesAutomatically"), "Settings lacked explicit installation consent");
            saved.remove("installUpdatesAutomatically");
            CompanionCheck.check(PhoneStore.parse(optedIn.data, saved.toString()).value("about.auto-updates").equals("false"),
                    "A check-only opt-in written by the rollback build granted installation");
            optedIn.changed(Map.of("about.auto-updates", "false")).save(context);
            CompanionCheck.check(!new org.json.JSONObject(prefs.getString("settings", "")).has("installUpdatesAutomatically"),
                    "Opt-out retained installation consent");
        } finally {
            SharedPreferences.Editor restore = prefs.edit();
            if (original == null) restore.remove("settings");
            else restore.putString("settings", original);
            CompanionCheck.check(restore.commit(), "Could not restore settings after update consent fixture");
        }
    }

    private static void customTheme(android.content.Context context, SharedPreferences prefs, PhoneStore saved) throws Exception {
        Map<String, String> versionThirteen = new LinkedHashMap<>(saved.values);
        versionThirteen.keySet().retainAll(saved.data.idsAt(13));
        org.json.JSONObject record = new org.json.JSONObject().put("version", 13)
                .put("values", new org.json.JSONObject(versionThirteen));
        CompanionCheck.check(prefs.edit().putString("settings", record.toString()).commit(), "Could not save legacy palette fixture");
        CompanionCheck.check(PhoneStore.read(context).value(PhoneTheme.STORAGE).isEmpty(), "Legacy settings should have no custom palette");

        String valid = "{\"version\":1,\"colors\":{\"gold-400\":\"#8EDBD2\"},\"background\":\"panorama\",\"lighting\":35}";
        PhoneStore custom = saved.changed(Map.of("appearance.theme", "custom", PhoneTheme.STORAGE, valid));
        custom.save(context);
        CompanionCheck.check(PhoneStore.read(context).colors().getString("gold-400").equals("#8EDBD2"),
                "Custom colours did not reach the shared phone palette");
        CompanionCheck.check(PhoneStore.read(context).value("appearance.background").equals(saved.value("appearance.background")),
                "Importing palette metadata changed the phone background");
        for (String invalid : new String[] {"{\"version\":1,\"colors\":{\"gold-400\":\"#111111\"}}",
                "{\"version\":1,\"version\":1}", "{\"version\":1,\"surface\":null}", "{\"version\":1,\"background\":\"unknown\"}"}) {
            LanCheck.rejects(() -> saved.changed(Map.of("appearance.theme", "custom", PhoneTheme.STORAGE, invalid)));
        }
        byte[] large = new byte[PhoneTheme.RULES.importLimit() + 1];
        LanCheck.rejects(() -> PhoneTheme.read(new java.io.ByteArrayInputStream(large)));
        byte[] malformed = new byte[] {(byte) 0xc0, (byte) 0x80};
        LanCheck.rejects(() -> PhoneTheme.read(new java.io.ByteArrayInputStream(malformed)));
        record.put("version", saved.data.version).put("values", new org.json.JSONObject(custom.values).put(PhoneTheme.STORAGE, 3));
        CompanionCheck.check(prefs.edit().putString("settings", record.toString()).commit(), "Could not save invalid palette fixture");
        PhoneStore restored = PhoneStore.read(context);
        CompanionCheck.check(restored.value("appearance.theme").equals("mihrab") && restored.value(PhoneTheme.STORAGE).isEmpty()
                && restored.value("prayer.zone").equals(saved.value("prayer.zone")), "Corrupt palette lost other preferences");
        saved.save(context);
    }
}
