package tv.miqat.companion;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;
import org.json.JSONException;
import org.json.JSONObject;
import tv.miqat.companion.core.PhoneTestPreview;
import tv.miqat.core.UiContract;
import tv.miqat.core.ReminderEvent;
import tv.miqat.ui.AndroidUiBinding.Widget;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Actual thirty-second AlarmManager checks on an owned muted emulator; no TV or real schedule edits. */
final class PhoneTestCheck {
    private static final long FULL_PREVIEW_OBSERVATION_MS = 12_500;
    private static final long QUEUED_PREVIEW_OBSERVATION_MS = 1_000;
    private static final long NOTIFICATION_REPLAY_OBSERVATION_MS = 2_000;
    private static final long MAX_CLOCK_SAMPLE_SPAN_MS = 5;
    private static final long OBSERVATION_TIMEOUT_MARGIN_MS = 2_000;
    private static final String REAL_SCHEDULE_FIXTURE =
            "{\"id\":\"real-schedule\",\"kind\":\"call\",\"prayer\":0,\"time\":1,\"prayerTime\":1}";
    private static final String REAL_CLAIMS_FIXTURE = "[\"real-claim\"]";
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
            wrongSettingsTypeReportsFailure(c, prefs, savedSettings);
            invalidSettingsReleaseClaim(test, c, prefs, savedSettings);
            bootBroadcastsPreserveCurrentTests(c, prefs);
            selectedTestPreviews(test, app);
            CompanionCheck.check(savedSettings.equals(prefs.getString("settings","")), "Local tests changed the prayer settings");
            seedRealPrayerState(prefs);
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
            CompanionCheck.check(PhoneAlertTest.claim(c,boot.getString("id"),boot.getLong("due"))==null
                    && PhoneAlertTest.result(c).isEmpty(),"Stale callback produced a result in the new boot");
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
            CompanionCheck.check(PhoneAlertTest.claim(c,stale.getString("id"),stale.getLong("due")+PhoneAlertTest.EXPIRY_MS)==null
                            && "phone_test_failed".equals(PhoneAlertTest.result(c)),
                    "Expired test remained deliverable");
            CompanionCheck.check(savedSettings.equals(prefs.getString("settings","")), "Explicit tests changed prayer settings");
            CompanionCheck.check(REAL_SCHEDULE_FIXTURE.equals(prefs.getString("next-event", null)), "Explicit tests changed the next alarm");
            CompanionCheck.check(REAL_CLAIMS_FIXTURE.equals(prefs.getString("handled", null)), "Explicit tests changed handled alarms");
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
                    && "phone_test_finished".equals(PhoneAlertTest.result(c)),
                    "Test did not finish and release its one-shot token");
            CompanionCheck.check("fixture-live-audio-error".equals(prefs.getString("audio-error", "")),
                    "Finishing a successful scheduled test cleared the live Adhan error");
            CompanionCheck.check(savedSettings.equals(prefs.getString("settings",""))&&Objects.equals(afterRebuild,prefs.getString("next-event",null))
                    && REAL_CLAIMS_FIXTURE.equals(prefs.getString("handled", null)),"Adhan test mutated schedule state or enable flags");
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

    private static void bootBroadcastsPreserveCurrentTests(Context c, SharedPreferences prefs) throws Exception {
        for (String action : new String[] {Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED}) {
            CompanionCheck.check(PhoneAlertTest.schedule(c, true) == PhoneAlertTest.Result.PENDING, "Cannot arm boot test");
            String pending = prefs.getString("test-event", "");
            JSONObject record = new JSONObject(pending);
            int currentBoot = record.getInt("boot");
            int priorBoot = currentBoot > 0 ? currentBoot - 1 : currentBoot + 1;
            String stale = new JSONObject(pending).put("boot", priorBoot).toString();
            CompanionCheck.check(prefs.edit().putString("active-test", stale).commit(), "Cannot seed stale active test");
            PhoneAlertTest.onSystemBroadcast(c, action);
            CompanionCheck.check(pending.equals(prefs.getString("test-event", "")) && !prefs.contains("active-test"),
                    "Boot broadcast failed to preserve the pending test and discard the stale active test");
            CompanionCheck.check(PhoneAlertTest.claim(c, record.getString("id"), record.getLong("due")) != null,
                    "Boot broadcast made the current test unclaimable");
            String claimed = prefs.getString("active-test", "");
            CompanionCheck.check(prefs.edit().putString("test-event", stale).commit(), "Cannot seed stale pending test");
            PhoneAlertTest.onSystemBroadcast(c, action);
            CompanionCheck.check(!prefs.contains("test-event") && claimed.equals(prefs.getString("active-test", "")),
                    "Boot broadcast failed to preserve the claimed test and discard the stale pending test");
            JSONObject noEpoch = new JSONObject(claimed);
            noEpoch.remove("boot");
            CompanionCheck.check(prefs.edit().putString("active-test", noEpoch.toString())
                    .putString("test-event", new JSONObject(pending).put("boot", -1).toString()).commit(),
                    "Cannot seed invalid boot epochs");
            PhoneAlertTest.onSystemBroadcast(c, action);
            CompanionCheck.check(!prefs.contains("test-event") && !prefs.contains("active-test"),
                    "Boot broadcast retained an invalid boot epoch");
        }
        CompanionCheck.check(PhoneAlertTest.schedule(c, false) == PhoneAlertTest.Result.PENDING, "Cannot arm replacement test");
        PhoneAlertTest.onSystemBroadcast(c, Intent.ACTION_MY_PACKAGE_REPLACED);
        CompanionCheck.check(!prefs.contains("test-event") && !PhoneAlertTest.pending(c),
                "Package replacement retained a pending test");
    }

    private static void seedRealPrayerState(SharedPreferences prefs) {
        CompanionCheck.check(prefs.edit().putString("next-event", REAL_SCHEDULE_FIXTURE)
                .putString("handled", REAL_CLAIMS_FIXTURE).commit(), "Could not seed real prayer state");
    }

    private static boolean realPrayerStatePreserved(SharedPreferences prefs) {
        return REAL_SCHEDULE_FIXTURE.equals(prefs.getString("next-event", null))
                && REAL_CLAIMS_FIXTURE.equals(prefs.getString("handled", null));
    }

    private static void wrongSettingsTypeReportsFailure(Context c, SharedPreferences prefs, String savedSettings)
            throws JSONException {
        try {
            CompanionCheck.check(prefs.edit().putInt("settings", 0).commit(), "Cannot prepare wrong settings type");
            try {
                PhoneStore.read(c);
                throw new AssertionError("Settings read accepted a non-text preference");
            } catch (IOException invalid) {
                Throwable cause = invalid.getCause();
                CompanionCheck.check(cause instanceof PhoneFailure
                                && ClassCastException.class.getName().equals(cause.getMessage())
                                && Arrays.stream(cause.getStackTrace()).anyMatch(frame ->
                                        PhoneStore.class.getName().equals(frame.getClassName())
                                                && "read".equals(frame.getMethodName())),
                        "Settings read lost the redacted preference type exception or stack");
            }
            CompanionCheck.check(PhoneAlertTest.schedule(c, true) == PhoneAlertTest.Result.FAILED,
                    "Wrong settings type did not report a scheduling failure");
            CompanionCheck.check(PhoneAlertTest.preview(c, 0, PhoneTestPreview.ADHAN_SHORT) == PhoneAlertTest.Result.PREVIEW_FAILED
                    && !PhoneAlertTest.pending(c) && !PhonePlayback.playing(), "Wrong settings type did not reject the preview");
        } finally {
            prefs.edit().putString("settings", savedSettings).apply();
            PhoneAlertTest.cancel(c);
        }
    }

    private static void invalidSettingsReleaseClaim(Instrumentation test, Context c, SharedPreferences prefs, String savedSettings)
            throws JSONException {
        PhoneRuntimeCheck.await(test, () -> SystemClock.elapsedRealtime() >= PhoneAlertTest.GRACE_MS,
                PhoneAlertTest.GRACE_MS, "Emulator did not reach the test alert grace period");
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
            CompanionCheck.check(PhoneAlertTest.pending(c), "Invalid-settings callback did not have a valid due token");
            PhoneAlertTest.fire(c, record.getString("id"));
            CompanionCheck.check(!prefs.contains("test-event") && !prefs.contains("active-test")
                    && PhoneAlertTest.Result.FAILED.messageKey.equals(PhoneAlertTest.result(c))
                    && !PhonePlayback.playing(), "Invalid settings retained a claimed Adhan test");
        } finally {
            prefs.edit().putString("settings", savedSettings).apply();
            PhoneAlertTest.cancel(c);
        }
    }

    private static void selectedTestPreviews(Instrumentation test, SharedPreferences app) throws Exception {
        Map<String, String> changes = new LinkedHashMap<>();
        changes.put("call.fajr.before", "0");
        changes.put("call.fajr.after", "0");
        for (int day = 0; day < 7; day++) changes.put("call.fajr.day-" + day + "-sound", "inherit");
        for (String id : new String[] {"eve", "suhoor", "iftar", "ramadan", "ashura", "arafah", "white-days", "monday-thursday"})
            changes.put("fasting." + id, "false");
        PhoneStore schedule = PhoneRuntimeCheck.withDistantFajr(PhoneStore.read(test.getTargetContext()).changed(changes), "notification");
        long now = System.currentTimeMillis();
        ReminderEvent fajr = schedule.nextEvent(schedule.days(now), now, new String[0]);
        CompanionCheck.check(fajr != null && "call".equals(fajr.getKind()) && fajr.getPrayer() == 0
                        && fajr.getTime() > now + PhoneAlertTest.GRACE_MS, "Expected a future Fajr outside the test alarm window");
        for (String language : new String[] {"en", "ar"}) {
            app.edit().putString("language", language).remove("tests.prayer").commit();
            MainActivity activity = LiveUiCheck.launch(test);
            PhoneUiCoverage coverage = PhoneUiCoverage.tests(activity);
            try {
                PhoneUiCheck.on(test, () -> {
                    activity.tab("phone-settings");
                    activity.phoneUi.open("audio");
                    CompanionCheck.check(activity.ar == language.equals("ar"), "Test preview language not applied");
                });
                checkBootResultUi(test, activity);
                checkNotificationTest(test, activity, language.equals("en"), schedule, fajr);
                PhoneUiCheck.on(test, () -> activity.body.findViewWithTag("tests.open").performClick());
                PhoneUiCheck.on(test, () -> {
                    coverage.collect(activity);
                    ViewGroup prayer = activity.body.findViewWithTag("tests.prayer");
                    CompanionCheck.check(prayer != null && prayer.hasOnClickListeners(),
                            "Test prayer row does not open the picker");
                    if (!activity.ar) PhoneUiCoverage.checkRejectedBinding(prayer, "tests.prayer.edit", null,
                            () -> coverage.collect(activity), "Duplicate native phone list editor tests.prayer");
                });
                if (language.equals("en")) {
                    previewServiceAdmission(test, activity);
                    leaveQueuedPreview(test, activity, activity::back);
                    leaveQueuedPreview(test, activity, () -> activity.tab("prayers"));
                }
                selectFajrPreview(test, activity, language.equals("ar"));
                checkBackgroundPreview(test, activity, app, coverage, language.equals("ar"));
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
                LiveUiCheck.untilUi(test, activity::isDestroyed);
            }
        }
    }

    private static void checkBootResultUi(Instrumentation test, MainActivity activity) throws Exception {
        SharedPreferences prefs = PhoneStore.preferences(activity);
        PhoneAlertTest.saveResult(activity, PhoneAlertTest.Result.SENT);
        int current = prefs.getInt("test-result-boot", -1);
        CompanionCheck.check(current >= 0, "The test result has no boot count");
        for (String action : new String[] {Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED}) {
            PhoneAlertTest.onSystemBroadcast(activity, action);
            checkRenderedResult(test, activity, "phone_test_sent");
        }

        CompanionCheck.check(PhoneAlertTest.schedule(activity, false) == PhoneAlertTest.Result.PENDING,
                "Could not prepare a test record for the previous boot");
        JSONObject record = new JSONObject(prefs.getString("test-event", ""));
        int prior = current == 0 ? 1 : current - 1;
        prefs.edit().putString("test-event", new JSONObject(record.toString()).put("boot", prior).toString())
                .putString("test-result", "phone_test_sent").putInt("test-result-boot", prior).apply();
        checkRenderedResult(test, activity, "");
        CompanionCheck.check(!prefs.contains("test-event") && !prefs.contains("test-result")
                        && !prefs.contains("test-result-boot"), "The previous boot's test survived the first render");

        prefs.edit().putString("test-result", "phone_test_sent").apply();
        checkRenderedResult(test, activity, "");
        prefs.edit().putString("test-result", "phone_test_sent").putString("test-result-boot", "invalid").apply();
        PhoneAlertTest.onSystemBroadcast(activity, Intent.ACTION_BOOT_COMPLETED);
        CompanionCheck.check(!prefs.contains("test-result") && !prefs.contains("test-result-boot"),
                "Boot cleanup retained an invalid result epoch");

        prefs.edit().putString("test-event", record.put("mode", "invalid").toString()).apply();
        checkRenderedResult(test, activity, "phone_test_failed");
        PhoneAlertTest.cancel(activity);
        checkRenderedResult(test, activity, "");
    }

    private static void checkRenderedResult(Instrumentation test, MainActivity activity, String expected) {
        PhoneUiCheck.on(test, () -> {
            activity.render();
            CompanionCheck.check(expected.isEmpty() ? activity.body.findViewWithTag("phone.test.result") == null
                            : resultShown(activity, expected), "Unexpected test result after rendering");
        });
    }

    private static void checkScheduledFajr(Context c, SharedPreferences prefs, ReminderEvent fajr) throws Exception {
        JSONObject event = new JSONObject(prefs.getString("next-event", ""));
        CompanionCheck.check(fajr.getId().equals(event.getString("id")) && fajr.getKind().equals(event.getString("kind"))
                        && event.getInt("prayer") == fajr.getPrayer() && event.getLong("prayerTime") == (long) fajr.getPrayerTime()
                        && event.getLong("time") == (long) fajr.getTime() && fajr.getTime() > System.currentTimeMillis(),
                "Notification test did not preserve the calculated Fajr alarm");
        PhoneRuntimeCheck.checkRegisteredAlarm(c, (long) fajr.getTime());
    }

    private static void checkNotificationTest(Instrumentation test, MainActivity activity, boolean deliver,
            PhoneStore schedule, ReminderEvent fajr) throws Exception {
        SharedPreferences prefs = PhoneStore.preferences(activity);
        String previousSchedule = prefs.getString("next-event", null);
        String previousClaims = prefs.getString("handled", null);
        String previousSettings = prefs.getString("settings", null);
        try {
            String scheduledSettings;
            synchronized (PhoneStore.LOCK) {
                schedule.save(activity);
                CompanionCheck.check(prefs.edit().putString("handled", REAL_CLAIMS_FIXTURE).commit(), "Cannot seed prior prayer claim");
                PhoneAlarms.rebuild(activity);
                checkScheduledFajr(activity, prefs, fajr);
                scheduledSettings = prefs.getString("settings", null);
            }
            PhoneUiCheck.on(test, () -> {
                View action = activity.body.findViewWithTag("phone.test.notification");
                CompanionCheck.check(PhoneUiCoverage.matchesEditor(action, Widget.BUTTON, true)
                                && "tests.phone-notification".equals(action.getTag(R.id.companion_action))
                                && action.performClick(),
                        "Could not activate the enabled notification test row");
                CompanionCheck.check(PhoneAlertTest.pending(activity), "Notification test row did not arm");
            });
            JSONObject notification = new JSONObject(prefs.getString("test-event", ""));
            String id = notification.getString("id");
            long dueElapsed = notification.getLong("due");
            long earliestPostTime = earliestWallDeadline(dueElapsed);
            CompanionCheck.check("notification".equals(notification.getString("mode")) && !notification.has("prayer")
                            && dueElapsed - notification.getLong("created") == PhoneAlertTest.GRACE_MS,
                    "Notification test row armed the wrong test or grace period");
            PhoneAlertTest.fire(activity, id);
            CompanionCheck.check(SystemClock.elapsedRealtime() < dueElapsed, "Test callback was not invoked during the grace period");
            CompanionCheck.check(notice(activity) == null && PhoneAlertTest.pending(activity) && !PhonePlayback.playing(),
                    "Early notification test callback produced output");
            if (deliver) {
                checkBootReceiver(test, activity, Intent.ACTION_LOCKED_BOOT_COMPLETED, fajr);
                checkBootReceiver(test, activity, Intent.ACTION_BOOT_COMPLETED, fajr);
                checkPublishedNotification(test, activity, id, earliestPostTime);
                CompanionCheck.check("phone_test_sent".equals(PhoneAlertTest.result(activity)),
                        "Notification delivery did not record a result for this boot");
            } else {
                PhoneUiCheck.on(test, () -> {
                    View cancel = activity.body.findViewWithTag("phone.test.cancel");
                    CompanionCheck.check(cancel != null && cancel.performClick() && !PhoneAlertTest.pending(activity)
                                    && notice(activity) == null, "The Arabic cancel row did not cancel the notification test");
                });
            }
            synchronized (PhoneStore.LOCK) {
                checkScheduledFajr(activity, prefs, fajr);
                CompanionCheck.check(Objects.equals(scheduledSettings, prefs.getString("settings", null))
                                && REAL_CLAIMS_FIXTURE.equals(prefs.getString("handled", null)),
                        "Notification test changed real prayer settings or claim history");
            }
        } finally {
            PhoneAlertTest.cancel(activity);
            synchronized (PhoneStore.LOCK) {
                CompanionCheck.check(prefs.edit().putString("settings", previousSettings).putString("handled", previousClaims).commit(),
                        "Could not restore prayer settings and claim history");
                PhoneAlarms.rebuild(activity);
                CompanionCheck.check(Objects.equals(previousSchedule, prefs.getString("next-event", null)),
                        "Could not restore the previous real prayer schedule");
            }
        }
    }

    private static void checkBootReceiver(Instrumentation test, Context c, String action, ReminderEvent fajr)
            throws Exception {
        Intent boot = new Intent(action).setPackage(c.getPackageName());
        boolean registered = c.getPackageManager().queryBroadcastReceivers(boot, PackageManager.MATCH_DIRECT_BOOT_AWARE)
                .stream().anyMatch(info -> PrayerAlarm.class.getName().equals(info.activityInfo.name));
        CompanionCheck.check(registered, "PrayerAlarm is not registered for " + action);
        SharedPreferences prefs = PhoneStore.preferences(c);
        PhoneAlarms.cancel(c);
        AtomicBoolean received = new AtomicBoolean();
        // An ordered result receiver supplies the PendingResult for goAsync without sending a protected boot broadcast.
        PrayerAlarm receiver = new PrayerAlarm() {
            @Override public void onReceive(Context context, Intent trigger) {
                super.onReceive(context, boot);
                received.set(true);
            }
        };
        String harness = test.getContext().getPackageName();
        c.sendOrderedBroadcast(new Intent(harness + ".CHECK_BOOT_RECEIVER").setPackage(harness), null, receiver,
                null, Activity.RESULT_OK, null, null);
        PhoneRuntimeCheck.await(test, () -> received.get() && prefs.contains("next-event"), 5000,
                "PrayerAlarm did not rebuild Fajr after " + action);
        synchronized (PhoneStore.LOCK) {
            checkScheduledFajr(c, prefs, fajr);
            CompanionCheck.check(PhoneAlertTest.pending(c), "PrayerAlarm cancelled the current test after " + action);
        }
    }

    private static long earliestWallDeadline(long dueElapsed) throws Exception {
        long[] deadline = new long[1];
        LiveUiCheck.until(() -> {
            long before = SystemClock.elapsedRealtime();
            long wall = System.currentTimeMillis();
            long after = SystemClock.elapsedRealtime();
            if (after - before > MAX_CLOCK_SAMPLE_SPAN_MS) return false;
            deadline[0] = wall + (dueElapsed - after);
            return true;
        }, () -> "Could not sample the notification deadline clocks within " + MAX_CLOCK_SAMPLE_SPAN_MS + " ms");
        return deadline[0];
    }

    private static void checkPublishedNotification(Instrumentation test, MainActivity activity, String id,
            long earliestPostTime) throws Exception {
        String title = activity.t("phone_test_notification");
        PhoneRuntimeCheck.await(test, () -> notice(activity) != null, 45000,
                "Actual thirty-second notification test did not reach Android");
        try {
            PhoneRuntimeCheck.shell(test, "cmd statusbar expand-notifications");
            LiveUiCheck.until(() -> notificationVisible(test, title),
                    () -> "SystemUI did not publish the actual thirty-second notification");
            var posted = notice(activity);
            CompanionCheck.check(posted != null && title.contentEquals(
                            posted.getNotification().extras.getString(Notification.EXTRA_TITLE, "")),
                    "OS notification test posted the wrong notification");
            CompanionCheck.check(posted.getPostTime() >= earliestPostTime,
                    "OS notification test posted at " + posted.getPostTime() + " before its deadline " + earliestPostTime);
            PhoneAlertTest.fire(activity, id);
            long replayAt = SystemClock.uptimeMillis();
            LiveUiCheck.until(() -> {
                var current = notice(activity);
                CompanionCheck.check(current != null && current.getKey().equals(posted.getKey())
                                && current.getPostTime() == posted.getPostTime() && notificationVisible(test, title),
                        "Duplicate test callback replaced or removed its published notification");
                return SystemClock.uptimeMillis() - replayAt >= NOTIFICATION_REPLAY_OBSERVATION_MS;
            }, () -> "Could not observe the published notification after replay");
        } finally {
            PhoneRuntimeCheck.shell(test, "cmd statusbar collapse");
        }
        LiveUiCheck.untilUi(test, activity::hasWindowFocus);
    }

    @SuppressWarnings("deprecation")
    private static boolean notificationVisible(Instrumentation test, String title) {
        var node = PhonePresentationCheck.notificationText(test, title);
        if (node == null) return false;
        node.recycle();
        return true;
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
        }, duration + OBSERVATION_TIMEOUT_MARGIN_MS, "Timed out observing state: " + failure);
        CompanionCheck.check(!violated[0], failure);
    }

    private static void selectFajrPreview(Instrumentation test, MainActivity activity, boolean arabic)
            throws Exception {
        String[] expected = UiContract.INSTANCE.choices("tests.prayer");
        var names = new Catalog(test.getTargetContext()).data.getJSONObject("prayerNames").getJSONArray(arabic ? "ar" : "en");
        ListView[] picker = new ListView[1];
        PhoneUiCheck.on(test, () -> {
            CompanionCheck.check(activity.body.findViewWithTag("tests.prayer").performClick(),
                    "Test prayer picker did not open");
            picker[0] = activity.phoneUi.choiceDialog.getWindow().getDecorView().findViewWithTag("phone.choice.list");
            CompanionCheck.check(picker[0] != null && picker[0].getCount() == expected.length,
                    "Test prayer picker does not match the shared choice count");
        });
        ListView choices = picker[0];
        if (!arabic) PhoneUiCheck.on(test, () -> {
            choices.setEnabled(false);
            try {
                PhoneUiCoverage.checkRejected(() -> PhoneUiCoverage.choiceRow(choices, 0), "Native choice list is disabled");
            } finally {
                choices.setEnabled(true);
            }
        });
        for (int index = 0; index < expected.length; index++) {
            int position = index;
            String id = expected[position];
            String name = names.getString(Integer.parseInt(id));
            PhoneUiCoverage.showChoiceRow(test, choices, position);
            PhoneUiCheck.on(test, () -> {
                CompanionCheck.check(choices.getItemAtPosition(position) instanceof Choices.Option option
                                && id.equals(option.value), "Wrong test prayer choice at " + position + ": expected " + id);
                CompanionCheck.check(PhoneUiCoverage.choiceRow(choices, position) instanceof TextView label
                                && label.isEnabled() && choices.getAdapter().isEnabled(position)
                                && name.contentEquals(label.getText()),
                        "Test prayer picker did not render an enabled localized choice for " + id);
            });
        }
        int fajr = Arrays.asList(expected).indexOf("0");
        CompanionCheck.check(fajr >= 0, "Shared test prayers do not include Fajr");
        PhoneUiCoverage.showChoiceRow(test, choices, fajr);
        PhoneUiCheck.on(test, () -> CompanionCheck.check(
                choices.performItemClick(PhoneUiCoverage.choiceRow(choices, fajr), fajr, choices.getItemIdAtPosition(fajr)),
                "Could not select Fajr from the test prayer picker"));
        LiveUiCheck.untilUi(test, () -> activity.phoneUi.choiceDialog == null);
    }

    private static void checkBackgroundPreview(Instrumentation test, MainActivity activity, SharedPreferences app,
                                               PhoneUiCoverage coverage, boolean arabic) throws Exception {
        SharedPreferences prefs = PhoneStore.preferences(activity);
        String previousSchedule = prefs.getString("next-event", null);
        String previousClaims = prefs.getString("handled", null);
        try {
            PhoneUiCheck.on(test, () -> {
                CompanionCheck.check(app.getInt("tests.prayer", -1) == 0, "Test picker did not select Fajr");
                seedRealPrayerState(prefs);
                activity.body.findViewWithTag("tests.background").performClick();
                CompanionCheck.check(PhoneAlertTest.pending(activity), "Background test did not arm");
                CompanionCheck.check(realPrayerStatePreserved(prefs), "Arming the Background test changed real prayer state");
            });
            PhoneUiCheck.on(test, () -> coverage.collect(activity));
            coverage.verify();
            JSONObject background = new JSONObject(prefs.getString("test-event", ""));
            CompanionCheck.check(background.getInt("prayer") == 0
                    && background.getLong("due") - background.getLong("created") == 30000,
                    "Background preview lost its selected prayer or grace period");
            if (arabic) PhoneUiCheck.on(test, () -> activity.body.findViewWithTag("phone.test.cancel").performClick());
            else selectedBackgroundDelivery(test, activity, background);
            CompanionCheck.check(realPrayerStatePreserved(prefs), "Finishing the Background test changed real prayer state");
        } finally {
            CompanionCheck.check(prefs.edit().putString("next-event", previousSchedule)
                    .putString("handled", previousClaims).commit(), "Could not restore real prayer state");
        }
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
            PhoneRuntimeCheck.await(test, () -> "phone_test_failed".equals(PhoneAlertTest.result(activity))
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
