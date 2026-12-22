package tv.miqat.companion;

import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import org.json.JSONArray;
import org.json.JSONObject;

import tv.miqat.companion.core.*;
import tv.miqat.companion.lan.LanConfig;
import tv.miqat.companion.lan.Pairing;
import tv.miqat.companion.lan.TlsIdentity;

import java.io.File;
import java.io.FileOutputStream;
import java.util.*;

/** Run only on an explicitly selected owned phone emulator; no TV/device integration. */
public final class CompanionCheck extends Instrumentation {
    private String rollbackPhase;
    String expectedOrientation = "";
    String presentation = "";
    String backgroundSuite = "";
    boolean calendarReturn, phoneControls, phoneDialog, phoneTests, phoneLibrary, phoneAudioRoute, setupLocation, widgetSmall;
    boolean mapNetwork, phoneFasting, phoneFocus;
    boolean updateForeground;
    String updateRecovery = "";
    boolean updateInstall, updateInstalled, updateBackground, updateApproval, updateOptOut, manualExport;
    boolean guidedCleanup;
    boolean tvTabOnly, appearanceReview, homeReview, phoneLook, widgetFit;
    String radio = "";
    boolean journey,
            customCheck,
            releaseCheck,
            lan,
            live,
            camera,
            lg,
            captures,
            lgInstall,
            phoneRuntime,
            phoneUi,
            phoneDenied,
            phoneSize,
            phoneLocation,
            locationDenied,
            locationApprox;

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        expectedOrientation = arguments == null ? "" : arguments.getString("orientation", "");
        mapNetwork = arguments != null && "true".equals(arguments.getString("map-network", "false"));
        captures = arguments != null && "true".equals(arguments.getString("capture", "false"));
        String suite = arguments == null ? "" : arguments.getString("suite", "");
        if (suite.equals("update-rollback")) rollbackPhase = arguments.getString("phase", "");
        if (suite.equals("phone-radio")) radio = arguments.getString("case", "fixture");
        backgroundSuite = suite.startsWith("phone-background-") ? suite : "";
        phoneControls = suite.equals("phone-controls");
        phoneDialog = suite.equals("phone-dialog");
        phoneTests = suite.equals("phone-tests");
        phoneLibrary = suite.equals("phone-library");
        phoneAudioRoute = suite.equals("phone-audio-route");
        setupLocation = suite.equals("phone-setup-location");
        widgetSmall = suite.equals("widget-small");
        if (suite.equals("phone-presentation")) presentation = arguments.getString("case","all");
        calendarReturn = suite.equals("phone-calendar-return");
        phoneFasting = suite.equals("phone-fasting");
        journey = suite.equals("phone-journey");
        customCheck = suite.equals("phone-custom");
        manualExport = suite.equals("manual-update-export");
        releaseCheck = suite.equals("public-release");
        updateInstall = suite.equals("update-install");
        updateInstalled = suite.equals("update-installed");
        updateBackground = suite.equals("update-background");
        updateForeground = suite.equals("update-foreground");
        if (suite.equals("update-recovery-prepare") || suite.equals("update-recovery-approved-prepare")
                || suite.equals("update-recovery-unsealed-prepare") || suite.equals("update-recovery")
                || suite.equals("update-recovery-unavailable") || suite.equals("update-recovery-expired")
                || suite.equals("update-recovery-terminal") || suite.equals("update-recovery-notification")
                || suite.equals("update-recovery-aborted") || suite.equals("update-recovery-lost")
                || suite.equals("update-recovery-waiting") || suite.equals("update-recovery-history")
                || suite.equals("update-recovery-history-prepare") || suite.equals("update-recovery-overlap")
                || suite.equals("update-recovery-returned"))
            updateRecovery = suite;
        updateApproval = suite.equals("update-approval");
        updateOptOut = suite.equals("update-opt-out");
        guidedCleanup = suite.equals("guided-tv-cleanup");
        homeReview = suite.equals("home-review");
        phoneLook = suite.equals("phone-look");
        widgetFit = suite.equals("widget-fit");
        appearanceReview = suite.equals("appearance-review");
        tvTabOnly = suite.equals("phone-tv-tab");
        locationApprox = suite.equals("phone-location-approx");
        phoneLocation = suite.equals("phone-location");
        locationDenied = suite.equals("phone-location-denied");
        phoneSize = suite.equals("phone-size");
        phoneDenied = suite.equals("phone-denied");
        phoneUi = suite.equals("phone-ui");
        phoneRuntime = suite.equals("phone-runtime");
        phoneFocus = suite.equals("phone-focus");
        lgInstall = suite.equals("lg-install");
        lan = suite.equals("lan");
        lg = suite.equals("live-lg");
        live = suite.equals("live") || lg;
        camera = suite.equals("camera");
        start();
    }

    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        int count = 0;
        try {
            if (rollbackPhase != null) {
                PhoneUpdateRollbackCheck.run(this, rollbackPhase);
                result.putString("stream", "PASS: rollback " + rollbackPhase + ", prayer alarm registered\n");
                finish(-1, result);
                return;
            }
            if (manualExport) {
                InstallationCheck.recreatedManualExport(this);
                result.putString("stream", "PASS: offline phone exported the selected TV APK through both document pickers after recreation\n");
                finish(-1, result);
                return;
            }
            if (widgetFit) {
                WidgetFitCheck.run(this, captures);
                result.putString("stream", "PASS: every widget type fits from one cell to a tablet screen\n");
                finish(-1, result);
                return;
            }
            if (phoneLook) {
                PhoneLookCheck.run(this, captures);
                result.putString("stream", "PASS: every theme light and dark, saved look and following the phone\n");
                finish(-1, result);
                return;
            }
            if (homeReview) {
                verifyAppearance();
                result.putString("stream", "PASS: bilingual Home gestures and navigation\n");
                finish(-1, result);
                return;
            }
            if (appearanceReview) {
                verifyAppearance();
                result.putString("stream", "PASS: bilingual launcher preview, remote, prayer controls and compass\n");
                finish(-1, result);
                return;
            }
            if (tvTabOnly) {
                verifyPairedTvRetention();
                verifyTvTabs();
                result.putString("stream", "PASS: bilingual TV tab actions, tiles and navigation; saved TV retention\n");
                finish(-1, result);
                return;
            }
            if (guidedCleanup) {
                tv.miqat.installer.AndroidTVCleanupCheck.run(this);
                result.putString("stream", "\nPASS: phone verified Android 8 TV cleanup and selected app recovery\n");
                finish(-1, result);
                return;
            }
            if (updateInstall) {
                boolean confirmation = tv.miqat.companion.about.UpdateMetadataCheck.install(this);
                result.putString("stream", confirmation ? "PASS: APK identity and Android update confirmation\n"
                        : "PASS: APK identity; update committed without confirmation, run update-installed\n");
                finish(-1, result);
                return;
            }
            if (updateApproval) {
                PhoneUiCheck.updateApproval(this);
                result.putString("stream", getTargetContext().getSystemService(android.app.NotificationManager.class).areNotificationsEnabled()
                        ? "PASS: version stays visible through approval and cancellation clears the quiet upgrade\n"
                        : "PASS: foreground Android installer approval without notifications, cancellation without retry\n");
                finish(-1, result);
                return;
            }
            if (updateOptOut) {
                PhoneUiCheck.updateOptOut(this);
                result.putString("stream", "PASS: disabling automatic updates stops lookup and abandons a staged APK before commit");
                finish(-1, result);
                return;
            }
            if (updateBackground) {
                PhoneUiCheck.backgroundUpdate(this);
                result.putString("stream", "PASS: six-hour update schedule, manual install after Back and activity finish, progress notification\n");
                finish(-1, result);
                return;
            }
            if (updateForeground) {
                PhoneUiCheck.foregroundUpdate(this);
                result.putString("stream", "PASS: foreground progress, offline failure and retry, Back and About reattachment\n");
                finish(-1, result);
                return;
            }
            if (!updateRecovery.isEmpty()) {
                tv.miqat.companion.about.UpdateMetadataCheck.recovery(this, updateRecovery);
                result.putString("stream", "PASS: " + updateRecovery + "\n");
                finish(-1, result);
                return;
            }
            if (updateInstalled) {
                tv.miqat.companion.about.UpdateMetadataCheck.installed(getTargetContext());
                PhoneUiCheck.afterUpdate(this);
                result.putString("stream", "PASS: the committed update version is installed\n");
                finish(-1, result);
                return;
            }
            if (!radio.isEmpty()) {
                PhoneRadioCheck.run(this, radio, captures);
                result.putString("stream", "PASS: phone radio " + radio + "\n");
                finish(-1, result);
                return;
            }
            if(widgetSmall) {
                WidgetSmallCheck.run(this,captures);
                result.putString("stream","PASS: one-cell widget bounds, text and resize recovery\n");
                finish(-1,result);return;
            }
            if(setupLocation) {
                PhoneJourneyCheck.location(this,captures);
                result.putString("stream","PASS: guided location request, optional automatic updates and confirmation gating\n");
                finish(-1,result);return;
            }
            if (!presentation.isEmpty()) {
                PhonePresentationCheck.run(this,presentation,captures);
                result.putString("stream","PASS: Adhan card, notification dismissal and foreground screen\n");
                finish(-1,result);return;
            }
            if (phoneAudioRoute) {
                PhoneAudioRouteCheck.run(this,captures);
                result.putString("stream", "PASS: media default and optional alarm audio routing\n");
                finish(-1,result);
                return;
            }
            if (phoneLibrary) {
                PhoneLibraryCheck.run(this,captures);
                result.putString("stream", "PASS: bilingual named adhan library choices and reuse\n");
                finish(-1,result);
                return;
            }
            if (phoneTests) {
                PhoneTestCheck.run(this);
                result.putString("stream", "PASS: thirty-second phone tests preserve real settings and schedule\n");
                finish(-1, result);
                return;
            }
            if (phoneDialog) {
                PhoneDialogCheck.run(this);
                result.putString("stream", "PASS: sheet entrance retains its position and width\n");
                finish(-1, result);
                return;
            }
            if (phoneControls) {
                PhoneControlCheck.run(this);
                result.putString("stream", "PASS: immediate numeric changes survive switching controls and pages\n");
                finish(-1, result);
                return;
            }
            if (phoneFocus) {
                PhoneRuntimeCheck.focus(this);
                result.putString("stream", "PASS: scheduled Adhan survives competing media focus and stops on dismissal\n");
                finish(-1, result);
                return;
            }
            if (calendarReturn) {
                PhoneCalendarCheck.returnsHome(this);
                result.putString("stream", "PASS: calendar Done, Back and cancellation return to live Home\n");
                finish(-1, result);
                return;
            }
            if (phoneFasting) {
                PhoneFastingCheck.run(this, captures);
                result.putString("stream", "PASS: Hijri observance ranges and independent fasting reminders\n");
                finish(-1, result);
                return;
            }
            if (!backgroundSuite.isEmpty()) {
                if (backgroundSuite.equals("phone-background-prepare")) PhoneBackgroundCheck.prepare(this);
                else if (backgroundSuite.equals("phone-background-verify")) PhoneBackgroundCheck.verify(this);
                else if (backgroundSuite.equals("phone-background-denied")) PhoneBackgroundCheck.denied(this);
                else throw new AssertionError("Unknown background suite");
                result.putString("stream", "PASS: " + backgroundSuite + "\n");
                finish(-1, result);
                return;
            }
            if (journey) {
                PhoneJourneyCheck.run(this, captures);
                result.putString(
                        "stream",
                        "PASS: bilingual fresh-use, resumable setup, appearance Apply, widget and TV"
                                + " platform/source journeys\n");
                finish(-1, result);
                return;
            }
            if (customCheck) {
                PhoneCustomCheck.run(this);
                result.putString(
                        "stream",
                        "PASS: v1 migration, per-prayer audio, weekday/quiet scheduling, private"
                                + " custom import and failed-copy preservation\n");
                finish(-1, result);
                return;
            }
            if (releaseCheck) {
                tv.miqat.installer.PublicReleaseCheck.run(getTargetContext());
                result.putString(
                        "stream",
                        "PASS: public release selection, asset source/checksum bounds and atomic"
                                + " download preservation\n");
                finish(-1, result);
                return;
            }
            if (locationDenied) {
                PhoneLocationCheck.denied(this);
                result.putString(
                        "stream", "PASS: denied foreground location leaves detection off\n");
                finish(-1, result);
                return;
            }
            if (phoneLocation || locationApprox) {
                PhoneLocationCheck.run(this, captures, locationApprox);
                result.putString(
                        "stream",
                        "PASS: bilingual one-shot location detection, approximate/stale quality,"
                                + " confirmation/persistence and Advanced coordinate fallback\n");
                finish(-1, result);
                return;
            }
            if (phoneSize) {
                PhoneSizeCheck.run(this, captures, expectedOrientation);
                result.putString(
                        "stream",
                        "PASS: bilingual phone sizing 80-150, navigation geometry and digit"
                                + " selection\n");
                finish(-1, result);
                return;
            }
            if (phoneDenied) {
                PhoneRuntimeCheck.denied(this);
                result.putString(
                        "stream",
                        "PASS: denied prayer permissions respect notification denial and optional timing fallback;"
                                + " private and direct-boot aware\n");
                finish(-1, result);
                return;
            }
            if (phoneUi) {
                PhoneUiCheck.run(this, captures);
                result.putString(
                        "stream",
                        "PASS: independent bilingual phone prayer UI, location confirmation,"
                                + " immediate numeric saves, per-prayer persistence and themes\n");
                finish(-1, result);
                return;
            }
            if (phoneRuntime) {
                PhoneRuntimeCheck.run(this);
                result.putString(
                        "stream",
                        "PASS: phone actual alarm delivery, private custom 30-second cutoff,"
                            + " silent/vibration channels, foreground audio/notification,"
                            + " duplicate/early/expired rejection, Stop, audio focus interruption"
                            + " and disabled-alarm cleanup\n");
                finish(-1, result);
                return;
            }
            if (lgInstall) {
                LgInstallCheck.run(this);
                result.putString(
                        "stream",
                        "PASS: LG SSH identity rejection, passphrase, IPK upload/hash, failed"
                            + " install, explicit retry, version verification and launch against"
                            + " local fixture\n");
                finish(-1, result);
                return;
            }
            if (camera) {
                CameraCheck.run(this);
                result.putString(
                        "stream",
                        "PASS: scanner opens and releases the owned emulator virtual camera; no"
                                + " physical-camera acceptance\n");
                finish(-1, result);
                return;
            }
            if (live) {
                LiveUiCheck.run(this, lg ? "lg" : "android");
                result.putString(
                        "stream",
                        lg
                                ? "PASS: phone UI paired with the native LG TLS/actual settings"
                                      + " fixture; capabilities, 5% volume, preview/Apply/Cancel,"
                                      + " recreation, reconnect without upload, transport loss and"
                                      + " Arabic stale cache\n"
                                : "PASS: phone UI paired with the actual TV app in a second owned"
                                        + " emulator; real settings, preview/Apply/Cancel,"
                                        + " recreation, reconnect without upload, actual transport"
                                        + " loss and Arabic stale cache\n");
                finish(-1, result);
                return;
            }
            if (lan) {
                LanCheck.run(this, captures);
                result.putString(
                        "stream",
                        "PASS: pinned TLS, approval/revocation, encrypted credential"
                                + " recovery/tamper rejection, QR camera-frame decoding and"
                                + " uncertain-write refresh without replay\n");
                finish(-1, result);
                return;
            }
            PhoneStoreCheck.run(this);
            verifyPairedTvRetention();
            for (String lang : new String[] {"en", "ar"}) {
                getTargetContext()
                        .getSharedPreferences("companion", 0)
                        .edit()
                        .putString("language", lang)
                        .commit();
                MainActivity activity = LiveUiCheck.launch(this);
                Throwable[] error = {null};
                runOnMainSync(() -> {
                    try {
                        verify(activity);
                    } catch (Throwable failure) {
                        error[0] = failure;
                    }
                });
                if (error[0] != null) throw new AssertionError(lang, error[0]);
                android.os.SystemClock.sleep(4000);
                verifyTvList(activity, lang + "-tvs.png");
                runOnMainSync(() -> {
                    activity.getWindow()
                            .getDecorView()
                            .findViewWithTag("install.open")
                            .performClick();
                    check(activity.page.equals("tv-setup"), "Unified setup entry");
                    activity.body.findViewWithTag("setup.platform.lg").performClick();
                    check(activity.page.equals("lg-setup"), "LG setup entry");
                    check(activity.body.findViewWithTag("setup.instruction.5") != null
                                    && activity.body.findViewWithTag("setup.channel.production") != null,
                            "LG guide and selected release must share the connection page");
                    EditText address = activity.body.findViewWithTag("lg.host");
                    EditText phrase = activity.body.findViewWithTag("lg.passphrase");
                    check(phrase != null && !phrase.isSaveEnabled(), "LG passphrase must remain private");
                    address.setText("127.0.0.1");
                    android.widget.Switch remember = activity.body.findViewWithTag("lg.remember");
                    check(remember != null && !remember.isChecked(), "LG passphrase storage needs opt-in");
                    remember.performClick();
                    phrase.setText("fixture-private");
                    activity.getWindow().getDecorView().findViewWithTag("lg.connect").performClick();
                    check(!activity.networkBusy && activity.body.findViewWithTag("lg.host") != null,
                            "Invalid LG address must be rejected before networking");
                    check(((EditText) activity.body.findViewWithTag("lg.passphrase")).getText().toString().equals("fixture-private"),
                            "Correcting an invalid host must preserve the session-only passphrase");
                    check(((android.widget.Switch) activity.body.findViewWithTag("lg.remember")).isChecked(),
                            "Correcting an invalid host lost the explicit opt-in");
                });
                waitForIdleSync();
                capture(activity, lang + "-lg-setup.png");
                runOnMainSync(() -> {
                    activity.selected = 0;
                    activity.settingsUi.readSettings();
                    activity.page = "settings";
                    activity.section = "appearance";
                    activity.render();
                });
                waitForIdleSync();
                capture(activity, lang + "-appearance.png");
                runOnMainSync(() -> {
                    activity.page = "overview";
                    activity.render();
                });
                waitForIdleSync();
                capture(activity, lang + "-remote.png");
                runOnMainSync(() -> {
                    activity.page = "pair";
                    activity.pairingUi.pairState = "";
                    activity.render();
                });
                waitForIdleSync();
                capture(activity, lang + "-pair-start.png");
                centeredIcon(activity, "pair.scan");
                runOnMainSync(() -> {
                    activity.page = "pair";
                    activity.pairingUi.pairState = "requesting";
                    activity.render();
                });
                waitForIdleSync();
                capture(activity, lang + "-pair-connecting.png");
                centeredIcon(activity, "pair.cancel");
                runOnMainSync(() -> {
                    activity.pairingUi.pairState = "waiting";
                    activity.pairingUi.pairCode = "123456";
                    activity.render();
                });
                waitForIdleSync();
                capture(activity, lang + "-pair-approval.png");
                runOnMainSync(activity::finish);
                LiveUiCheck.untilUi(this, activity::isDestroyed);
                InstallationCheck.run(this, lang);
                count++;
            }
            result.putString(
                    "stream",
                    "PASS: bilingual native bindings, capabilities, drafts, native number editor,"
                            + " saves, offline and specialized validation ("
                            + count
                            + " languages)\n");
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("stream", android.util.Log.getStackTraceString(error));
            finish(0, result);
        }
    }

    void verify(MainActivity a) {
        String launcherLabel =
                getTargetContext()
                        .getApplicationInfo()
                        .loadLabel(getTargetContext().getPackageManager())
                        .toString();
        check(
                launcherLabel.equals("Miqat") || launcherLabel.equals("ميقات"),
                "Phone launcher label must be Miqat / ميقات");
        for (String destination : new String[] {"prayers", "tvs", "phone-settings"}) {
            a.page = destination;
            a.section = "";
            a.render();
            check(
                    a.getWindow().getDecorView().findViewWithTag("navigation") != null,
                    "Floating navigation missing on main destination " + destination);
            View decor = a.getWindow().getDecorView();
            for (String tag : new String[] {"qibla.open", "nav.calendar", "nav.prayers", "nav.tvs", "nav.phone-settings"}) {
                View entry = decor.findViewWithTag(tag);
                check(entry != null && entry.isEnabled(), "Main destination unavailable " + tag);
                check(entry.isSelected() == tag.equals("nav." + destination), "Wrong active destination " + tag);
            }
            check((decor.findViewWithTag("widgets.open") != null) == destination.equals("prayers"),
                    "Only Home keeps Widgets in its toolbar");
        }
        for (String destination : new String[] {"overview", "settings", "pair"}) {
            a.page = destination;
            a.section = "";
            a.render();
            check(
                    a.getWindow().getDecorView().findViewWithTag("navigation") != null,
                    "Main navigation disappeared from " + destination);
            check(
                    a.getWindow().getDecorView().findViewWithTag("navigation.back") != null,
                    "Detail screen has no visible Back");
            if (destination.equals("overview") || destination.equals("settings"))
                check(
                        a.getWindow()
                                .getDecorView()
                                .findViewWithTag("tv-nav." + destination)
                                .isSelected(),
                        "TV tab selection");
        }
        a.page = "overview";
        a.networkBusy = true;
        a.render();
        View home = a.body.findViewWithTag("device.home");
        check(
                home != null && !home.isEnabled(),
                "Sending must retain and disable the existing controls");
        a.networkBusy = false;
        a.render();

        for (int selected = 0; selected < 2; selected++) {
            a.selected = selected;
            a.tv().setOnline(true);
            a.page = "overview";
            a.render();
            int remoteWrites = a.tv().getWriteCount();
            for (String[] pair : new String[][] {
                {"radio.play", "radio.stop"}, {"tests.adhan-short", "tests.cancel"}
            }) {
                View play = a.body.findViewWithTag(pair[0]);
                View stop = a.body.findViewWithTag(pair[1]);
                check(play.getParent() == stop.getParent()
                                && ((android.widget.LinearLayout) play.getParent()).getOrientation()
                                        == android.widget.LinearLayout.HORIZONTAL,
                        "Media Play/Stop controls must stay beside each other");
                android.widget.LinearLayout.LayoutParams left =
                        (android.widget.LinearLayout.LayoutParams) play.getLayoutParams();
                android.widget.LinearLayout.LayoutParams right =
                        (android.widget.LinearLayout.LayoutParams) stop.getLayoutParams();
                check(left.getMarginEnd() + right.getMarginStart() >= a.views.dp(10),
                        "Media controls touch");
            }
            for (String id :
                    new String[] {
                        "device.home",
                        "device.inputs",
                        "radio.play",
                        "radio.stop",
                        "tests.adhan-short",
                        "tests.cancel"
                    }) {
                View command = a.getWindow().getDecorView().findViewWithTag(id);
                check(command != null && command.isEnabled(), "Missing Remote control " + id);
                check(
                        command.getContentDescription() != null
                                && !command.getContentDescription().toString().isEmpty(),
                        "Unlabelled icon " + id);
                if (!id.equals("device.inputs")) command.performClick();
            }
            check(
                    a.tv().getWriteCount() == remoteWrites,
                    "Remote commands must not write settings");
            a.tv().setOnline(false);
            a.render();
            check(
                    !a.getWindow().getDecorView().findViewWithTag("device.home").isEnabled(),
                    "Offline Home must be disabled");
            check(
                    a.getWindow().getDecorView().findViewWithTag("tests.cancel").isEnabled(),
                    "Stop remains available for recovery");
            a.selected = selected;
            a.tv().setOnline(true);
            a.settingsUi.snapshot = null;
            a.section = "";
            a.query = "";
            int writes = a.tv().getWriteCount();
            a.tv().connect();
            a.settingsUi.readSettings();
            check(writes == a.tv().getWriteCount(), "Opening Settings wrote values");
            JSONArray controls = a.catalog.controls(a.profile());
            for (int n = 0; n < controls.length(); n++) {
                JSONObject c = controls.optJSONObject(n);
                String id = c.optString("id");
                a.page = "settings";
                a.section = c.optString("section");
                a.query = "";
                a.render();
                if (id.equals("appearance.home")) continue; // Native Back supplies this navigation.
                if (id.equals("appearance.apply") || id.equals("appearance.cancel")) {
                    check(a.getWindow().getDecorView().findViewWithTag(id) == null,
                            "Immediate companion settings exposed a TV-shell draft action: " + id);
                    continue;
                }
                View bound = a.getWindow().getDecorView().findViewWithTag(id);
                check(bound != null, "Missing native binding " + a.profile() + ":" + id);
                if (!c.optBoolean("available"))
                    check(
                            bound.findViewWithTag(id + ".edit") == null,
                            "Unsupported editable control " + id);
            }
            a.page = "settings";
            a.section = "appearance";
            a.render();
            check(
                    a.body.getLayoutDirection()
                            == (a.ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR),
                    "Incorrect native layout direction");
            check(a.getWindow().getDecorView().findViewWithTag("appearance.apply") == null
                            && a.getWindow().getDecorView().findViewWithTag("appearance.cancel") == null,
                    "TV Appearance retained page-level Apply or Cancel");
            Map<String, String> before = new LinkedHashMap<>(a.tv().read().getValues());
            View nextTheme = a.body.findViewWithTag("appearance.theme.next");
            check(nextTheme != null, "Theme carousel missing");
            if (nextTheme.isEnabled()) nextTheme.performClick();
            else a.body.findViewWithTag("appearance.theme.previous").performClick();
            String savedTheme = a.settingsUi.snapshot.getValues().get("appearance.theme");
            check(!savedTheme.equals(before.get("appearance.theme"))
                            && a.tv().read().getValues().get("appearance.theme").equals(savedTheme),
                    "Theme selection did not save immediately");
            if (a.settingsUi.snapshot.getValues().containsKey("appearance.mihrab-opacity")) {
                SettingSpec opacity = a.settingsUi.spec("appearance.mihrab-opacity");
                String current = a.settingsUi.snapshot.getValues().get(opacity.getId());
                int direction = current.equals(String.valueOf(opacity.getMaximum())) ? -1 : 1;
                a.settingsUi.stepNumber(opacity.getId(), direction);
                check(a.tv().read().getValues().get(opacity.getId()).equals(opacity.adjust(current, direction)),
                        "Appearance numeric step did not save immediately");
            }
            a.body.findViewWithTag("appearance.countdown.option.compact").performClick();
            a.body.findViewWithTag("appearance.reset.activate").performClick();
            check(a.tv().read().getValues().get("appearance.theme").equals(savedTheme),
                    "Layout reset discarded the saved theme");
            check(a.tv().read().getValues().get("appearance.countdown")
                            .equals(a.catalog.defaults(a.profile()).get("appearance.countdown")),
                    "Layout reset was not saved immediately");
            a.settingsUi.openSection("display");
            a.settingsUi.openSection("appearance");
            check(a.settingsUi.snapshot.getValues().get("appearance.theme").equals(savedTheme),
                    "Leaving Appearance lost an applied setting");
            if (selected == 0) {
                a.settingsUi.save(a.settingsUi.snapshot.getValues(),
                        Collections.singletonMap("appearance.custom-theme", ""), false);
                Map<String,String> beforeCustom = new LinkedHashMap<>(a.tv().read().getValues());
                a.settingsUi.selectChoice("appearance.theme", "custom");
                check(a.settingsUi.editor != null && a.settingsUi.editor.isShowing()
                                && a.tv().read().getValues().equals(beforeCustom),
                        "New custom theme must collect valid colours before saving");
                EditText colour = findInput(a.settingsUi.editor.getWindow().getDecorView());
                colour.setText("#");
                check(a.tv().read().getValues().equals(beforeCustom),
                        "Partial custom colour input wrote settings");
                a.settingsUi.editor.getButton(-1).performClick();
                check(a.settingsUi.editor.isShowing() && a.tv().read().getValues().equals(beforeCustom),
                        "Invalid custom colour was accepted");
                colour.setText("#112233");
                a.settingsUi.editor.getButton(-1).performClick();
                check(!a.tv().read().getValues().get("appearance.custom-theme").isEmpty()
                                && a.tv().read().getValues().get("appearance.theme").equals("custom"),
                        "Completing custom colours did not save the custom theme");
                a.settingsUi.save(a.settingsUi.snapshot.getValues(),
                        Collections.singletonMap("appearance.custom-theme",
                                "{\"version\":1,\"colors\":{},\"surface\":\"outline\",\"background\":\"solid\",\"lighting\":45}"), false);
                a.settingsUi.edit("appearance.custom-theme");
                a.settingsUi.editor.getButton(-1).performClick();
                try {
                    JSONObject custom = new JSONObject(a.tv().read().getValues().get("appearance.custom-theme"));
                    check(custom.getString("surface").equals("outline")
                                    && custom.getString("background").equals("solid")
                                    && custom.getInt("lighting") == 45,
                            "Colour editing preserves other custom-theme fields");
                } catch (Exception error) { throw new AssertionError(error); }
            }
            before = new LinkedHashMap<>(a.tv().read().getValues());
            a.section = "display";
            a.render();
            SettingSpec setting = a.settingsUi.spec("display.size");
            String old = before.get("display.size"), next = old.equals("150") ? "140" : "150";
            a.settingsUi.save(before, Collections.singletonMap(setting.getId(), next), false);
            check(
                    a.settingsUi.snapshot.getValues().get(setting.getId()).equals(next),
                    "Save not reflected");
            check(
                    a.tv().read().getValues().get(setting.getId()).equals(next),
                    "Save not persisted");
            a.settingsUi.edit("display.size");
            View inline =
                    a.getWindow().getDecorView().findViewWithTag("display.size.number-editor");
            check(inline != null, "Native inline number editor absent");
            View done = a.getWindow().getDecorView().findViewWithTag("display.size.save");
            check(
                    "save-edit".equals(done.getTag(tv.miqat.companion.R.id.companion_action)),
                    "Editor save not bound to core contract");
            EditText number = findInput(inline);
            check(number != null, "Missing number input");
            number.setText("999");
            done.performClick();
            check(
                    a.getWindow().getDecorView().findViewWithTag("display.size.number-editor")
                            != null,
                    "Invalid value closed editor");
            check(
                    a.tv().read().getValues().get("display.size").equals(next),
                    "Invalid number persisted");
            number.setText("100");
            done.performClick();
            check(
                    a.tv().read().getValues().get("display.size").equals("100"),
                    "Native editor did not save: actual="
                            + a.tv().read().getValues().get("display.size")
                            + ", input="
                            + number.getText());
            a.settingsUi.edit("display.size");
            findInput(a.getWindow().getDecorView().findViewWithTag("display.size.number-editor"))
                    .setText("120");
            a.getWindow().getDecorView().findViewWithTag("display.size.cancel").performClick();
            check(
                    a.tv().read().getValues().get("display.size").equals("100"),
                    "Inline Cancel persisted a draft");
            a.getWindow().getDecorView().findViewWithTag("display.size.plus").performClick();
            check(a.tv().read().getValues().get("display.size").equals("110")
                            && !a.settingsUi.hasPending()
                            && a.body.findViewWithTag("display.size.number-editor") == null,
                    "Stepper must apply the shared increment without a per-control Done");
            a.settingsUi.openSection("reminders");
            a.settingsUi.openSection("display");
            check(a.settingsUi.snapshot.getValues().get("display.size").equals("110"),
                    "Switching settings lost the applied numeric step");
            a.settingsUi.edit("display.size");
            a.body.findViewWithTag("display.size.number.plus").performClick();
            check(a.tv().read().getValues().get("display.size").equals("120")
                            && !a.settingsUi.hasPending(),
                    "Plus inside the manual editor still required Done");
            boolean bearingSupported = false;
            for (SettingSpec candidate : a.backend().getSpecs())
                if (candidate.getId().equals("prayer.facing")) bearingSupported = true;
            check(bearingSupported == a.catalog.control(a.profile(), "prayer.facing").optBoolean("available"),
                    "Bearing editor capability differs from the actual backend");
            if (bearingSupported) {
                String bearing = a.tv().read().getValues().get("prayer.facing");
                a.settingsUi.openSection("prayer");
                a.settingsUi.edit("prayer.facing");
                android.app.AlertDialog bearingEditor = a.settingsUi.editor;
                bearingEditor.getWindow().getDecorView()
                        .findViewWithTag("prayer.facing.number.plus").performClick();
                String expectedBearing = a.settingsUi.spec("prayer.facing")
                        .adjust(bearing.equals("-1") ? "0" : bearing, 1);
                String savedBearing = a.tv().read().getValues().get("prayer.facing");
                check(savedBearing.equals(expectedBearing)
                                && !bearingEditor.isShowing() && !a.settingsUi.hasPending(),
                        "Bearing step did not apply and dismiss its confirmed editor: expected="
                                + expectedBearing + " saved=" + savedBearing + " showing="
                                + bearingEditor.isShowing() + " pending=" + a.settingsUi.hasPending());
            } else check(!a.settingsUi.snapshot.getValues().containsKey("prayer.facing"),
                    "Unsupported bearing capability leaked into the settings snapshot");
            a.tv().setOnline(false);
            a.settingsUi.readSettings();
            a.section = "display";
            a.render();
            check(!a.settingsUi.editable(), "Offline settings editable");
            check(
                    !a.getWindow().getDecorView().findViewWithTag("display.size.edit").isEnabled(),
                    "Offline view enabled");
            a.tv().setOnline(true);
            a.settingsUi.readSettings();
            a.section = "display";
            a.render();
            String previous = a.tv().read().getValues().get("display.quick-labels");
            View toggle = a.getWindow().getDecorView().findViewWithTag("display.quick-labels.edit");
            check(toggle instanceof android.widget.Switch, "Toggle is not a native switch");
            toggle.performClick();
            check(
                    !previous.equals(a.tv().read().getValues().get("display.quick-labels")),
                    "Switch did not save completed edit");
            a.section = "prayer";
            a.render();
            check(
                    a.getWindow().getDecorView().findViewWithTag("prayer.asr.segments")
                            instanceof android.widget.RadioGroup,
                    "Short choices are not segmented");
            for (String prayer : new String[] {"fajr", "dhuhr", "asr", "maghrib", "isha"}) {
                a.section = "prayer-day";
                a.render();
                android.widget.LinearLayout row = a.body.findViewWithTag("prayer.adhan-" + prayer);
                android.widget.TextView label = (android.widget.TextView)
                        ((android.widget.LinearLayout) row.getChildAt(0)).getChildAt(0);
                check(label.getCompoundDrawablesRelative()[0] != null,
                        "Prayer glyph missing from TV controls: " + prayer);
            }
            a.section = "reminders";
            a.render();
            android.widget.AutoCompleteTextView choices =
                    a.getWindow().getDecorView().findViewWithTag("reminders.voice.dropdown");
            List<String> allowed = a.settingsUi.spec("reminders.voice").getOptions();
            check(
                    choices != null && choices.getAdapter().getCount() == allowed.size(),
                    "Voice choice bindings incomplete");
            for (int i = 0; i < allowed.size(); i++)
                check(
                        choices.getAdapter()
                                .getItem(i)
                                .toString()
                                .equals(
                                        a.catalog.value(
                                                a.profile(),
                                                "reminders.voice",
                                                allowed.get(i),
                                                a.ar)),
                        "Wrong native voice choice label");
            String oldVoice = a.tv().read().getValues().get("reminders.voice");
            int pick = (allowed.indexOf(oldVoice) + 1) % allowed.size();
            pickChoice(a, "reminders.voice", pick);
            check(
                    a.tv().read().getValues().get("reminders.voice").equals(oldVoice),
                    "Preview voice selection saved before confirmation");
            check(a.settingsUi.isPending("reminders.voice"), "Voice draft lost");
            a.getWindow().getDecorView().findViewWithTag("reminders.voice.cancel").performClick();
            check(
                    a.tv().read().getValues().get("reminders.voice").equals(oldVoice),
                    "Voice Cancel changed settings");
            pickChoice(a, "reminders.voice", pick);
            a.getWindow().getDecorView().findViewWithTag("reminders.voice.save").performClick();
            check(
                    a.tv().read().getValues().get("reminders.voice").equals(allowed.get(pick)),
                    "Voice confirmation did not save selection");
        }
        a.selected = 0;
        try {
            a.settingsUi.validateSpecial(a.settingsUi.spec("device.redirects"), "quran=video");
            boolean rejected = false;
            try {
                a.settingsUi.validateSpecial(
                        a.settingsUi.spec("device.redirects"), "quran=video,video=quran");
            } catch (Exception expected) {
                rejected = true;
            }
            check(rejected, "Redirect cycle accepted");
            a.settingsUi.validateSpecial(
                    a.settingsUi.spec("appearance.custom-theme"),
                    "{\"version\":1,\"colors\":{\"gold-400\":\"#123456\"}}");
            rejected = false;
            try {
                a.settingsUi.validateSpecial(
                        a.settingsUi.spec("appearance.custom-theme"),
                        "{\"version\":1,\"colors\":{\"gold-400\":\"bad\"}}");
            } catch (Exception expected) {
                rejected = true;
            }
            check(rejected, "Malformed theme accepted");
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        check(a.getWindow().getDecorView().getRootView() != null, "No native window");
    }

    EditText findInput(View view) {
        if (view instanceof EditText) return (EditText) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                EditText input = findInput(group.getChildAt(i));
                if (input != null) return input;
            }
        }
        return null;
    }

    void pickChoice(MainActivity a, String id, int index) {
        android.widget.AutoCompleteTextView field =
                a.getWindow().getDecorView().findViewWithTag(id + ".dropdown");
        android.widget.ListView parent = new android.widget.ListView(a);
        parent.setAdapter(field.getAdapter());
        field.getOnItemClickListener().onItemClick(parent, null, index, index);
    }

    private void verifyPairedTvRetention() throws Exception {
        Phones store = new Phones(getTargetContext());
        TlsIdentity identity = new TlsIdentity();
        String url = "https://127.0.0.1:" + new LanConfig(getTargetContext()).port;
        String certificate = identity.encodedCertificate();
        String token = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";
        Phones.Phone stale = new Phones.Phone(url, Pairing.hash("stale TV certificate"), certificate,
                token, token, "Old Living Room TV", "android", false);
        Phones.Phone saved = new Phones.Phone(url, identity.pin, certificate, token, token,
                "Bedroom TV", "android", false);
        for (Phones.Phone existing : store.read()) {
            check(!existing.pin.equals(stale.pin) && !existing.pin.equals(saved.pin),
                    "TV retention fixture must own its saved entries");
        }
        try {
            store.put(stale);
            store.put(saved);
            verifySavedTvTiles(stale, saved, true);
            store.remove(stale);
            verifySavedTvTiles(stale, saved, false);
        } finally {
            store.remove(stale);
            store.remove(saved);
        }
    }

    private void verifySavedTvTiles(Phones.Phone stale, Phones.Phone saved, boolean hasStale)
            throws Exception {
        MainActivity activity = launchTvTab();
        try {
            PhoneUiCheck.on(this, () -> activity.tab("tvs"));
            waitForIdleSync();
            PhoneUiCheck.on(this, () -> {
                View savedTile = activity.body.findViewWithTag("tv.tv-" + saved.pin);
                check(savedTile != null && savedTile.getContentDescription().toString().contains(saved.name),
                        "A saved TV must have a tile after reopening even if another TV cannot connect");
                android.graphics.Rect visible = new android.graphics.Rect();
                check(savedTile.getGlobalVisibleRect(visible) && visible.height() >= activity.views.dp(150),
                        "Saved TV must be visible below the actions, height=" + savedTile.getHeight()
                                + ", visible=" + visible + ", hasStale=" + hasStale);
                View staleTile = activity.body.findViewWithTag("tv.tv-" + stale.pin);
                if (hasStale) {
                    check(staleTile != null && staleTile.getContentDescription().toString()
                            .contains(activity.t("disconnected")), "An unusable pairing must stay visible as offline");
                } else {
                    check(staleTile == null, "A forgotten TV must stay removed after reopening");
                }
            });
        } finally {
            runOnMainSync(activity::finish);
            LiveUiCheck.untilUi(this, activity::isDestroyed);
        }
    }

    private MainActivity launchTvTab() {
        return (MainActivity) startActivitySync(new Intent(getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
    }

    private void verifyAppearance() throws Exception {
        android.content.SharedPreferences prefs = getTargetContext().getSharedPreferences("companion", 0);
        String saved = prefs.getString("language", null);
        boolean demo = prefs.getBoolean("show-demo", false);
        try {
            for (String lang : new String[] {"en", "ar"}) {
                prefs.edit().putString("language", lang).putBoolean("show-demo", true).commit();
                MainActivity a = LiveUiCheck.launch(this);
                try {
                    if (homeReview) {
                        PhoneHomeCheck.review(this, a);
                        continue;
                    }
                    PhoneUiCheck.on(this, () -> {
                        a.tab("tvs");
                        a.body.findViewWithTag("tv.demo.0").performClick();
                        check(a.page.equals("overview"), "Demo TV must open the remote");
                        // Keep the fixture connection but hide its debug-only failure injection tools.
                        prefs.edit().putBoolean("show-demo", false).apply();
                        a.render();
                    });
                    capture(a, lang + "-remote.png");
                    PhoneUiCheck.on(this, () -> {
                        a.settingsUi.readSettings();
                        a.page = "settings";
                        a.section = "appearance";
                        a.render();
                        HomePreview preview = a.body.findViewWithTag("appearance-preview");
                        check(preview != null && preview.centered(), "Default TV should show the Signature dial");
                    });
                    capture(a, lang + "-appearance.png");
                    PhoneUiCheck.on(this, () -> {
                        a.tab("phone-settings");
                        a.phoneUi.open("fajr");
                    });
                    capture(a, lang + "-prayer.png");
                    PhoneCalendarCheck.checkQibla(this, a, captures, false);
                } finally {
                    runOnMainSync(a::finish);
                    LiveUiCheck.untilUi(this, a::isDestroyed);
                }
            }
        } finally {
            prefs.edit().putString("language", saved).putBoolean("show-demo", demo).commit();
        }
    }

    private void verifyTvTabs() throws Exception {
        android.content.SharedPreferences prefs = getTargetContext().getSharedPreferences("companion", 0);
        String originalLanguage = prefs.getString("language", null);
        try {
            for (String lang : new String[] {"en", "ar"}) {
                prefs.edit().putString("language", lang).commit();
                MainActivity a = launchTvTab();
                try {
                    verifyTvList(a, lang + "-tv-tab.png");
                    PhoneUiCheck.on(this, () -> {
                        View root = a.getWindow().getDecorView();
                        root.findViewWithTag("install.open").performClick();
                        check(a.page.equals("tv-setup"), "Setup button must open TV setup");
                        a.back();
                        check(a.page.equals("tvs"), "Back from setup must return to TV");
                        root.findViewWithTag("pair.open").performClick();
                        check(a.page.equals("pair"), "Pair button must open TV pairing");
                    });
                } finally {
                    runOnMainSync(a::finish);
                    LiveUiCheck.untilUi(this, a::isDestroyed);
                }
                InstallationCheck.run(this, lang);
            }
        } finally {
            prefs.edit().putString("language", originalLanguage).commit();
        }
    }

    private void verifyTvList(MainActivity activity, String captureName) throws Exception {
        boolean demoWasEnabled = activity.showDemoTvs();
        try {
            PhoneUiCheck.on(this, () -> {
                activity.tab("tvs");
                if (!demoWasEnabled) activity.body.findViewWithTag("tv.demo.toggle").performClick();
            });
            waitForIdleSync();
            tvTab(activity);
            capture(activity, captureName);
            PhoneUiCheck.on(this, () -> {
                activity.body.findViewWithTag("tv.demo.0").performClick();
                check(activity.page.equals("overview") && activity.selected == 0,
                        "TV tile must open that TV's remote");
                activity.back();
                check(activity.page.equals("tvs"), "Back from a tile must return to TV");
            });
        } finally {
            activity.prefs().edit().putBoolean("show-demo", demoWasEnabled).apply();
            PhoneUiCheck.on(this, activity::render);
        }
    }

    private void tvTab(MainActivity activity) throws Exception {
        PhoneUiCheck.on(this, () -> {
            View root = activity.getWindow().getDecorView();
            android.widget.Button tab = root.findViewWithTag("nav.tvs");
            check(tab.getText().toString().equals(activity.ar ? "التلفاز" : "TV"), "TV tab label");
            java.util.ArrayList<View> language = new java.util.ArrayList<>();
            root.findViewsWithText(language, activity.ar ? "لغة التطبيق" : "App language",
                    View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            check(language.isEmpty(), "TV tab must not duplicate the app language action");
            View pair = root.findViewWithTag("pair.open");
            View setup = root.findViewWithTag("install.open");
            int[] pairLocation = new int[2], setupLocation = new int[2], listLocation = new int[2];
            pair.getLocationOnScreen(pairLocation);
            setup.getLocationOnScreen(setupLocation);
            activity.body.getLocationOnScreen(listLocation);
            check(pairLocation[1] == setupLocation[1] && pair.getHeight() == setup.getHeight()
                            && pairLocation[1] + pair.getHeight() <= listLocation[1]
                            && (activity.ar ? pairLocation[0] > setupLocation[0]
                                    : pairLocation[0] < setupLocation[0]),
                    "Pair and setup must be docked in one logical row above the TV list");
            for (int i : new int[] {0, 1}) {
                View tile = activity.body.findViewWithTag("tv.demo." + i);
                check(tile != null && tile.isClickable() && tile.getHeight() >= activity.views.dp(150),
                        "TV entry must have a full thumbnail touch target");
            }
        });
    }

    void centeredIcon(MainActivity activity, String tag) {
        runOnMainSync(() -> {
            android.widget.Button button = activity.getWindow().getDecorView().findViewWithTag(tag);
            android.graphics.drawable.Drawable icon = button.getCompoundDrawablesRelative()[0];
            android.text.Layout label = button.getLayout();
            check(icon != null && label != null, "Missing inline icon/label: " + tag);
            float left =
                    activity.ar
                            ? button.getCompoundPaddingLeft()
                                    + label.getLineLeft(0)
                                    - button.getScrollX()
                            : button.getPaddingLeft();
            float right =
                    activity.ar
                            ? button.getWidth() - button.getPaddingRight()
                            : button.getCompoundPaddingLeft()
                                    + label.getLineRight(0)
                                    - button.getScrollX();
            check(
                    Math.abs((left + right) / 2 - button.getWidth() / 2f) <= activity.views.dp(2),
                    "Icon and label are not centered as a group: " + tag);
            float gap =
                    activity.ar
                            ? button.getWidth()
                                    - button.getPaddingRight()
                                    - icon.getBounds().width()
                                    - (button.getCompoundPaddingLeft()
                                            + label.getLineRight(0)
                                            - button.getScrollX())
                            : button.getCompoundPaddingLeft()
                                    + label.getLineLeft(0)
                                    - button.getScrollX()
                                    - button.getPaddingLeft()
                                    - icon.getBounds().width();
            check(
                    gap >= activity.views.dp(6) && gap <= activity.views.dp(10),
                    "Icon is separated from its label: " + tag);
        });
    }

    void capture(MainActivity activity, String name) throws Exception {
        waitForIdleSync();
        android.os.SystemClock.sleep(350);
        if (!captures) return;
        Bitmap screenshot = getUiAutomation().takeScreenshot();
        check(screenshot != null, "No emulator screenshot");
        try (FileOutputStream out =
                new FileOutputStream(new File(activity.getExternalFilesDir(null), name))) {
            screenshot.compress(Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            screenshot.recycle();
        }
    }
}
