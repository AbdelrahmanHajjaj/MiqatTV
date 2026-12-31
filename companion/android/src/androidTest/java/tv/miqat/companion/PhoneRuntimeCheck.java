package tv.miqat.companion;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.os.SystemClock;
import android.view.View;
import android.widget.ListView;

import tv.miqat.core.ReminderEvent;

import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Explicit owned-emulator suite. Grant notification/exact-alarm access first; audio output is
 * muted.
 */
@SuppressWarnings("deprecation")
final class PhoneRuntimeCheck {
    static void focus(Instrumentation test) throws Exception {
        Context context = test.getTargetContext();
        PhoneStore original = PhoneStore.read(context);
        AudioManager audio = context.getSystemService(AudioManager.class);
        AudioFocusRequest competingMedia = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setOnAudioFocusChangeListener(change -> {})
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .build();
        try {
            original.changed(Map.of("reminders.enabled", "true", "prayer.location-ready", "true",
                    "reminders.volume", "0", "reminders.alarm-mode", "false", "reminders.full-screen", "false",
                    "quiet.enabled", "false", "call.fajr.enabled", "true", "call.fajr.mode", "adhan",
                    "call.fajr.weekdays", "127", "call.fajr.default-audio", "true")).save(context);
            test.runOnMainSync(() -> context.startForegroundService(
                    PhonePlayback.intent(context, 0, "almalki", false, "focus-fixture")));
            await(test, PhonePlayback::outputStarted, 10_000, "Scheduled Adhan did not start");
            Notification notice = Arrays.stream(context.getSystemService(NotificationManager.class).getActiveNotifications())
                    .map(item -> item.getNotification())
                    .filter(item -> (item.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0)
                    .findFirst().orElseThrow();
            MediaSession.Token token = notice.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION);
            MediaController controller = new MediaController(context, token);
            long before = controller.getPlaybackState().getPosition();
            test.runOnMainSync(() -> CompanionCheck.check(audio.requestAudioFocus(competingMedia)
                    == AudioManager.AUDIOFOCUS_REQUEST_GRANTED, "Competing media did not gain focus"));
            SystemClock.sleep(1_500);
            test.waitForIdleSync();
            CompanionCheck.check(PhonePlayback.outputStarted() && PhonePlayback.currentId().equals("focus-fixture")
                    && controller.getPlaybackState().getPosition() > before, "Adhan stopped advancing under media focus");
            notice.deleteIntent.send();
            await(test, () -> !PhonePlayback.playing(), 5000, "Dismissing Adhan did not stop it");
        } finally {
            audio.abandonAudioFocusRequest(competingMedia);
            PhonePlayback.stop(context);
            original.save(context);
            PhoneAlarms.rebuild(context);
        }
    }

    static void denied(Instrumentation test) throws Exception {
        Context c = test.getTargetContext();
        PhoneStore original = PhoneStore.read(c);
        CompanionCheck.check(
                !PhoneAlarms.exact(c) || !PhoneAlarms.notifications(c),
                "Revoke a prayer permission before the denial fixture");
        try {
            Map<String, String> changes = new LinkedHashMap<>();
            changes.put("reminders.enabled", "true");
            changes.put("prayer.location-ready", "true");
            changes.put("quiet.enabled", "false");
            changes.put("call.fajr.enabled", "true");
            changes.put("call.fajr.mode", "adhan");
            changes.put("call.fajr.weekdays", "127");
            original.changed(changes).save(c);
            String status = PhoneAlarms.rebuild(c);
            if (!PhoneAlarms.notifications(c)) {
                CompanionCheck.check(status.equals("phone_permission_missing"), "Notification denial must be visible");
                CompanionCheck.check(!PhoneStore.preferences(c).contains("next-event"), "Denied notifications scheduled alerts");
            } else {
                CompanionCheck.check(status.equals("phone_alerts_approximate"), "Inexact fallback must be disclosed");
                String record = PhoneStore.preferences(c).getString("next-event", "");
                CompanionCheck.check(!record.isEmpty() && new org.json.JSONObject(record).optBoolean("approximate"),
                        "Exact access denial did not register an approximate alarm");
            }
            CompanionCheck.check(!PhonePlayback.playing(), "Permission inspection started playback");
            android.content.pm.ActivityInfo receiver =
                    c.getPackageManager()
                            .getReceiverInfo(new ComponentName(c, PrayerAlarm.class), 0);
            android.content.pm.ServiceInfo service =
                    c.getPackageManager()
                            .getServiceInfo(new ComponentName(c, PhonePlayback.class), 0);
            CompanionCheck.check(
                    !receiver.exported
                            && receiver.directBootAware
                            && !service.exported
                            && service.directBootAware,
                    "Prayer components must stay private and recover before unlock");
        } finally {
            original.save(c);
            PhoneAlarms.rebuild(c);
        }
    }

    static PhoneStore withDistantFajr(PhoneStore settings, String mode) throws Exception {
        Map<String, String> changes = new LinkedHashMap<>();
        changes.put("reminders.enabled", "true");
        changes.put("prayer.location-ready", "true");
        changes.put("call.fajr.mode", mode);
        changes.put("call.fajr.enabled", "true");
        changes.put("call.fajr.weekdays", "127");
        changes.put("quiet.enabled", "false");
        changes.put("prayer.latitude", "30.0444");
        changes.put("prayer.longitude", "31.2357");
        changes.put("prayer.method", "EGYPTIAN");
        changes.put("prayer.zone", "Africa/Cairo");
        changes.put("call.fajr.offset", "0");
        for (String prayer : new String[] {"dhuhr", "asr", "maghrib", "isha"})
            changes.put("call." + prayer + ".mode", "off");
        PhoneStore base = settings.changed(changes);
        long now = System.currentTimeMillis();
        return base.changed(Collections.singletonMap("call.fajr.offset", base.day(now, 0).times[0] >= now ? "30" : "-30"));
    }

    static void checkRegisteredAlarm(Context c, long expected) {
        AlarmManager.AlarmClockInfo alarm = c.getSystemService(AlarmManager.class).getNextAlarmClock();
        CompanionCheck.check(alarm != null && alarm.getTriggerTime() == expected, "Actual OS alarm clock registration");
    }

    static void run(Instrumentation test) throws Exception {
        PhoneAudioRouteCheck.run(test,false);
        PhonePresentationCheck.run(test,"all",false);
        Context c = test.getTargetContext();
        SharedPreferences preferences = PhoneStore.preferences(c);
        Map<String, ?> original = new HashMap<>(preferences.getAll());
        java.io.File audioDirectory=PhoneAudio.directory(c),audioIndex=new java.io.File(audioDirectory,"library.json");
        byte[] originalIndex=audioIndex.exists()?java.nio.file.Files.readAllBytes(audioIndex.toPath()):null;
        Set<String> originalAudio=new HashSet<>();
        java.io.File[] originalFiles=audioDirectory.listFiles();
        if(originalFiles==null)throw new java.io.IOException("Cannot snapshot fixture audio");
        for(java.io.File file:originalFiles)if(file.getName().matches("[a-f0-9]{64}[.]audio"))originalAudio.add(file.getName());
        android.media.AudioManager systemAudio =
                c.getSystemService(android.media.AudioManager.class);
        int alarmVolume = systemAudio.getStreamVolume(android.media.AudioManager.STREAM_ALARM);
        CompanionCheck.check(
                PhoneAlarms.exact(c) && PhoneAlarms.notifications(c),
                "Grant exact-alarm/notification permissions on the owned emulator before this"
                        + " suite");
        MainActivity[] home = {null};
        try {
            PhonePlayback.stop(c);
            PhoneAlarms.cancel(c);
            // An alert left by an earlier run would be grouped with the Adhan notification checked below.
            c.getSystemService(NotificationManager.class).cancelAll();
            Map<String, String> changes = new LinkedHashMap<>();
            changes.put("reminders.volume", "0");
            changes.put("reminders.duration", "30");
            changes.put("reminders.full-screen", "false");
            changes.put("reminders.volume-keys", "false");
            PhoneStore base = withDistantFajr(PhoneStore.read(c).changed(changes), "adhan");
            base.save(c);
            PhoneAlarms.channels(c);
            c.sendBroadcast(new Intent(c, PrayerAlarm.class).setAction(PhoneAlarms.REFRESH));
            await(
                    test,
                    () -> preferences.contains("next-event"),
                    10000,
                    "Recovery broadcast did not rebuild the next alarm");
            CompanionCheck.check(
                    !PhonePlayback.playing(), "Recovery must not start audio directly");
            CompanionCheck.check(
                    preferences.edit().putString("handled", "[]").remove("audio-error").commit(),
                    "Cannot initialize alarm fixture");
            preferences.edit().putBoolean("onboarding-seen", true).commit();
            home[0] = LiveUiCheck.launch(test);
            Intent otherApp = new Intent(android.provider.Settings.ACTION_SETTINGS);
            String otherPackage = otherApp.resolveActivity(c.getPackageManager()).getPackageName();
            PhoneUiCheck.on(test, () -> home[0].startActivity(otherApp));
            await(
                    test,
                    () -> !home[0].phoneForeground,
                    5000,
                    "Other app did not become active before the alarm");
            awaitPackage(test, otherPackage);
            long now = System.currentTimeMillis(), time = now + 3000;
            ReminderEvent event =
                    new ReminderEvent("phone:call:0:" + time, "call", 0, time, now - 65 * 60000L);
            PhoneAlarms.arm(c, event, now);
            checkRegisteredAlarm(c, time);
            shell(test, "input keyevent KEYCODE_SLEEP");
            await(
                    test,
                    () -> !c.getSystemService(android.os.PowerManager.class).isInteractive(),
                    5000,
                    "Owned emulator did not enter screen-off state");
            await(
                    test,
                    () ->
                            PhonePlayback.outputStarted()
                                    && PhonePlayback.currentId().equals(event.getId()),
                    15000,
                    "Actual alarm did not start foreground audio");
            CompanionCheck.check(
                    Arrays.stream(
                                    c.getSystemService(NotificationManager.class)
                                            .getActiveNotifications())
                            .anyMatch(n ->
                                    (n.getNotification().flags
                                                    & Notification.FLAG_FOREGROUND_SERVICE)
                                            != 0),
                    "Foreground playback notification missing");
            CompanionCheck.check(
                    !c.getSystemService(android.os.PowerManager.class).isInteractive(),
                    "Background-only adhan forced the screen on");
            shell(test, "input keyevent KEYCODE_WAKEUP");
            shell(test, "wm dismiss-keyguard");
            awaitPackage(test, otherPackage);
            CompanionCheck.check(
                    otherPackage.equals(activePackage(test)),
                    "Scheduled adhan forced a window over the active app");
            PhoneUiCheck.on(
                    test,
                    () ->
                            c.startActivity(
                                    new Intent(c, MainActivity.class)
                                            .addFlags(
                                                    Intent.FLAG_ACTIVITY_NEW_TASK
                                                            | Intent
                                                                    .FLAG_ACTIVITY_REORDER_TO_FRONT)));
            await(test, () -> home[0].phoneForeground, 5000, "Could not reopen Miqat during adhan");
            PhoneUiCheck.on(test, () -> home[0].startActivity(otherApp));
            long switchedAt = SystemClock.elapsedRealtime();
            await(
                    test,
                    () ->
                            SystemClock.elapsedRealtime() - switchedAt >= 1500
                                    && !home[0].phoneForeground,
                    5000,
                    "Could not continue using another app during adhan");
            awaitPackage(test, otherPackage);
            CompanionCheck.check(
                    PhonePlayback.outputStarted()
                            && PhonePlayback.currentId().equals(event.getId()),
                    "Leaving Miqat stopped scheduled adhan");
            CompanionCheck.check(
                    PhoneAlarms.claim(c, event.getId(), System.currentTimeMillis()) == null,
                    "Duplicate event was accepted");
            PhoneAdhanCheck.stop(test, c, event);
            await(
                    test,
                    () -> !PhonePlayback.playing(),
                    5000,
                    "Stop did not release foreground playback");
            CompanionCheck.check(
                    systemAudio.getStreamVolume(android.media.AudioManager.STREAM_ALARM)
                            == alarmVolume,
                    "Miqat changed global alarm volume");
            PhoneUiCheck.on(test, home[0]::finish);
            LiveUiCheck.untilUi(test, home[0]::isDestroyed);
            home[0] = null;
            PhoneAdhanCheck.screen(test, c);
            // A stale/early fixture event must not be claimed or produce playback.
            now = System.currentTimeMillis();
            ReminderEvent expired =
                    new ReminderEvent(
                            "phone:call:0:expired", "call", 0, now - 120000, now - 120000);
            PhoneAlarms.arm(c, expired, now);
            CompanionCheck.check(
                    PhoneAlarms.claim(c, expired.getId(), now) == null, "Expired prayer accepted");
            PhoneAlarms.cancel(c);
            ReminderEvent future =
                    new ReminderEvent("phone:call:0:future", "call", 0, now + 60000, now + 60000);
            PhoneAlarms.arm(c, future, now);
            CompanionCheck.check(
                    PhoneAlarms.claim(c, future.getId(), now) == null, "Early prayer accepted");
            PhoneAlarms.cancel(c);
            // User preview uses the same foreground player; an external focus owner stops it.
            test.runOnMainSync(() ->
                    c.startForegroundService(
                            PhonePlayback.intent(c, 0, "almalki", true, "preview-fixture")));
            await(test, PhonePlayback::outputStarted, 10000, "Preview did not start");
            test.runOnMainSync(() ->
                    c.startForegroundService(
                            PhonePlayback.intent(c, 0, "almalki", true, "replacement-preview")));
            await(
                    test,
                    () ->
                            PhonePlayback.outputStarted()
                                    && PhonePlayback.currentId().equals("replacement-preview"),
                    10000,
                    "Replacing preview did not release/restart the player");
            android.media.AudioManager audio = c.getSystemService(android.media.AudioManager.class);
            android.media.AudioFocusRequest focus =
                    new android.media.AudioFocusRequest.Builder(
                                    android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                            .setOnAudioFocusChangeListener(change -> {})
                            .setAudioAttributes(
                                    new android.media.AudioAttributes.Builder()
                                            .setUsage(
                                                    android.media.AudioAttributes
                                                            .USAGE_VOICE_COMMUNICATION)
                                            .build())
                            .build();
            test.runOnMainSync(() -> audio.requestAudioFocus(focus));
            try {
                await(
                        test,
                        () -> !PhonePlayback.playing(),
                        5000,
                        "Audio focus loss did not release playback");
            } finally {
                audio.abandonAudioFocusRequest(focus);
            }
            test.runOnMainSync(() ->
                    c.startForegroundService(
                            PhonePlayback.intent(c, 0, "almalki", true, "bounded-preview").putExtra("preview-cap-seconds",20)));
            await(test, PhonePlayback::outputStarted, 10000, "Bounded preview did not start");
            long previewStarted = SystemClock.elapsedRealtime();
            await(
                    test,
                    () -> !PhonePlayback.playing(),
                    24000,
                    "Audition exceeded its explicit fixture cap");
            CompanionCheck.check(
                    SystemClock.elapsedRealtime() - previewStarted >= 18000
                            && !preferences.contains("audio-error"),
                    "Preview failed instead of completing its bounded playback");
            long selectedDuration;
            try (android.content.res.AssetFileDescriptor file = c.getAssets().openFd("adhan/almalki.mp3")) {
                android.media.MediaMetadataRetriever metadata = new android.media.MediaMetadataRetriever();
                try {
                    metadata.setDataSource(file.getFileDescriptor(),file.getStartOffset(),file.getLength());
                    selectedDuration=Long.parseLong(metadata.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION))/20;
                } finally { metadata.release(); }
            }
            test.runOnMainSync(() -> c.startForegroundService(
                    PhonePlayback.intent(c, 0, "almalki", true, "percentage-preview-fixture")
                            .putExtra("length-preview", true).putExtra("length-percent", 5)
                            .putExtra("preview-cap-seconds",20)));
            await(test, PhonePlayback::outputStarted, 10000, "Selected percentage preview did not start");
            Notification selectedNotice = Arrays.stream(c.getSystemService(NotificationManager.class).getActiveNotifications())
                    .map(n -> n.getNotification()).filter(n -> (n.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0).findFirst()
                    .orElseThrow(() -> new AssertionError("Percentage preview notification missing"));
            android.media.session.MediaSession.Token selectedToken = selectedNotice.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION);
            long selectedPosition = new android.media.session.MediaController(c,selectedToken).getPlaybackState().getPosition();
            CompanionCheck.check(selectedPosition>=0&&selectedPosition<1500,"Percentage preview did not start at recording beginning");
            long percentageStarted=SystemClock.elapsedRealtime();
            await(test,()->!PhonePlayback.playing(),20000,"Percentage preview did not stop at its selected cutoff");
            CompanionCheck.check(SystemClock.elapsedRealtime()-percentageStarted>=selectedDuration-1500
                    && SystemClock.elapsedRealtime()-percentageStarted<=selectedDuration+3000
                    && !preferences.contains("audio-error"),"Percentage preview did not play the selected recording fraction");
            home[0] = LiveUiCheck.launch(test);
            test.runOnMainSync(() -> c.startForegroundService(
                    PhonePlayback.intent(c, 0, "almalki", true, "percentage-navigation-fixture")
                            .putExtra("length-preview", true).putExtra("length-percent", 50).putExtra("preview-cap-seconds",20)));
            await(test, PhonePlayback::outputStarted, 10000, "Navigation preview did not start");
            PhoneUiCheck.on(test, () -> home[0].phoneUi.open("audio"));
            await(test, () -> !PhonePlayback.playing(), 3000, "Leaving the editor retained its percentage preview");
            audition(test, c);
            PhoneAudio.importFile(c, c.getAssets().open("adhan/almalki.mp3"), "call.fajr.voice");
            Map<String, String> overrides = new LinkedHashMap<>();
            overrides.put("call.fajr.default-audio", "false");
            overrides.put("call.fajr.volume", "15");
            overrides.put("call.fajr.duration", "30");
            PhoneStore.read(c).changed(overrides).save(c);
            test.runOnMainSync(() ->
                    c.startForegroundService(
                            PhonePlayback.intent(c, 0, "custom", false, "custom-bounded-fixture")));
            await(test, PhonePlayback::outputStarted, 10000, "Private custom audio did not start");
            long customStarted = SystemClock.elapsedRealtime();
            long pausedFor = PhoneAdhanCheck.pause(test, c);
            await(
                    test,
                    () -> !PhonePlayback.playing(),
                    34000,
                    "Per-prayer duration did not stop custom audio");
            CompanionCheck.check(
                    SystemClock.elapsedRealtime() - customStarted >= 28000 + pausedFor
                            && !preferences.contains("audio-error"),
                    "Custom playback failed instead of reaching its per-prayer bound");
            PhoneStore beforeDraft = PhoneStore.read(c);
            try {
                Map<String, String> draft = new LinkedHashMap<>();
                draft.put("audio.custom.default", beforeDraft.value("audio.custom.fajr"));
                draft.put("audio.custom.fajr", "");
                draft.put("reminders.voice", "custom");
                draft.put("call.fajr.voice", "almalki");
                beforeDraft.changed(draft).save(c);
                test.runOnMainSync(() ->
                        c.startForegroundService(
                                PhonePlayback.intent(c, 0, "custom", true, "inherited-custom-draft")
                                        .putExtra("default-voice", true)));
                await(
                        test,
                        PhonePlayback::outputStarted,
                        10000,
                        "Inherited custom audition used the saved per-prayer slot");
                PhonePlayback.stop(c);
                await(test, () -> !PhonePlayback.playing(), 5000, "Custom draft Stop failed");
                draft.put("audio.custom.default", "");
                draft.put("audio.custom.fajr", beforeDraft.value("audio.custom.fajr"));
                draft.put("reminders.voice", "almalki");
                draft.put("call.fajr.voice", "inherit");
                beforeDraft.changed(draft).save(c);
                test.runOnMainSync(() ->
                        c.startForegroundService(
                                PhonePlayback.intent(
                                                c, 0, "custom", true, "per-prayer-custom-draft")
                                        .putExtra("default-voice", false)));
                await(
                        test,
                        PhonePlayback::outputStarted,
                        10000,
                        "Per-prayer custom audition used the inherited slot");
                PhonePlayback.stop(c);
                await(test, () -> !PhonePlayback.playing(), 5000, "Custom draft cleanup failed");
            } finally {
                beforeDraft.save(c);
            }
            for (String mode : new String[] {"vibration", "silent"}) {
                // Space these posts apart from the rapid preview notifications and each other.
                // Android can shed notification updates when a fixture posts them back to back.
                SystemClock.sleep(1000);
                PhoneStore.read(c)
                        .changed(Collections.singletonMap("call.fajr.mode", mode))
                        .save(c);
                long stamp = System.currentTimeMillis();
                PhoneAlarms.notify(
                        c,
                        new ReminderEvent("mode-fixture:" + mode, "call", 0, stamp, stamp),
                        false);
                String expectedChannel =
                        mode.equals("vibration") ? PhoneAlarms.VIBRATION : PhoneAlarms.SILENT;
                // Android enqueues notification publication on its service worker.
                await(
                        test,
                        () ->
                                Arrays.stream(
                                                c.getSystemService(NotificationManager.class)
                                                        .getActiveNotifications())
                                        .anyMatch(n ->
                                                n.getNotification()
                                                        .getChannelId()
                                                        .equals(expectedChannel)),
                        5000,
                        "Dedicated notification output missing: " + mode);
                CompanionCheck.check(
                        !PhonePlayback.playing(), "Silent/vibration mode started adhan playback");
            }
            PhoneStore.read(c).changed(Collections.singletonMap("call.fajr.mode", "adhan")).save(c);
            test.runOnMainSync(() ->
                    c.startForegroundService(
                            PhonePlayback.intent(c, 0, "almalki", false, "disable-fixture")));
            await(test, PhonePlayback::outputStarted, 10000, "Disable fixture did not start");
            PhoneStore.read(c)
                    .changed(Collections.singletonMap("reminders.enabled", "false"))
                    .save(c);
            PhoneAlarms.rebuild(c);
            await(
                    test,
                    () -> !PhonePlayback.playing(),
                    5000,
                    "Disabling alerts did not stop current playback");
            CompanionCheck.check(
                    !PhonePlayback.playing() && !PhoneStore.preferences(c).contains("next-event"),
                    "Disabled alerts retained active playback/alarm");
            // Closing a preview would resume the audio editor and rebuild alarms over the next fixture.
            PhoneUiCheck.on(test, home[0]::finish);
            LiveUiCheck.untilUi(test, home[0]::isDestroyed);
            home[0] = null;
            PhoneTestCheck.run(test);
        } finally {
            shell(test, "input keyevent KEYCODE_WAKEUP");
            shell(test, "wm dismiss-keyguard");
            if (home[0] != null) PhoneUiCheck.on(test, home[0]::finish);
            PhoneAlertTest.cancel(c);
            PhonePlayback.stop(c);
            await(test,()->!PhonePlayback.playing(),5000,"Runtime fixture cleanup retained playback");
            PhoneAlarms.cancel(c);
            SharedPreferences.Editor restore = preferences.edit().clear();
            for (Map.Entry<String, ?> entry : original.entrySet()) {
                Object value = entry.getValue();
                String key = entry.getKey();
                if (value instanceof String) restore.putString(key, (String) value);
                else if (value instanceof Boolean) restore.putBoolean(key, (Boolean) value);
                else if (value instanceof Integer) restore.putInt(key, (Integer) value);
                else if (value instanceof Long) restore.putLong(key, (Long) value);
                else if (value instanceof Float) restore.putFloat(key, (Float) value);
                else throw new IllegalStateException("Unexpected fixture preference type");
            }
            CompanionCheck.check(restore.commit(), "Cannot restore alarm fixture");
            synchronized(PhoneStore.LOCK) {
                if(originalIndex==null)java.nio.file.Files.deleteIfExists(audioIndex.toPath());
                else {
                    java.io.File part=java.io.File.createTempFile("runtime-index-",".part",audioDirectory);
                    try {
                        try(java.io.FileOutputStream output=new java.io.FileOutputStream(part)) {output.write(originalIndex);output.getFD().sync();}
                        java.nio.file.Files.move(part.toPath(),audioIndex.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    } finally {java.nio.file.Files.deleteIfExists(part.toPath());}
                }
                java.io.File[] after=audioDirectory.listFiles();
                if(after==null)throw new java.io.IOException("Cannot restore fixture audio");
                for(java.io.File file:after)if(file.getName().matches("[a-f0-9]{64}[.]audio")&&!originalAudio.contains(file.getName()))java.nio.file.Files.delete(file.toPath());
            }
            PhoneAlarms.rebuild(c);
        }
    }

    static void shell(Instrumentation test, String command) throws java.io.IOException {
        try (java.io.InputStream input =
                new android.os.ParcelFileDescriptor.AutoCloseInputStream(
                        test.getUiAutomation().executeShellCommand(command))) {
            while (input.read() != -1) {}
        }
    }

    private static void awaitPackage(Instrumentation test, String expected) {
        // Accessibility queries must not block the app main thread serving their requests.
        long deadline = SystemClock.uptimeMillis() + 5000;
        do {
            if (expected.equals(activePackage(test))) return;
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError("Active window did not return to " + expected);
    }

    static String activePackage(Instrumentation test) {
        android.view.accessibility.AccessibilityNodeInfo root =
                test.getUiAutomation().getRootInActiveWindow();
        if (root == null) return "";
        try {
            return String.valueOf(root.getPackageName());
        } finally {
            root.recycle();
        }
    }

    private static void audition(Instrumentation test, Context c) throws Exception {
        String saved = PhoneStore.read(c).value("reminders.voice");
        MainActivity a = LiveUiCheck.launch(test);
        try {
            ListView[] choices = new ListView[1];
            PhoneUiCheck.on(
                    test,
                    () -> {
                        a.phoneUi.open("default-audio");
                        a.body.findViewWithTag("phone.reminders.voice.edit").performClick();
                        choices[0] =
                                a.phoneUi
                                        .choiceDialog
                                        .getWindow()
                                        .getDecorView()
                                        .findViewWithTag("phone.voice.list");
                        choices[0].setSelection(0);
                    });
            await(
                    test,
                    () -> choices[0].getFirstVisiblePosition() == 0 && choices[0].getChildCount() > 0,
                    5000,
                    "First voice row did not appear");
            PhoneUiCheck.on(
                    test,
                    () -> {
                        View row = choices[0].getChildAt(0);
                        View listen = row.findViewWithTag("phone.voice.preview");
                        CompanionCheck.check(listen != null && listen.isShown(), "Voice row has no Listen control");
                        row.findViewById(android.R.id.text1).performClick();
                        CompanionCheck.check(listen.performClick(), "Voice row did not accept Listen");
                    });
            await(
                    test,
                    PhonePlayback::outputStarted,
                    10000,
                    "Voice-sheet audition did not start playback");
            CompanionCheck.check(
                    PhoneStore.read(c).value("reminders.voice").equals(saved),
                    "Audition committed a voice");
            PhoneUiCheck.on(test, () -> a.phoneUi.choiceDialog.getButton(-2).performClick());
            await(
                    test,
                    () -> !PhonePlayback.playing(),
                    5000,
                    "Voice-sheet Cancel did not stop audition");
            CompanionCheck.check(
                    PhoneStore.read(c).value("reminders.voice").equals(saved),
                    "Voice-sheet Cancel changed voice");
        } finally {
            PhoneUiCheck.on(test, a::finish);
        }
    }

    static void await(Instrumentation test, BooleanSupplier condition, long timeout, String error) {
        await(test, condition, timeout, () -> error);
    }

    static void await(Instrumentation test, BooleanSupplier condition, long timeout, Supplier<String> error) {
        long until = SystemClock.uptimeMillis() + timeout;
        boolean[] ready = {false};
        do {
            test.runOnMainSync(() -> ready[0] = condition.getAsBoolean());
            if (ready[0]) return;
            SystemClock.sleep(50);
        } while (SystemClock.uptimeMillis() < until);
        CompanionCheck.check(false, error.get());
    }
}
