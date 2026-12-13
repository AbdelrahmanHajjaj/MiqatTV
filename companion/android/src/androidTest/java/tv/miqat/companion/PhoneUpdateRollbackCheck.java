package tv.miqat.companion;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.Instrumentation;
import android.app.job.JobScheduler;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONObject;

final class PhoneUpdateRollbackCheck {
    static void run(Instrumentation test, String phase) throws Exception {
        Context context = test.getTargetContext();
        SharedPreferences settings = PhoneStore.preferences(context);
        SharedPreferences backup = context.getSharedPreferences("rollback-check", Context.MODE_PRIVATE);
        switch (phase) {
            case "legacy" -> {
                if (!backup.getBoolean("active", false))
                    check(backup.edit().putBoolean("active", true).putString("settings", settings.getString("settings", null)).commit(),
                            "Could not preserve the previous settings");
                check(settings.edit().remove("settings").commit(), "Could not initialize the isolated old-release fixture");
                Map<String, String> values = new HashMap<>();
                values.put("prayer.location-ready", "true");
                values.put("prayer.zone", "Africa/Cairo");
                values.put("reminders.enabled", "true");
                values.put("reminders.adhan", "false");
                values.put("reminders.volume", "0");
                values.put("about.auto-updates", "true");
                for (String prayer : PhoneStore.PRAYERS)
                    if (!prayer.equals("sunrise")) values.put("call." + prayer + ".mode", "notification");
                PhoneStore.read(context).changed(values).save(context);
                check(!record(settings).has("installUpdatesAutomatically"), "Run legacy on the original app");
                check(PhoneAlarms.rebuild(context).equals("phone_alerts_ready"), "Grant notifications and exact alarm access on the test emulator");
                checkPrayerAlarm(context);
            }
            case "prepare" -> {
                check(backup.getBoolean("active", false), "Run legacy first");
                PhoneStore upgraded = PhoneStore.read(context);
                check(upgraded.value("about.auto-updates").equals("false"), "Legacy check-only opt-in granted installation");
                checkPrayerAlarm(context);
                upgraded.changed(Map.of("about.auto-updates", "true")).save(context);
                check(record(settings).getBoolean("installUpdatesAutomatically"), "Missing explicit installation consent");
                checkPrayerAlarm(context);
            }
            case "rollback" -> {
                check(backup.getBoolean("active", false), "Run prepare on the updater build");
                check(record(settings).getBoolean("installUpdatesAutomatically"), "Expected the updater's original saved record");
                check(PhoneStore.read(context).value("about.auto-updates").equals("true"), "The old app could not read its switch");
                checkPrayerAlarm(context);
                for (String value : new String[]{"false", "true"})
                    PhoneStore.read(context).changed(Map.of("about.auto-updates", value)).save(context);
                check(!record(settings).has("installUpdatesAutomatically"), "Run rollback on the original app");
                checkPrayerAlarm(context);
            }
            case "reupgrade" -> {
                check(backup.getBoolean("active", false), "Run both preceding phases first");
                try {
                    check(record(settings).getJSONObject("values").getString("about.auto-updates").equals("true"),
                            "The original app did not save a check-only opt-in");
                    check(PhoneStore.read(context).value("about.auto-updates").equals("false"),
                            "The old check-only choice enabled background installation");
                    checkPrayerAlarm(context);
                    Activity home = test.startActivitySync(new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    try {
                        test.waitForIdleSync();
                        check(context.getSystemService(JobScheduler.class).getPendingJob(41704) == null,
                                "Reopening Miqat scheduled an install without explicit consent");
                        checkPrayerAlarm(context);
                    } finally {
                        test.runOnMainSync(home::finish);
                    }
                } finally {
                    check(settings.edit().putString("settings", backup.getString("settings", null)).commit(), "Could not restore settings");
                    PhoneAlarms.rebuild(context);
                    check(backup.edit().clear().commit(), "Could not clear the rollback fixture");
                }
            }
            default -> throw new AssertionError("Unknown rollback phase " + phase);
        }
    }

    private static JSONObject record(SharedPreferences settings) throws Exception {
        JSONObject record = new JSONObject(settings.getString("settings", ""));
        check(record.getInt("version") == 18, "Previous Miqat releases require settings version 18");
        return record;
    }

    private static void checkPrayerAlarm(Context context) throws Exception {
        PhoneStore phone = PhoneStore.read(context);
        check(phone.enabled && phone.locationReady && phone.zone().getID().equals("Africa/Cairo")
                && phone.value("call.fajr.mode").equals("notification"), "Prayer settings changed across app replacement");
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        long deadline = SystemClock.elapsedRealtime() + 10_000;
        do {
            String event = PhoneStore.preferences(context).getString("next-event", null);
            AlarmManager.AlarmClockInfo alarm = manager.getNextAlarmClock();
            if (event != null && alarm != null && alarm.getShowIntent() != null
                    && context.getPackageName().equals(alarm.getShowIntent().getCreatorPackage())
                    && alarm.getTriggerTime() == new JSONObject(event).getLong("time")) return;
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new AssertionError("Android has no registered Miqat alarm matching its saved next prayer");
    }

    private static void check(boolean value, String error) {
        if (!value) throw new AssertionError(error);
    }
}
