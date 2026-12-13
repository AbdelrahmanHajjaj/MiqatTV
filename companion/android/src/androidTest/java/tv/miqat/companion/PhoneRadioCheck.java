package tv.miqat.companion;

import android.app.AlertDialog;
import android.app.Instrumentation;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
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
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Button;
import android.widget.Checkable;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONException;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import tv.miqat.core.ReminderEvent;
import tv.miqat.core.UiContract;
import tv.miqat.ui.AndroidUiBinding.Widget;

import static tv.miqat.companion.CompanionCheck.check;
import static tv.miqat.companion.PhoneRuntimeCheck.await;
import static tv.miqat.companion.PhoneRuntimeCheck.shell;
import static tv.miqat.companion.PhoneUiCheck.on;

/** Targeted media check on an owned muted emulator. The fixture serves a packaged recording over loopback. */
@SuppressWarnings("deprecation")
final class PhoneRadioCheck {
    private static final long NOTICE_SETTLE_MS = 1000;
    private static final long NATURAL_FAJR_GUARD_MS = TimeUnit.MINUTES.toMillis(5);

    private enum PopupState { IDLE, PLAYING, PAUSED, FAILED }

    static void run(Instrumentation test, String scenario, boolean capture) throws Exception {
        run(test, scenario, capture, scenario.equals("alarm-route"));
        if (scenario.equals("fixture") || scenario.equals("offline"))
            run(test, scenario, capture, true);
    }

    private static void run(Instrumentation test, String scenario, boolean capture, boolean arabic) throws Exception {
        Context c = test.getTargetContext();
        boolean offline = scenario.equals("offline");
        boolean dismiss = scenario.equals("dismiss");
        boolean artwork = scenario.equals("artwork");
        boolean alarm = scenario.equals("alarm-route");
        boolean checkMalformedViews = scenario.equals("fixture") && !arabic;
        boolean checkResume = scenario.equals("fixture") || alarm;
        boolean fixture = offline || dismiss || artwork || checkResume;
        if (fixture && !offline && !dismiss)
            check(PhoneAlarms.notifications(c), "Grant prayer notification access before scheduling Adhan");
        String initialStation = fixture ? "cairo" : scenario;
        String id = checkResume ? "nablus" : initialStation;
        PhoneData data = PhoneData.get(c);
        Map<String, String> transportLabels = Map.of("radio.play", data.text("radioPlay", arabic),
                "radio.pause", data.text("phone_pause", arabic));
        List<Choices.Option> stations = stationSnapshot(data, arabic);
        Choices.Option station = stations.stream().filter(option -> id.equals(option.value)).findFirst()
                .orElseThrow(() -> new AssertionError("Unknown radio test station " + id));
        Map<JSONObject, String> originalUrls = new LinkedHashMap<>();
        AtomicInteger stationRequests = new AtomicInteger();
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
                String origin = "http://127.0.0.1:" + server.getLocalPort();
                for (int i = 0; i < data.stations.length(); i++) {
                    JSONObject item = data.stations.getJSONObject(i);
                    originalUrls.put(item, item.getString("url"));
                    item.put("url", origin + "/" + item.getString("id") + ".mp3");
                }
                String stationPath = "/" + id + ".mp3";
                Thread stream = new Thread(() -> serve(server, recording, available, respond, stationPath, stationRequests),
                        "radio fixture");
                stream.setDaemon(true);
                stream.start();
            }
            prayers.edit().putBoolean("onboarding-seen", true).remove(PhoneRadio.RESUME_PREFERENCE).commit();
            if (checkResume) {
                previous.changed(Map.of("reminders.enabled", "false", "fasting.suhoor", "false",
                        "fasting.iftar", "false", "fasting.eve", "false")).save(c);
                PhoneAlarms.rebuild(c);
            }
            if (artwork) previous.changed(Map.of("appearance.theme", "mihrab",
                    "appearance.background", "plain")).save(c);
            prefs.edit().putString(PhoneRadio.STATION_PREFERENCE, initialStation)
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
            });
            LiveUiCheck.untilUi(test, () -> home.radio.popup != null && shown(popup(home, "radio.popup")));
            on(test, () -> checkRadioBindings(home, PopupState.IDLE, transportLabels));
            if (checkResume) checkStationPicker(test, home, arabic, initialStation, station, stations);
            int beforeStart = stationRequests.get();
            on(test, () -> click(home, checkResume ? "radio.playback" : "radio.play"));
            if (offline) {
                recoverFromFailure(test, c, home, available, respond, transportLabels, data.text("phone_radio_failed", arabic));
                return;
            }
            await(test, () -> PhoneRadio.status().equals("phone_radio_live"), 24000,
                    "Station did not become audible: " + id);
            MediaController player = mediaPlayer(test, c);
            if (checkResume) checkStationPlayback(player, station, stationRequests, beforeStart);
            LiveUiCheck.untilUi(test, () -> home.radio.popup != null && shown(popup(home, "radio.pause")));
            on(test, () -> {
                checkRadioBindings(home, PopupState.PLAYING, transportLabels);
                if (checkMalformedViews) {
                    ViewGroup frame = home.radio.popup.findViewById(android.R.id.content);
                    Runnable collect = () -> checkRadioBindings(home, PopupState.PLAYING, transportLabels);
                    TextView siblingStop = new TextView(home);
                    siblingStop.setText(home.phoneUi.data.text("radioStop", home.ar));
                    siblingStop.setOnClickListener(ignored -> PhoneRadio.stop());
                    PhoneUiCoverage.checkRejectedChild(frame, siblingStop, collect, "Untagged native Radio action");
                    PhoneUiCoverage.checkRejectedBinding(frame, null, "radio.stop", collect,
                            "Duplicate native Radio binding radio.stop");
                    View stop = popup(home, "radio.stop");
                    ViewGroup controls = (ViewGroup) stop.getParent();
                    int position = controls.indexOfChild(stop);
                    ViewGroup.LayoutParams layout = stop.getLayoutParams();
                    controls.removeViewAt(position);
                    try {
                        PhoneUiCoverage.checkRejectedChild(frame, stop, collect, "Misplaced native Radio binding radio.stop");
                    } finally {
                        controls.addView(stop, position, layout);
                    }
                    ViewGroup body = (ViewGroup) popup(home, "radio.popup");
                    PhoneUiCoverage.checkRejectedBinding(body, null, null, collect, "Untagged native Radio action");
                    View status = popup(home, "radio.status");
                    status.setClickable(true);
                    try {
                        PhoneUiCoverage.checkRejected(collect, "Invalid native Radio status");
                    } finally {
                        status.setClickable(false);
                    }
                    PhoneUiCoverage.checkRejectedBinding(body, "radio.close", null, collect, "Invalid native Radio Close");
                }
            });
            if (checkMalformedViews) checkUntaggedDialogButton(test, home, transportLabels);
            PhoneUiCheck.capture(test, home, arabic ? "radio-ar" : "radio-en", capture);
            if (checkResume) {
                on(test, () -> click(home, "radio.pause"));
                await(test, () -> PhoneRadio.status().equals("phone_radio_paused"), 5000,
                        "Popup Pause did not pause playback");
                awaitRadioNotice(test, c, player, data, station.label, arabic, true);
                LiveUiCheck.untilUi(test, () -> shown(popup(home, "radio.play")));
                awaitRadioStopped(test, c, player, "Popup Stop", () -> on(test, () -> {
                    checkRadioBindings(home, PopupState.PAUSED, transportLabels);
                    click(home, "radio.stop");
                }));
                player = restartSelectedStation(test, home, transportLabels, station, stationRequests,
                        "Popup Play did not restart the stopped station");
            }
            if (!fixture) return;
            closePopup(test, home);
            StatusBarNotification playingNotice = awaitRadioNotice(test, c, player, data, station.label, arabic, false);
            if (artwork) {
                check(playingNotice.getNotification().getLargeIcon() != null, "Radio notification did not receive artwork");
                checkArtwork(test, c, home, player, station.label, capture);
                return;
            }
            String initialKey = playingNotice.getKey();
            if (!dismiss) {
                on(test, () -> {
                    View quick = home.findViewById(android.R.id.content).findViewWithTag("phone.radio.quick");
                    check(quick.isShown() && data.text("phone_pause", arabic).contentEquals(quick.getContentDescription())
                            && quick.performClick(), "Home shortcut did not pause Radio");
                });
                StatusBarNotification paused = awaitRadioNotice(test, c, player, data, station.label, arabic, true);
                paused.getNotification().contentIntent.send();
                await(test, () -> home.page.equals("prayers") && home.radio.popup != null
                        && home.radio.popup.isShowing(), 5000, "Media notification did not open the Home popup");
                playFromPopup(test, home, transportLabels, PopupState.PAUSED, "Popup Play did not reconnect");
                if (!alarm) {
                    checkPublishedPauseStop(test, c, player, data, station.label, arabic);
                    player = restartSelectedStation(test, home, transportLabels, station, stationRequests,
                            "Popup Play did not start a new session after paused notification Stop");
                    awaitRadioNotice(test, c, player, data, station.label, arabic, false);
                    checkRapidStop(test, c, home, player);
                    player = restartSelectedStation(test, home, transportLabels, station, stationRequests,
                            "Popup Play did not start a new session after rapid Stop");
                }
                closePopup(test, home);
            }
            backgroundRadio(test, home);
            if (dismiss) {
                shell(test, "cmd statusbar expand-settings");
                AccessibilityNodeInfo control = mediaNode(test, "Pause");
                RadioRemovalWindow removals = RadioRemovalWindow.begin(test, initialKey);
                try {
                    PhoneUiCheck.capture(test, c, "radio-system-media", capture);
                    check(control.performAction(AccessibilityNodeInfo.ACTION_CLICK), "System media Pause is unavailable");
                } finally {
                    control.recycle();
                }
                removals.checkContinuity(test, awaitRadioNotice(test, c, player, data, station.label, false, true), "Pause");
                dismissMedia(test, station.label);
                await(test, () -> !PhoneRadio.hasSession() && radioNotice(c) == null, 5000,
                        "Dismissing the paused media card left a radio session active");
                removals.checkRemoval(test, "Dismiss");
                return;
            }
            audioAndAdhan(test, c, alarm, false, false);
            player.getTransportControls().play();
            await(test, () -> PhoneRadio.status().equals("phone_radio_live"), 15000,
                    "Media Play did not reconnect");
            shell(test, "am task focus " + home.getTaskId());
            await(test, home::hasWindowFocus, 5000, "Miqat Home did not return to the foreground");
            on(test, () -> check(home.findViewById(android.R.id.content).findViewWithTag("phone.radio.open").performClick(),
                    "Could not reopen Radio from Home"));
            LiveUiCheck.untilUi(test, () -> home.radio.popup != null && shown(popup(home, "radio.resume")));
            on(test, () -> {
                Switch resume = (Switch) popup(home, "radio.resume");
                check(!resume.isChecked() && !PhoneRadio.resumeAfterAdhan(c), "Resume after Adhan should start off");
                click(home, "radio.resume");
                check(resume.isChecked() && prayers.getBoolean(PhoneRadio.RESUME_PREFERENCE, false),
                        "Radio did not save Resume after Adhan from the popup");
            });
            closePopup(test, home);
            backgroundRadio(test, home);
            audioAndAdhan(test, c, alarm, true, false);
            if (alarm) {
                audioAndAdhan(test, c, true, true, true);
                return;
            }
            String settingsPackage = new Intent(android.provider.Settings.ACTION_SETTINGS)
                    .resolveActivity(c.getPackageManager()).getPackageName();
            LiveUiCheck.until(() -> c.getSystemService(PowerManager.class).isInteractive()
                    && !c.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked()
                    && settingsPackage.equals(PhoneRuntimeCheck.activePackage(test)));
            String playingKey = awaitRadioNotice(test, c, player, data, station.label, arabic, false).getKey();
            RadioRemovalWindow removals = RadioRemovalWindow.begin(test, playingKey);
            clickSystemMedia(test, data.text("phone_pause", arabic && Build.VERSION.SDK_INT < 33));
            removals.checkContinuity(test, awaitRadioNotice(test, c, player, data, station.label, arabic, true), "Pause");
            clickSystemMedia(test, data.text("phone_resume", arabic && Build.VERSION.SDK_INT < 33));
            await(test, () -> PhoneRadio.status().equals("phone_radio_live"), 15000,
                    "System media Play did not resume paused radio");
            removals.checkContinuity(test, awaitRadioNotice(test, c, player, data, station.label, arabic, false), "Play");
            if (Build.VERSION.SDK_INT >= 33) clickSystemMedia(test, data.text("phone_radio_stop", arabic));
            else radioNotice(c).actions[1].actionIntent.send();
            await(test, () -> !PhoneRadio.hasSession() && radioNotice(c) == null, 5000,
                    "Stop left the radio session or media notification active");
            removals.checkRemoval(test, "Stop");
        } finally {
            respond.countDown();
            on(test, PhoneRadio::stop);
            PhonePlayback.stop(c);
            if (a != null) {
                MainActivity done = a;
                on(test, done::finish);
            }
            for (var entry : originalUrls.entrySet()) entry.getKey().put("url", entry.getValue());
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

    private static void backgroundRadio(Instrumentation test, MainActivity home) throws Exception {
        shell(test, "am start -W -a android.settings.SETTINGS");
        await(test, () -> !home.phoneForeground, 10000, "Radio fixture did not background Miqat");
    }

    private static void checkArtwork(Instrumentation test, Context c, MainActivity home,
            MediaController player, String station, boolean capture) throws Exception {
        Bitmap mihrab = artwork(player);
        check(mihrab != null, "Native radio player did not receive its theme artwork");
        // Android 13 SystemUI made album art the card background; earlier layouts use a thumbnail.
        boolean mediaArtworkFillsCard = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU;
        boolean showMedia = mediaArtworkFillsCard || capture;
        try {
            if (showMedia) shell(test, Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? "cmd statusbar expand-settings" : "cmd statusbar expand-notifications");
            if (mediaArtworkFillsCard) {
                checkSystemMediaArtwork(test, c, player, station, mihrab, "radio-mihrab-plain", false, capture);
            }
            on(test, () -> check(home.phoneUi.save(Map.of("appearance.theme", "forest"), false),
                    "Could not change the active theme"));
            await(test, () -> artwork(player) != null && !mihrab.sameAs(artwork(player)), 5000,
                    "Changing only the theme did not recolor the active media session");
            Bitmap forest = artwork(player);
            checkUpdatedArtwork(test, c, player, station, mihrab, forest, "radio-forest-plain", false, capture);
            on(test, () -> check(home.phoneUi.save(Map.of("appearance.background", "tea_hills"), false),
                    "Could not change the active background"));
            await(test, () -> artwork(player) != null && !forest.sameAs(artwork(player)), 5000,
                    "Changing only the background did not refresh the active media session");
            checkUpdatedArtwork(test, c, player, station, forest, artwork(player), "radio-forest-tea-hills", true, capture);
        } finally {
            if (showMedia) shell(test, "cmd statusbar collapse");
        }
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

    private static void checkUpdatedArtwork(Instrumentation test, Context c, MediaController player, String station,
            Bitmap previous, Bitmap cover, String name, boolean hills, boolean capture) throws Exception {
        // Android 13 releases differ on whether a changed artwork palette refreshes the live card.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Rect card = checkSystemMediaArtwork(test, c, player, station, cover, name, hills, capture);
            RadioCardArtwork.checkArtworkMutations(card, previous, cover, hills);
        } else if (capture) {
            mediaNode(test, station).recycle();
            PhoneUiCheck.capture(test, c, name, true);
        }
    }

    private static Bitmap artwork(MediaController player) {
        MediaMetadata metadata = player.getMetadata();
        return metadata == null ? null : metadata.getBitmap(MediaMetadata.METADATA_KEY_ART);
    }

    private record ArtworkArea(Rect card, Rect sample) {}

    private static Rect checkSystemMediaArtwork(Instrumentation test, Context c, MediaController player, String station,
            Bitmap cover, String name, boolean hills, boolean saveCapture) throws Exception {
        ArtworkArea[] last = {null};
        int[][] lastPixels = {null};
        Bitmap[] frame = {null};
        RadioCardArtwork.Features[] features = {null};
        try {
            LiveUiCheck.until(() -> {
                if (frame[0] != null) {
                    frame[0].recycle();
                    frame[0] = null;
                }
                ArtworkArea bounds = cardArtworkBounds(test, station);
                if (bounds == null) {
                    last[0] = null;
                    return false;
                }
                PlaybackState playback = player.getPlaybackState();
                check(playback != null && playback.getState() == PlaybackState.STATE_PLAYING,
                        "Radio was not playing when capturing " + name);
                frame[0] = test.getUiAutomation().takeScreenshot();
                check(frame[0] != null, "SystemUI screenshot unavailable");
                if (!new Rect(0, 0, frame[0].getWidth(), frame[0].getHeight()).contains(bounds.card)) {
                    last[0] = null;
                    return false;
                }
                Rect area = bounds.sample;
                int[] pixels = new int[area.width() * area.height()];
                frame[0].getPixels(pixels, 0, area.width(), area.left, area.top, area.width(), area.height());
                boolean settled = bounds.equals(last[0]) && Arrays.equals(pixels, lastPixels[0]);
                last[0] = bounds;
                lastPixels[0] = pixels;
                if (!settled) return false;
                features[0] = RadioCardArtwork.features(frame[0], bounds.card, cover, hills);
                return features[0].match();
            }, () -> "SystemUI did not show settled " + name + " for " + station + ": " + features[0]);
            if (saveCapture) PhoneUiCheck.saveCapture(c, name, frame[0]);
            return last[0].card;
        } finally {
            if (frame[0] != null) frame[0].recycle();
        }
    }

    private static ArtworkArea cardArtworkBounds(Instrumentation test, String station) {
        AccessibilityNodeInfo card = mediaCard(PhonePresentationCheck.systemUiNode(test, station, false));
        if (card == null) return null;
        try {
            AccessibilityNodeInfo transport = PhonePresentationCheck.find(card, "com.android.systemui:id/actionPlayPause", true);
            if (transport == null) return null;
            try {
                if (!transport.isEnabled() || !transport.isClickable()) return null;
                Rect bounds = new Rect(), control = new Rect();
                card.getBoundsInScreen(bounds);
                transport.getBoundsInScreen(control);
                // SystemUI draws the cover behind labels and transport controls. Sample the clear center above the transport control.
                Rect sample = new Rect(bounds);
                sample.inset(sample.width() / 3, 0);
                sample.top += (control.top - sample.top) / 2;
                sample.bottom = control.top;
                return sample.isEmpty() || !bounds.contains(sample) ? null : new ArtworkArea(bounds, sample);
            } finally {
                transport.recycle();
            }
        } finally {
            card.recycle();
        }
    }

    private static void recoverFromFailure(Instrumentation test, Context c, MainActivity home,
            AtomicBoolean available, CountDownLatch respond, Map<String, String> transportLabels,
            String failedStatus) throws Exception {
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
                check(failedStatus.contentEquals(status.getText())
                                && popup(home, "radio.pause") == null
                                && !((Switch) popup(home, "radio.playback")).isChecked()
                                && quick.isEnabled() && transportLabels.get("radio.play").contentEquals(quick.getContentDescription()),
                        "Radio failure did not restore Play and explain why playback stopped");
            });
            available.set(true);
            playFromPopup(test, home, transportLabels, PopupState.FAILED, "A single Play did not reconnect the failed stream");
            on(test, () -> click(home, "radio.playback"));
            await(test, () -> !PhoneRadio.hasSession() && radioNotice(c) == null, 5000,
                    "Turning playback off left the recovered radio session active");
        } finally {
            media.unregisterCallback(callback);
        }
    }

    private static PhoneStore isolatedFajr(PhoneStore disabled, boolean alarm) throws Exception {
        Map<String, String> changes = new LinkedHashMap<>();
        changes.put("reminders.enabled", "true");
        for (String id : List.of("prayer.location", "prayer.latitude", "prayer.longitude", "prayer.method"))
            changes.put(id, disabled.data.defaults.get(id));
        changes.put("prayer.location-ready", "true");
        changes.put("reminders.adhan", "true");
        changes.put("prayer.adhan-fajr", "true");
        changes.put("quiet.enabled", "false");
        changes.put("reminders.full-screen", "false");
        changes.put("reminders.alarm-mode", Boolean.toString(alarm));
        changes.put("reminders.volume", "0");
        for (String prayer : PhoneStore.PRAYERS) {
            if (!prayer.equals("sunrise")) changes.put("call." + prayer + ".enabled", Boolean.toString(prayer.equals("fajr")));
        }
        changes.put("call.fajr.default-audio", "true");
        changes.put("call.fajr.mode", "adhan");
        changes.put("call.fajr.weekdays", "127");
        changes.put("call.fajr.before", "0");
        changes.put("call.fajr.before-explicit", "true");
        changes.put("call.fajr.after", "0");
        for (int day = 0; day < 7; day++) changes.put("call.fajr.day-" + day + "-sound", "inherit");
        String id = "offsets.fajr";
        for (int offset : new int[] {UiContract.INSTANCE.minimum(id), UiContract.INSTANCE.maximum(id)}) {
            changes.put("call.fajr.offset", Integer.toString(offset));
            PhoneStore candidate = disabled.changed(changes);
            long now = System.currentTimeMillis();
            ReminderEvent next = candidate.nextEvent(candidate.days(now), now, new String[0]);
            if (next != null && next.getPrayer() == 0 && next.getKind().equals("call")
                    && next.getTime() > System.currentTimeMillis() + NATURAL_FAJR_GUARD_MS) return candidate;
        }
        throw new AssertionError("Cannot isolate the scheduled Radio test from natural Fajr");
    }

    private static void audioAndAdhan(Instrumentation test, Context c, boolean alarm,
                                      boolean optIn, boolean stopRadio) throws Exception {
        shell(test, "input keyevent KEYCODE_SLEEP");
        await(test, () -> !c.getSystemService(PowerManager.class).isInteractive(), 5000, "Screen stayed on");
        check(radioNotice(c) != null
                && (radioNotice(c).flags & Notification.FLAG_FOREGROUND_SERVICE) != 0,
                "Radio lost its foreground notification with the screen off");
        PhoneAlarms.cancel(c);
        PhoneStore disabled = PhoneStore.read(c);
        isolatedFajr(disabled, alarm).save(c);
        check(PhoneStore.read(c).audioVolume(0) == 0, "Scheduled Radio test must keep Fajr muted");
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
        disabled.save(c);
        PhoneAlarms.rebuild(c);
        shell(test, "input keyevent KEYCODE_WAKEUP");
        shell(test, "wm dismiss-keyguard");
    }

    private static void checkStationPicker(Instrumentation test, MainActivity home, boolean arabic,
                                           String initialStation, Choices.Option target, List<Choices.Option> stations)
            throws Exception {
        ListView choices = openStationPicker(test, home);
        on(test, () -> {
            check(choices.getCount() == stations.size() && choices.getOnItemClickListener() != null,
                    "Radio station picker did not expose the station catalog");
            check(choices.getLayoutDirection() == (arabic ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR),
                    "Radio station picker has the wrong layout direction");
        });
        String targetId = target.value;
        int targetIndex = -1;
        for (int index = 0; index < stations.size(); index++) {
            int position = index;
            Choices.Option station = stations.get(position);
            String id = station.value;
            if (id.equals(targetId)) targetIndex = position;
            PhoneUiCoverage.showChoiceRow(test, choices, position);
            on(test, () -> {
                View row = PhoneUiCoverage.choiceRow(choices, position);
                check(choices.getItemAtPosition(position) instanceof Choices.Option option && id.equals(option.value),
                        "Radio station picker has the wrong station ID at " + position + ": expected " + id);
                if (id.equals(initialStation)) check(choices.isItemChecked(position), "Initial station was not selected");
                check(row instanceof TextView label && shown(row) && row.isEnabled()
                        && choices.getAdapter().isEnabled(position)
                        && station.label.contentEquals(label.getText()),
                        "Radio station picker did not render an enabled localized choice at " + position);
            });
        }
        check(targetIndex >= 0, "Missing fixture station " + targetId);
        int position = targetIndex;
        PhoneUiCoverage.showChoiceRow(test, choices, position);
        on(test, () -> check(choices.performItemClick(PhoneUiCoverage.choiceRow(choices, position),
                position, choices.getItemIdAtPosition(position)), "Could not select station " + targetId));
        LiveUiCheck.untilUi(test, () -> stationChoices(home) == null);
        String expected = target.label;
        on(test, () -> {
            check(targetId.equals(home.prefs().getString(PhoneRadio.STATION_PREFERENCE, null)),
                    "Selecting a Radio station did not save " + targetId);
            var labels = new ArrayList<View>();
            popup(home, "radio.station").findViewsWithText(labels, expected, View.FIND_VIEWS_WITH_TEXT);
            check(labels.stream().anyMatch(view -> view instanceof TextView label && shown(view)
                            && expected.contentEquals(label.getText())),
                    "Radio popup did not show the selected station " + expected);
            check(!PhoneRadio.hasSession(), "Selecting a station started playback");
        });
        ListView reopened = openStationPicker(test, home);
        PhoneUiCoverage.showChoiceRow(test, reopened, position);
        on(test, () -> {
            check(reopened.getItemAtPosition(position) instanceof Choices.Option option && targetId.equals(option.value)
                            && reopened.isItemChecked(position) && PhoneUiCoverage.choiceRow(reopened, position) instanceof Checkable row
                            && row.isChecked(), "Radio station picker did not reopen with " + targetId + " checked");
            check(home.phoneUi.choiceDialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick(),
                    "Could not cancel the Radio station picker");
        });
        LiveUiCheck.untilUi(test, () -> stationChoices(home) == null);
        check(targetId.equals(home.prefs().getString(PhoneRadio.STATION_PREFERENCE, null)),
                "Cancelling the Radio picker changed the selected station");
        check(!PhoneRadio.hasSession(), "Cancelling the station picker started playback");
    }

    private static List<Choices.Option> stationSnapshot(PhoneData data, boolean arabic) throws JSONException {
        List<Choices.Option> stations = new ArrayList<>();
        for (int i = 0; i < data.stations.length(); i++) {
            JSONObject station = data.stations.getJSONObject(i);
            String label = station.getString(arabic ? "ar" : "en") + " · " + station.getString(arabic ? "whereAr" : "whereEn");
            stations.add(new Choices.Option(station.getString("id"), label));
        }
        return Collections.unmodifiableList(stations);
    }

    private static ListView openStationPicker(Instrumentation test, MainActivity home) throws Exception {
        ListView[] choices = new ListView[1];
        on(test, () -> {
            click(home, "radio.station");
            choices[0] = stationChoices(home);
        });
        check(choices[0] != null, "Radio station picker did not open");
        LiveUiCheck.untilUi(test, () -> shown(choices[0]) && choices[0].getChildCount() > 0);
        return choices[0];
    }

    private static ListView stationChoices(MainActivity home) {
        var dialog = home.phoneUi.choiceDialog;
        return dialog == null || !dialog.isShowing() ? null
                : dialog.getWindow().getDecorView().findViewWithTag("phone.choice.list");
    }

    private static void playFromPopup(Instrumentation test, MainActivity home, Map<String, String> transportLabels,
            PopupState state, String failure) throws Exception {
        LiveUiCheck.untilUi(test, () -> home.radio.popup != null && shown(popup(home, "radio.play")));
        on(test, () -> {
            if (state == PopupState.IDLE) check(!PhoneRadio.hasSession(), "Radio restarted before Play");
            checkRadioBindings(home, state, transportLabels);
            click(home, "radio.play");
        });
        await(test, () -> PhoneRadio.status().equals("phone_radio_live"), 15000, failure);
        LiveUiCheck.untilUi(test, () -> shown(popup(home, "radio.pause")));
        on(test, () -> checkRadioBindings(home, PopupState.PLAYING, transportLabels));
    }

    private static MediaController restartSelectedStation(Instrumentation test, MainActivity home,
            Map<String, String> transportLabels, Choices.Option station, AtomicInteger stationRequests,
            String failure) throws Exception {
        int beforeRestart = stationRequests.get();
        playFromPopup(test, home, transportLabels, PopupState.IDLE, failure);
        MediaController player = mediaPlayer(test, home);
        checkStationPlayback(player, station, stationRequests, beforeRestart);
        return player;
    }

    private static void checkStationPlayback(MediaController player, Choices.Option station,
            AtomicInteger stationRequests, int previousRequests) {
        check(stationRequests.get() > previousRequests, "No new loopback request for " + station.value);
        MediaMetadata metadata = player.getMetadata();
        check(metadata != null && station.label.equals(metadata.getString(MediaMetadata.METADATA_KEY_TITLE)),
                "Active Radio session has the wrong station title for " + station.value);
    }

    private static void closePopup(Instrumentation test, MainActivity home) throws Exception {
        on(test, () -> click(home, "radio.close"));
        LiveUiCheck.untilUi(test, () -> home.radio.popup == null);
        check(PhoneRadio.hasSession(), "Closing the Radio popup stopped playback");
    }

    private static void click(MainActivity a, String tag) {
        View view = popup(a, tag);
        checkRadioAction(view, tag);
        boolean clicked = view.performClick();
        check(view instanceof Switch || clicked, "Radio action has no click handler " + tag);
    }

    private static void checkRadioAction(View view, String tag) {
        check(shown(view) && view.isEnabled() && view.isClickable()
                && (view instanceof Switch || view.hasOnClickListeners()), "Radio action is unavailable: " + tag);
    }

    private static View popup(MainActivity a, String tag) {
        return a.radio.popup.getWindow().getDecorView().findViewWithTag(tag);
    }

    private static void checkUntaggedDialogButton(Instrumentation test, MainActivity home, Map<String, String> transportLabels)
            throws Exception {
        Button neutral = home.radio.popup.getButton(AlertDialog.BUTTON_NEUTRAL);
        Map<View, Integer> hidden = new LinkedHashMap<>();
        CharSequence[] originalLabel = new CharSequence[1];
        on(test, () -> {
            check(neutral != null && neutral.isAttachedToWindow() && !neutral.isShown()
                            && !within(neutral, popup(home, "radio.popup")) && neutral.getTag() == null
                            && neutral.getTag(R.id.companion_action) == null && neutral.isEnabled()
                            && neutral.isClickable() && neutral.hasOnClickListeners(), "Missing unconfigured Radio neutral button");
            originalLabel[0] = neutral.getText();
            for (View view = neutral; view != null; view = view.getParent() instanceof View parent ? parent : null) {
                if (view.getVisibility() != View.VISIBLE) hidden.put(view, view.getVisibility());
            }
        });
        try {
            on(test, () -> {
                neutral.setText(home.phoneUi.data.text("radioStop", home.ar));
                hidden.keySet().forEach(view -> view.setVisibility(View.VISIBLE));
            });
            LiveUiCheck.untilUi(test, () -> shown(neutral) && neutral.getGlobalVisibleRect(new Rect()));
            on(test, () -> PhoneUiCoverage.checkRejected(() -> checkRadioBindings(home, PopupState.PLAYING, transportLabels),
                    "Untagged native Radio action"));
        } finally {
            on(test, () -> {
                hidden.forEach(View::setVisibility);
                neutral.setText(originalLabel[0]);
            });
        }
    }

    private static Map<String, View> shownRadioBindings(MainActivity home) {
        Map<String, View> views = new LinkedHashMap<>();
        View root = home.radio.popup.getWindow().getDecorView();
        ViewGroup frame = root.findViewById(android.R.id.content);
        check(shown(frame), "Radio dialog content frame is unavailable");
        ViewGroup custom = frame.findViewById(android.R.id.custom);
        View body = custom == null ? null : custom.findViewWithTag("radio.popup");
        check(shown(body) && body instanceof ViewGroup && body.getParent() == custom && !PhoneUiCoverage.actionable(body),
                "Radio popup is not attached to its custom content panel");
        String closeLabel = home.phoneUi.data.text("done", home.ar);
        List<Button> standardButtons = Arrays.asList(home.radio.popup.getButton(AlertDialog.BUTTON_POSITIVE),
                home.radio.popup.getButton(AlertDialog.BUTTON_NEGATIVE), home.radio.popup.getButton(AlertDialog.BUTTON_NEUTRAL));
        PhoneUiCoverage.forEachShown(root, view -> {
            String tag = view.getTag() instanceof String value ? value : null;
            Object action = view.getTag(R.id.companion_action);
            if (action != null) {
                check(action instanceof String, "Invalid explicit Radio action " + action);
                check(tag == null || tag.equals(action), "Conflicting native Radio bindings " + tag + " and " + action);
                tag = (String) action;
            }
            if (tag == null) {
                check(!standardButtons.contains(view) && (!within(view, frame) || !PhoneUiCoverage.actionable(view)),
                        "Untagged native Radio action");
                return;
            }
            boolean appOwned = within(view, body);
            switch (tag) {
                case "radio.popup" -> check(view == body, "Invalid native Radio popup root");
                case "radio.status" -> check(appOwned && tag.equals(view.getTag()) && view instanceof TextView
                                && !PhoneUiCoverage.actionable(view) && view.getAccessibilityLiveRegion() == View.ACCESSIBILITY_LIVE_REGION_POLITE,
                        "Invalid native Radio status");
                case "radio.close" -> check(appOwned && tag.equals(view.getTag()) && view instanceof Button
                                && !(view instanceof Checkable) && view.isEnabled() && view.isClickable() && view.hasOnClickListeners()
                                && TextUtils.equals(closeLabel, view.getContentDescription())
                                && TextUtils.equals(closeLabel, view.getTooltipText()), "Invalid native Radio Close");
            }
            check(views.put(tag, view) == null, "Duplicate native Radio binding " + tag);
            check(appOwned, "Misplaced native Radio binding " + tag);
        });
        views.remove("radio.popup");
        check(views.remove("radio.status") != null, "Missing native Radio status");
        check(views.remove("radio.close") != null, "Missing native Radio Close");
        return views;
    }

    private static boolean within(View view, View body) {
        for (View current = view; current != null; current = current.getParent() instanceof View parent ? parent : null) {
            if (current == body) return true;
        }
        return false;
    }

    private static void checkRadioBindings(MainActivity home, PopupState state, Map<String, String> transportLabels) {
        Map<String, View> views = shownRadioBindings(home);
        boolean playing = state == PopupState.PLAYING;
        check(views.get("radio.playback") instanceof Switch playback && playback.isChecked() == playing,
                "Radio " + state + " must show Playback " + (playing ? "checked" : "unchecked"));
        String action = playing ? "radio.pause" : "radio.play";
        checkTransport(home, views.get(action), playing, transportLabels.get(action));
        for (var control : UiContract.INSTANCE.controls()) {
            if (!control.getSection().equals("radio")) continue;
            String id = control.getId();
            View view = views.remove(id);
            Widget widget = PhoneControls.INSTANCE.binding(id).widget();
            if (widget == Widget.HIDDEN) {
                check(view == null && popup(home, id) == null, "Radio rendered a declared gap " + id);
                continue;
            }
            boolean expected = switch (id) {
                case "radio.play" -> state != PopupState.PLAYING;
                case "radio.stop" -> state != PopupState.IDLE;
                default -> true;
            };
            check((view != null) == expected, "Radio " + state + " expected "
                    + (expected ? "visible " : "hidden ") + id);
            if (expected)
                check(PhoneUiCoverage.matchesEditor(view, widget, true), "Missing enabled native Radio " + widget + " editor for " + id);
        }
        View pause = views.remove("radio.pause");
        if (state == PopupState.PLAYING) checkRadioAction(pause, "radio.pause");
        else check(pause == null, "Radio " + state + " shows Pause");
        check(views.isEmpty(), "Unknown native Radio bindings " + views.keySet());
    }

    private static void checkTransport(MainActivity home, View button, boolean playing, String label) {
        check(shown(button) && TextUtils.equals(label, button.getContentDescription())
                        && TextUtils.equals(label, button.getTooltipText()), "Radio transport should announce " + label);
        Drawable actual = button.getForeground();
        check(actual != null && actual.isVisible() && !actual.getBounds().isEmpty(), "Missing Radio icon for " + label);
        Drawable expected = Icons.get(home, playing ? "pause" : "play", home.accent);
        expected.setBounds(actual.getBounds());
        Bitmap displayed = iconPixels(actual);
        Bitmap canonical = iconPixels(expected);
        try {
            check(displayed.sameAs(canonical), "Radio transport displays the wrong icon for " + label);
        } finally {
            displayed.recycle();
            canonical.recycle();
        }
    }

    private static Bitmap iconPixels(Drawable icon) {
        Rect bounds = icon.getBounds();
        Bitmap pixels = Bitmap.createBitmap(bounds.width(), bounds.height(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(pixels);
        canvas.translate(-bounds.left, -bounds.top);
        icon.draw(canvas);
        return pixels;
    }

    private static boolean shown(View view) {
        return view != null && view.isAttachedToWindow() && view.isShown();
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
            PhoneData data, String title, boolean arabic, boolean paused) throws Exception {
        String statusKey = paused ? "phone_radio_paused" : "phone_radio_live";
        String status = data.text(statusKey, arabic);
        String transport = data.text(paused ? "phone_resume" : "phone_pause", arabic);
        String stop = data.text("phone_radio_stop", arabic);
        StatusBarNotification[] matched = {null};
        AtomicReference<Supplier<String>> lastSample = new AtomicReference<>();
        await(test, () -> {
            List<StatusBarNotification> notices = radioNotices(c);
            String radioStatus = PhoneRadio.status();
            PlaybackState playback = player.getPlaybackState();
            lastSample.set(() -> "Radio status=" + radioStatus + ", count=" + notices.size()
                    + ", " + radioNoticeDetails(notices, player.getSessionToken(), playback));
            if (notices.size() != 1 || !statusKey.equals(radioStatus)) return false;
            StatusBarNotification entry = notices.get(0);
            Notification notice = entry.getNotification();
            boolean foreground = (notice.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0;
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
        }, 5000, () -> "Expected one Radio notification for " + title + " reading " + status + " with " + transport
                + " and " + stop + " from the current media session. Last sample: " + lastSample.get().get());
        StatusBarNotification entry = matched[0];
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            String key = entry.getKey();
            check(key.chars().noneMatch(Character::isWhitespace), "Radio notification key contains whitespace");
            PostedRadioRecord[] last = {null};
            LiveUiCheck.until(() -> {
                last[0] = postedRadioPayload(test, key, status, transport, stop);
                return last[0].matches();
            }, () -> "Expected posted Radio notification " + key + " reading " + status + " with " + transport
                    + " and " + stop + ". Last posted record: " + last[0]);
        }
        return entry;
    }

    private static String radioNoticeDetails(List<StatusBarNotification> notices, MediaSession.Token token, PlaybackState playback) {
        List<String> cards = new ArrayList<>();
        for (StatusBarNotification entry : notices) {
            Notification notice = entry.getNotification();
            List<String> actions = new ArrayList<>();
            if (notice.actions != null) for (Notification.Action action : notice.actions)
                actions.add(action == null ? "null" : action.title + " (intent=" + (action.actionIntent != null) + ")");
            cards.add("id=" + entry.getId() + ", flags=0x" + Integer.toHexString(notice.flags)
                    + ", title=" + notice.extras.getString(Notification.EXTRA_TITLE)
                    + ", text=" + notice.extras.getString(Notification.EXTRA_TEXT)
                    + ", template=" + notice.extras.getString(Notification.EXTRA_TEMPLATE)
                    + ", contentIntent=" + (notice.contentIntent != null) + ", deleteIntent=" + (notice.deleteIntent != null)
                    + ", tokenMatches=" + token.equals(notice.extras.getParcelable(Notification.EXTRA_MEDIA_SESSION))
                    + ", orderedActions=" + (notice.actions == null ? "null" : actions));
        }
        if (playback == null) return "cards=" + cards + ", controllerState=null";
        List<String> custom = new ArrayList<>();
        for (PlaybackState.CustomAction action : playback.getCustomActions())
            custom.add(action.getAction() + " (" + action.getName() + ")");
        return "cards=" + cards + ", controllerState=" + playback.getState()
                + ", controllerActions=0x" + Long.toHexString(playback.getActions()) + ", customActions=" + custom;
    }

    private static void checkPublishedPauseStop(Instrumentation test, Context c, MediaController player,
            PhoneData data, String title, boolean arabic) throws Exception {
        String playingKey = awaitRadioNotice(test, c, player, data, title, arabic, false).getKey();
        boolean listsPostedKeys = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R;
        RadioRemovalWindow removals = RadioRemovalWindow.begin(test, playingKey);
        try {
            clickSystemMedia(test, data.text("phone_pause", arabic && Build.VERSION.SDK_INT < 33));
            StatusBarNotification paused = awaitRadioNotice(test, c, player, data, title, arabic, true);
            removals.checkContinuity(test, paused, "Pause");
            awaitStationPlay(test, title, data.text("phone_resume", arabic));
            LiveUiCheck.until(() -> visibleStationTitles(test, title) == 1);
            awaitRadioStopped(test, c, player, "Paused notification Stop",
                    () -> paused.getNotification().actions[1].actionIntent.send());
            if (listsPostedKeys) LiveUiCheck.until(() -> !radioNoticePosted(test, playingKey));
            LiveUiCheck.until(() -> visibleStationTitles(test, title) == 0);
            removals.checkRemoval(test, "Paused notification Stop");
        } finally {
            shell(test, "cmd statusbar collapse");
        }
    }

    private record RadioRemovalWindow(String key, String baseline) {
        private static final String COLLECTION_TAG = " NotifCollection";

        static RadioRemovalWindow begin(Instrumentation test, String key) throws Exception {
            if (!supportsHistory(test)) return new RadioRemovalWindow(key, null);
            var baseline = new AtomicReference<String>();
            LiveUiCheck.until(() -> {
                List<String> events = systemUiNoticeEvents(test, key);
                if (events.isEmpty()) return false;
                String latest = events.get(events.size() - 1);
                if (removedEvent(latest, key)) return false;
                baseline.set(latest);
                return true;
            }, () -> "SystemUI has no posted Radio notification history for " + key);
            return new RadioRemovalWindow(key, baseline.get());
        }

        private static boolean supportsHistory(Instrumentation test) throws IOException {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return true;
            // On Android 11–12L, SystemUI registers NotifPipeline only when it initializes the collection.
            try (BufferedReader reader = shellReader(test, "dumpsys activity service com.android.systemui/.SystemUIService --list")) {
                boolean dumpables = false;
                for (String line; (line = reader.readLine()) != null;) {
                    String name = line.trim();
                    if (name.equals("Dumpables:")) dumpables = true;
                    if (dumpables && name.equals("NotifPipeline")) return true;
                    if (dumpables && name.equals("Buffers:")) return false;
                }
            }
            throw new AssertionError("Could not read the SystemUI dumpable list for Radio notification history");
        }

        void checkContinuity(Instrumentation test, StatusBarNotification notice, String action) throws IOException {
            check(key.equals(notice.getKey()), "Radio changed the notification key on " + action);
            if (baseline != null)
                check(countRemovals(test) == 0, "SystemUI removed the posted Radio notification during " + action);
        }

        void checkRemoval(Instrumentation test, String action) throws Exception {
            if (baseline != null) {
                LiveUiCheck.until(() -> {
                    int removals = countRemovals(test);
                    check(removals <= 1, "SystemUI removed the posted Radio notification twice during " + action);
                    return removals == 1;
                }, () -> "SystemUI did not remove the posted Radio notification during " + action);
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                LiveUiCheck.until(() -> !radioNoticePosted(test, key), () -> "Radio stayed posted after " + action);
            }
            long removedAt = SystemClock.uptimeMillis();
            LiveUiCheck.until(() -> {
                if (baseline != null)
                    check(countRemovals(test) == 1, "SystemUI did not retain one Radio removal after " + action);
                check(radioNotices(test.getTargetContext()).isEmpty()
                                && (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !radioNoticePosted(test, key)),
                        "A Radio notification returned after " + action);
                return SystemClock.uptimeMillis() - removedAt >= NOTICE_SETTLE_MS;
            });
        }

        private int countRemovals(Instrumentation test) throws IOException {
            List<String> events = systemUiNoticeEvents(test, key);
            int cursor = events.lastIndexOf(baseline);
            check(cursor >= 0, "SystemUI lost the posted Radio notification observation baseline");
            int removals = 0;
            for (String event : events.subList(cursor + 1, events.size())) {
                if (removedEvent(event, key)) removals++;
                else check(removals == 0, "SystemUI observed Radio being reposted after removal");
            }
            return removals;
        }

        private static boolean removedEvent(String event, String key) {
            return event.contains(COLLECTION_TAG + ": REMOVED " + key + " reason=");
        }

        private static List<String> systemUiNoticeEvents(Instrumentation test, String key) throws IOException {
            // SystemUI receives removals for posted records; NotificationManager's log includes queued records.
            var events = new ArrayList<String>();
            try (BufferedReader reader = shellReader(test, "dumpsys activity service com.android.systemui/.SystemUIService NotifLog")) {
                for (String line; (line = reader.readLine()) != null;) {
                    // Android 11's log buffer does not insert a colon after the tag.
                    String event = line.replace(COLLECTION_TAG + " ", COLLECTION_TAG + ": ");
                    if (event.endsWith(COLLECTION_TAG + ": POSTED " + key)
                            || event.endsWith(COLLECTION_TAG + ": UPDATED " + key) || removedEvent(event, key))
                        events.add(event);
                }
            }
            return events;
        }
    }

    private record PostedRadioRecord(String text, List<String> actions, boolean matches) {}

    private static PostedRadioRecord postedRadioPayload(Instrumentation test, String key, String status,
            String transport, String stop) throws IOException {
        // Android's app-facing query includes enqueued updates, but shell `get` reads the posted record.
        // UiAutomation passes the command to Runtime.exec without a shell to strip quotes.
        String text = null;
        List<String> postedActions = new ArrayList<>();
        boolean actions = false;
        boolean matchedActions = true;
        List<String> expectedActions = List.of(transport, stop);
        try (BufferedReader reader = notificationCommand(test, "get " + key)) {
            for (String raw; (raw = reader.readLine()) != null;) {
                String line = raw.trim();
                if (line.startsWith("android.text=")) text = line.substring("android.text=".length());
                if (line.equals("actions={")) {
                    actions = true;
                    continue;
                }
                if (!actions) continue;
                if (line.equals("}")) {
                    actions = false;
                    continue;
                }
                int index = postedActions.size();
                if (index >= expectedActions.size() || !line.startsWith(
                        "[" + index + "] \"" + expectedActions.get(index) + "\" -> PendingIntent")) matchedActions = false;
                int separator = line.indexOf("\" -> ");
                postedActions.add(separator < 0 ? "<unrecognized action>" : line.substring(0, separator + 1)
                        + (line.startsWith("\" -> PendingIntent", separator) ? " (PendingIntent)" : " (no PendingIntent)"));
            }
        }
        return new PostedRadioRecord(text, postedActions, text != null && text.endsWith(" (" + status + ")")
                && matchedActions && postedActions.size() == expectedActions.size());
    }

    private static BufferedReader notificationCommand(Instrumentation test, String operation) {
        return shellReader(test, "cmd notification " + operation);
    }

    private static BufferedReader shellReader(Instrumentation test, String command) {
        return new BufferedReader(new InputStreamReader(new ParcelFileDescriptor.AutoCloseInputStream(
                test.getUiAutomation().executeShellCommand(command)), StandardCharsets.UTF_8));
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
            return SystemClock.uptimeMillis() - clearedAt >= NOTICE_SETTLE_MS;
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

    private static void awaitStationPlay(Instrumentation test, String station, String legacyPlay) throws Exception {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            mediaNode(test, legacyPlay).recycle();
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
            AtomicBoolean available, CountDownLatch respond, String stationPath, AtomicInteger stationRequests) {
        while (!server.isClosed()) {
            try (Socket client = server.accept()) {
                client.setSoTimeout(3000);
                BufferedReader request = new BufferedReader(new InputStreamReader(client.getInputStream()));
                String requestLine = request.readLine();
                boolean selectedStation = requestLine != null && requestLine.startsWith("GET " + stationPath + " HTTP/");
                int offset = 0;
                for (String line; (line = request.readLine()) != null && !line.isEmpty();) {
                    if (line.regionMatches(true, 0, "Range: bytes=", 0, 13))
                        offset = Integer.parseInt(line.substring(13, line.indexOf('-', 13)));
                }
                OutputStream response = client.getOutputStream();
                if (!selectedStation || !respond.await(12, TimeUnit.SECONDS) || !available.get()) {
                    response.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                    continue;
                }
                if (offset >= recording.length) {
                    response.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Length: 0\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
                    continue;
                }
                stationRequests.incrementAndGet();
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
