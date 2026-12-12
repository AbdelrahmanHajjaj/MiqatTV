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
    static final String PLAY_PREVIEW = "tv.miqat.companion.PLAY_TEST_PREVIEW";
    private static final String RESULT = "test-result", RESULT_BOOT = "test-result-boot";
    private static String previewRequest;

    enum Result {
        STARTED(""), STOP_FIRST("phone_stop_first"), PENDING("phone_test_pending"),
        WAITING("phone_test_waiting"), PERMISSION_MISSING("phone_permission_missing"),
        APPROXIMATE("phone_alerts_approximate"), FAILED("phone_test_failed"),
        PREVIEW_FAILED("audio_failed"), SENT("phone_test_sent"), FINISHED("phone_test_finished");

        final String messageKey;
        Result(String messageKey) { this.messageKey = messageKey; }
    }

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
        if (sameBoot(value, current)) storeResult(edit, current, Result.FAILED);
        if (PENDING.equals(key)) manager(c).cancel(operation(c, ""));
        edit.apply();
        return null;
    }

    private static void validateRecord(JSONObject value) throws IOException, JSONException {
        String id = value.getString("id"), mode = value.getString("mode");
        long created = value.getLong("created"), due = value.getLong("due");
        if (!id.matches("phone:test:[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")
                || !(mode.equals("adhan") || mode.equals("notification")) || created < 0
                || due - created != GRACE_MS || due > Long.MAX_VALUE - EXPIRY_MS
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

    private static SharedPreferences.Editor storeResult(SharedPreferences.Editor edit, int current, Result result) {
        if (current < 0 || result.messageKey.isEmpty()) return clearResult(edit);
        return edit.putString(RESULT, result.messageKey).putInt(RESULT_BOOT, current);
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

    static Result schedule(Context c, boolean adhan) { return schedule(c, adhan, null); }
    static Result schedule(Context c, int prayer) {
        if (!PhoneTestPreview.Companion.isPrayer(prayer)) throw new IllegalArgumentException("Invalid test prayer");
        return schedule(c, true, prayer);
    }
    private static Result schedule(Context c, boolean adhan, Integer prayer) {
        synchronized (PhoneStore.LOCK) {
            try {
                if (PhonePlayback.playing() || previewRequest != null) return Result.STOP_FIRST;
                if (pending(c)) return Result.PENDING;
                PhoneAlarms.channels(c);
                PhoneStore settings = PhoneStore.read(c);
                String channel = adhan ? PhoneAlarms.playbackChannel(c, settings.value("reminders.full-screen").equals("true")) : PhoneAlarms.ALERTS;
                if (!PhoneAlarms.channel(c, channel)) return Result.PERMISSION_MISSING;
                int currentBoot = boot(c);
                if (currentBoot < 0) throw new IOException("Cannot determine boot count for test alert");
                long now = SystemClock.elapsedRealtime();
                JSONObject record = new JSONObject().put("id", "phone:test:" + UUID.randomUUID())
                        .put("mode", adhan ? "adhan" : "notification").put("created", now)
                        .put("due", now + GRACE_MS).put("boot", currentBoot).put("prayer", prayer);
                if (!clearResult(PhoneStore.preferences(c).edit()).putString(PENDING, record.toString())
                        .remove(ACTIVE).commit()) throw new IOException("Cannot save test");
                PendingIntent pending = operation(c, record.getString("id"));
                boolean exact = PhoneAlarms.exact(c);
                if (exact) {
                    try { manager(c).setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, now + GRACE_MS, pending); }
                    catch (SecurityException revoked) { Log.w(TAG, "Exact test alarm access revoked", revoked); exact = false; }
                }
                if (!exact) manager(c).setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, now + GRACE_MS, pending);
                return exact ? Result.PENDING : Result.APPROXIMATE;
            } catch (IOException | JSONException | IllegalArgumentException | IllegalStateException | SecurityException failed) {
                Log.e(TAG, "Test alert scheduling failed", failed);
                cancel(c);
                saveResult(c, Result.FAILED);
                return Result.FAILED;
            }
        }
    }

    static boolean previewing() { return PhonePlayback.testPreviewPlaying(); }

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
            if (id == null || !id.equals(previewRequest)) return false;
            previewRequest = null;
            return true;
        }
    }

    static Intent previewIntent(Context c, PhoneStore settings, int prayer, PhoneTestPreview kind) {
        String kindOfNotice = kind.getNoticeKind();
        Calendar date = Calendar.getInstance(settings.zone());
        String clip = kindOfNotice == null ? null : PhonePrayerRules.INSTANCE.announcementClip(
                kindOfNotice, 1, prayer, date.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY, true, true);
        Intent play = PhonePlayback.intent(c, prayer, settings.voice(prayer), true, UUID.randomUUID().toString())
                .setAction(PLAY_PREVIEW)
                .putExtra("preview-cap-seconds", kind.getMaxSeconds());
        if (clip != null) play.putExtra("spoken-test", clip);
        return play;
    }

    static void saveResult(Context c, Result result) {
        synchronized (PhoneStore.LOCK) {
            storeResult(PhoneStore.preferences(c).edit(), boot(c), result).apply();
        }
    }

    static Result preview(Context c, int prayer, PhoneTestPreview kind) {
        if (!PhoneTestPreview.Companion.isPrayer(prayer)) throw new IllegalArgumentException("Invalid test prayer");
        synchronized (PhoneStore.LOCK) {
            if (PhonePlayback.playing()) return Result.STOP_FIRST;
            if (pending(c)) return Result.WAITING;
            try {
                PhoneAlarms.channels(c);
                if (!PhoneAlarms.channel(c, PhoneAlarms.PLAYBACK)) return Result.PERMISSION_MISSING;
                startPreview(c, previewIntent(c, PhoneStore.read(c), prayer, kind));
                saveResult(c, Result.STARTED);
                return Result.STARTED;
            } catch (IOException | JSONException | IllegalArgumentException | IllegalStateException | SecurityException failed) {
                Log.e(TAG, "Test recording preview failed", failed);
                return Result.PREVIEW_FAILED;
            }
        }
    }

    static boolean pending(Context c) {
        synchronized (PhoneStore.LOCK) {
            for (String key : new String[] {PENDING, ACTIVE}) {
                JSONObject record = currentRecord(c, key);
                if (record == null || (ACTIVE.equals(key) && !"claimed".equals(record.optString("state")))) continue;
                if (valid(record, SystemClock.elapsedRealtime())) return true;
                storeResult(PhoneStore.preferences(c).edit().remove(key), boot(c), Result.FAILED).apply();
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
                storeResult(PhoneStore.preferences(c).edit().remove(PENDING), boot(c), Result.FAILED).commit();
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
    static void finished(Context c, String id, Result result) {
        synchronized (PhoneStore.LOCK) {
            try {
                JSONObject record = currentRecord(c, ACTIVE);
                if (record == null || !record.getString("id").equals(id)) return;
                storeResult(PhoneStore.preferences(c).edit().remove(ACTIVE), boot(c), result).commit();
            } catch (JSONException invalid) {
                Log.w(TAG, "Test alert token invalid", invalid);
                PhoneStore.preferences(c).edit().remove(ACTIVE).apply();
            }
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
            if (PhonePlayback.testPlaying()) PhonePlayback.stop(c);
            c.getSystemService(NotificationManager.class).cancel(NOTICE);
        }
    }
    static void fire(Context c, String id) {
        try {
            JSONObject record = claim(c, id, SystemClock.elapsedRealtime());
            if (record == null) return;
            if (PhonePlayback.playing()) { finished(c, id, Result.STOP_FIRST); return; }
            if (!PhoneAlarms.notifications(c)) { finished(c, id, Result.PERMISSION_MISSING); return; }
            if (record.getString("mode").equals("notification")) {
                synchronized (PhoneStore.LOCK) {
                    JSONObject active = currentRecord(c, ACTIVE);
                    if (!valid(active, SystemClock.elapsedRealtime()) || !active.getString("id").equals(id)
                            || !active.optString("state").equals("claimed")) return;
                    finished(c, id, PhoneAlarms.notifyTest(c, false) ? Result.SENT : Result.PERMISSION_MISSING);
                }
                return;
            }
            PhoneStore settings = PhoneStore.read(c);
            if (!PhoneAlarms.channel(c,PhoneAlarms.playbackChannel(c,settings.value("reminders.full-screen").equals("true")))) {
                finished(c, id, Result.PERMISSION_MISSING); return;
            }
            try {
                boolean selected = record.has("prayer");
                int prayer = record.optInt("prayer", PhoneTestPreview.defaultPrayer);
                c.startForegroundService(PhonePlayback.intent(c, prayer,
                                selected ? settings.voice(prayer) : settings.value("reminders.voice"), false, id)
                        .putExtra("test-token",id).putExtra("default-audio",!selected)
                        .putExtra("default-voice",!selected || settings.value("call." + PhoneStore.PRAYERS[prayer] + ".voice").equals("inherit")));
            } catch (IllegalArgumentException | IllegalStateException | SecurityException unavailable) {
                Log.e(TAG, "Test alert start failed", unavailable);
                PhoneAlarms.notifyTest(c,true);finished(c,id,Result.FAILED);
            }
        } catch (IOException | JSONException | ClassCastException | IllegalArgumentException failed) {
            Log.e(TAG, "Test alert finish failed", failed);
            finished(c, id, Result.FAILED);
        }
    }
}
