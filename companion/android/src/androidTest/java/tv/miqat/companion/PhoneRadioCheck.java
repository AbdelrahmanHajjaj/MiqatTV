package tv.miqat.companion;

import android.app.Instrumentation;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import tv.miqat.core.ReminderEvent;

import static tv.miqat.companion.CompanionCheck.check;
import static tv.miqat.companion.PhoneRuntimeCheck.await;
import static tv.miqat.companion.PhoneRuntimeCheck.shell;
import static tv.miqat.companion.PhoneUiCheck.on;

/** Targeted media check on an owned muted emulator. The fixture serves a packaged recording over loopback. */
@SuppressWarnings("deprecation")
final class PhoneRadioCheck {
    static void run(Instrumentation test, String scenario, boolean capture) throws Exception {
        Context c = test.getTargetContext();
        boolean offline = scenario.equals("offline");
        boolean dismiss = scenario.equals("dismiss");
        boolean artwork = scenario.equals("artwork");
        boolean checkResume = scenario.equals("fixture") || scenario.equals("alarm-route");
        boolean fixture = offline || dismiss || artwork || scenario.equals("fixture") || scenario.equals("alarm-route");
        if (fixture && !offline && !dismiss)
            check(PhoneAlarms.notifications(c), "Grant prayer notification access before scheduling Adhan");
        String id = fixture ? "cairo" : scenario;
        PhoneData data = PhoneData.get(c);
        JSONObject station = data.station(id);
        check(station != null, "Unknown radio test station");
        String originalUrl = station.getString("url");
        SharedPreferences prefs = c.getSharedPreferences("companion", Context.MODE_PRIVATE);
        String previousStation = prefs.getString(PhoneRadio.STATION_PREFERENCE, null);
        String previousLanguage = prefs.getString("language", null);
        SharedPreferences prayers = PhoneStore.preferences(c);
        Boolean previousResume = prayers.contains(PhoneRadio.RESUME_PREFERENCE) ? PhoneRadio.resumeAfterAdhan(c) : null;
        boolean seen = prayers.getBoolean("onboarding-seen", false);
        PhoneStore previous = PhoneStore.read(c);
        AtomicBoolean available = new AtomicBoolean(!offline);
        CountDownLatch respond = new CountDownLatch(offline ? 1 : 0);
        MainActivity a = null;
        try (ServerSocket server = fixture ? new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")) : null) {
            if (fixture) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                try (var input = c.getAssets().open("adhan/almalki.mp3")) {
                    byte[] buffer = new byte[8192];
                    for (int size; (size = input.read(buffer)) != -1;) bytes.write(buffer, 0, size);
                }
                byte[] recording = bytes.toByteArray();
                Thread stream = new Thread(() -> serve(server, recording, available, respond), "radio fixture");
                stream.setDaemon(true);
                stream.start();
                station.put("url", "http://127.0.0.1:" + server.getLocalPort() + "/live.mp3");
            }
            prayers.edit().putBoolean("onboarding-seen", true).remove(PhoneRadio.RESUME_PREFERENCE).commit();
            if (artwork) previous.changed(Map.of("appearance.theme", "mihrab",
                    "appearance.background", "plain")).save(c);
            boolean arabic = scenario.equals("alarm-route");
            prefs.edit().putString(PhoneRadio.STATION_PREFERENCE, id)
                    .putString("language", arabic ? "ar" : "en").commit();
            a = LiveUiCheck.launch(test);
            MainActivity home = a;
            on(test, () -> {
                check(home.findViewById(android.R.id.content).findViewWithTag("phone.radio.open").performClick(),
                        "Radio is missing from the prayer home toolbar");
                check(!PhoneRadio.hasSession(), "Opening Radio started a connection");
                check(home.page.equals("prayers") && home.radio.popup.isShowing(),
                        "Radio replaced the prayer Home instead of opening a popup");
                check(popup(home, "radio.popup").getLayoutDirection() == (arabic ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR),
                        "Radio popup has the wrong language direction");
                click(home, checkResume ? "radio.playback" : "radio.play");
            });
            if (offline) {
                recoverFromFailure(test, c, home, available, respond);
                return;
            }
            await(test, () -> PhoneRadio.status().equals("phone_radio_live"), 24000,
                    "Station did not become audible: " + id);
            on(test, () -> check(((Switch) popup(home, "radio.playback")).isChecked(),
                    "Live radio does not show the playback switch as on"));
            PhoneUiCheck.capture(test, home, arabic ? "radio-ar" : "radio-en", capture);
            MediaController player = mediaPlayer(test, c);
            if (!fixture) return;
            on(test, () -> click(home, "radio.close"));
            if (artwork) {
                checkArtwork(test, c, home, player, capture);
                return;
            }
            awaitRadioNotice(test, c, player, data, station, arabic, false);
            if (!dismiss) {
                on(test, () -> {
                    View quick = home.findViewById(android.R.id.content).findViewWithTag("phone.radio.quick");
                    check(quick.isShown() && data.text("phone_pause", arabic).contentEquals(quick.getContentDescription())
                            && quick.performClick(), "Home shortcut did not pause Radio");
                });
                StatusBarNotification paused = awaitRadioNotice(test, c, player, data, station, arabic, true);
                paused.getNotification().contentIntent.send();
                await(test, () -> home.page.equals("prayers") && home.radio.popup != null
                        && home.radio.popup.isShowing(), 5000, "Media notification did not open the Home popup");
                on(test, () -> click(home, "radio.play"));
                await(test, () -> PhoneRadio.status().equals("phone_radio_live"), 15000, "Popup Play did not reconnect");
                if (!arabic) {
                    checkPublishedPauseStop(test, c, player, data, station);
                    on(test, () -> click(home, "radio.play"));
                    await(test, () -> PhoneRadio.status().equals("phone_radio_live"), 15000,
                            "Popup Play did not start a new session after paused notification Stop");
                    player = mediaPlayer(test, c);
                    awaitRadioNotice(test, c, player, data, station, false, false);
                    checkRapidStop(test, c, home, player);
                    on(test, () -> click(home, "radio.play"));
                    await(test, () -> PhoneRadio.status().equals("phone_radio_live"), 15000,
                            "Popup Play did not start a new session after rapid Stop");
                    player = mediaPlayer(test, c);
                }
                on(test, () -> click(home, "radio.close"));
            }
            shell(test, "am start -W -a android.settings.SETTINGS");
            await(test, () -> !home.phoneForeground, 10000, "Radio fixture did not background Miqat");
            if (dismiss) {
                shell(test, "cmd statusbar expand-settings");
                AccessibilityNodeInfo control = mediaNode(test, "Pause");
                try {
                    PhoneUiCheck.capture(test, c, "radio-system-media", capture);
                    check(control.performAction(AccessibilityNodeInfo.ACTION_CLICK), "System media Pause is unavailable");
                } finally {
                    control.recycle();
                }
                awaitRadioNotice(test, c, player, data, station, false, true);
                dismissMedia(test, PhoneRadio.stationName(station, false));
                await(test, () -> !PhoneRadio.hasSession() && radioNotice(c) == null, 5000,
                        "Dismissing the paused media card left a radio session active");
                return;
            }
            audioAndAdhan(test, c, previous, arabic, false, false);
            player.getTransportControls().play();
            await(test, () -> PhoneRadio.status().equals("phone_radio_live"), 15000,
                    "Media Play did not reconnect");
            on(test, () -> PhoneRadio.setResumeAfterAdhan(c, true));
            audioAndAdhan(test, c, previous, arabic, true, false);
            if (arabic) {
                audioAndAdhan(test, c, previous, true, true, true);
                return;
            }
            String settingsPackage = new Intent(android.provider.Settings.ACTION_SETTINGS)
                    .resolveActivity(c.getPackageManager()).getPackageName();
            LiveUiCheck.until(() -> c.getSystemService(PowerManager.class).isInteractive()
                    && !c.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked()
                    && settingsPackage.equals(PhoneRuntimeCheck.activePackage(test)));
            clickSystemMedia(test, "Pause");
            String pausedKey = awaitRadioNotice(test, c, player, data, station, false, true).getKey();
            clickSystemMedia(test, "Play");
            await(test, () -> PhoneRadio.status().equals("phone_radio_live"), 15000,
                    "System media Play did not resume paused radio");
            String resumedKey = awaitRadioNotice(test, c, player, data, station, false, false).getKey();
            check(pausedKey.equals(resumedKey), "Radio replaced the paused card on Play");
            if (Build.VERSION.SDK_INT >= 33) clickSystemMedia(test, "Stop radio");
            else radioNotice(c).actions[1].actionIntent.send();
            await(test, () -> !PhoneRadio.hasSession() && radioNotice(c) == null, 5000,
                    "Stop left the radio session or media notification active");
        } finally {
            respond.countDown();
            on(test, PhoneRadio::stop);
            PhonePlayback.stop(c);
            if (a != null) {
                MainActivity done = a;
                on(test, done::finish);
            }
            station.put("url", originalUrl);
            prefs.edit().putString(PhoneRadio.STATION_PREFERENCE, previousStation)
                    .putString("language", previousLanguage).commit();
            SharedPreferences.Editor restore = prayers.edit().putBoolean("onboarding-seen", seen);
            if (previousResume == null) restore.remove(PhoneRadio.RESUME_PREFERENCE);
            else restore.putBoolean(PhoneRadio.RESUME_PREFERENCE, previousResume);
            restore.commit();
            previous.save(c);
            PhoneAlarms.rebuild(c);
            shell(test, "cmd statusbar collapse");
            shell(test, "input keyevent KEYCODE_WAKEUP");
            shell(test, "wm dismiss-keyguard");
        }
    }

    private static void checkArtwork(Instrumentation test, Context c, MainActivity home,
            MediaController player, boolean capture) throws Exception {
        Bitmap mihrab = artwork(player);
        check(mihrab != null && radioNotice(c).getLargeIcon() != null,
                "Native radio player did not receive its theme artwork");
        on(test, () -> check(home.phoneUi.save(Map.of("appearance.theme", "forest"), false),
                "Could not change the active theme"));
        await(test, () -> artwork(player) != null && !mihrab.sameAs(artwork(player)), 5000,
                "Changing only the theme did not recolor the active media session");
        Bitmap forest = artwork(player);
        if (capture) captureSystemMedia(test, c, "radio-forest-plain");
        on(test, () -> check(home.phoneUi.save(Map.of("appearance.background", "tea_hills"), false),
                "Could not change the active background"));
        await(test, () -> artwork(player) != null && !forest.sameAs(artwork(player)), 5000,
                "Changing only the background did not refresh the active media session");
        if (capture) captureSystemMedia(test, c, "radio-forest-tea-hills");
        Bitmap forestPhoto = artwork(player);
        String palette = new JSONObject().put("version", 1)
                .put("colors", new JSONObject().put("gold-400", "#8EDBD2")).toString();
        on(test, () -> check(home.phoneUi.save(Map.of("appearance.theme", "custom", "appearance.preset", "mihrab",
                "appearance.background", "eight_point_stars", PhoneTheme.STORAGE, palette), false),
                "Could not apply Custom with the Mihrab artwork recipe"));
        await(test, () -> artwork(player) != null && !forestPhoto.sameAs(artwork(player)), 5000,
                "Applying Custom did not refresh the active media session");
        Bitmap customMihrab = artwork(player);
        on(test, () -> check(home.phoneUi.save(Map.of("appearance.preset", "carbon"), false),
                "Could not change the preset behind the saved Custom palette"));
        await(test, () -> artwork(player) != null && !customMihrab.sameAs(artwork(player)), 5000,
                "Changing only the Custom artwork recipe did not refresh the active media session");
        check(player.getSessionToken().equals(mediaPlayer(test, c).getSessionToken())
                        && player.getPlaybackState().getState() == PlaybackState.STATE_PLAYING,
                "Artwork refresh interrupted the playing session");
    }

    private static Bitmap artwork(MediaController player) {
        MediaMetadata metadata = player.getMetadata();
        return metadata == null ? null : metadata.getBitmap(MediaMetadata.METADATA_KEY_ART);
    }

    private static void captureSystemMedia(Instrumentation test, Context c, String name) throws Exception {
        shell(test, "cmd statusbar expand-settings");
        try {
            mediaNode(test, "Pause").recycle();
            PhoneUiCheck.capture(test, c, name, true);
        } finally {
            shell(test, "cmd statusbar collapse");
        }
    }

    private static void recoverFromFailure(Instrumentation test, Context c, MainActivity home,
            AtomicBoolean available, CountDownLatch respond) throws Exception {
        MediaController media = mediaPlayer(test, c);
        AtomicInteger reconnects = new AtomicInteger();
        MediaController.Callback callback = new MediaController.Callback() {
            @Override public void onPlaybackStateChanged(PlaybackState playback) {
                if (playback != null && playback.getState() == PlaybackState.STATE_BUFFERING)
                    reconnects.incrementAndGet();
            }
        };
        media.registerCallback(callback, new Handler(Looper.getMainLooper()));
        try {
            respond.countDown();
            await(test, () -> PhoneRadio.status().equals("phone_radio_retrying"), 16000,
                    "Unavailable connection did not enter bounded retry");
            on(test, () -> check(((Switch) popup(home, "radio.playback")).isChecked(),
                    "A pending retry did not keep the playback switch on"));
            await(test, () -> PhoneRadio.status().equals("phone_radio_failed"), 85000,
                    "Radio kept retrying an unavailable stream");
            check(reconnects.get() >= 4, "Radio gave up before four automatic reconnects");
            await(test, () -> {
                Notification notice = radioNotice(c);
                PlaybackState playback = media.getPlaybackState();
                return notice != null && (notice.flags & Notification.FLAG_FOREGROUND_SERVICE) == 0
                        && playback != null && playback.getState() == PlaybackState.STATE_ERROR
                        && (playback.getActions() & PlaybackState.ACTION_PLAY) != 0;
            }, 5000, "Failed radio still appeared to be playing in Android media controls");
            on(test, () -> {
                TextView status = (TextView) popup(home, "radio.status");
                View quick = home.findViewById(android.R.id.content).findViewWithTag("phone.radio.quick");
                check("Station unavailable".contentEquals(status.getText())
                                && popup(home, "radio.pause") == null
                                && !((Switch) popup(home, "radio.playback")).isChecked()
                                && quick.isEnabled() && "Play".contentEquals(quick.getContentDescription()),
                        "Radio failure did not restore Play and explain why playback stopped");
            });
            available.set(true);
            on(test, () -> click(home, "radio.play"));
            await(test, () -> PhoneRadio.status().equals("phone_radio_live"), 15000,
                    "A single Play did not reconnect the failed stream");
            on(test, () -> click(home, "radio.playback"));
            await(test, () -> !PhoneRadio.hasSession() && radioNotice(c) == null, 5000,
                    "Turning playback off left the recovered radio session active");
        } finally {
            media.unregisterCallback(callback);
        }
    }

    private static void audioAndAdhan(Instrumentation test, Context c, PhoneStore previous, boolean alarm,
                                      boolean optIn, boolean stopRadio) throws Exception {
        shell(test, "input keyevent KEYCODE_SLEEP");
        await(test, () -> !c.getSystemService(PowerManager.class).isInteractive(), 5000, "Screen stayed on");
        check(radioNotice(c) != null
                && (radioNotice(c).flags & Notification.FLAG_FOREGROUND_SERVICE) != 0,
                "Radio lost its foreground notification with the screen off");
        PhoneAlarms.cancel(c);
        Map<String, String> changes = new LinkedHashMap<>();
        changes.put("reminders.enabled", "true");
        changes.put("prayer.location-ready", "true");
        changes.put("quiet.enabled", "false");
        changes.put("reminders.full-screen", "false");
        changes.put("reminders.alarm-mode", Boolean.toString(alarm));
        changes.put("reminders.volume", "0");
        changes.put("call.fajr.enabled", "true");
        changes.put("call.fajr.mode", "adhan");
        changes.put("call.fajr.weekdays", "127");
        previous.changed(changes).save(c);
        long now = System.currentTimeMillis(), time = now + 3000;
        ReminderEvent event = new ReminderEvent("phone:call:0:" + time, "call", 0, time, time);
        PhoneAlarms.arm(c, event, now);
        await(test, () -> PhonePlayback.outputStarted() && event.getId().equals(PhonePlayback.currentId()),
                15000, "The scheduled Adhan did not start");
        await(test, () -> PhoneRadio.status().equals("phone_radio_adhan") && !PhoneRadio.engaged(),
                1000, "Radio was still active during Adhan");
        check(PhoneRadio.requested() == optIn, "Adhan did not retain only opted-in playback");
        MediaController player = mediaPlayer(test, c);
        check((player.getPlaybackState().getActions() & PlaybackState.ACTION_PLAY) == 0,
                "The radio media session offered Play during Adhan");
        if (stopRadio) {
            stopMedia(player);
            await(test, () -> !PhoneRadio.hasSession() && PhonePlayback.playing(),
                    5000, "Stop radio did not end the paused session independently of Adhan");
        }
        PhonePlayback.stop(c);
        if (optIn && !stopRadio) {
            await(test, () -> !PhonePlayback.playing() && PhoneRadio.status().equals("phone_radio_live"),
                    15000, "Radio did not resume after Adhan with the screen off");
        } else {
            await(test, () -> !PhonePlayback.playing() && !PhoneRadio.requested(), 5000,
                    "Adhan restarted paused or stopped radio");
        }
        shell(test, "input keyevent KEYCODE_WAKEUP");
        shell(test, "wm dismiss-keyguard");
    }

    private static void click(MainActivity a, String tag) {
        View view = popup(a, tag);
        check(view != null && view.isShown() && view.isEnabled(), "Missing radio action " + tag);
        boolean clicked = view.performClick();
        check(view instanceof Switch || clicked, "Radio action has no click handler " + tag);
    }

    private static View popup(MainActivity a, String tag) {
        return a.radio.popup.getWindow().getDecorView().findViewWithTag(tag);
    }

    private static List<StatusBarNotification> radioNotices(Context c) {
        List<StatusBarNotification> notices = new ArrayList<>();
        for (StatusBarNotification entry : c.getSystemService(NotificationManager.class).getActiveNotifications()) {
            if (PhoneRadio.CHANNEL.equals(entry.getNotification().getChannelId())) notices.add(entry);
        }
        return notices;
    }

    private static Notification radioNotice(Context c) {
        List<StatusBarNotification> notices = radioNotices(c);
        return notices.isEmpty() ? null : notices.get(0).getNotification();
    }

    private static StatusBarNotification awaitRadioNotice(Instrumentation test, Context c, MediaController player,
            PhoneData data, JSONObject station, boolean arabic, boolean paused) throws Exception {
        String statusKey = paused ? "phone_radio_paused" : "phone_radio_live";
        String status = data.text(statusKey, arabic);
        String transport = data.text(paused ? "phone_resume" : "phone_pause", arabic);
        String stop = data.text("phone_radio_stop", arabic);
        String title = PhoneRadio.stationName(station, arabic);
        StatusBarNotification[] matched = {null};
        await(test, () -> {
            List<StatusBarNotification> notices = radioNotices(c);
            if (notices.size() != 1 || !statusKey.equals(PhoneRadio.status())) return false;
            StatusBarNotification entry = notices.get(0);
            Notification notice = entry.getNotification();
            boolean foreground = (notice.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0;
            PlaybackState playback = player.getPlaybackState();
            if (foreground == paused || !title.contentEquals(notice.extras.getString(Notification.EXTRA_TITLE, ""))
                    || !status.contentEquals(notice.extras.getString(Notification.EXTRA_TEXT, ""))
                    || !notice.extras.getString(Notification.EXTRA_TEMPLATE, "").endsWith("$MediaStyle")
                    || notice.contentIntent == null || notice.deleteIntent == null
                    || !player.getSessionToken().equals(notice.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION))
                    || notice.actions == null || notice.actions.length != 2
                    || !transport.contentEquals(notice.actions[0].title) || notice.actions[0].actionIntent == null
                    || !stop.contentEquals(notice.actions[1].title) || notice.actions[1].actionIntent == null
                    || playback == null
                    || playback.getState() != (paused ? PlaybackState.STATE_PAUSED : PlaybackState.STATE_PLAYING)) {
                return false;
            }
            long expected = PlaybackState.ACTION_STOP | (paused ? PlaybackState.ACTION_PLAY : PlaybackState.ACTION_PAUSE);
            long forbidden = paused ? PlaybackState.ACTION_PAUSE : PlaybackState.ACTION_PLAY;
            if ((playback.getActions() & expected) != expected || (playback.getActions() & forbidden) != 0
                    || playback.getCustomActions().stream().noneMatch(action ->
                            "tv.miqat.companion.STOP_RADIO".equals(action.getAction())
                                    && stop.contentEquals(action.getName()))) {
                return false;
            }
            matched[0] = entry;
            return true;
        }, 5000, "Expected one Radio notification reading " + status + " with " + transport + " and " + stop
                + " from the current media session");
        StatusBarNotification entry = matched[0];
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            LiveUiCheck.until(() -> postedRadioPayload(test, entry.getKey(), status, transport, stop));
        return entry;
    }

    private static void checkPublishedPauseStop(Instrumentation test, Context c, MediaController player,
            PhoneData data, JSONObject station) throws Exception {
        String title = PhoneRadio.stationName(station, false);
        String playingKey = awaitRadioNotice(test, c, player, data, station, false, false).getKey();
        boolean listsPostedKeys = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R;
        try {
            clickSystemMedia(test, "Pause");
            StatusBarNotification paused = awaitRadioNotice(test, c, player, data, station, false, true);
            check(playingKey.equals(paused.getKey()), "Radio replaced the playing card on Pause");
            awaitStationPlay(test, title);
            LiveUiCheck.until(() -> visibleStationTitles(test, title) == 1);
            awaitRadioStopped(test, c, player, "Paused notification Stop",
                    () -> paused.getNotification().actions[1].actionIntent.send());
            if (listsPostedKeys) LiveUiCheck.until(() -> !radioNoticePosted(test, playingKey));
            LiveUiCheck.until(() -> visibleStationTitles(test, title) == 0);
        } finally {
            shell(test, "cmd statusbar collapse");
        }
    }

    private static boolean postedRadioPayload(Instrumentation test, String key, String status,
            String transport, String stop) throws IOException {
        // Android's app-facing query includes enqueued updates, but shell `get` reads the posted record.
        // UiAutomation passes the command to Runtime.exec without a shell to strip quotes.
        check(key.chars().noneMatch(Character::isWhitespace), "Radio notification key contains whitespace");
        boolean matchedText = false;
        boolean actions = false;
        int actionCount = 0;
        List<String> expectedActions = List.of(transport, stop);
        try (BufferedReader reader = notificationCommand(test, "get " + key)) {
            for (String raw; (raw = reader.readLine()) != null;) {
                String line = raw.trim();
                if (line.startsWith("android.text=")) matchedText = line.endsWith(" (" + status + ")");
                if (line.equals("actions={")) {
                    actions = true;
                    continue;
                }
                if (!actions) continue;
                if (line.equals("}")) {
                    actions = false;
                    continue;
                }
                if (actionCount >= expectedActions.size() || !line.startsWith(
                        "[" + actionCount + "] \"" + expectedActions.get(actionCount) + "\" -> PendingIntent")) {
                    return false;
                }
                actionCount++;
            }
        }
        return matchedText && actionCount == expectedActions.size();
    }

    private static BufferedReader notificationCommand(Instrumentation test, String operation) {
        return new BufferedReader(new InputStreamReader(new ParcelFileDescriptor.AutoCloseInputStream(
                test.getUiAutomation().executeShellCommand("cmd notification " + operation)), StandardCharsets.UTF_8));
    }

    private static boolean radioNoticePosted(Instrumentation test, String key) throws IOException {
        try (BufferedReader reader = notificationCommand(test, "list")) {
            for (String posted; (posted = reader.readLine()) != null;) {
                if (key.equals(posted)) return true;
            }
            return false;
        }
    }

    private static int visibleStationTitles(Instrumentation test, String title) {
        int count = 0;
        for (AccessibilityWindowInfo window : test.getUiAutomation().getWindows()) {
            AccessibilityNodeInfo root = window.getRoot();
            try {
                if (root == null || !"com.android.systemui".equals(String.valueOf(root.getPackageName()))) continue;
                for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(title)) {
                    try {
                        if (node.isVisibleToUser() && title.equals(String.valueOf(node.getText()))) count++;
                    } finally {
                        node.recycle();
                    }
                }
            } finally {
                if (root != null) root.recycle();
                window.recycle();
            }
        }
        return count;
    }

    private interface StopAction {
        void stop() throws Exception;
    }

    private static void awaitRadioStopped(Instrumentation test, Context c, MediaController player, String action,
            StopAction stop) throws Exception {
        CountDownLatch destroyed = new CountDownLatch(1);
        MediaController.Callback callback = new MediaController.Callback() {
            @Override public void onSessionDestroyed() {
                destroyed.countDown();
            }
        };
        player.registerCallback(callback, new Handler(Looper.getMainLooper()));
        try {
            stop.stop();
            check(destroyed.await(5, TimeUnit.SECONDS), action + " left the Android media session active");
            await(test, () -> !PhoneRadio.hasSession() && radioNotices(c).isEmpty(), 5000,
                    action + " left Radio or its notification active");
        } finally {
            player.unregisterCallback(callback);
        }
    }

    private static void checkRapidStop(Instrumentation test, Context c, MainActivity home, MediaController player)
            throws Exception {
        awaitRadioStopped(test, c, player, "Rapid Stop", () -> on(test, () -> {
            click(home, "radio.pause");
            check(PhoneRadio.status().equals("phone_radio_paused"), "Rapid Stop did not begin from Pause");
            click(home, "radio.stop");
            check(!PhoneRadio.hasSession(), "Rapid Stop left Radio active");
        }));
        long clearedAt = SystemClock.uptimeMillis();
        await(test, () -> {
            check(radioNotices(c).isEmpty(), "A stale Radio notification was posted after rapid Stop");
            return SystemClock.uptimeMillis() - clearedAt >= 1000;
        }, 5000, "Could not confirm Radio notifications stayed cleared after rapid Stop");
    }

    private static MediaController mediaPlayer(Instrumentation test, Context context) {
        await(test, () -> radioNotice(context) != null, 5000, "Radio has no notification");
        Notification notice = radioNotice(context);
        check(notice.extras.getString(Notification.EXTRA_TEMPLATE, "").endsWith("$MediaStyle")
                && notice.deleteIntent != null, "Radio is missing its dismissible MediaStyle card");
        MediaSession.Token token = notice.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION);
        check(token != null, "Radio media notification is missing its session");
        return new MediaController(context, token);
    }

    private static void stopMedia(MediaController player) {
        PlaybackState.CustomAction stop = player.getPlaybackState().getCustomActions().stream()
                .filter(action -> "tv.miqat.companion.STOP_RADIO".equals(action.getAction()))
                .findFirst().orElseThrow(() -> new AssertionError("Radio media session has no Stop action"));
        player.getTransportControls().sendCustomAction(stop, null);
    }

    private static void clickSystemMedia(Instrumentation test, String label) throws Exception {
        if (Build.VERSION.SDK_INT >= 33) shell(test, "cmd statusbar expand-settings");
        else shell(test, "cmd statusbar expand-notifications");
        AccessibilityNodeInfo control = mediaNode(test, label);
        try {
            check(control.performAction(AccessibilityNodeInfo.ACTION_CLICK),
                    "SystemUI did not offer media action " + label);
        } finally {
            control.recycle();
        }
    }

    private static AccessibilityNodeInfo mediaNode(Instrumentation test, String label) throws Exception {
        return mediaNode(test, label, false);
    }

    private static AccessibilityNodeInfo mediaNode(Instrumentation test, String value, boolean id) throws Exception {
        LiveUiCheck.until(() -> {
            AccessibilityNodeInfo found = PhonePresentationCheck.systemUiNode(test, value, id);
            if (found == null) return false;
            found.recycle();
            return true;
        });
        AccessibilityNodeInfo found = PhonePresentationCheck.systemUiNode(test, value, id);
        check(found != null, "Missing system media control " + value);
        return found;
    }

    private static void awaitStationPlay(Instrumentation test, String station) throws Exception {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            mediaNode(test, "Play").recycle();
            return;
        }
        LiveUiCheck.until(() -> {
            AccessibilityNodeInfo card = mediaCard(PhonePresentationCheck.systemUiNode(test, station, false));
            if (card == null) return false;
            try {
                AccessibilityNodeInfo play = PhonePresentationCheck.find(card, "Play", false);
                if (play == null) return false;
                try {
                    return play.isEnabled() && play.isClickable();
                } finally {
                    play.recycle();
                }
            } finally {
                card.recycle();
            }
        });
    }

    private static AccessibilityNodeInfo mediaCard(AccessibilityNodeInfo node) {
        while (node != null && !node.isLongClickable()) {
            AccessibilityNodeInfo parent = node.getParent();
            node.recycle();
            node = parent;
        }
        return node;
    }

    private static void dismissMedia(Instrumentation test, String station) throws Exception {
        AccessibilityNodeInfo card = mediaCard(mediaNode(test, station));
        try {
            check(card != null && card.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK),
                    "SystemUI did not open the paused media card's dismissal options");
        } finally {
            if (card != null) card.recycle();
        }
        AccessibilityNodeInfo dismiss = mediaNode(test, "com.android.systemui:id/dismiss", true);
        try {
            check(dismiss.isEnabled() && dismiss.performAction(AccessibilityNodeInfo.ACTION_CLICK),
                    "Paused media card cannot be dismissed");
        } finally {
            dismiss.recycle();
        }
    }

    private static void serve(ServerSocket server, byte[] recording,
            AtomicBoolean available, CountDownLatch respond) {
        while (!server.isClosed()) {
            try (Socket client = server.accept()) {
                client.setSoTimeout(3000);
                BufferedReader request = new BufferedReader(new InputStreamReader(client.getInputStream()));
                int offset = 0;
                for (String line; (line = request.readLine()) != null && !line.isEmpty();) {
                    if (line.regionMatches(true, 0, "Range: bytes=", 0, 13))
                        offset = Integer.parseInt(line.substring(13, line.indexOf('-', 13)));
                }
                OutputStream response = client.getOutputStream();
                if (!respond.await(12, TimeUnit.SECONDS) || !available.get()) {
                    response.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                    continue;
                }
                if (offset >= recording.length) {
                    response.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Length: 0\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                    continue;
                }
                String status = offset == 0 ? "200 OK\r\n" : "206 Partial Content\r\nContent-Range: bytes "
                        + offset + "-" + (recording.length - 1) + "/" + recording.length + "\r\n";
                response.write(("HTTP/1.1 " + status + "Content-Type: audio/mpeg\r\nContent-Length: "
                        + (recording.length - offset) + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                response.write(recording, offset, recording.length - offset);
            } catch (IOException closedOrPaused) {
                // Pausing or stopping may close the reader while serving a response.
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}
