package tv.miqat.companion;

import android.app.*;
import android.content.*;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.IOException;
import java.util.Calendar;
import java.util.UUID;
import tv.miqat.companion.core.PhonePrayerRules;
import tv.miqat.companion.core.PhoneTestPreview;

/** Explicit one-shot delivery checks; never edits the real schedule or prayer enable flags. */
final class PhoneAlertTest {
    private static final String TAG = "MiqatPhoneAlertTest";
    static final String FIRE = "tv.miqat.companion.TEST_PRAYER_ALERT";
    static final long GRACE_MS = 30000, EXPIRY_MS = 120000;
    static final int NOTICE = 42510;
    private static final int REQUEST = 41703;
    private static final String PENDING = "test-event", ACTIVE = "active-test";
    private static final String RESULT = "test-result", RESULT_BOOT = "test-result-boot";
    private static final String PREVIEW = "phone:test-preview:";
    private static String previewRequest;

    private static AlarmManager manager(Context c) { return c.getSystemService(AlarmManager.class); }
    private static PendingIntent operation(Context c, String id) {
        return PendingIntent.getBroadcast(c, REQUEST, new Intent(c, PrayerAlarm.class)
                .setAction(FIRE).putExtra("event", id), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
    private static int boot(Context c) {
        return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    }
    private static JSONObject currentRecord(Context c, String key) {
        SharedPreferences prefs = PhoneStore.preferences(c);
        if (!prefs.contains(key)) return null;
        int current = boot(c);
        JSONObject value = null;
        try {
            String raw = prefs.getString(key, "");
            if (raw.length() > 1024) throw new IOException("Invalid test record");
            value = new JSONObject(raw);
            if (sameBoot(value, current)) {
                validateRecord(value);
                return value;
            }
        } catch (IOException | JSONException | ClassCastException invalid) {
            Log.w(TAG, "Invalid " + key + " test record", invalid);
        }
        SharedPreferences.Editor edit = prefs.edit().remove(key);
        if (sameBoot(value, current)) storeResult(edit, current, "phone_test_failed");
        if (PENDING.equals(key)) manager(c).cancel(operation(c, ""));
        edit.apply();
        return null;
    }

    private static void validateRecord(JSONObject value) throws IOException, JSONException {
        String id = value.getString("id"), mode = value.getString("mode");
        long created = value.getLong("created"), due = value.getLong("due");
        int cap = value.getInt("cap");
        if (!id.matches("phone:test:[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")
                || !(mode.equals("adhan") || mode.equals("notification")) || created < 0
                || due - created != GRACE_MS || due > Long.MAX_VALUE - EXPIRY_MS
                || cap < 0 || cap > 20
                || value.has("prayer") && (!mode.equals("adhan")
                    || !PhoneTestPreview.Companion.isPrayer(value.getInt("prayer"))))
            throw new IOException("Invalid test record");
    }
    private static boolean sameBoot(JSONObject record, int current) {
        return current >= 0 && record != null && Integer.valueOf(current).equals(record.opt("boot"));
    }

    private static boolean valid(JSONObject record, long now) {
        return record != null && now >= record.optLong("created") && now < record.optLong("due") + EXPIRY_MS;
    }

    private static SharedPreferences.Editor clearResult(SharedPreferences.Editor edit) {
        return edit.remove(RESULT).remove(RESULT_BOOT);
    }

    private static SharedPreferences.Editor storeResult(SharedPreferences.Editor edit, int current, String result) {
        if (current < 0 || result.isEmpty()) return clearResult(edit);
        return edit.putString(RESULT, result).putInt(RESULT_BOOT, current);
    }

    static String result(Context c) {
        synchronized (PhoneStore.LOCK) {
            SharedPreferences prefs = PhoneStore.preferences(c);
            if (!prefs.contains(RESULT) && !prefs.contains(RESULT_BOOT)) return "";
            int current = boot(c);
            try {
                if (current >= 0 && prefs.getInt(RESULT_BOOT, -1) == current) {
                    String value = prefs.getString(RESULT, "");
                    if (!value.isEmpty()) return value;
                }
            } catch (ClassCastException invalid) {
                Log.w(TAG, "Invalid stored test result or boot count", invalid);
            }
            clearResult(prefs.edit()).apply();
            return "";
        }
    }

    static String schedule(Context c, boolean adhan) { return schedule(c, adhan, 0, null); }
    static String schedule(Context c, int prayer) {
        if (!PhoneTestPreview.Companion.isPrayer(prayer)) throw new IllegalArgumentException("Invalid test prayer");
        return schedule(c, true, 0, prayer);
    }
    static String scheduleFixture(Context c, boolean adhan, int capSeconds) {
        if (capSeconds < 1 || capSeconds > 20) throw new IllegalArgumentException("Invalid fixture cap");
        return schedule(c, adhan, capSeconds, null);
    }
    private static String schedule(Context c, boolean adhan, int capSeconds, Integer prayer) {
        synchronized (PhoneStore.LOCK) {
            try {
                if (PhonePlayback.playing() || previewRequest != null) return "phone_stop_first";
                if (pending(c)) return "phone_test_pending";
                PhoneAlarms.channels(c);
                PhoneStore settings = PhoneStore.read(c);
                String channel = adhan ? PhoneAlarms.playbackChannel(c, settings.value("reminders.full-screen").equals("true")) : PhoneAlarms.ALERTS;
                if (!PhoneAlarms.channel(c, channel)) return "phone_permission_missing";
                int currentBoot = boot(c);
                if (currentBoot < 0) throw new IOException("Cannot determine boot count for test alert");
                long now = SystemClock.elapsedRealtime();
                JSONObject record = new JSONObject().put("id", "phone:test:" + UUID.randomUUID())
                        .put("mode", adhan ? "adhan" : "notification").put("created", now)
                        .put("due", now + GRACE_MS).put("boot", currentBoot).put("cap", capSeconds).put("prayer", prayer);
                if (!clearResult(PhoneStore.preferences(c).edit()).putString(PENDING, record.toString())
                        .remove(ACTIVE).commit()) throw new IOException("Cannot save test");
                PendingIntent pending = operation(c, record.getString("id"));
                boolean exact = PhoneAlarms.exact(c);
                if (exact) {
                    try { manager(c).setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, now + GRACE_MS, pending); }
                    catch (SecurityException revoked) { Log.w(TAG, "Exact test alarm access revoked", revoked); exact = false; }
                }
                if (!exact) manager(c).setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, now + GRACE_MS, pending);
                return exact ? "phone_test_pending" : "phone_alerts_approximate";
            } catch (Exception failed) {
                Log.e(TAG, "Test alert scheduling failed", failed);
                cancel(c);
                previewResult(c, "phone_test_failed");
                return "phone_test_failed";
            }
        }
    }

    static boolean isPreview(String id) { return id != null && id.startsWith(PREVIEW); }
    static boolean previewing() { return isPreview(PhonePlayback.currentId()); }

    static void startPreview(Context c, Intent request) {
        synchronized (PhoneStore.LOCK) {
            c.startService(request);
            previewRequest = request.getStringExtra("id");
        }
    }

    static void disarmPreview() {
        synchronized (PhoneStore.LOCK) {
            previewRequest = null;
        }
    }

    static boolean admitPreview(String id) {
        synchronized (PhoneStore.LOCK) {
            if (!id.equals(previewRequest)) return false;
            previewRequest = null;
            return true;
        }
    }

    static Intent previewIntent(Context c, PhoneStore settings, int prayer, PhoneTestPreview kind) {
        String kindOfNotice = kind.getNoticeKind();
        Calendar date = Calendar.getInstance(settings.zone());
        String clip = kindOfNotice == null ? null : PhonePrayerRules.INSTANCE.announcementClip(
                kindOfNotice, 1, prayer, date.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY, true, true);
        Intent play = PhonePlayback.intent(c, prayer, settings.voice(prayer), true, PREVIEW + UUID.randomUUID())
                .putExtra("preview-cap-seconds", kind.getMaxSeconds());
        if (clip != null) play.putExtra("spoken-test", clip);
        return play;
    }

    static void previewResult(Context c, String result) {
        synchronized (PhoneStore.LOCK) {
            storeResult(PhoneStore.preferences(c).edit(), boot(c), result).apply();
        }
    }

    static String preview(Context c, int prayer, PhoneTestPreview kind) {
        if (!PhoneTestPreview.Companion.isPrayer(prayer)) throw new IllegalArgumentException("Invalid test prayer");
        synchronized (PhoneStore.LOCK) {
            if (PhonePlayback.playing()) return "phone_stop_first";
            if (pending(c)) return "phone_test_waiting";
            try {
                PhoneAlarms.channels(c);
                if (!PhoneAlarms.channel(c, PhoneAlarms.PLAYBACK)) return "phone_permission_missing";
                // A rejected foreground preview must be able to stop before foreground promotion.
                startPreview(c, previewIntent(c, PhoneStore.read(c), prayer, kind));
                previewResult(c, "");
                return "";
            } catch (Exception failed) {
                Log.e(TAG, "Test recording preview failed", failed);
                return "audio_failed";
            }
        }
    }

    static boolean pending(Context c) {
        synchronized (PhoneStore.LOCK) {
            for (String key : new String[] {PENDING, ACTIVE}) {
                JSONObject record = currentRecord(c, key);
                if (record == null || (ACTIVE.equals(key) && !"claimed".equals(record.optString("state")))) continue;
                if (valid(record, SystemClock.elapsedRealtime())) return true;
                storeResult(PhoneStore.preferences(c).edit().remove(key), boot(c), "phone_test_failed").apply();
            }
            return false;
        }
    }
    static long remainingSeconds(Context c) {
        synchronized (PhoneStore.LOCK) {
            JSONObject record = currentRecord(c, PENDING);
            return record == null ? 0 : Math.max(0, (record.optLong("due") - SystemClock.elapsedRealtime() + 999) / 1000);
        }
    }
    // Persist one-shot consumption before any output can begin, including stale callback cleanup.
    @android.annotation.SuppressLint("ApplySharedPref")
    static JSONObject claim(Context c, String id, long now) throws IOException, JSONException {
        synchronized (PhoneStore.LOCK) {
            JSONObject record = currentRecord(c, PENDING);
            if (record == null || !record.getString("id").equals(id)) return null;
            if (!valid(record, now)) {
                storeResult(PhoneStore.preferences(c).edit().remove(PENDING), boot(c), "phone_test_failed").commit();
                return null;
            }
            if (now < record.getLong("due")) return null;
            record.put("state", "claimed");
            if (!PhoneStore.preferences(c).edit().remove(PENDING).putString(ACTIVE, record.toString()).commit())
                throw new IOException("Cannot claim test");
            return record;
        }
    }
    static boolean starting(Context c, String id) {
        synchronized (PhoneStore.LOCK) {
            try {
                JSONObject record = currentRecord(c, ACTIVE);
                long now = SystemClock.elapsedRealtime();
                if (!valid(record, now) || !record.getString("id").equals(id)
                        || !record.getString("mode").equals("adhan") || !record.optString("state").equals("claimed")
                        || now < record.getLong("due")) return false;
                record.put("state", "playing");
                return PhoneStore.preferences(c).edit().putString(ACTIVE, record.toString()).commit();
            } catch (JSONException invalid) { Log.w(TAG, "Test alert state invalid", invalid); return false; }
        }
    }
    static boolean allowed(Context c, String id) {
        synchronized (PhoneStore.LOCK) {
            try {
                JSONObject record = currentRecord(c, ACTIVE);
                return record != null && record.getString("id").equals(id)
                        && record.optString("state").equals("playing") && record.getString("mode").equals("adhan");
            } catch (JSONException invalid) { Log.w(TAG, "Test alert state invalid", invalid); return false; }
        }
    }
    // Complete the durable token before a later callback or service start can inspect it.
    @android.annotation.SuppressLint("ApplySharedPref")
    static void finished(Context c, String id, String result) {
        synchronized (PhoneStore.LOCK) {
            try {
                JSONObject record = currentRecord(c, ACTIVE);
                if (record == null || !record.getString("id").equals(id)) return;
                storeResult(PhoneStore.preferences(c).edit().remove(ACTIVE), boot(c), result).commit();
            } catch (JSONException invalid) { Log.w(TAG, "Test alert token invalid", invalid); PhoneStore.preferences(c).edit().remove(ACTIVE).apply(); }
        }
    }
    static void onSystemBroadcast(Context c, String action) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            cancel(c);
            return;
        }
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action) && !Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)) return;
        synchronized (PhoneStore.LOCK) {
            currentRecord(c, PENDING);
            currentRecord(c, ACTIVE);
            result(c);
        }
    }

    // Cancellation must be visible to queued receivers before this method returns.
    @android.annotation.SuppressLint("ApplySharedPref")
    static void cancel(Context c) {
        synchronized (PhoneStore.LOCK) {
            previewRequest = null;
            manager(c).cancel(operation(c, ""));
            clearResult(PhoneStore.preferences(c).edit()).remove(PENDING).remove(ACTIVE).commit();
            if (previewing() || PhonePlayback.currentId().startsWith("phone:test:")) PhonePlayback.stop(c);
            c.getSystemService(NotificationManager.class).cancel(NOTICE);
        }
    }
    static void fire(Context c, String id) {
        try {
            JSONObject record = claim(c, id, SystemClock.elapsedRealtime());
            if (record == null) return;
            if (PhonePlayback.playing()) { finished(c,id,"phone_stop_first");return; }
            if (!PhoneAlarms.notifications(c)) { finished(c,id,"phone_permission_missing");return; }
            if (record.getString("mode").equals("notification")) {
                synchronized (PhoneStore.LOCK) {
                    JSONObject active = currentRecord(c, ACTIVE);
                    if (!valid(active, SystemClock.elapsedRealtime()) || !active.getString("id").equals(id)
                            || !active.optString("state").equals("claimed")) return;
                    finished(c,id,PhoneAlarms.notifyTest(c,false)?"phone_test_sent":"phone_permission_missing");
                }
                return;
            }
            PhoneStore settings = PhoneStore.read(c);
            if (!PhoneAlarms.channel(c,PhoneAlarms.playbackChannel(c,settings.value("reminders.full-screen").equals("true")))) {
                finished(c,id,"phone_permission_missing");return;
            }
            try {
                boolean selected = record.has("prayer");
                int prayer = record.optInt("prayer", PhoneTestPreview.defaultPrayer);
                c.startForegroundService(PhonePlayback.intent(c, prayer,
                                selected ? settings.voice(prayer) : settings.value("reminders.voice"), false, id)
                        .putExtra("test-token",id).putExtra("default-audio",!selected)
                        .putExtra("default-voice",!selected || settings.value("call." + PhoneStore.PRAYERS[prayer] + ".voice").equals("inherit"))
                        .putExtra("test-cap-seconds",record.getInt("cap")));
            } catch (RuntimeException unavailable) {
                Log.e(TAG, "Test alert start failed", unavailable);
                PhoneAlarms.notifyTest(c,true);finished(c,id,"phone_test_failed");
            }
        } catch (Exception failed) {
            Log.e(TAG, "Test alert finish failed", failed);
            finished(c, id, "phone_test_failed");
        }
    }
}
