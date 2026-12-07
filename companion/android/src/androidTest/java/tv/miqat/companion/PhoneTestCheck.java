package tv.miqat.companion;

import android.app.*;
import android.content.*;
import android.os.SystemClock;
import android.widget.ListView;
import android.widget.TextView;
import org.json.JSONException;
import org.json.JSONObject;
import tv.miqat.companion.core.PhoneTestPreview;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Actual thirty-second AlarmManager checks on an owned muted emulator; no TV or real schedule edits. */
final class PhoneTestCheck {
    private static final long FULL_PREVIEW_OBSERVATION_MS = 12_500;
    private static final long QUEUED_PREVIEW_OBSERVATION_MS = 1_000;
    private static final long OBSERVATION_TIMEOUT_MARGIN_MS = 2_000;
    private static final int CONFIGURED_TEST_DURATION_SECONDS = 30;
    private static final long FINISH_TOLERANCE_MS = 2_000L;
    private static final long FINISH_DEADLINE_MARGIN_MS = 6_000L;

    private static android.service.notification.StatusBarNotification notice(Context c) {
        return Arrays.stream(c.getSystemService(NotificationManager.class).getActiveNotifications())
                .filter(n->n.getId()==PhoneAlertTest.NOTICE).findFirst().orElse(null);
    }
    static void run(Instrumentation test) throws Exception {
        Context c=test.getTargetContext();SharedPreferences prefs=PhoneStore.preferences(c);
        CompanionCheck.check(android.os.Build.HARDWARE.contains("ranchu")||android.os.Build.HARDWARE.contains("goldfish"),"Owned muted emulator required");
        CompanionCheck.check(PhoneAlarms.notifications(c)&&PhoneAlarms.exact(c),"Grant notification and timing access for actual delivery checks");
        CompanionCheck.check(!PhonePlayback.playing()&&!PhoneAlertTest.pending(c),"Finish playback/pending test before this fixture");
        Map<String,?> original=new LinkedHashMap<>(prefs.getAll());
        SharedPreferences app = c.getSharedPreferences("companion", Context.MODE_PRIVATE);
        String originalLanguage = app.getString("language", null);
        Integer originalTestPrayer = app.contains("tests.prayer") ? app.getInt("tests.prayer", 2) : null;
        try {
            PhoneAlarms.cancel(c);PhoneAlertTest.cancel(c);
            Map<String,String> values=new LinkedHashMap<>();values.put("reminders.enabled","false");
            values.put("prayer.location-ready","false");values.put("reminders.voice","almalki");
            values.put("reminders.volume","0");
            values.put("reminders.duration", Integer.toString(CONFIGURED_TEST_DURATION_SECONDS));
            values.put("reminders.length-percent","100");
            values.put("reminders.full-screen","false");
            for(String prayer:PhoneStore.PRAYERS)if(!prayer.equals("sunrise")) {
                values.put("call."+prayer+".enabled","false");values.put("call."+prayer+".mode","off");values.put("call."+prayer+".weekdays","0");
                values.put("call."+prayer+".default-audio","true");
            }
            values.put("call.fajr.voice", "chebae_fajr");
            PhoneStore.read(c).changed(values).save(c);
            prefs.edit().putBoolean("onboarding-seen", true).commit();
            String savedSettings=prefs.getString("settings","");
            invalidSettingsReleaseClaim(c, prefs, savedSettings);
            selectedTestPreviews(test, app);
            CompanionCheck.check(savedSettings.equals(prefs.getString("settings","")), "Local tests changed the prayer settings");
            prefs.edit().putString("next-event","{\"fixture\":\"real-schedule\"}").putString("handled","[\"real-claim\"]").commit();
            String schedule=prefs.getString("next-event",""),claims=prefs.getString("handled","");
            CompanionCheck.check(PhoneAlertTest.schedule(c, true) == PhoneAlertTest.Result.PENDING,
                    "Disabled prayer flags must not block an explicit test");
            JSONObject cancelled=new JSONObject(prefs.getString("test-event",""));
            CompanionCheck.check(cancelled.getLong("due")-cancelled.getLong("created")==30000
                    && PhoneAlertTest.claim(c,cancelled.getString("id"),cancelled.getLong("due")-1)==null
                    && PhoneAlertTest.pending(c)&&!PhonePlayback.playing(),"Test violated the thirty-second grace period");
            PhoneAlertTest.cancel(c);PhoneAlertTest.fire(c,cancelled.getString("id"));
            CompanionCheck.check(!PhoneAlertTest.pending(c)&&!PhonePlayback.playing()&&notice(c)==null,"Cancelled callback produced output");
            PhoneAlertTest.schedule(c,false);
            JSONObject boot=new JSONObject(prefs.getString("test-event",""));boot.put("boot",Integer.MIN_VALUE);
            prefs.edit().putString("test-event",boot.toString()).commit();
            CompanionCheck.check(PhoneAlertTest.claim(c,boot.getString("id"),boot.getLong("due"))==null,"Test survived a changed boot epoch");
            PhoneAlertTest.cancel(c);PhoneAlertTest.schedule(c,true);
            JSONObject claimed=new JSONObject(prefs.getString("test-event",""));
            CompanionCheck.check(PhoneAlertTest.claim(c,claimed.getString("id"),claimed.getLong("due"))!=null,
                    "Could not model the claimed receiver-to-service handoff");
            CompanionCheck.check(PhoneAlertTest.pending(c) && PhoneAlertTest.schedule(c, false) == PhoneAlertTest.Result.PENDING,
                    "Claimed test lost cancellation or allowed a second test before service startup");
            PhoneAlertTest.cancel(c);
            CompanionCheck.check(!PhoneAlertTest.pending(c)&&!prefs.contains("active-test"),"Cancelled claimed test left a ghost counter");
            PhoneAlertTest.schedule(c,false);
            JSONObject stale=new JSONObject(prefs.getString("test-event",""));
            CompanionCheck.check(PhoneAlertTest.claim(c,stale.getString("id"),stale.getLong("due")+PhoneAlertTest.EXPIRY_MS)==null,
                    "Expired test remained deliverable");
            PhoneAlertTest.cancel(c);
            CompanionCheck.check(PhoneAlertTest.schedule(c, false) == PhoneAlertTest.Result.PENDING,
                    "Notification test did not arm normally");
            JSONObject notification=new JSONObject(prefs.getString("test-event",""));
            PhoneAlertTest.fire(c,notification.getString("id"));
            CompanionCheck.check(notice(c)==null&&PhoneAlertTest.pending(c),"Early test callback delivered a notification");
            PhoneRuntimeCheck.await(test,()->notice(c)!=null,45000,"Actual thirty-second notification test did not arrive");
            CompanionCheck.check(SystemClock.elapsedRealtime()-notification.getLong("created")>=30000,"OS notification test fired before its grace period");
            long posted=notice(c).getPostTime();PhoneAlertTest.fire(c,notification.getString("id"));
            CompanionCheck.check(notice(c).getPostTime()==posted,"Duplicate test callback reposted its notification");
            CompanionCheck.check(savedSettings.equals(prefs.getString("settings",""))&&schedule.equals(prefs.getString("next-event",""))
                    && claims.equals(prefs.getString("handled","")),"Explicit tests modified real prayer state");
            PhoneAlertTest.cancel(c);
            prefs.edit().putString("audio-error", "fixture-live-audio-error").commit();
            CompanionCheck.check(PhoneAlertTest.schedule(c, true) == PhoneAlertTest.Result.PENDING,
                    "Adhan test did not arm normally");
            JSONObject adhan=new JSONObject(prefs.getString("test-event",""));
            PhoneAlarms.rebuild(c);
            CompanionCheck.check(PhoneAlertTest.pending(c)&&new JSONObject(prefs.getString("test-event","")).getString("id").equals(adhan.getString("id")),
                    "Normal schedule rebuild cancelled the explicit test");
            String afterRebuild=prefs.getString("next-event",null);
            PhoneRuntimeCheck.await(test,PhonePlayback::outputStarted,45000,"Actual thirty-second test did not start normal foreground audio");
            CompanionCheck.check("fixture-live-audio-error".equals(prefs.getString("audio-error", "")),
                    "Starting a successful scheduled test cleared the live Adhan error");
            CompanionCheck.check(SystemClock.elapsedRealtime()-adhan.getLong("created")>=30000&&PhonePlayback.scheduled()
                    && PhonePlayback.currentId().equals(adhan.getString("id")),"Test playback bypassed grace/token validation");
            long started=SystemClock.elapsedRealtime();
            PhoneAlertTest.fire(c,adhan.getString("id"));
            long durationMs = CONFIGURED_TEST_DURATION_SECONDS * 1000L;
            PhoneRuntimeCheck.await(test, () -> !PhonePlayback.playing(), durationMs + FINISH_DEADLINE_MARGIN_MS,
                    "Scheduled test audio exceeded the configured duration");
            CompanionCheck.check(SystemClock.elapsedRealtime() - started >= durationMs - FINISH_TOLERANCE_MS
                    && !prefs.contains("active-test")
                    && !prefs.contains("test-event")
                    && "phone_test_finished".equals(prefs.getString("test-result", "")),
                    "Test did not finish and release its one-shot token");
            CompanionCheck.check("fixture-live-audio-error".equals(prefs.getString("audio-error", "")),
                    "Finishing a successful scheduled test cleared the live Adhan error");
            CompanionCheck.check(savedSettings.equals(prefs.getString("settings",""))&&Objects.equals(afterRebuild,prefs.getString("next-event",null))
                    && claims.equals(prefs.getString("handled","")),"Adhan test mutated schedule state or enable flags");
        } finally {
            PhoneAlertTest.cancel(c);PhonePlayback.stop(c);
            PhoneRuntimeCheck.await(test,()->!PhonePlayback.playing(),5000,"Test cleanup retained playback");
            SharedPreferences.Editor restore=prefs.edit().clear();
            for(Map.Entry<String,?> item:original.entrySet()) {
                Object value=item.getValue();String key=item.getKey();
                if(value instanceof String)restore.putString(key,(String)value);
                else if(value instanceof Boolean)restore.putBoolean(key,(Boolean)value);
                else if(value instanceof Integer)restore.putInt(key,(Integer)value);
                else if(value instanceof Long)restore.putLong(key,(Long)value);
                else if(value instanceof Float)restore.putFloat(key,(Float)value);
                else throw new AssertionError("Unknown fixture preference type");
            }
            SharedPreferences.Editor ui = app.edit().putString("language", originalLanguage);
            if (originalTestPrayer == null) ui.remove("tests.prayer");
            else ui.putInt("tests.prayer", originalTestPrayer);
            boolean restoredUi = ui.commit();
            boolean restoredPrayer = restore.commit();
            PhoneAlarms.rebuild(c);
            CompanionCheck.check(restoredUi && restoredPrayer, "Cannot restore explicit-test fixture");
        }
    }

    private static void invalidSettingsReleaseClaim(Context c, SharedPreferences prefs, String savedSettings)
            throws JSONException {
        CompanionCheck.check(PhoneAlertTest.schedule(c, true) == PhoneAlertTest.Result.PENDING,
                "Cannot arm the Adhan test for invalid settings");
        JSONObject record = new JSONObject(prefs.getString("test-event", ""));
        long due = SystemClock.elapsedRealtime();
        record.put("created", due - PhoneAlertTest.GRACE_MS).put("due", due);
        JSONObject invalid = new JSONObject(savedSettings);
        invalid.getJSONObject("values").put("prayer.location", "fixture-unknown-city");
        try {
            CompanionCheck.check(prefs.edit().putString("test-event", record.toString())
                    .putString("settings", invalid.toString()).commit(), "Cannot prepare invalid phone settings");
            PhoneAlertTest.fire(c, record.getString("id"));
            CompanionCheck.check(!prefs.contains("test-event") && !prefs.contains("active-test")
                    && PhoneAlertTest.Result.FAILED.messageKey.equals(prefs.getString("test-result", ""))
                    && !PhonePlayback.playing(), "Invalid settings retained a claimed Adhan test");
        } finally {
            prefs.edit().putString("settings", savedSettings).apply();
            PhoneAlertTest.cancel(c);
        }
    }

    private static void selectedTestPreviews(Instrumentation test, SharedPreferences app) throws Exception {
        for (String language : new String[] {"en", "ar"}) {
            app.edit().putString("language", language).remove("tests.prayer").commit();
            MainActivity activity = LiveUiCheck.launch(test);
            try {
                PhoneUiCheck.on(test, () -> {
                    activity.tab("phone-settings");
                    activity.phoneUi.open("audio");
                    activity.body.findViewWithTag("tests.open").performClick();
                    CompanionCheck.check(activity.ar == language.equals("ar"), "Test preview language not applied");
                });
                if (language.equals("en")) {
                    previewServiceAdmission(test, activity);
                    leaveQueuedPreview(test, activity, activity::back);
                    leaveQueuedPreview(test, activity, () -> activity.tab("prayers"));
                }
                PhoneUiCheck.on(test, () -> {
                    activity.body.findViewWithTag("tests.prayer").performClick();
                    ListView prayers = activity.phoneUi.choiceDialog.getWindow().getDecorView().findViewWithTag("phone.choice.list");
                    CompanionCheck.check(prayers.getCount() == 5, "Test prayer included sunrise");
                    prayers.performItemClick(null, 0, 0);
                    CompanionCheck.check(app.getInt("tests.prayer", -1) == 0, "Test picker did not select Fajr");
                    activity.body.findViewWithTag("tests.background").performClick();
                    CompanionCheck.check(PhoneAlertTest.pending(activity), "Background test did not arm");
                });
                JSONObject background = new JSONObject(PhoneStore.preferences(activity).getString("test-event", ""));
                CompanionCheck.check(background.getInt("prayer") == 0
                        && background.getLong("due") - background.getLong("created") == 30000,
                        "Background preview lost its selected prayer or grace period");
                if (language.equals("en")) selectedBackgroundDelivery(test, activity, background);
                else PhoneUiCheck.on(test, () -> activity.body.findViewWithTag("phone.test.cancel").performClick());
                LiveUiCheck.untilUi(test, () -> activity.body.findViewWithTag("tests.adhan-short") != null);
                PhoneUiCheck.on(test, () -> activity.body.findViewWithTag("tests.adhan-short").performClick());
                PhoneRuntimeCheck.await(test, PhonePlayback::outputStarted, 5000, "Local short sample did not start");
                long shortStarted = SystemClock.elapsedRealtime();
                PhoneRuntimeCheck.await(test, () -> !PhoneAlertTest.previewing(), 16000, "Local short sample exceeded its cap");
                CompanionCheck.check(SystemClock.elapsedRealtime() - shortStarted >= 10000
                        && !PhoneAlertTest.pending(activity), "Short sample ended early or armed a background timer");
                LiveUiCheck.untilUi(test, () -> activity.body.findViewWithTag("tests.adhan-full") != null);
                PhoneUiCheck.on(test, () -> activity.body.findViewWithTag("tests.adhan-full").performClick());
                PhoneRuntimeCheck.await(test, PhonePlayback::outputStarted, 5000, "Local full sample did not start");
                assertRemains(test, FULL_PREVIEW_OBSERVATION_MS, PhoneAlertTest::previewing,
                        "Full sample inherited the twelve-second cap");
                PhoneUiCheck.on(test, () -> activity.body.findViewWithTag("phone.test.cancel").performClick());
                PhoneRuntimeCheck.await(test, () -> !PhoneAlertTest.previewing(), 5000, "Cancel kept the full sample playing");
                for (String id : new String[] {"tests.spoken", "tests.announcement"}) {
                    LiveUiCheck.untilUi(test, () -> activity.body.findViewWithTag(id) != null);
                    PhoneUiCheck.on(test, () -> activity.body.findViewWithTag(id).performClick());
                    PhoneRuntimeCheck.await(test, PhonePlayback::outputStarted, 5000, "Missing local playback for " + id);
                    PhoneRuntimeCheck.await(test, () -> !PhoneAlertTest.previewing(), 7000, "Local clip failed to finish " + id);
                }
            } finally {
                PhoneAlertTest.cancel(activity);
                PhoneUiCheck.on(test, activity::finish);
            }
        }
    }

    private static void leaveQueuedPreview(Instrumentation test, MainActivity activity, Runnable leave) throws Exception {
        PhoneUiCheck.on(test, () -> {
            activity.body.findViewWithTag("tests.adhan-short").performClick();
            CompanionCheck.check(!PhonePlayback.playing(), "Preview request was admitted before navigation");
            leave.run();
        });
        test.waitForIdleSync();
        assertRemains(test, QUEUED_PREVIEW_OBSERVATION_MS, () -> !PhonePlayback.playing(),
                "A queued preview played after leaving Test Alerts");
        PhoneUiCheck.on(test, () -> {
            activity.tab("phone-settings");
            activity.phoneUi.open("audio");
            activity.body.findViewWithTag("tests.open").performClick();
        });
    }

    private static void assertRemains(Instrumentation test, long duration, BooleanSupplier condition, String failure) {
        long start = SystemClock.uptimeMillis();
        boolean[] violated = {false};
        PhoneRuntimeCheck.await(test, () -> {
            violated[0] = !condition.getAsBoolean();
            return violated[0] || SystemClock.uptimeMillis() - start >= duration;
        }, duration + OBSERVATION_TIMEOUT_MARGIN_MS, "Timed out observing preview state");
        CompanionCheck.check(!violated[0], failure);
    }

    private static void selectedBackgroundDelivery(Instrumentation test, MainActivity activity, JSONObject background)
            throws Exception {
        String id = background.getString("id");
        PhoneRuntimeCheck.await(test, () -> id.equals(PhonePlayback.currentId()) && PhonePlayback.outputStarted(),
                45000, "The selected Fajr test did not reach playback");
        CompanionCheck.check(SystemClock.elapsedRealtime() >= background.getLong("due"),
                "The selected Fajr test played before its thirty-second countdown");
        PhoneStore settings = PhoneStore.read(activity);
        String voice = settings.data.voiceName(settings.voice(0), false);
        String title = PhoneAlarms.text(activity, "phone_test_adhan");
        Notification playback = Arrays.stream(activity.getSystemService(NotificationManager.class).getActiveNotifications())
                .map(item -> item.getNotification())
                .filter(item -> title.contentEquals(item.extras.getString(Notification.EXTRA_TITLE, ""))
                        && voice.contentEquals(item.extras.getString(Notification.EXTRA_TEXT, "")))
                .findFirst().orElseThrow(() -> new AssertionError("The test did not play the selected Fajr recording"));
        playback.deleteIntent.send();
        PhoneRuntimeCheck.await(test, () -> !PhonePlayback.playing() && !PhoneAlertTest.pending(activity),
                5000, "Dismissing the selected Fajr test did not stop playback");
    }

    private static void previewServiceAdmission(Instrumentation test, MainActivity activity) throws Exception {
        PhoneStore settings = PhoneStore.read(activity);
        SharedPreferences prefs = PhoneStore.preferences(activity);
        String originalAudioError = prefs.getString("audio-error", null);
        String realId = "test-admission-adhan";
        try {
            Map<String, String> realAudio = new LinkedHashMap<>(Map.of(
                    "reminders.enabled", "true", "prayer.location-ready", "true", "reminders.adhan", "true",
                    "prayer.adhan-fajr", "true", "quiet.enabled", "false", "call.fajr.enabled", "true",
                    "call.fajr.mode", "adhan", "call.fajr.weekdays", "127", "call.fajr.vibrate", "false"));
            for (int day = 0; day < 7; day++) realAudio.put("call.fajr.day-" + day + "-sound", "inherit");
            settings.changed(realAudio).save(activity);
            Intent preview = PhoneAlertTest.previewIntent(activity, settings, 0, PhoneTestPreview.ADHAN_SHORT);
            PhoneUiCheck.on(test, () -> {
                activity.startForegroundService(PhonePlayback.intent(activity, 0, "almalki", false, realId));
                PhoneAlertTest.startPreview(activity, preview);
            });
            PhoneRuntimeCheck.await(test, () -> resultShown(activity, "phone_stop_first"), 5000,
                    "A test preview queued behind an Adhan was not rejected");
            PhoneRuntimeCheck.await(test, () -> realId.equals(PhonePlayback.currentId()) && PhonePlayback.outputStarted(),
                    5000, "A queued test preview interrupted a real Adhan");
            PhoneUiCheck.on(test, () -> PhonePlayback.stop(activity));
            PhoneRuntimeCheck.await(test, () -> !PhonePlayback.playing(), 5000, "Fixture Adhan did not stop");

            prefs.edit().putString("audio-error", "fixture-live-audio-error").apply();
            Intent invalidPreview = PhoneAlertTest.previewIntent(activity, settings, 0, PhoneTestPreview.ADHAN_SHORT)
                    .putExtra("voice", "fixture-unknown-voice");
            PhoneUiCheck.on(test, () -> PhoneAlertTest.startPreview(activity, invalidPreview));
            PhoneRuntimeCheck.await(test, () -> resultShown(activity, "audio_failed"), 5000,
                    "The test screen did not report the failed preview");
            CompanionCheck.check("fixture-live-audio-error".equals(prefs.getString("audio-error", "")),
                    "A failed test preview overwrote the real Adhan error");
            PhoneRuntimeCheck.await(test, () -> !PhonePlayback.playing(), 5000, "Failed preview retained playback");

            CompanionCheck.check(PhoneAlertTest.schedule(activity, 0) == PhoneAlertTest.Result.PENDING,
                    "Selected scheduled test did not arm");
            JSONObject record = new JSONObject(prefs.getString("test-event", ""));
            long due = SystemClock.elapsedRealtime();
            record.put("created", due - PhoneAlertTest.GRACE_MS).put("due", due);
            CompanionCheck.check(prefs.edit().putString("test-event", record.toString()).commit(),
                    "Cannot prepare scheduled test failure");
            String id = record.getString("id");
            CompanionCheck.check(PhoneAlertTest.claim(activity, id, due) != null, "Cannot claim scheduled test");
            Intent invalidTest = PhonePlayback.intent(activity, 0, "fixture-unknown-voice", false, id)
                    .putExtra("test-token", id);
            PhoneUiCheck.on(test, () -> activity.startService(invalidTest));
            PhoneRuntimeCheck.await(test, () -> "phone_test_failed".equals(prefs.getString("test-result", ""))
                    && !PhonePlayback.playing(), 5000, "Scheduled playback failure did not finish its test");
            CompanionCheck.check("fixture-live-audio-error".equals(prefs.getString("audio-error", ""))
                    && !prefs.contains("active-test"), "Scheduled test failure changed the live error or retained its token");

            PhoneUiCheck.on(test, () -> activity.body.findViewWithTag("tests.adhan-short").performClick());
            PhoneRuntimeCheck.await(test, PhonePlayback::outputStarted, 5000, "Test preview did not recover after failure");
            CompanionCheck.check("fixture-live-audio-error".equals(prefs.getString("audio-error", "")),
                    "A successful test preview cleared the real Adhan error");
        } finally {
            PhoneAlertTest.cancel(activity);
            PhonePlayback.stop(activity);
            PhoneRuntimeCheck.await(test, () -> !PhonePlayback.playing(), 5000, "Test preview fixture retained playback");
            prefs.edit().putString("audio-error", originalAudioError).apply();
            settings.save(activity);
        }
    }

    private static boolean resultShown(MainActivity activity, String key) {
        TextView result = activity.body.findViewWithTag("phone.test.result");
        return result != null && result.getText().toString().equals(activity.t(key));
    }
}
