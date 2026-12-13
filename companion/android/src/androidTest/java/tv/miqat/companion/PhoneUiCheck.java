package tv.miqat.companion;

import android.app.Instrumentation;
import android.content.*;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.io.*;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;
import tv.miqat.companion.about.UpdateMetadataCheck;
import tv.miqat.companion.core.PhonePrayerReference;
import tv.miqat.companion.core.PhonePrayerReport;
import tv.miqat.core.ThemeContrast;
import tv.miqat.installer.InstallerPalette;
import tv.miqat.ui.AndroidUiBinding.Widget;

/** Real bound phone views and persistence; no network or TV is needed. */
final class PhoneUiCheck {
    static void updateApproval(Instrumentation test) throws Exception {
        MainActivity activity = (MainActivity) test.startActivitySync(new Intent(test.getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
        try {
            on(test, () -> {
                activity.tab("phone-settings");
                activity.phoneUi.open("about");
            });
            UpdateMetadataCheck.approval(test, activity, null);
            LiveUiCheck.click(test, activity, "phone.about.credits");
            LiveUiCheck.key(test, android.view.KeyEvent.KEYCODE_HOME);
            LiveUiCheck.untilUi(test, () -> !activity.phoneForeground);
            UpdateMetadataCheck.approval(test, activity, () -> {
                PhoneRuntimeCheck.shell(test, "am task focus " + activity.getTaskId());
                LiveUiCheck.untilUi(test, () -> activity.phoneForeground);
                LiveUiCheck.until(() -> activeText(test, "Amiri by Khaled Hosny"));
                LiveUiCheck.key(test, android.view.KeyEvent.KEYCODE_BACK);
                LiveUiCheck.until(() -> activeText(test, activity.t("aboutNewUpdate")));
                LiveUiCheck.key(test, android.view.KeyEvent.KEYCODE_BACK);
                LiveUiCheck.untilUi(test, activity::hasWindowFocus);
                LiveUiCheck.click(test, activity, "phone.about.check-updates");
                return null;
            });
            on(test, () -> activity.startActivity(new Intent().setClassName(test.getContext(), "android.app.Activity")));
            LiveUiCheck.until(() -> {
                var root = test.getUiAutomation().getRootInActiveWindow();
                return root != null && test.getContext().getPackageName().contentEquals(root.getPackageName());
            });
            on(test, () -> check(activity.phoneForeground, "Translucent activity stopped Miqat"));
            UpdateMetadataCheck.approval(test, activity, () -> {
                LiveUiCheck.key(test, android.view.KeyEvent.KEYCODE_BACK);
                LiveUiCheck.until(() -> activeText(test, activity.t("aboutNewUpdate")));
                LiveUiCheck.key(test, android.view.KeyEvent.KEYCODE_BACK);
                LiveUiCheck.untilUi(test, activity::hasWindowFocus);
                LiveUiCheck.key(test, android.view.KeyEvent.KEYCODE_HOME);
                LiveUiCheck.untilUi(test, () -> !activity.phoneForeground);
                PhoneRuntimeCheck.shell(test, "am task focus " + activity.getTaskId());
                LiveUiCheck.until(() -> activeText(test, activity.t("aboutNewUpdate")));
                LiveUiCheck.key(test, android.view.KeyEvent.KEYCODE_BACK);
                LiveUiCheck.untilUi(test, activity::hasWindowFocus);
                LiveUiCheck.click(test, activity, "phone.about.check-updates");
                return null;
            });
            on(test, () -> check(activity.section.equals("about") && activity.hasWindowFocus(),
                    "After declining: page=" + activity.page + ", section=" + activity.section + ", focus=" + activity.hasWindowFocus()));
        } finally {
            on(test, activity::finish);
        }
    }

    private static boolean activeText(Instrumentation test, String text) {
        var root = test.getUiAutomation().getRootInActiveWindow();
        return root != null && !root.findAccessibilityNodeInfosByText(text).isEmpty();
    }

    static void afterUpdate(Instrumentation test) throws Exception {
        MainActivity activity = (MainActivity) test.startActivitySync(new Intent(test.getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
        try {
            LiveUiCheck.until(() -> {
                if (activeText(test, activity.t("aboutChangelog"))) {
                    LiveUiCheck.key(test, android.view.KeyEvent.KEYCODE_BACK);
                }
                boolean[] focused = new boolean[1];
                on(test, () -> focused[0] = activity.hasWindowFocus());
                return focused[0];
            });
            on(test, () -> {
                activity.tab("phone-settings");
                activity.phoneUi.open("about");
                UpdateMetadataCheck.assertNoFailure(activity, activity.views.dialog(), activity.ar);
            });
            LiveUiCheck.click(test, activity, "phone.about.check-updates");
            LiveUiCheck.until(() -> activeText(test, activity.t("aboutCheckingUpdates")) || activeText(test, activity.t("aboutNoUpdate"))
                    || activeText(test, activity.t("aboutUpdateFailed")) || activeText(test, activity.t("aboutNewUpdate")));
        } finally {
            on(test, activity::finish);
        }
    }

    static void foregroundUpdate(Instrumentation test) throws Exception {
        Context context = test.getTargetContext();
        check(context.getSystemService(android.net.ConnectivityManager.class).getActiveNetwork() == null
                        && !context.getSystemService(android.app.NotificationManager.class).areNotificationsEnabled(),
                "Disable networking and notifications before the foreground failure check");
        MainActivity activity = (MainActivity) test.startActivitySync(new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
        android.app.AlertDialog[] offer = new android.app.AlertDialog[1];
        String run = "cmd jobscheduler run -f " + activity.getPackageName() + " " + tv.miqat.companion.about.UpdateJob.MANUAL;
        try {
            on(test, () -> {
                activity.tab("phone-settings");
                activity.phoneUi.open("about");
                offer[0] = UpdateMetadataCheck.acceptedOffer(activity, activity.views.dialog(), activity.ar);
            });
            LiveUiCheck.until(() -> activeText(test, "Downloading"));
            PhoneRuntimeCheck.shell(test, run);
            LiveUiCheck.until(() -> activeText(test, "Install failed"));
            on(test, () -> check(offer[0].getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick(),
                    "Failed update did not offer an in-place retry"));
            LiveUiCheck.until(() -> activeText(test, "Downloading"));
            LiveUiCheck.key(test, android.view.KeyEvent.KEYCODE_BACK);
            LiveUiCheck.untilUi(test, activity::hasWindowFocus);
            UpdateMetadataCheck.manualPending(activity);
            LiveUiCheck.click(test, activity, "phone.about.check-updates");
            LiveUiCheck.until(() -> activeText(test, activity.t("aboutDownloadingUpdate")));
            PhoneRuntimeCheck.shell(test, run);
            LiveUiCheck.until(() -> activeText(test, activity.t("aboutInstallUpdateFailed")));
            LiveUiCheck.key(test, android.view.KeyEvent.KEYCODE_BACK);
            LiveUiCheck.untilUi(test, activity::hasWindowFocus);
            on(test, () -> UpdateMetadataCheck.assertNoFailure(activity, activity.views.dialog(), activity.ar));
        } finally {
            UpdateMetadataCheck.cancelManual(context);
            on(test, activity::finish);
        }
    }

    static void updateOptOut(Instrumentation test) throws Exception {
        Context context = test.getTargetContext();
        Intent launch = new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        MainActivity activity = (MainActivity) test.startActivitySync(launch);
        boolean original = PhoneStore.read(context).value("about.auto-updates").equals("true");
        try {
            on(test, () -> {
                activity.tab("phone-settings");
                activity.phoneUi.open("about");
                if (original) activity.phoneUi.save("about.auto-updates", "false");
            });
            tv.miqat.companion.about.UpdateOptOutCheck.run(test, activity, action -> on(test, action),
                    () -> activity.body.findViewWithTag("phone.about.auto-updates.edit").performClick(), () -> {
                        try {
                            PhoneStore.read(context).changed(java.util.Map.of("about.auto-updates", "false")).save(context);
                        } catch (Exception failure) {
                            throw new AssertionError(failure);
                        }
                    }, () -> activity.phoneUi.save("about.auto-updates", "false"));
        } finally {
            UpdateMetadataCheck.cancelManual(context);
            on(test, () -> {
                activity.phoneUi.save("about.auto-updates", Boolean.toString(original));
                activity.finish();
            });
        }
    }

    static void backgroundUpdate(Instrumentation test) throws Exception {
        Context context = test.getTargetContext();
        PhoneStoreCheck.updateConsent(context);
        check(context.getSystemService(android.net.ConnectivityManager.class).getActiveNetwork() == null,
                "Disconnect the owned emulator so Android queues the update while the UI is closed");
        Intent launch = new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        MainActivity activity = (MainActivity) test.startActivitySync(launch);
        boolean enabled = PhoneStore.read(activity).value("about.auto-updates").equals("true");
        try {
            on(test, () -> {
                activity.tab("phone-settings");
                activity.phoneUi.open("about");
                if (enabled) activity.phoneUi.save("about.auto-updates", "false");
                activity.body.findViewWithTag("phone.about.auto-updates.edit").performClick();
                UpdateMetadataCheck.daily(activity, true);
                UpdateMetadataCheck.queueDailyDownload(activity);
                UpdateMetadataCheck.automaticOffer(activity, activity.views.dialog(), activity.ar);
                UpdateMetadataCheck.cancelManual(activity);
            });
            UpdateMetadataCheck.acceptDuringDailyLookup(activity,
                    () -> on(test, () -> UpdateMetadataCheck.automaticOffer(activity, activity.views.dialog(), activity.ar)));
            on(test, () -> {
                activity.body.findViewWithTag("phone.about.auto-updates.edit").performClick();
                UpdateMetadataCheck.daily(activity, false);
            });
            LiveUiCheck.key(test, android.view.KeyEvent.KEYCODE_BACK);
            LiveUiCheck.untilUi(test, () -> !activity.section.equals("about"));
            UpdateMetadataCheck.manualPending(context);
            on(test, () -> UpdateMetadataCheck.failureVisit(activity, activity.views.dialog(), activity.ar));
            on(test, activity::finish);
            LiveUiCheck.untilUi(test, activity::isDestroyed);
            UpdateMetadataCheck.manualPending(context);
            UpdateMetadataCheck.notifications(context);
        } finally {
            UpdateMetadataCheck.cancelManual(context);
            if (!activity.isDestroyed()) on(test, activity::finish);
            if (Boolean.parseBoolean(PhoneStore.read(context).value("about.auto-updates")) != enabled) {
                MainActivity restore = (MainActivity) test.startActivitySync(launch);
                on(test, () -> { restore.phoneUi.save("about.auto-updates", Boolean.toString(enabled)); restore.finish(); });
            }
        }
    }

    static void run(Instrumentation test,boolean capture)throws Exception {
        tv.miqat.companion.about.UpdateMetadataCheck.run();
        Context context=test.getTargetContext();SharedPreferences prefs=PhoneStore.preferences(context);
        tv.miqat.companion.about.UpdateMetadataCheck.releaseNotes(context);
        Map<String,?> original=new LinkedHashMap<>(prefs.getAll());String language=context.getSharedPreferences("companion",0).getString("language","system");
        SharedPreferences companion = context.getSharedPreferences("companion", 0);
        Boolean originalDemo = companion.contains("show-demo") ? companion.getBoolean("show-demo", false) : null;
        MainActivity[] current={null};
        try {
            companion.edit().remove("show-demo").commit();
            PhoneAlarms.cancel(context);prefs.edit().clear().putBoolean("onboarding-seen",true).commit();
            malformedSavedSettings(context, prefs);
            for(String lang:new String[]{"en","ar"}) {
                context.getSharedPreferences("companion",0).edit().putString("language",lang).commit();
                MainActivity a=LiveUiCheck.launch(test);current[0]=a;
                PhoneUiCoverage coverage = PhoneUiCoverage.settings(a);
                on(test,()->{
                    check(a.page.equals("prayers"),"Standalone prayer must be the default");
                    check(a.body.findViewWithTag("phone.countdown")!=null,"Calculated next prayer missing");
                    for(String prayer:PhoneStore.PRAYERS)check(a.body.findViewWithTag("phone.prayer."+prayer)!=null,"Daily overview missing "+prayer);
                    check(a.getWindow().getDecorView().findViewWithTag("nav.phone-settings").isEnabled(),"Phone settings must not need a TV");
                    check(a.body.getLayoutDirection()==(lang.equals("ar")?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR),"Phone prayer direction");
                });
                capture(test,a,lang+"-phone-home",capture);
                radioControls(test, a);
                boundAlertPresentation(test, a, coverage);
                String installedVersion = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
                on(test, () -> {
                    a.tab("tvs");
                    Switch demo = a.body.findViewWithTag("tv.demo.toggle");
                    check(demo != null && !demo.isChecked(), "Development demos start off");
                    demo.performClick();
                    check(a.body.findViewWithTag("tv.demo.0") != null, "Turning demos on shows demo TVs");
                    a.body.findViewWithTag("tv.demo.toggle").performClick();
                    check(a.body.findViewWithTag("tv.demo.0") == null, "Turning demos off hides demo TVs");
                    a.tab("phone-settings");
                    coverage.collect(a);
                    PhoneUiCoverage.checkRejectedBinding(a.body, "phone.section.about", "device.invalid-test-action",
                            () -> coverage.collect(a), "Unknown explicit native phone action device.invalid-test-action");
                    PhoneUiCoverage.checkRejectedBinding(a.body, "phone.section.about", "about.changelog",
                            () -> coverage.collect(a), "Conflicting native phone bindings device.about and about.changelog");
                    PhoneUiCoverage.checkRejectedBinding(a.body, "phone.section.about", "about.github",
                            () -> coverage.collect(a), "Conflicting native phone bindings device.about and about.github");
                    PhoneUiCoverage.checkRejectedBinding(a.body, "phone.about.github", "device.about",
                            () -> coverage.collect(a), "Conflicting native phone bindings about.github and device.about");
                    PhoneUiCoverage.checkRejectedBinding(a.body, "phone.about.github", null,
                            () -> coverage.collect(a), "Native phone control about.github is misplaced on phone-settings");
                    PhoneUiCoverage.checkRejectedBinding(a.body, "phone.section.about", null,
                            () -> coverage.collect(a), "Duplicate native phone control device.about in " + lang);
                    ViewGroup navigation = a.findViewById(android.R.id.content).findViewWithTag("navigation");
                    check(navigation != null && navigation.isAttachedToWindow() && navigation.isShown(),
                            "Settings navigation is missing outside the scroll body");
                    PhoneUiCoverage.checkRejectedBinding(navigation, "phone.section.about", null,
                            () -> coverage.collect(a), "Duplicate native phone control device.about in " + lang);
                    PhoneUiCoverage.checkRejectedBinding(navigation, "phone.section.abotu", null,
                            () -> coverage.collect(a), "Unknown native phone binding section.abotu");
                    PhoneUiCoverage.checkRejectedBinding(a.body, "phone.section.abotu", null,
                            () -> coverage.collect(a), "Unknown native phone binding section.abotu");
                    deviceHealth(a, prefs, lang, coverage);
                    a.body.findViewWithTag("phone.section.about").performClick();
                    coverage.collect(a);
                    PhoneUiCoverage.checkRejectedBinding(a.body, "phone.about.changelgo", null,
                            () -> coverage.collect(a), "Unknown native phone binding about.changelgo");
                    PhoneUiCoverage.checkRejectedBinding(a.body, "phone.abotu.changelog", null,
                            () -> coverage.collect(a), "Unknown native phone binding abotu.changelog");
                    String duplicateGithub = "Duplicate native phone control about.github in " + lang;
                    PhoneUiCoverage.checkRejectedBinding(a.body, "phone.about.github", null,
                            () -> coverage.collect(a), duplicateGithub);
                    PhoneUiCoverage.checkRejectedBinding(a.body, null, "about.github",
                            () -> coverage.collect(a), duplicateGithub);
                    TextView version = a.body.findViewWithTag("phone.about.version");
                    check(version.getText().toString().contains(installedVersion), "About must show the installed phone version");
                    check(a.body.findViewWithTag("phone.about.github").isEnabled(), "GitHub feedback must be available");
                    check(a.body.findViewWithTag("phone.about.check-updates").isEnabled(), "Sideloaded phone has a manual update check");
                    check(a.body.findViewWithTag("phone.about.changelog").isEnabled(), "About must offer the changelog");
                    check(a.body.findViewWithTag("phone.about.credits").isEnabled(), "About must offer credits");
                    Switch automatic = a.body.findViewWithTag("phone.about.auto-updates.edit");
                    check(automatic != null && !automatic.isChecked(), "Automatic updates must require opt-in");
                    UpdateMetadataCheck.daily(a, false);
                    automatic.performClick();
                    check(a.phoneUi.settings.value("about.auto-updates").equals("true"), "Update opt-in must save immediately");
                    UpdateMetadataCheck.daily(a, true);
                    try {
                        UpdateMetadataCheck.automaticOffer(a, a.views.dialog(), a.ar);
                        a.body.findViewWithTag("phone.about.auto-updates.edit").performClick();
                        check(a.phoneUi.settings.value("about.auto-updates").equals("false"), "Update opt-out must save immediately");
                        UpdateMetadataCheck.daily(a, false);
                        UpdateMetadataCheck.manualPending(a);
                    } finally {
                        UpdateMetadataCheck.cancelManual(a);
                    }
                    check(!a.body.findViewWithTag("phone.about.email").isEnabled(), "Email feedback must be disabled");
                });
                PhoneDialogCheck.aboutPages(test, a, capture);
                if (test instanceof CompanionCheck && ((CompanionCheck) test).mapNetwork)
                    PhoneDialogCheck.updatePopup(test, a, capture);
                on(test, () -> {
                    check(a.phoneUi.back() && a.body.findViewWithTag("phone.section.about") != null, "Back must return to settings");
                    a.tab("prayers");
                });
                cityMethod(test, a);
                PhoneCalendarCheck.run(test, a, coverage);
                if(test instanceof CompanionCheck && ((CompanionCheck)test).mapNetwork) PhoneCalendarCheck.mapNetwork(test,a,capture);
                on(test,()->{
                    a.phoneUi.open("permissions");Switch enabled=a.body.findViewWithTag("phone.reminders.enabled.edit");
                    if(!a.phoneUi.settings.locationReady){enabled.performClick();check(a.section.equals("calculation")&&!a.phoneUi.settings.enabled,"Alerts require location confirmation");}
                    a.phoneUi.open("calculation");if(!a.phoneUi.settings.locationReady)a.getWindow().getDecorView().findViewWithTag("phone.location.confirm").performClick();check(a.phoneUi.settings.locationReady,"Location confirmation not saved");check(a.getWindow().getDecorView().findViewWithTag("phone.location.confirm")==null,"Confirmed location retains a redundant confirmation");
                });
                advancedLocationDraft(test, a);
                alertSwitchRoundTrips(test, a, prefs, coverage);
                on(test, () -> {
                    a.tab("phone-settings");
                    deviceHealth(a, prefs, lang, coverage);
                    a.phoneUi.open("default-audio");
                    EditText visibleNumber = a.body.findViewWithTag("phone.reminders.volume.input");
                    check(visibleNumber != null && !visibleNumber.isFocusable()
                            && a.body.findViewWithTag("phone.reminders.volume.minus") != null
                            && a.body.findViewWithTag("phone.reminders.volume.plus") != null,
                            "Number and +/- must remain visible without opening a second line");
                    a.body.findViewWithTag("phone.reminders.volume.edit").performClick();
                    EditText number=a.body.findViewWithTag("phone.reminders.volume.input");
                    number.setText("٣٥");
                    check(a.phoneUi.settings.volume==35 && number==a.body.findViewWithTag("phone.reminders.volume.input"),
                            "Valid Arabic numeric entry must save without replacing its field");
                    check(a.getWindow().getDecorView().findViewWithTag("phone.reminders.volume.save")==null,
                            "Numeric controls must not require an extra Done button");
                    number.setText("37");
                    check(a.phoneUi.settings.volume==35 && number.getError()!=null,"Off-step number accepted");
                    number.setText("35");
                    number.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
                    a.phoneUi.open("fajr");a.phoneUi.save("call.fajr.mode","adhan");check(!a.body.findViewWithTag("phone.call.fajr.volume.edit").isEnabled(),"Inherited audio must not expose an active override");
                    View fajrVoice = a.body.findViewWithTag("phone.call.fajr.voice.edit");
                    check(fajrVoice != null && fajrVoice.isEnabled(), "Fajr Adhan must offer its recording editor");
                    coverage.collect(a);
                    check(!a.body.findViewWithTag("phone.call.fajr.length-percent.edit").isEnabled()
                            && a.body.findViewWithTag("phone.length.preview").isEnabled()
                            && a.body.findViewWithTag("phone.length.stop").isEnabled(),
                            "Inherited length must keep its recording preview available while its slider is disabled");
                    a.body.findViewWithTag("phone.call.fajr.default-audio.edit").performClick();a.body.findViewWithTag("phone.call.fajr.volume.edit").performClick();((EditText)a.body.findViewWithTag("phone.call.fajr.volume.input")).setText("١٥");check(a.phoneUi.settings.audioVolume(0)==15&&a.phoneUi.settings.volume==35,"Per-prayer audio changed default level");a.phoneUi.save("call.fajr.default-audio","true");
                    String mode=a.phoneUi.settings.value("call.fajr.mode");
                    check(a.body.findViewWithTag("phone.call.fajr.mode.choices."+mode).isSelected(),"Inline mode choice must show saved value");
                    a.body.findViewWithTag("phone.call.fajr.mode.choices.notification").performClick();check(a.phoneUi.settings.modes[0]==1,"Per-prayer mode not independent/saved");
                    a.phoneUi.open("calculation");a.phoneUi.save("prayer.zone","Asia/Tokyo");check(!a.phoneUi.settings.locationReady,"Changed timezone must need confirmation");
                    a.phoneUi.save("prayer.zone","system");a.getWindow().getDecorView().findViewWithTag("phone.location.confirm").performClick();
                    a.phoneUi.open("appearance");a.phoneUi.save("appearance.theme","dusk");check(a.ground==android.graphics.Color.parseColor("#211C32")&&a.color("lapis-700")==android.graphics.Color.parseColor("#403147"),"Phone theme not applied to all surfaces");
                });
                customTheme(test, a, capture);
                retiredPresetBackground(test, a);
                calculationControls(test, a, coverage);
                checkFajrStepperTrack(test, a, coverage);
                PhoneData installed = PhoneData.get(a);
                List<String> backgrounds = installed.options(installed.controls.get("appearance.background"));
                on(test,()->{
                    boundControls(a, coverage, backgrounds);
                    a.phoneUi.save("appearance.theme", a.phoneUi.data.defaults.get("appearance.theme"));
                    a.tab("prayers");
                    try {
                        PhoneSchedule.Day day=a.phoneUi.settings.day(System.currentTimeMillis(),0);
                        a.body.removeAllViews();a.phoneUi.home.render((long)day.times[5]+1000);
                        check(!a.body.findViewWithTag("phone.prayer.fajr").isSelected(),"After Isha, today's past Fajr must not be highlighted as next");
                        a.body.removeAllViews();a.phoneUi.home.render((long)day.times[0]-60000);
                        check(a.body.findViewWithTag("phone.prayer.fajr").isSelected(),"Upcoming Fajr must be highlighted");
                        a.render();
                    }catch(Exception invalid){throw new AssertionError(invalid);}
                    a.body.findViewWithTag("phone.prayer.fajr").performClick();check(a.section.equals("fajr"),"Prayer card did not open its customization");
                    a.phoneUi.open("permissions");check(a.body.findViewWithTag("phone.power-settings")!=null,"Background delivery repair help missing");
                    a.tab("phone-settings");
                });
                clockWithExpiredHomeRotation(test, a);
                reducedMotion(test, a);
                String priorQuiet=PhoneStore.read(context).value("quiet.start");
                on(test,()->{a.phoneUi.open("legacy-quiet");a.body.findViewWithTag("phone.quiet.start.edit").performClick();check(a.phoneUi.choiceDialog instanceof android.app.TimePickerDialog,"Quiet hours need a clock editor");((android.app.TimePickerDialog)a.phoneUi.choiceDialog).updateTime(21,30);a.phoneUi.choiceDialog.getButton(-2).performClick();});
                LiveUiCheck.untilUi(test,()->a.phoneUi.choiceDialog==null);check(PhoneStore.read(context).value("quiet.start").equals(priorQuiet),"Clock Cancel saved a draft");
                on(test,()->{a.body.findViewWithTag("phone.quiet.start.edit").performClick();((android.app.TimePickerDialog)a.phoneUi.choiceDialog).updateTime(21,30);a.phoneUi.choiceDialog.getButton(-1).performClick();});
                LiveUiCheck.untilUi(test,()->a.phoneUi.settings.number("quiet.start")==1290);
                on(test,()->{
                    a.phoneUi.open("fajr");
                    check(a.phoneUi.choiceDialog==null,"Weekdays must be visible directly on the prayer page");
                    for(int day=0;day<7;day++) {
                        View button=a.body.findViewWithTag("phone.call.fajr.weekdays."+day);
                        check(button!=null&&button.isSelected(),"Saved weekday missing "+day);
                        check(button.getContentDescription()!=null,"Weekday lacks its full accessible name");
                    }
                    a.body.findViewWithTag("phone.call.fajr.weekdays.0").performClick();
                    check(a.phoneUi.settings.number("call.fajr.weekdays")==126
                            && !a.body.findViewWithTag("phone.call.fajr.weekdays.0").isSelected(),
                            "Inline Sunday toggle did not persist its weekday mask");
                    for (int start : new int[] {7, 6, 1, 2}) {
                        a.phoneUi.save("prayer.week-start", Integer.toString(start));
                        android.widget.LinearLayout days = a.body.findViewWithTag("phone.call.fajr.weekdays");
                        check(("phone.call.fajr.weekdays." + (start - 1)).equals(days.getChildAt(0).getTag()),
                                "Weekday toggles did not follow the selected first day");
                        check(!a.body.findViewWithTag("phone.call.fajr.weekdays.0").isSelected(),
                                "Reordering modified a saved weekday");
                    }
                    a.phoneUi.save("prayer.week-start", "7");
                    a.phoneUi.save("call.fajr.weekdays","127");
                    dayOverrides(a);
                    a.tab("phone-settings");check(a.section.isEmpty(),"Phone settings root tab did not return from its child page");
                    check(a.body.findViewWithTag("phone.section.widgets")!=null,"Widget customization needs a settings entry");
                });
                migratedDayOverride(test, a);
                enableMigratedDayOverride(test, a, "silent", List.of("inherit", "adhan", "off"), "off", 0);
                enableMigratedDayOverride(test, a, "vibration", List.of("inherit", "adhan", "off", "vibration"), "vibration", 3);
                PhoneControlCheck.check(test, a, coverage);
                onlineComparison(test, a);
                clockFormat(test, a);
                PhonePolishCheck.run(test,a,lang,capture);
                PhoneLibraryCheck.check(test,a,lang,capture);
                PhoneHomeCheck.run(test,a);
                on(test,()->a.tab("phone-settings"));
                capture(test,a,lang+"-phone-settings",capture);
                on(test,()->a.phoneUi.open("audio"));capture(test,a,lang+"-phone-audio",capture);
                testControls(test, a, lang, capture, coverage);
                on(test,()->{a.phoneUi.open("default-audio");a.body.findViewWithTag("phone.reminders.voice.edit").performClick();});capture(test,a,lang+"-phone-voice-sheet",capture);
                on(test, () -> check(a.phoneUi.choiceDialog.getWindow().getDecorView()
                                .findViewWithTag("phone.voice.import").getVisibility() == View.VISIBLE,
                        "Device audio selection must be visible before choosing Custom audio"));
                String savedVoice = PhoneStore.read(context).value("reminders.voice");
                java.util.List<String> voices = a.phoneUi.data.options(a.phoneUi.data.controls.get("reminders.voice"));
                int candidateIndex = savedVoice.equals(voices.get(0)) ? 1 : 0;
                String candidateVoice = voices.get(candidateIndex);
                String candidateLabel = a.phoneUi.value("reminders.voice",candidateVoice);
                on(test,()->{
                    a.phoneUi.choiceDialog.getWindow().getDecorView().<ListView>findViewWithTag("phone.voice.list")
                            .performItemClick(null,candidateIndex,candidateIndex);
                    check(a.phoneUi.settings.value("reminders.voice").equals(savedVoice),"Audition selection changed the saved voice");
                    a.phoneUi.choiceDialog.getButton(-2).performClick();
                    a.body.findViewWithTag("phone.reminders.voice.edit").performClick();
                    ((EditText)a.phoneUi.choiceDialog.getWindow().getDecorView().findViewWithTag("phone.voice.search"))
                            .setText(candidateLabel);
                });
                LiveUiCheck.untilUi(test,()->a.phoneUi.choiceDialog.getWindow().getDecorView().<ListView>findViewWithTag("phone.voice.list").getCount()==1);
                on(test,()->{
                    check(!a.phoneUi.choiceDialog.getWindow().getDecorView().<ListView>findViewWithTag("phone.voice.list").isItemChecked(0),
                            "Filtering must not select a different voice automatically");
                    a.phoneUi.choiceDialog.getWindow().getDecorView().<ListView>findViewWithTag("phone.voice.list")
                            .performItemClick(null,0,0);
                    a.phoneUi.choiceDialog.getButton(-1).performClick();
                });
                LiveUiCheck.untilUi(test,()->a.phoneUi.choiceDialog == null && a.phoneUi.settings.value("reminders.voice").equals(candidateVoice));
                on(test,()->{
                    check(a.phoneUi.settings.value("reminders.voice").equals(candidateVoice),"Apply did not save selected voice");
                    a.phoneUi.save("reminders.voice",savedVoice);
                });
                on(test,()->a.phoneUi.open("calculation"));capture(test,a,lang+"-phone-location",capture);
                on(test,()->{a.phoneUi.open("fajr");a.tab("prayers");});capture(test,a,lang+"-phone-themed",capture);
                keyboardFooter(test,a,lang,capture);
                coverage.verify();
                on(test,a::finish);test.waitForIdleSync();current[0]=null;
            }
            check(PhoneStore.read(context).volume==35&&PhoneStore.read(context).modes[0]==1,"Phone settings did not survive reopening");
        }finally{
            if(current[0]!=null)on(test,current[0]::finish);
            PhonePlayback.stop(context);PhoneAlarms.cancel(context);SharedPreferences.Editor restore=prefs.edit().clear();
            for(Map.Entry<String,?> e:original.entrySet()){Object value=e.getValue();if(value instanceof String)restore.putString(e.getKey(),(String)value);else if(value instanceof Boolean)restore.putBoolean(e.getKey(),(Boolean)value);else if(value instanceof Integer)restore.putInt(e.getKey(),(Integer)value);else if(value instanceof Long)restore.putLong(e.getKey(),(Long)value);}
            check(restore.commit(),"Cannot restore phone fixture");context.getSharedPreferences("companion",0).edit().putString("language",language).commit();PhoneAlarms.rebuild(context);
            if (originalDemo == null) companion.edit().remove("show-demo").commit();
            else companion.edit().putBoolean("show-demo", originalDemo).commit();
        }
    }
    private static void malformedSavedSettings(Context context, SharedPreferences prefs) throws Exception {
        String marker = "synthetic-phone-settings-marker";
        synchronized (PhoneStore.LOCK) {
            String saved = prefs.getString("settings", null);
            try {
                check(prefs.edit().putString("settings", "{\"fixture\":\"" + marker + "\"").commit(),
                        "Could not save malformed settings fixture");
                PhoneStore.read(context);
                throw new AssertionError("Malformed saved settings were accepted");
            } catch (IOException failure) {
                Throwable source = failure.getCause();
                check(source != null && org.json.JSONException.class.getName().equals(source.getMessage()),
                        "Saved settings failure lost the redacted JSON exception type");
                check(Arrays.stream(source.getStackTrace()).anyMatch(frame ->
                                frame.getClassName().equals(JSONObject.class.getName()) && frame.getMethodName().equals("<init>")),
                        "Saved settings failure lost the JSON parser stack");
                check(source.getCause() == null && source.getSuppressed().length == 0 && failure.getSuppressed().length == 0,
                        "Saved settings failure retained unexpected nested errors");
                StringWriter trace = new StringWriter();
                failure.printStackTrace(new PrintWriter(trace));
                check(!trace.toString().contains(marker), "Saved settings failure exposed the fixture in its diagnostic");
            } finally {
                check(prefs.edit().putString("settings", saved).commit(), "Could not restore saved settings fixture");
            }
        }
    }

    private static void deviceHealth(MainActivity a, SharedPreferences prefs, String language, PhoneUiCoverage coverage) {
        Map<String, ?> saved = prefs.getAll();
        View entry = a.body.findViewWithTag("device.health");
        check(entry != null && entry.performClick() && a.section.equals("health"), "Device health route missing");
        check(a.phoneUi.sectionTitle().equals(language.equals("ar") ? "حالة الجهاز" : "Device health"),
                "Device health title is not localized");
        PhoneStore settings = a.phoneUi.settings;
        healthStatus(a, "location", "phone_location",
                settings.locationReady ? "phone_health_confirmed" : "phone_health_unconfirmed");
        check((a.body.findViewWithTag("phone.health.location-settings") != null) == !settings.locationReady,
                "Location setup action does not match prayer location state");
        Switch alerts = a.body.findViewWithTag("phone.reminders.enabled.edit");
        check(alerts != null && alerts.isChecked() == settings.enabled, "Device health alert switch is stale");
        check(coverage.collect(a).contains("reminders.enabled"), "Device health alert switch is missing from coverage");
        PhoneUiCoverage.checkRejectedBinding(a.body, "phone.reminders.enabled", null,
                () -> coverage.collect(a), "Duplicate native phone control reminders.enabled in " + language);
        TextView status = a.body.findViewWithTag("phone.health.alerts");
        check(status != null && status.getText().toString().equals(a.t(PhoneAlarms.status(a, settings))),
                "Device health alert delivery status is stale");
        boolean notifications = PhoneAlarms.notifications(a);
        healthStatus(a, "notifications", "phone_notifications",
                notifications ? "phone_health_allowed" : "phone_health_blocked");
        healthStatus(a, "timing", "phone_health_exact_timing",
                PhoneAlarms.exact(a) ? "phone_health_exact" : "phone_health_approximate");
        boolean batteryExempt = a.getSystemService(android.os.PowerManager.class)
                .isIgnoringBatteryOptimizations(a.getPackageName());
        healthStatus(a, "battery", "phone_health_battery", batteryExempt ? "off" : "on");
        check((a.body.findViewWithTag("phone.health.notification-permission") != null) == !notifications
                        && a.body.findViewWithTag("phone.health.notification-settings") instanceof Button
                        && a.body.findViewWithTag("phone.power-settings") instanceof Button,
                "Device health is missing local repair actions");
        check(a.phoneUi.back() && a.body.findViewWithTag("device.health") != null && saved.equals(prefs.getAll()),
                "Reading Device health changed preferences or lost the Settings section");
    }

    private static void alertSwitchRoundTrips(Instrumentation test, MainActivity a, SharedPreferences prefs,
            PhoneUiCoverage coverage) throws Exception {
        String optIn = "onboarding-enable-with-permission";
        PhoneStore original = PhoneStore.read(a);
        Map<String, String> fixture = new LinkedHashMap<>(Map.of("call.fajr.offset", "3", "call.fajr.weekdays", "62"));
        for (String prayer : PhoneStore.PRAYERS) {
            if (!prayer.equals("sunrise")) fixture.put("call." + prayer + ".enabled", "false");
        }
        Map<String, String> restoredSettings = new LinkedHashMap<>();
        for (String key : fixture.keySet()) restoredSettings.put(key, original.value(key));
        restoredSettings.put("reminders.enabled", original.value("reminders.enabled"));
        Boolean originalOptIn = prefs.contains(optIn) ? prefs.getBoolean(optIn, false) : null;
        try {
            on(test, () -> check(a.phoneUi.save(fixture, false), "Could not prepare the Prayer alerts fixture"));
            check(PhoneStore.read(a).values.entrySet().containsAll(fixture.entrySet()),
                    "Prayer alerts fixture did not save the expected settings");
            alertSwitchRoundTrip(test, a, coverage, "health", "device.health");
            alertSwitchRoundTrip(test, a, coverage, "permissions", "phone.section.permissions");
        } finally {
            on(test, () -> {
                boolean restored = a.phoneUi.save(restoredSettings, false);
                SharedPreferences.Editor editor = prefs.edit();
                if (originalOptIn == null) editor.remove(optIn);
                else editor.putBoolean(optIn, originalOptIn);
                check(editor.commit() && restored, "Could not restore Prayer alerts settings");
            });
        }
    }

    private static void alertSwitchRoundTrip(Instrumentation test, MainActivity a, PhoneUiCoverage coverage,
            String section, String entryTag) throws Exception {
        PhoneStore before = PhoneStore.read(a);
        check(before.locationReady, "Prayer alerts test requires a confirmed location on " + section);
        SharedPreferences prefs = PhoneStore.preferences(a);
        check(!before.anyAlerts() && !prefs.contains("next-event"), "Fixture has an enabled prayer alert or a saved next-event key on " + section);
        Switch[] opened = new Switch[1];
        on(test, () -> opened[0] = openAlertSwitch(a, coverage, section, entryTag));
        Map<String, String> expected = new LinkedHashMap<>(before.values);
        for (boolean enabled : new boolean[] {!before.enabled, before.enabled}) {
            on(test, () -> {
                check(opened[0].isChecked() != enabled, "Prayer alerts switch started with the wrong value on " + section);
                opened[0].performClick();
            });
            PhoneStore after = PhoneStore.read(a);
            expected.put("reminders.enabled", Boolean.toString(enabled));
            check(after.values.equals(expected), "Prayer alerts should save only reminders.enabled=" + enabled + " on " + section);
            check(!after.anyAlerts() && !prefs.contains("next-event"),
                    "Prayer alerts switch enabled a prayer alert or wrote the next-event key on " + section);
            on(test, () -> {
                opened[0] = openAlertSwitch(a, coverage, section, entryTag);
                check(opened[0].isChecked() == enabled,
                        "Prayer alerts switch lost its saved value " + enabled + " after reopening " + section);
            });
        }
    }

    private static Switch openAlertSwitch(MainActivity a, PhoneUiCoverage coverage, String section, String entryTag) {
        a.tab("phone-settings");
        View entry = a.body.findViewWithTag(entryTag);
        check(entry != null && entry.performClick() && a.page.equals("phone-settings") && a.section.equals(section),
                "Could not open Prayer alerts settings on " + section);
        Switch alerts = a.body.findViewWithTag("phone.reminders.enabled.edit");
        check(alerts != null && alerts.isAttachedToWindow() && alerts.isShown() && alerts.isEnabled() && alerts.isClickable()
                        && coverage.collect(a).contains("reminders.enabled"),
                "Prayer alerts switch is unavailable on " + section);
        return alerts;
    }

    private static void healthStatus(MainActivity a, String id, String label, String value) {
        TextView row = a.body.findViewWithTag("phone.health." + id);
        check(row != null && row.getText().toString().equals(a.t(label) + " · " + a.t(value)),
                "Device health status is stale: " + id);
    }

    private static void testControls(Instrumentation test, MainActivity a, String lang, boolean capture,
            PhoneUiCoverage coverage) throws Exception {
        check(!PhoneAlertTest.pending(a), "Finish an earlier test before this UI fixture");
        String saved = PhoneStore.preferences(a).getString("settings", null);
        try {
            on(test, () -> {
                View action = a.body.findViewWithTag("phone.test.adhan");
                View notification = a.body.findViewWithTag("phone.test.notification");
                check(action != null && PhoneUiCoverage.matchesEditor(notification, Widget.BUTTON, true)
                                && "tests.phone-notification".equals(notification.getTag(R.id.companion_action)),
                        "Phone alert test actions are missing or disabled");
                check(action.getTag(R.id.companion_action).equals("tests.phone-adhan"),
                        "Phone test is not bound to its canonical action");
                ViewGroup parent = (ViewGroup) notification.getParent();
                int index = parent.indexOfChild(notification);
                ViewGroup.LayoutParams layout = notification.getLayoutParams();
                TextView labelOnly = new TextView(a);
                labelOnly.setText(a.t("phone_test_notification"));
                labelOnly.setTag(notification.getTag());
                labelOnly.setTag(R.id.companion_action, notification.getTag(R.id.companion_action));
                parent.removeViewAt(index);
                try {
                    parent.addView(labelOnly, index, layout);
                    PhoneUiCoverage.checkRejected(() -> coverage.collect(a),
                            "Native phone notification test is missing its enabled action in " + lang);
                } finally {
                    parent.removeView(labelOnly);
                    parent.addView(notification, index, layout);
                }
                action.requestRectangleOnScreen(new android.graphics.Rect(0,0,action.getWidth(),action.getHeight()),true);
                action.performClick();
                check(!PhonePlayback.playing(), "Phone test skipped its grace period");
                if (PhoneAlertTest.pending(a)) check(a.body.findViewWithTag("phone.test.cancel") != null
                                && a.body.findViewWithTag("phone.test.adhan") == null
                                && a.body.findViewWithTag("phone.test.notification") == null,
                        "Pending test must replace duplicate actions with countdown and Cancel");
            });
            if (PhoneAlertTest.pending(a)) capture(test,a,lang+"-phone-test-pending",capture);
        } finally {
            on(test, () -> {
                View cancel = a.body.findViewWithTag("phone.test.cancel");
                if (cancel != null) cancel.performClick(); else PhoneAlertTest.cancel(a);
                a.render();
            });
        }
        check(!PhoneAlertTest.pending(a) && !PhonePlayback.playing()
                        && java.util.Objects.equals(saved,PhoneStore.preferences(a).getString("settings",null)),
                "Phone test controls changed settings or retained a cancelled test");
    }
    private static void advancedLocationDraft(Instrumentation test, MainActivity a) throws Exception {
        Map<String,String> original = new LinkedHashMap<>(a.phoneUi.settings.values);
        openAdvancedLocation(test, a);
        on(test, () -> {
            android.app.AlertDialog advanced = a.phoneUi.locationUi.locationDialog;
            View window = advanced.getWindow().getDecorView();
            EditText latitude = window.findViewWithTag("phone_latitude");
            EditText longitude = window.findViewWithTag("phone_longitude");
            latitude.setText("51.5"); longitude.setText("-0.12");
            openTimeZone(window);
            a.phoneUi.choiceDialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick();
            check(advanced.isShowing() && latitude.getText().toString().equals("51.5"),
                    "Cancelling timezone discarded the coordinate draft");
            openTimeZone(window);
            chooseOption(a, "Europe/London");
            check(advanced.isShowing() && a.phoneUi.settings.values.equals(original)
                            && longitude.getText().toString().equals("-0.12"),
                    "Choosing timezone saved early or discarded coordinates");
            advanced.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick();
            check(a.phoneUi.settings.values.equals(original), "Advanced Cancel changed location/timezone");
        });
        openAdvancedLocation(test, a);
        on(test, () -> {
            android.app.AlertDialog advanced = a.phoneUi.locationUi.locationDialog;
            View window = advanced.getWindow().getDecorView();
            EditText latitude = window.findViewWithTag("phone_latitude");
            EditText longitude = window.findViewWithTag("phone_longitude");
            latitude.setText("91"); longitude.setText("-0.12");
            openTimeZone(window);
            chooseOption(a, "Europe/London");
            advanced.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            check(advanced.isShowing() && a.phoneUi.settings.values.equals(original),
                    "Invalid coordinates partially saved the timezone draft");
            latitude.setText("51.5");
            advanced.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            check(a.phoneUi.settings.latitude == 51.5 && a.phoneUi.settings.longitude == -0.12
                            && a.phoneUi.settings.value("prayer.zone").equals("Europe/London")
                            && !a.phoneUi.settings.locationReady,
                    "Advanced Apply did not save coordinates and timezone together");
            check(a.phoneUi.save(original, false), "Could not restore location draft fixture");
        });
    }

    private static void openAdvancedLocation(Instrumentation test, MainActivity a) throws Exception {
        on(test, () -> {
            View open = a.body.findViewWithTag("phone.location.advanced");
            check(open != null && open.isEnabled() && open.performClick(), "Advanced location did not open");
        });
        LiveUiCheck.untilUi(test, () -> {
            var dialog = a.phoneUi.locationUi.locationDialog;
            if (dialog == null) return false;
            View window = dialog.getWindow().getDecorView();
            return window.isAttachedToWindow() && window.isShown();
        });
    }

    private static void openTimeZone(View window) {
        View zone = window.findViewWithTag("phone.location.zone");
        check(PhoneUiCoverage.matchesEditor(zone, Widget.LIST, true) && zone.performClick(),
                "Advanced location must open the enabled time-zone editor");
    }

    private static void cityMethod(Instrumentation test, MainActivity a) throws Exception {
        PhoneStore original = PhoneStore.read(a);
        PhoneUi ui = a.phoneUi;
        String savedCountry = ui.locationUi.selectedCountry;
        long instant = java.time.Instant.parse("2026-11-12T12:00:00Z").toEpochMilli();
        try {
            on(test, () -> {
                ui.open("calculation");
                a.body.findViewWithTag("phone.prayer.method.edit").performClick();
                String label = chooseOption(a, "city-default");
                check(label.equals(a.ar ? "حسب المدينة" : "City default"), "Localized method choice");
                a.body.findViewWithTag("phone.country").performClick();
                chooseOption(a, "Saudi Arabia");
                chooseOption(a, "makkah");
            });
            PhoneStore selected = PhoneStore.read(a);
            check(selected.value("prayer.method").equals("city-default") && selected.effectiveMethod == PrayerMethod.UMM_AL_QURA,
                    "Changing city keeps City default and resolves Makkah's method");
            double[] automatic = selected.day(instant, 0).times;
            check(automatic != null && Arrays.equals(automatic, selected.changed(
                    Collections.singletonMap("prayer.method", "UMM_AL_QURA")).day(instant, 0).times),
                    "The timetable must use the city's concrete calculation method");
            on(test, () -> {
                ui.locationUi.advanced();
                android.app.AlertDialog dialog = ui.locationUi.locationDialog;
                View window = dialog.getWindow().getDecorView();
                ((EditText) window.findViewWithTag("phone_latitude")).setText("51.5");
                ((EditText) window.findViewWithTag("phone_longitude")).setText("-0.12");
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            });
            PhoneStore custom = PhoneStore.read(a);
            check(custom.value("prayer.location").equals("custom") && custom.latitude == 51.5
                    && custom.effectiveMethod == PrayerMethod.UMM_AL_QURA, "Custom coordinates retain the associated city after reload");
            PhoneStore detected = custom.changed(Collections.singletonMap("prayer.location", "detected:london"));
            check(detected.effectiveMethod == PrayerMethod.MUSLIM_WORLD_LEAGUE, "A new detected city updates City default");
            JSONObject legacy = new JSONObject(PhoneStore.preferences(a).getString("settings", ""));
            legacy.remove("methodCity");
            check(PhoneStore.preferences(a).edit().putString("settings", legacy.toString()).commit(), "Could not create legacy fixture");
            check(PhoneStore.read(a).effectiveMethod == PrayerMethod.EGYPTIAN, "An unassociated custom record uses the default city");
            on(test, () -> {
                a.body.findViewWithTag("phone.prayer.method.edit").performClick();
                chooseOption(a, "KARACHI");
                a.body.findViewWithTag("phone.prayer.method.edit").performClick();
                ui.choiceDialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick();
            });
            check(PhoneStore.read(a).effectiveMethod == PrayerMethod.KARACHI, "Explicit choice survives cancel and reload");
            on(test, () -> {
                a.body.findViewWithTag("phone.country").performClick();
                chooseOption(a, "Egypt");
                chooseOption(a, "cairo");
            });
            check(PhoneStore.read(a).value("prayer.method").equals("EGYPTIAN"), "Catalog selection still applies concrete city defaults");
        } finally {
            original.save(a);
            on(test, () -> {
                ui.locationUi.selectedCountry = savedCountry;
                a.tab("prayers");
            });
        }
    }

    private static String chooseOption(MainActivity a, String value) {
        ListView choices = a.phoneUi.choiceDialog.getWindow().getDecorView()
                .findViewWithTag("phone.choice.list");
        for(int i=0;i<choices.getAdapter().getCount();i++) {
            Choices.Option option = (Choices.Option) choices.getAdapter().getItem(i);
            if(option.value.equals(value)) { choices.performItemClick(null,i,i); return option.label; }
        }
        throw new AssertionError("Picker choice missing: " + value);
    }
    private static void onlineComparison(Instrumentation test, MainActivity a) throws Exception {
        PhoneStore original = PhoneStore.read(a);
        AtomicInteger attempts = new AtomicInteger();
        CountDownLatch cancelled = new CountDownLatch(1);
        try {
            on(test, () -> {
                check(a.phoneUi.save(Map.of("prayer.location", "cairo", "prayer.latitude", "30.0444",
                        "prayer.longitude", "31.2357", "prayer.method", "city-default",
                        "prayer.asr", "shafi", "prayer.high-latitude", "seventh", "prayer.location-ready", "true"), false),
                        "Could not prepare the fixed comparison location");
                a.phoneUi.onlinePrayer.requestFactory = snapshot -> {
                    android.net.Uri url = android.net.Uri.parse(snapshot.getUrl());
                    check("5".equals(url.getQueryParameter("method")),
                            "City default must request Cairo's Egyptian method from AlAdhan");
                    check("2".equals(url.getQueryParameter("latitudeAdjustmentMethod")),
                            "Comparison must request the selected one-seventh latitude adjustment");
                    int attempt = attempts.incrementAndGet();
                    return new PhoneReferenceRequest(snapshot) {
                        @Override PhonePrayerReport load() throws IOException, org.json.JSONException {
                            if (attempt == 1) throw new IOException("Fixture unavailable");
                            if (attempt == 3) {
                                try {
                                    if (!cancelled.await(5, TimeUnit.SECONDS)) throw new IOException("Fixture was not cancelled");
                                } catch (InterruptedException interrupted) {
                                    Thread.currentThread().interrupt();
                                    throw new IOException("Fixture interrupted", interrupted);
                                }
                            }
                            return parse(referenceFixture(snapshot));
                        }

                        @Override void cancel() { cancelled.countDown(); }
                    };
                };
                a.phoneUi.open("calculation");
                View compare = a.body.findViewWithTag("phone.prayer.online");
                check(compare != null && "prayer.online".equals(compare.getTag(R.id.companion_action))
                        && compare.performClick(), "Location settings open the bound online comparison");
                check(attempts.get() == 0, "Opening the comparison must not request data");
                a.body.findViewWithTag("phone.online.compare").performClick();
            });
            PhoneStore fixture = PhoneStore.read(a);
            LiveUiCheck.untilUi(test, () -> {
                TextView status = a.body.findViewWithTag("phone.online.status");
                return status != null && a.t("onlineUnavailable").contentEquals(status.getText());
            });
            on(test, () -> a.body.findViewWithTag("phone.online.compare").performClick());
            LiveUiCheck.untilUi(test, () -> a.body.findViewWithTag("phone.online.prayer.5") != null);
            on(test, () -> {
                for (int index = 0; index < 6; index++) {
                    TextView row = a.body.findViewWithTag("phone.online.prayer." + index);
                    check(row != null && row.getText().toString().contains("AlAdhan"), "Missing reference prayer row " + index);
                }
                a.body.findViewWithTag("phone.online.compare").performClick();
                check(a.phoneUi.back() && a.section.equals("calculation"), "Back returns to location settings");
            });
            check(attempts.get() == 3 && cancelled.getCount() == 0, "Back must cancel the outstanding request");
            check(PhoneStore.read(a).values.equals(fixture.values), "Comparison must preserve preferences");
        } finally {
            on(test, () -> {
                a.phoneUi.onlinePrayer.clear();
                a.phoneUi.onlinePrayer.requestFactory = PhoneReferenceRequest::new;
            });
            original.save(a);
            PhoneAlarms.rebuild(a);
            on(test, a::render);
        }
    }

    private static String referenceFixture(PhonePrayerReference snapshot) throws org.json.JSONException {
        String day = snapshot.getCivilDay();
        String date = day.substring(8) + "-" + day.substring(5, 7) + "-" + day.substring(0, 4);
        JSONObject times = new JSONObject();
        String[] prayers = {"Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha"};
        String[] hours = {"05", "06", "12", "15", "18", "19"};
        for (int index = 0; index < prayers.length; index++) times.put(prayers[index], day + "T" + hours[index] + ":00:00+02:00");
        return new JSONObject().put("code", 200).put("data", new JSONObject()
                .put("date", new JSONObject().put("gregorian", new JSONObject().put("date", date)))
                .put("meta", new JSONObject().put("latitude", 30.0444).put("longitude", 31.2357)
                        .put("method", new JSONObject().put("id", 5)).put("school", "STANDARD")
                        .put("latitudeAdjustmentMethod", "ONE_SEVENTH").put("timezone", "Africa/Cairo"))
                .put("timings", times)).toString();
    }

    private static void filteredHome(MainActivity a) {
        PhoneStore saved = a.phoneUi.settings;
        try {
            check(a.phoneUi.save(Map.of("appearance.countdown", "hidden", "appearance.prayers", "next",
                    "prayer.location", "custom", "prayer.latitude", "81", "prayer.longitude", "0", "prayer.zone", "UTC",
                    "prayer.method", "EGYPTIAN", "prayer.high-latitude", "middle"), false), "Configure polar Home");
            a.tab("prayers");
            long winter = java.time.Instant.parse("2026-01-15T12:00:00Z").toEpochMilli();
            renderHomeAt(a, winter);
            TextView unavailable = a.body.findViewWithTag("phone.prayers.unavailable");
            check(unavailable != null && a.t("phone_unavailable").contentEquals(unavailable.getText())
                    && a.body.findViewWithTag("phone.home.countdown") == null,
                    "Next only reports unavailable prayer times with the countdown hidden");
            long beforeFajr = java.time.Instant.parse("2026-02-23T12:00:00Z").toEpochMilli();
            check(a.phoneUi.settings.day(beforeFajr, 0).times == null, "Today's polar timetable must be unavailable");
            renderHomeAt(a, beforeFajr);
            View fajr = a.body.findViewWithTag("phone.prayer.fajr");
            TextView fajrTime = a.body.findViewWithTag("phone.prayer.fajr.time");
            check(fajr != null && fajr.isSelected() && fajrTime != null
                    && a.phoneUi.time(a.phoneUi.settings.day(beforeFajr, 1).times[0]).contentEquals(fajrTime.getText())
                    && a.body.findViewWithTag("phone.prayers.unavailable") == null,
                    "Next only shows tomorrow's known Fajr and its time");
            check(a.phoneUi.save(Map.of("appearance.prayers", "both"), false), "Show current and next prayers");
            long afterIsha = java.time.Instant.parse("2026-10-17T23:00:00Z").toEpochMilli();
            check(a.phoneUi.settings.day(afterIsha, 1).times == null, "Tomorrow's polar timetable must be unavailable");
            renderHomeAt(a, afterIsha);
            View isha = a.body.findViewWithTag("phone.prayer.isha");
            TextView ishaTime = a.body.findViewWithTag("phone.prayer.isha.time");
            check(isha != null && !isha.isSelected() && ishaTime != null
                    && a.phoneUi.time(a.phoneUi.settings.day(afterIsha, 0).times[5]).contentEquals(ishaTime.getText())
                    && a.body.findViewWithTag("phone.prayer.fajr") == null,
                    "Current and next keeps today's Isha when tomorrow's Fajr is unavailable");
            check(a.phoneUi.save(Map.of("appearance.prayers", "none"), false), "Hide the prayer list");
            renderHomeAt(a, winter);
            check(a.body.findViewWithTag("phone.prayers.unavailable") == null && a.body.findViewWithTag("phone.prayers") == null,
                    "Hidden prayer list omits the unavailable status");

            check(a.phoneUi.save(Map.of("prayer.location", "cairo", "prayer.latitude", "30.0444",
                    "prayer.longitude", "31.2357", "prayer.zone", "Africa/Cairo", "prayer.asr", "shafi",
                    "appearance.prayers", "both"), false), "Configure Cairo for the Sunrise transition");
            long cairoNoon = java.time.Instant.parse("2026-10-17T09:00:00Z").toEpochMilli();
            long sunrise = (long) Math.ceil(a.phoneUi.settings.day(cairoNoon, 0).times[1]);
            renderHomeAt(a, sunrise - 1);
            check(a.body.findViewWithTag("phone.prayer.fajr") != null, "Fajr must be current just before Sunrise");
            check(!a.phoneUi.home.prayerTransitionDue(sunrise - 1), "The foreground refresh fired before Sunrise");
            check(a.phoneUi.home.prayerTransitionDue(sunrise), "The foreground refresh must be due at Sunrise");
            renderHomeAt(a, sunrise);
            check(a.body.findViewWithTag("phone.prayer.fajr") == null, "Sunrise must clear the current Fajr row");
            check(a.body.findViewWithTag("phone.prayer.dhuhr") != null, "Sunrise must keep the next Dhuhr row");
            check(!a.phoneUi.home.prayerTransitionDue(sunrise), "Rendering at Sunrise must consume the refresh");
        } catch (Exception invalid) {
            throw new AssertionError("Could not render filtered Home", invalid);
        } finally {
            check(a.phoneUi.save(saved.values, false), "Restore settings after the filtered Home check");
            a.phoneUi.open("appearance");
        }
    }

    private static void renderHomeAt(MainActivity a, long now) throws Exception {
        a.body.removeAllViews();
        a.phoneUi.home.render(now);
    }

    private static void reducedMotion(Instrumentation test, MainActivity a) throws Exception {
        String key = "display.reduce-motion";
        String tag = "phone." + key + ".edit";
        PhoneStore saved = PhoneStore.read(a);
        try {
            saved.changed(Collections.singletonMap(key, "true")).save(a);
            on(test, () -> {
                a.phoneUi.open("appearance");
                Switch motion = a.body.findViewWithTag(tag);
                check(motion != null && motion.isChecked() && !a.views.motionEnabled(),
                        "Appearance must honor the existing saved motion preference");
                motion.performClick();
            });
            check(PhoneStore.read(a).value(key).equals("false"), "Turning Reduce motion off must save immediately");
            on(test, () -> {
                a.back();
                a.phoneUi.open("appearance");
                Switch motion = a.body.findViewWithTag(tag);
                check(!motion.isChecked() && a.views.motionEnabled() == android.animation.ValueAnimator.areAnimatorsEnabled(),
                        "Turning Reduce motion off must follow Android's animation setting");
                motion.performClick();
                check(!a.views.motionEnabled(), "Turning Reduce motion on must stop app motion");
            });
            check(PhoneStore.read(a).value(key).equals("true"), "Turning Reduce motion on must save immediately");
        } finally {
            saved.save(a);
            on(test, () -> a.tab("phone-settings"));
        }
    }

    private static void calculationControls(Instrumentation test, MainActivity a, PhoneUiCoverage coverage) throws Exception {
        on(test, () -> {
            a.phoneUi.open("calculation");
            for(String tag:new String[]{"phone.country","phone.city","phone.location.detect","phone.location.advanced"})
                check(a.getWindow().getDecorView().findViewWithTag(tag)!=null,"Missing labeled location control "+tag);
            for(JSONObject control:a.phoneUi.data.controls.values())
                if(control.optString("section").equals("calculation")
                        && !control.optString("id").equals("prayer.zone")
                        && !control.optString("id").equals("prayer.travel-refresh"))
                    check(a.body.findViewWithTag("phone."+control.optString("id"))!=null,"Missing calculation control "+control.optString("id"));
            coverage.collect(a);
            View toolbarBack = a.findViewById(android.R.id.content).findViewWithTag("navigation.back");
            check(toolbarBack != null && toolbarBack.isShown(), "Calculation toolbar is unavailable");
            PhoneUiCoverage.checkRejectedBinding((ViewGroup) toolbarBack.getParent(), "phone.city", null,
                    () -> coverage.collect(a), "Unknown native phone binding city");
            PhoneUiCoverage.checkRejectedBinding((ViewGroup) toolbarBack.getParent(), "phone.section.about", null,
                    () -> coverage.collect(a), "Native phone control device.about is misplaced on calculation");
            View asr = a.body.findViewWithTag("phone.prayer.asr");
            RadioGroup choices = asr.findViewWithTag("phone.prayer.asr.choices");
            check(choices != null && choices.getChildCount() > 0, "Asr has no native segmented editor");
            RadioGroup misplaced = new RadioGroup(a);
            misplaced.setTag(choices.getTag());
            RadioButton option = new RadioButton(a);
            option.setTag(choices.getChildAt(0).getTag());
            option.setClickable(true);
            misplaced.addView(option);
            PhoneUiCoverage.checkRejectedChild((ViewGroup) asr.getParent(), misplaced,
                    () -> coverage.collect(a), "Unknown native phone binding prayer.asr.choices");
            rejectChangedChoices(a, coverage, choices.getChildAt(choices.getChildCount() - 1),
                    choices.getTag() + ".unexpected", "prayer.asr");
        });
        selectHanafi(test, a);
        openAdvancedLocation(test, a);
        on(test, () -> {
            View dialog = a.phoneUi.locationUi.locationDialog.getWindow().getDecorView();
            View zone = dialog.findViewWithTag("phone.location.zone");
            check(zone != null && zone.isEnabled(), "Advanced location must expose an enabled time-zone editor");
            try {
                zone.setEnabled(false);
                check(!coverage.collect(dialog, "advanced-location").contains("prayer.zone"),
                        "Disabled time-zone editor received coverage");
            } finally {
                zone.setEnabled(true);
            }
            check(coverage.collect(dialog, "advanced-location").contains("prayer.zone"),
                    "Restored time-zone editor did not receive coverage");
            a.phoneUi.locationUi.locationDialog.getButton(-2).performClick();
        });
    }

    private static void selectHanafi(Instrumentation test, MainActivity a) throws Exception {
        String id = "prayer.asr";
        String groupTag = "phone.prayer.asr.choices";
        String original = PhoneStore.read(a).value(id);
        String label = a.catalog.value("android", id, "hanafi", a.ar);
        try {
            on(test, () -> {
                if (!original.equals("shafi"))
                    check(a.phoneUi.save(Map.of(id, "shafi"), false), "Could not prepare the Shafi selection");
                RadioGroup group = a.body.findViewWithTag(groupTag);
                RadioButton hanafi = group.findViewWithTag(groupTag + ".hanafi");
                check(hanafi != null && hanafi.getParent() == group && hanafi.isAttachedToWindow() && hanafi.isShown()
                                && hanafi.isEnabled() && !hanafi.isChecked() && label.contentEquals(hanafi.getText())
                                && hanafi.performClick(), "Could not select the localized Hanafi option");
            });
            check("hanafi".equals(PhoneStore.read(a).value(id)), "Selecting Hanafi did not save the Hanafi Asr school");
            on(test, () -> {
                a.tab("phone-settings");
                check(a.body.findViewWithTag("phone.section.calculation").performClick(), "Could not reopen Calculation");
                RadioGroup group = a.body.findViewWithTag(groupTag);
                RadioButton hanafi = group.findViewWithTag(groupTag + ".hanafi");
                RadioButton shafi = group.findViewWithTag(groupTag + ".shafi");
                check(hanafi != null && hanafi.isShown() && hanafi.isChecked() && hanafi.isSelected()
                                && group.getCheckedRadioButtonId() == hanafi.getId() && shafi != null
                                && !shafi.isChecked() && !shafi.isSelected(), "Calculation did not reopen with Hanafi selected");
            });
        } finally {
            on(test, () -> check(a.phoneUi.save(Map.of(id, original), false), "Could not restore the original Asr school"));
        }
    }

    private static void rejectChangedChoices(MainActivity a, PhoneUiCoverage coverage, View choice, String wrongTag, String id) {
        check(choice != null, "Missing native phone choice fixture for " + id);
        ViewGroup options = (ViewGroup) choice.getParent();
        int position = options.indexOfChild(choice);
        ViewGroup.LayoutParams layout = choice.getLayoutParams();
        String failure = "Native phone choice IDs differ for " + id;
        options.removeViewAt(position);
        try {
            PhoneUiCoverage.checkRejected(() -> coverage.collect(a), failure);
        } finally {
            options.addView(choice, position, layout);
        }
        Object previousTag = choice.getTag();
        choice.setTag(wrongTag);
        try {
            PhoneUiCoverage.checkRejected(() -> coverage.collect(a), failure);
        } finally {
            choice.setTag(previousTag);
        }
    }

    private static void checkFajrStepperTrack(Instrumentation test, MainActivity a, PhoneUiCoverage coverage)
            throws Exception {
        String id = "call.fajr.offset";
        String original = PhoneStore.read(a).value(id);
        try {
            on(test, () -> {
                a.phoneUi.open("fajr");
                check(a.phoneUi.save(Map.of(id, "0"), false), "Could not prepare the Fajr offset");
                check(coverage.collect(a).contains("offsets.fajr"), "Fajr offset stepper is unavailable");
            });
            tapFajrOffsetEditor(test, a, "fajr");
            check(PhoneStore.read(a).value(id).equals("0"), "Opening the Fajr offset editor changed the saved offset");
            on(test, () -> {
                check(a.phoneUi.save(Map.of(id, "0"), false), "Could not reset the Fajr offset editor");
                View track = a.body.findViewWithTag("phone." + id + ".edit");
                Button plus = a.body.findViewWithTag("phone." + id + ".plus");
                check(track != null && plus != null && plus.isEnabled(), "Fajr offset action fixture is unavailable");
                track.setOnClickListener(ignored -> {
                    check(plus.performClick(), "Could not activate the real Fajr offset Plus");
                    View rebuilt = a.body.findViewWithTag("phone." + id + ".edit");
                    check(rebuilt != null && rebuilt != track && rebuilt.performClick(),
                            "Could not open the Fajr offset editor after the test Plus action");
                });
                PhoneUiCoverage.checkRejected(() -> openFajrOffsetEditor(a, id),
                        "Fajr offset track must only open its numeric editor");
            });
            check(PhoneStore.read(a).value(id).equals("1"), "Test Plus action did not change the saved Fajr offset");
        } finally {
            on(test, () -> check(a.phoneUi.save(Map.of(id, original), false), "Could not restore the original Fajr offset"));
        }
    }

    static void tapFajrOffsetEditor(Instrumentation test, MainActivity a, String section) throws Exception {
        String id = "call.fajr.offset";
        String tag = "phone." + id;
        String saved = PhoneStore.read(a).value(id);
        Rect visible = new Rect();
        LiveUiCheck.untilUi(test, () -> {
            View track = a.body.findViewWithTag(tag + ".edit");
            EditText input = a.body.findViewWithTag(tag + ".input");
            if (!section.equals(a.section) || track == null || input == null || input.getParent() != track
                    || !input.isShown() || !input.isEnabled() || input.isFocusable() || !input.isLaidOut()) return false;
            input.requestRectangleOnScreen(new Rect(0, 0, input.getWidth(), input.getHeight()), true);
            if (!input.getGlobalVisibleRect(visible)) return false;
            int[] location = new int[2];
            input.getRootView().getLocationOnScreen(location);
            visible.offset(location[0], location[1]);
            Rect window = new Rect();
            input.getWindowVisibleDisplayFrame(window);
            check(window.contains(visible.centerX(), visible.centerY()),
                    "Fajr offset tap " + visible + " is outside the window " + window);
            return true;
        });
        PhoneRuntimeCheck.shell(test, "input tap " + visible.centerX() + " " + visible.centerY());
        LiveUiCheck.untilUi(test, () -> {
            EditText editor = a.body.findViewWithTag(tag + ".input");
            return section.equals(a.section) && editor != null && editor.isShown()
                    && editor.isEnabled() && editor.isFocused() && a.getCurrentFocus() == editor;
        });
        check(saved.equals(PhoneStore.read(a).value(id)), "Touching the Fajr offset editor changed its saved value");
        on(test, () -> {
            EditText editor = a.body.findViewWithTag(tag + ".input");
            editor.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
            openFajrOffsetEditor(a, id);
        });
    }

    private static void openFajrOffsetEditor(MainActivity a, String id) {
        String section = a.section;
        String tag = "phone." + id;
        View track = a.body.findViewWithTag(tag + ".edit");
        EditText input = a.body.findViewWithTag(tag + ".input");
        String offset = a.phoneUi.settings.value(id);
        check(input != null && !input.isFocusable() && track != null && track.isAttachedToWindow()
                        && track.isShown() && track.isEnabled() && track.performClick(),
                "Could not tap the Fajr offset track");
        EditText editor = a.body.findViewWithTag(tag + ".input");
        check(section.equals(a.section) && editor != null && editor.isAttachedToWindow() && editor.isShown()
                        && editor.isEnabled() && editor.isFocusableInTouchMode() && editor.isFocusable()
                        && offset.equals(a.phoneUi.settings.value(id)),
                "Fajr offset track must only open its numeric editor");
    }

    private static void boundControls(MainActivity a, PhoneUiCoverage coverage, List<String> backgrounds) {
        a.phoneUi.open("audio");
        check(a.phoneUi.settings.number("reminders.close") == 0, "Older phone settings use After adhan");
        a.body.findViewWithTag("phone.reminders.close.choices.5").performClick();
        check(a.phoneUi.settings.number("reminders.close") == 5, "Call screen timer saves from the real row");
        a.phoneUi.open("calculation");
        a.phoneUi.open("audio");
        check(a.body.findViewWithTag("phone.reminders.close.choices.5").isSelected(), "Call screen timer persists across navigation");
        a.body.findViewWithTag("phone.reminders.close.choices.0").performClick();
        for(String prayer:new String[]{"fajr","dhuhr","asr","maghrib","isha"})
            check(a.body.findViewWithTag("phone.prayer-settings."+prayer)!=null,"Missing prayer settings entry "+prayer);
        for(String id:new String[]{"reminders.full-screen","reminders.volume-keys"})
            check(a.body.findViewWithTag("phone."+id+".edit")!=null,"Missing optional presentation switch "+id);
        check(a.body.findViewWithTag("phone.reminders.duration")==null,"Retired seconds editor must not duplicate relative length");
        a.phoneUi.open("default-audio");
        android.os.Bundle progress=new android.os.Bundle();
        progress.putFloat(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,75f);
        a.body.findViewWithTag("phone.reminders.length-percent.edit").performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(),progress);
        check(a.phoneUi.settings.number("reminders.length-percent")==75 && a.phoneUi.settings.duration==0,"Accessible length edit did not save relative cutoff");

        a.phoneUi.open("default-audio");
        for(String id:new String[]{"reminders.voice","reminders.volume","reminders.length-percent"})
            check(a.body.findViewWithTag("phone."+id)!=null,"Missing default audio control "+id);
        coverage.collect(a);
        a.phoneUi.open("appearance");
        a.body.findViewWithTag("phone.appearance.advanced").performClick();
        for(JSONObject control:a.phoneUi.data.controls.values()) if(control.optString("section").equals("appearance")) {
            String id=control.optString("id");
            check(a.body.findViewWithTag("phone."+id)!=null,"Missing appearance control "+id);
        }
        coverage.collect(a);
        View forest = a.body.findViewWithTag("phone.appearance.theme.option.forest");
        rejectChangedChoices(a, coverage, forest,
                "phone.appearance.theme.option.unexpected", "appearance.theme");
        LinearLayout duplicate = new LinearLayout(a);
        duplicate.setContentDescription(forest.getContentDescription());
        duplicate.setOnClickListener(ignored -> forest.performClick());
        PhoneUiCoverage.checkRejectedChild((ViewGroup) forest.getParent(), duplicate,
                () -> coverage.collect(a), "Native phone choice IDs differ for appearance.theme");
        String nested = "Nested native phone carousel action for appearance.theme";
        PhoneUiCoverage.checkRejectedChild((ViewGroup) forest, duplicate, () -> coverage.collect(a), nested);
        duplicate.setTag(forest.getTag());
        PhoneUiCoverage.checkRejectedChild((ViewGroup) forest, duplicate, () -> coverage.collect(a), nested);
        backgroundChoices(a, backgrounds);
        a.body.findViewWithTag("phone.appearance.countdown.choices.hidden").performClick();
        a.body.findViewWithTag("phone.appearance.prayers.choices.none").performClick();
        a.tab("prayers");
        check(a.body.findViewWithTag("phone.home.countdown")==null && a.body.findViewWithTag("phone.prayers")==null,
                "Hidden countdown and prayer rows are absent from Phone Home");
        a.phoneUi.open("appearance");
        a.body.findViewWithTag("phone.appearance.countdown.choices.compact").performClick();
        a.body.findViewWithTag("phone.appearance.position.choices.bottom").performClick();
        a.body.findViewWithTag("phone.appearance.prayers.choices.all").performClick();
        a.tab("prayers");
        check(a.body.indexOfChild(a.body.findViewWithTag("phone.home.countdown"))
                        > a.body.indexOfChild(a.body.findViewWithTag("phone.prayers")),
                "Compact countdown goes below the prayer rows");
        a.phoneUi.open("appearance");
        a.body.findViewWithTag("phone.appearance.mihrab-opacity.plus").performClick();
        check(a.phoneUi.settings.number("appearance.mihrab-opacity") == 90, "Mihrab opacity follows the shared step");
        a.body.findViewWithTag("phone.appearance.reset").performClick();
        check(a.phoneUi.settings.value("appearance.countdown").equals("mihrab")
                        && a.phoneUi.settings.value("appearance.position").equals("auto")
                        && a.phoneUi.settings.number("appearance.mihrab-opacity") == 85,
                "Layout reset restores the phone defaults");
        filteredHome(a);
        a.body.findViewWithTag("phone.appearance.lighting.plus").performClick();
        check(a.phoneUi.settings.number("appearance.lighting") == 36, "Ambient light saves from its stepper");
        a.body.findViewWithTag("phone.appearance.cycle.choices.15").performClick();
        check(a.phoneUi.settings.number("appearance.cycle") == 15, "Appearance interval saves from the real row");
        try {
            long now = System.currentTimeMillis();
            PhoneStore saved = a.phoneUi.settings;
            PhoneStore start = a.phoneUi.home.displayedAppearance(saved, now);
            check(start.value("appearance.theme").equals(saved.value("appearance.theme")), "Rotation begins with the saved theme");
            PhoneStore rotated = a.phoneUi.home.displayedAppearance(saved, now + 15 * 60_000L);
            check(!rotated.value("appearance.theme").equals(saved.value("appearance.theme"))
                            && !rotated.value("appearance.background").equals(saved.value("appearance.background"))
                            && PhoneStore.read(a).values.equals(saved.values), "Rotation changes the Home preview alone");
        } catch (Exception invalid) {
            throw new AssertionError("Appearance rotation fixture failed", invalid);
        }
        a.body.findViewWithTag("phone.appearance.cycle.choices.0").performClick();
        a.body.findViewWithTag("phone.appearance.lighting.minus").performClick();
        clockScreen(a);
        String savedPreset = a.phoneUi.settings.value("appearance.preset");
        String draftPreset = savedPreset.equals("aurora") ? "mihrab" : "aurora";
        a.body.findViewWithTag("phone.appearance.preset.option."+draftPreset).performClick();
        check(a.body.findViewWithTag("phone.appearance.apply").isEnabled(), "Fixture has an unsaved Appearance draft");
        coverage.collect(a);
        android.widget.Button home = a.body.findViewWithTag("phone.appearance.home");
        check(home != null && a.t("home").contentEquals(home.getText()), "Localized Appearance Home action");
        home.performClick();
        check(a.page.equals("prayers") && a.section.isEmpty(), "Appearance Home opens the phone Prayer tab");
        check(savedPreset.equals(a.phoneUi.settings.value("appearance.preset")), "Home did not save the draft");
        a.phoneUi.open("appearance");
        check(!a.body.findViewWithTag("phone.appearance.apply").isEnabled(), "Returning to Appearance discards the draft");
        for(String prayer:new String[]{"fajr","dhuhr","asr","maghrib","isha"}) {
            a.phoneUi.open(prayer);String prefix="phone.call."+prayer+".";
            check(a.body.findViewWithTag(prefix+"enabled.edit") instanceof Switch,"Missing prayer enable switch "+prayer);
            for(String suffix:new String[]{"vibrate.edit","weekdays","offset.input","before.input","after.input","voice.edit","default-audio.edit","volume.input","length-percent.edit"})
                check(a.body.findViewWithTag(prefix+suffix)!=null,"Missing prayer control "+prefix+suffix);
            for(String mode:new String[]{"adhan","notification","silent"})
                check(a.body.findViewWithTag(prefix+"mode.choices."+mode)!=null,"Missing sound choice "+mode);
            check(a.body.findViewWithTag(prefix+"mode.choices.off")==null
                    && a.body.findViewWithTag(prefix+"mode.choices.vibration")==null,"Retired modes leaked into sound choices");
            a.body.findViewWithTag(prefix+"enabled.edit").performClick();
            check(!a.phoneUi.settings.prayerEnabled(Arrays.asList(PhoneStore.PRAYERS).indexOf(prayer))
                    && !a.body.findViewWithTag(prefix+"mode.choices.adhan").isEnabled()
                    && !a.body.findViewWithTag(prefix+"weekdays.0").isEnabled()
                    && !a.body.findViewWithTag(prefix+"offset.plus").isEnabled(),"Disabled prayer left configuration active");
            a.body.findViewWithTag(prefix+"enabled.edit").performClick();
        }
        a.phoneUi.open("permissions");
        Switch alerts = a.body.findViewWithTag("phone.reminders.enabled.edit");
        check(a.page.equals("phone-settings") && a.section.equals("permissions") && alerts != null
                        && alerts.isEnabled() && coverage.collect(a).contains("reminders.enabled"),
                "Permissions is missing its enabled Prayer alerts switch");
    }

    private static void clockScreen(MainActivity a) {
        String theme = a.phoneUi.settings.value("appearance.theme");
        String draft = theme.equals("aurora") ? "ember" : "aurora";
        a.body.findViewWithTag("phone.appearance.advanced").performClick();
        a.body.findViewWithTag("phone.appearance.theme.option." + draft).performClick();
        a.body.findViewWithTag("phone.display.open-clock").performClick();
        TextView clockTime = a.body.findViewWithTag("phone.clock.time");
        TextView hijri = a.body.findViewWithTag("phone.clock.hijri");
        TextView next = a.body.findViewWithTag("phone.next.name");
        check(a.section.equals("clock") && a.phoneUi.sectionTitle().equals(a.t("clockScreen"))
                        && clockTime != null && clockTime.getText().toString().contains(":")
                        && hijri != null && hijri.length() > 0
                        && next != null && next.length() > 0 && !a.t("phone_unavailable").contentEquals(next.getText()),
                "Clock shows the local time, Hijri date and next prayer in the current language");
        a.getWindow().getDecorView().findViewWithTag("navigation.back").performClick();
        check(a.section.equals("appearance") && a.body.findViewWithTag("phone.appearance.apply").isEnabled()
                        && a.body.findViewWithTag("phone.appearance.theme.option." + draft).isSelected()
                        && a.phoneUi.settings.value("appearance.theme").equals(theme),
                "Clock Back restores Customize and its unapplied theme");
    }

    private static void clockWithExpiredHomeRotation(Instrumentation test, MainActivity a) throws Exception {
        PhoneStore original = PhoneStore.read(a);
        TextView[] clockTime = {null};
        try {
            on(test, () -> {
                a.phoneUi.open("appearance");
                check(a.phoneUi.save(Map.of("prayer.location", "custom", "prayer.latitude", "90",
                        "prayer.longitude", "0", "appearance.cycle", "15"), false),
                        "Configure a polar location and Home rotation for Clock");
                PhoneStore saved = a.phoneUi.settings;
                long now = System.currentTimeMillis();
                try {
                    a.phoneUi.home.displayedAppearance(saved.changed(Map.of("appearance.cycle", "0")), now);
                    a.phoneUi.home.displayedAppearance(saved, now - 16 * 60_000L);
                } catch (Exception invalid) {
                    throw new AssertionError("Could not seed an expired Home rotation", invalid);
                }
            });
            test.runOnMainSync(() -> {
                a.body.findViewWithTag("phone.display.open-clock").performClick();
                clockTime[0] = a.body.findViewWithTag("phone.clock.time");
                if (clockTime[0] != null) clockTime[0].setText(null);
            });
            on(test, () -> {
                try {
                    TextView unavailable = a.body.findViewWithTag("phone.next.name");
                    check(unavailable != null && a.t("phone_unavailable").contentEquals(unavailable.getText()),
                            "Clock explains missing prayer times in the current language");
                    check(clockTime[0] != null && clockTime[0] == a.body.findViewWithTag("phone.clock.time")
                                    && clockTime[0].isAttachedToWindow() && clockTime[0].length() > 0,
                            "The Clock tick updates the same attached view when Home rotation is due");
                } finally {
                    check(a.phoneUi.back() && a.section.equals("appearance"), "Clock returns to Appearance");
                }
            });
        } finally {
            on(test, () -> {
                a.tab("phone-settings");
                check(a.phoneUi.save(original.values, false), "Restore settings after checking Clock");
            });
        }
    }

    private static void customTheme(Instrumentation test, MainActivity a, boolean capture) throws Exception {
        PhoneStore saved = a.phoneUi.settings;
        try {
            on(test, () -> openCustomPalette(a));
            LiveUiCheck.untilUi(test, () -> paletteAccent(a).isLaidOut());
            capture(test, a, (a.ar ? "ar" : "en") + "-phone-emulator-custom-palette", capture);
            on(test, () -> checkCustomPalette(a));
            checkCustomInstallerContrast(test);
        } finally {
            on(test, () -> restoreCustomPalette(a, saved));
        }
    }

    private static EditText paletteAccent(MainActivity a) {
        return a.phoneUi.choiceDialog.getWindow().getDecorView().findViewWithTag("theme.colour.gold-400");
    }

    private static void openCustomPalette(MainActivity a) {
        check(a.phoneUi.save(Map.of("display.size", a.ar ? "150" : "80"), false), "Could not set theme editor size fixture");
        a.body.findViewWithTag("phone.appearance.advanced").performClick();
        View custom = a.body.findViewWithTag("phone.appearance.theme.option.custom");
        check(custom.getContentDescription().toString().equals(a.ar ? "مخصصة" : "Custom"), "Custom theme label");
        check(a.body.findViewWithTag("phone.appearance.preset.option.custom") == null, "Custom was offered as a preset");
        custom.performClick();
    }

    private static void checkCustomPalette(MainActivity a) {
        android.app.AlertDialog editor = a.phoneUi.choiceDialog;
        EditText accent = paletteAccent(a);
        check(accent.getTextDirection() == View.TEXT_DIRECTION_LTR
                && accent.getLayoutDirection() == View.LAYOUT_DIRECTION_LTR, "Hex fields remain left to right");
        accent.setText("#111111");
        editor.getButton(-1).performClick();
        check(editor.isShowing(), "Unreadable colours could close the editor");
        accent.setText("#8EDBD2");
        editor.getButton(-1).performClick();
        check(a.body.findViewWithTag("phone.appearance.theme.option.custom").isSelected(), "Custom palette was not staged");
        View preview = a.body.findViewWithTag("phone.appearance.preview");
        TextView previewPrayer = preview.findViewWithTag("phone.next.name");
        check(previewPrayer.getCurrentTextColor() == android.graphics.Color.parseColor("#8EDBD2"),
                "Theme preview did not show the staged accent");
        check(a.phoneUi.settings.value(PhoneTheme.STORAGE).isEmpty(), "Done saved a palette without Apply");
        check(a.phoneUi.back(), "Could not leave the theme editor");
        a.phoneUi.open("appearance");
        check(!a.body.findViewWithTag("phone.appearance.apply").isEnabled(), "Back did not discard the custom draft");
        a.body.findViewWithTag("phone.appearance.advanced").performClick();
        a.body.findViewWithTag("phone.appearance.theme.option.custom").performClick();
        editor = a.phoneUi.choiceDialog;
        EditText restoredAccent = editor.getWindow().getDecorView().findViewWithTag("theme.colour.gold-400");
        check(!restoredAccent.getText().toString().equals("#8EDBD2"), "Cancelled palette was retained");
        restoredAccent.setText("#8EDBD2");
        editor.getButton(-1).performClick();
        a.body.findViewWithTag("phone.appearance.apply").performClick();
        check(a.phoneUi.settings.value("appearance.theme").equals("custom")
                && a.accent == android.graphics.Color.parseColor("#8EDBD2"), "Apply did not set the app palette");
        a.body.findViewWithTag("phone.appearance.preset.option.aurora").performClick();
        a.body.findViewWithTag("phone.appearance.apply").performClick();
        int auroraPattern = backgroundPixels(a.body.findViewWithTag("phone.appearance.background.option.eight_point_stars"));
        a.body.findViewWithTag("phone.appearance.theme.option.custom").performClick();
        check(a.phoneUi.choiceDialog == null || !a.phoneUi.choiceDialog.isShowing(), "Saved palette could not be reselected");
        a.body.findViewWithTag("phone.appearance.apply").performClick();
        check(a.accent == android.graphics.Color.parseColor("#8EDBD2"), "Switching preset lost the Custom palette");
        LinearLayout pattern = a.body.findViewWithTag("phone.appearance.background.option.eight_point_stars");
        check(backgroundPixels(pattern) != auroraPattern, "Pattern still renders the built-in palette after Custom is selected");
        pattern.performClick();
        check(a.phoneUi.settings.value("appearance.background").equals("aurora_sky"), "Pattern draft changed the saved Aurora artwork");
        a.body.findViewWithTag("phone.appearance.apply").performClick();
        check(a.phoneUi.settings.customTheme() && a.phoneUi.settings.value("appearance.preset").equals("aurora")
                && a.phoneUi.settings.value("appearance.background").equals("eight_point_stars"),
                "Applying a pattern lost the Custom palette or its preset");
        checkCustomPrayerContrast(a);
    }

    private static void restoreCustomPalette(MainActivity a, PhoneStore saved) {
        a.phoneUi.open("appearance");
        check(a.phoneUi.save(Map.of("appearance.theme", saved.value("appearance.theme"),
                "appearance.preset", saved.value("appearance.preset"),
                "appearance.background", saved.value("appearance.background"),
                "display.size", saved.value("display.size"),
                "appearance.lighting", saved.value("appearance.lighting"),
                "appearance.cycle", saved.value("appearance.cycle"),
                "appearance.mihrab-opacity", saved.value("appearance.mihrab-opacity"),
                PhoneTheme.STORAGE, saved.value(PhoneTheme.STORAGE)), false), "Could not restore the theme fixture");
        check(a.phoneUi.back(), "Could not close Appearance after restoring its fixture");
    }

    private static void checkCustomInstallerContrast(Instrumentation test) {
        SetupActivity setup = (SetupActivity) test.startActivitySync(new Intent(test.getTargetContext(), SetupActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            on(test, () -> {
                InstallerPalette palette = setup.createPalette();
                check(palette.accentLight == palette.accent
                        && ThemeContrast.INSTANCE.ratio(palette.raised, palette.accentLight) >= 4.5,
                        "TV setup instructions use a readable Custom accent");
            });
        } finally {
            on(test, setup::finish);
            test.waitForIdleSync();
        }
    }

    private static void checkCustomPrayerContrast(MainActivity a) {
        String palette = """
                {"version":1,"surface":"classic","colors":{
                  "lapis-950":"#767676","lapis-900":"%s","lapis-800":"%s","lapis-700":"#767676",
                  "plaster-100":"#FFFFFF","mist-400":"#000000","gold-400":"#FFFFFF","gold-200":"#767676"
                }}
                """;
        check(a.phoneUi.save(Map.of(PhoneTheme.STORAGE, String.format(Locale.ROOT, palette, "#767676", "#767676"), "appearance.background", "golden_coast",
                "appearance.lighting", "100"), false),
                "Could not save the near-threshold Custom palette");
        View preview = a.body.findViewWithTag("phone.appearance.preview");
        GradientDrawable shade = (GradientDrawable) preview.getBackground();
        for (int color : shade.getColors())
            check(color == a.ground, "Near-threshold preview text needs the opaque Custom artwork shade");
        a.onboarding.open();
        LayerDrawable setup = (LayerDrawable) ((View) a.scroll.getParent()).getBackground();
        check(((ColorDrawable) setup.getDrawable(1)).getColor() == a.ground,
                "Set up again needs the same readable Custom artwork shade");
        a.tab("prayers");
        LayerDrawable home = (LayerDrawable) ((View) a.scroll.getParent()).getBackground();
        check(((ColorDrawable) home.getDrawable(1)).getColor() == a.ground,
                "Ambient lighting must preserve the near-threshold Custom background contrast");
        try {
            PhoneSchedule.Day day = a.phoneUi.settings.day(System.currentTimeMillis(), 0);
            a.body.removeAllViews();
            a.phoneUi.home.render((long) day.times[0] - 60000);
        } catch (Exception unavailable) {
            throw new AssertionError("Could not render the selected Fajr row", unavailable);
        }
        View row = a.body.findViewWithTag("phone.prayer.fajr");
        check(row.isSelected(), "Fajr is the next prayer in the contrast fixture");
        GradientDrawable fill = (GradientDrawable) ((RippleDrawable) row.getBackground()).getDrawable(0);
        int background = fill.getColor().getDefaultColor();
        TextView name = row.findViewWithTag("phone.prayer.fajr.name");
        TextView time = row.findViewWithTag("phone.prayer.fajr.time");
        check(Color.alpha(background) == 255
                && ThemeContrast.INSTANCE.ratio(background, name.getCurrentTextColor()) >= 4.5
                && ThemeContrast.INSTANCE.ratio(background, time.getCurrentTextColor()) >= 4.5,
                "The selected prayer name and time need a readable opaque background");
        check(a.phoneUi.save(Map.of(PhoneTheme.STORAGE, String.format(Locale.ROOT, palette, "#EC0000", "#008900"),
                "appearance.mihrab-opacity", "50"), false), "Could not save the two-colour mihrab");
        View content = (View) a.body.findViewWithTag("phone.next.label").getParent();
        check(content.getBackground() instanceof ColorDrawable && ((ColorDrawable) content.getBackground()).getColor() == a.surface
                && ((View) content.getParent()).getBackground().getAlpha() == 127,
                "The translucent mihrab must retain its saved opacity and keep its countdown text readable");
        check(a.phoneUi.save(Map.of("appearance.cycle", "15"), false), "Could not enable rotation from Custom");
        try {
            PhoneStore saved = a.phoneUi.settings;
            PhoneStore rotated = a.phoneUi.home.displayedAppearance(saved, System.currentTimeMillis() + 16 * 60_000L);
            a.render();
            Button homeTab = a.contentRoot.findViewWithTag("nav.prayers");
            GradientDrawable selected = (GradientDrawable) ((RippleDrawable) homeTab.getBackground()).getDrawable(0);
            int raised = Color.parseColor(rotated.colors().getString("lapis-700"));
            int accent = Color.parseColor(rotated.colors().getString("gold-400"));
            check(homeTab.isSelected() && !rotated.customTheme() && raised != Color.parseColor(saved.colors().getString("lapis-700"))
                    && selected.getColor().getDefaultColor() == raised && homeTab.getCurrentTextColor() == accent
                    && ThemeContrast.INSTANCE.ratio(raised, accent) >= 4.5,
                    "Selected Home navigation must use the rotated palette for its fill and text");
        } catch (Exception unavailable) {
            throw new AssertionError("Could not render rotated Home navigation", unavailable);
        }
    }

    private static void retiredPresetBackground(Instrumentation test, MainActivity a) throws Exception {
        int savedVersion = 18;
        int targetVersion = 19;
        String background = "appearance.background";
        String option = "phone.appearance.background.option.";
        PhoneData live = PhoneData.get(a);
        Catalog historical = new Catalog(a);
        historical.data.getJSONObject("themes").getJSONObject("ember").put("background", "dunes");
        Catalog retiredEmber = new Catalog(a);
        retiredEmber.data.getJSONObject("themes").remove("ember");
        String laterSetting = "fixture.later-setting";
        String laterPrayerSuffix = "fixture-later-setting";
        String laterPrayerSetting = "call.fajr." + laterPrayerSuffix;
        JSONObject installedSource = emptyMigrationFixture(live);
        JSONObject installedContract = installedSource.getJSONObject("contract").put("version", Math.max(live.version, targetVersion));
        installedContract.getJSONArray("controls").put(new JSONObject(Map.of("id", laterSetting, "section", "fixture",
                "kind", "toggle", "label", "settings", "default", "false", "since", targetVersion)));
        installedContract.getJSONArray("perPrayer").put(new JSONObject(Map.of("suffix", laterPrayerSuffix,
                "kind", "toggle", "label", "settings", "default", "true", "since", targetVersion)));
        PhoneData installedLater = new PhoneData(retiredEmber, installedSource);
        JSONArray migrations = new JSONArray().put(new JSONObject().put("version", targetVersion)
                .put("id", background).put("from", "dunes").put("to", "plain"));
        JSONArray frames = new JSONArray().put(new JSONObject().put("version", targetVersion)
                .put("recipes", new JSONObject().put("ember", "dunes")));
        JSONArray replacedPreset = new JSONArray(migrations.toString());
        for (String id : List.of("appearance.preset", "appearance.theme"))
            replacedPreset.put(new JSONObject().put("version", targetVersion).put("id", id)
                    .put("from", "ember").put("to", "mihrab"));
        PhoneData replacement = presetBackgroundFixture(retiredEmber, installedLater, targetVersion, List.of("theme", "plain"),
                replacedPreset, frames);
        PhoneData previous = presetBackgroundFixture(historical, replacement, savedVersion, List.of("theme", "plain", "dunes"),
                new JSONArray(), new JSONArray());
        PhoneData target = presetBackgroundFixture(historical, replacement, targetVersion, List.of("theme", "plain"), migrations, frames);
        check(!target.options(target.controls.get(background)).contains("dunes") && target.themeBackgrounds.contains("dunes")
                        && target.background("theme", "ember", null).equals("dunes"),
                "Dunes must be retired as a standalone choice while keeping Ember's recipe and palette support");

        SharedPreferences prefs = PhoneStore.preferences(a);
        String original = prefs.getString("settings", null);
        Map<String, String> values = new LinkedHashMap<>(previous.defaults);
        values.keySet().retainAll(previous.idsAt(savedVersion));
        values.putAll(Map.of("appearance.preset", "ember", "appearance.theme", "ember", background, "dunes"));
        JSONObject record = new JSONObject().put("version", savedVersion).put("values", new JSONObject(values));
        String stored = record.toString();
        check(!values.containsKey(laterSetting) && !values.containsKey(laterPrayerSetting)
                        && PhoneStore.parse(previous, stored).values.equals(values),
                "The schema 18 reader must open a record without settings introduced in schema 19");
        record.getJSONObject("values").put("appearance.theme", "mihrab");
        check(PhoneStore.parse(target, record.toString()).value(background).equals("plain"),
                "A standalone background with a different theme must use the declared migration");

        PhoneStore replaced = PhoneStore.parse(replacement, stored);
        check(replaced.value(laterSetting).equals("false") && replaced.value(laterPrayerSetting).equals("true"),
                "The schema 19 reader must add the defaults for settings introduced in schema 19");
        check(replaced.value("appearance.preset").equals("mihrab") && replaced.value("appearance.theme").equals("mihrab")
                        && replaced.value(background).equals("plain"),
                "Replacing a preset and its background must not require the retired recipe");

        int laterVersion = targetVersion + 1;
        JSONArray laterRules = new JSONArray(migrations.toString());
        for (String id : List.of("appearance.preset", "appearance.theme"))
            laterRules.put(new JSONObject().put("version", laterVersion).put("id", id)
                    .put("from", "ember").put("to", "mihrab"));
        PhoneData later = presetBackgroundFixture(retiredEmber, replacement, laterVersion, List.of("theme", "plain"), laterRules, frames);
        PhoneStore intermediate = PhoneStore.parse(target, stored);
        Map<String, String> intermediateFields = new LinkedHashMap<>(intermediate.values);
        intermediateFields.keySet().retainAll(target.idsAt(targetVersion));
        String intermediateRecord = new JSONObject().put("version", targetVersion)
                .put("values", new JSONObject(intermediateFields)).toString();
        PhoneStore direct = PhoneStore.parse(later, stored);
        PhoneStore stepwise = PhoneStore.parse(later, intermediateRecord);
        check(direct.values.equals(stepwise.values) && direct.value("appearance.preset").equals("mihrab")
                        && direct.value(background).equals("theme"),
                "Replacing a preset later must keep the saved Theme selection in direct and stepwise upgrades");

        String preset = "appearance.preset";
        JSONObject presetRetired = new JSONObject(target.source.toString());
        presetRetired.getJSONObject("contract").put("version", laterVersion);
        List<String> remainingPresets = target.options(target.controls.get(preset));
        check(remainingPresets.remove("ember"), "The previous catalog must offer the Ember preset");
        appearanceFixtureControl(presetRetired, preset).put("choices", new JSONArray(remainingPresets)).put("default", "mihrab");
        JSONObject presetRule = new JSONObject().put("version", laterVersion)
                .put("id", preset).put("from", "ember").put("to", "mihrab");
        presetRetired.getJSONArray("choiceMigrations").put(presetRule);
        PhoneData retainedEmber = new PhoneData(historical, presetRetired);
        JSONObject simultaneousRetirement = new JSONObject(presetRetired.toString());
        simultaneousRetirement.getJSONObject("contract").put("version", targetVersion);
        simultaneousRetirement.put("choiceMigrations", new JSONArray(migrations.toString())
                .put(new JSONObject(presetRule.toString()).put("version", targetVersion)));
        PhoneData simultaneousEmber = new PhoneData(historical, simultaneousRetirement);
        JSONObject legacyBefore = new JSONObject(target.source.toString());
        JSONObject legacyArt = legacyBefore.getJSONObject("backgroundArt");
        check(legacyArt.getJSONObject("recipes").remove("ember") != null, "Ember must have a packaged theme recipe");
        legacyArt.getJSONObject("recipeAliases").put("ember", "mihrab");
        PhoneData legacyEmberPreset = new PhoneData(historical, legacyBefore);
        JSONObject legacyRetired = new JSONObject(presetRetired.toString()).put("backgroundArt", legacyArt);
        PhoneData legacyRetainedEmber = new PhoneData(historical, legacyRetired);

        Field cache = cachedPhoneDataField();
        AtomicReference<int[]> emberArtwork = new AtomicReference<>();
        try {
            synchronized (PhoneStore.LOCK) {
                check(prefs.edit().putString("settings", stored).commit(), "Could not save the schema 18 Ember fixture");
                cache.set(null, previous);
            }
            on(test, () -> {
                a.phoneUi.open("appearance");
                a.render();
                LinearLayout ember = a.body.findViewWithTag("phone.appearance.preset.option.ember");
                check(ember != null && ember.isSelected() && a.phoneUi.settings.value(background).equals("dunes"),
                        "The schema 18 reader must display the saved Ember preset with Dunes");
                emberArtwork.set(artworkRaster(ember.getChildAt(0)));
            });
            synchronized (PhoneStore.LOCK) {
                cache.set(null, target);
            }
            on(test, () -> {
                a.render();
                LinearLayout ember = a.body.findViewWithTag("phone.appearance.preset.option.ember");
                View preview = a.body.findViewWithTag("phone.appearance.preview");
                check(ember != null && ember.isSelected() && Arrays.equals(artworkRaster(ember.getChildAt(0)), emberArtwork.get())
                                && a.catalog.value("android", "appearance.theme", "ember", a.ar)
                                        .contentEquals(ember.getContentDescription())
                                && preview != null && Arrays.equals(artworkRaster((View) preview.getParent()), emberArtwork.get()),
                        "The upgraded Ember selection and localized tile must keep their Dunes artwork");
                a.body.findViewWithTag("phone.appearance.advanced").performClick();
                View theme = a.body.findViewWithTag(option + "theme");
                check(theme != null && theme.isSelected() && a.body.findViewWithTag(option + "dunes") == null
                                && !a.body.findViewWithTag("phone.appearance.apply").isEnabled()
                                && stored.equals(prefs.getString("settings", null)),
                        "The upgraded preset must select Theme without rewriting the old record or offering Dunes");
                a.body.findViewWithTag(option + "plain").performClick();
                a.body.findViewWithTag("phone.appearance.apply").performClick();
                String plainSaved = prefs.getString("settings", null);
                check(a.phoneUi.settings.value(background).equals("plain") && plainSaved != null && !stored.equals(plainSaved),
                        "An explicit Plain selection must apply independently of the preset");
                a.body.findViewWithTag("phone.appearance.preset.option.ember").performClick();
                preview = a.body.findViewWithTag("phone.appearance.preview");
                View apply = a.body.findViewWithTag("phone.appearance.apply");
                check(preview != null && Arrays.equals(artworkRaster((View) preview.getParent()), emberArtwork.get())
                                && a.body.findViewWithTag(option + "theme").isSelected()
                                && apply != null && apply.isEnabled() && plainSaved.equals(prefs.getString("settings", null)),
                        "Reselecting Ember must preview Dunes through Theme and wait for Apply");
                apply.performClick();
                check(a.body.findViewWithTag("phone.appearance.preset.option.ember").isSelected()
                                && !a.body.findViewWithTag("phone.appearance.apply").isEnabled(),
                        "Ember must stay selected after Apply");
            });
            PhoneStore saved = PhoneStore.read(a);
            check(saved.value("appearance.preset").equals("ember") && saved.value("appearance.theme").equals("ember")
                            && saved.value(background).equals("theme") && saved.background().equals("dunes")
                            && new JSONObject(prefs.getString("settings", "")).getInt("version") == targetVersion,
                    "Apply must save the upgraded Ember preset and keep its Dunes artwork through Theme");

            String previousSettings = prefs.getString("settings", null);
            record RecipeVariant(PhoneData before, PhoneData after, String settings) {}
            for (RecipeVariant variant : List.of(new RecipeVariant(target, retainedEmber, previousSettings),
                    new RecipeVariant(legacyEmberPreset, legacyRetainedEmber, previousSettings),
                    new RecipeVariant(previous, simultaneousEmber, stored))) {
                synchronized (PhoneStore.LOCK) {
                    check(prefs.edit().putString("settings", variant.settings()).commit(), "Could not seed the saved Ember theme");
                    cache.set(null, variant.before());
                }
                check(PhoneStore.read(a).background().equals("dunes"), "The original Ember preset must resolve Dunes");
                AtomicReference<int[]> beforeRetirement = new AtomicReference<>();
                on(test, () -> {
                    a.render();
                    View preview = a.body.findViewWithTag("phone.appearance.preview");
                    check(preview != null, "The original Ember preset must show its real preview");
                    beforeRetirement.set(artworkRaster((View) preview.getParent()));
                    if (variant.before() != legacyEmberPreset)
                        check(Arrays.equals(beforeRetirement.get(), emberArtwork.get()),
                                "The packaged Ember recipe must match the original Dunes artwork");
                });
                synchronized (PhoneStore.LOCK) {
                    cache.set(null, variant.after());
                }
                check(PhoneStore.read(a).background().equals("dunes"), "The retained Ember theme must resolve Dunes");
                on(test, () -> {
                    a.render();
                    LinearLayout ember = a.body.findViewWithTag("phone.appearance.theme.option.ember");
                    View preview = a.body.findViewWithTag("phone.appearance.preview");
                    check(a.body.findViewWithTag("phone.appearance.preset.option.ember") == null
                                    && ember != null && ember.isSelected() && ember.isEnabled()
                                    && a.catalog.value("android", "appearance.theme", "ember", a.ar)
                                            .contentEquals(ember.getContentDescription()),
                            "Retiring the Ember preset must keep the localized Ember theme selected");
                    check(preview != null
                                    && Arrays.equals(artworkRaster((View) preview.getParent()), beforeRetirement.get()),
                            "Retiring the Ember preset must preserve the same-catalog Dunes raster");
                    a.body.findViewWithTag("phone.appearance.theme.option.mihrab").performClick();
                    a.body.findViewWithTag("phone.appearance.theme.option.ember").performClick();
                    preview = a.body.findViewWithTag("phone.appearance.preview");
                    View apply = a.body.findViewWithTag("phone.appearance.apply");
                    check(preview != null && Arrays.equals(artworkRaster((View) preview.getParent()), beforeRetirement.get())
                                    && a.body.findViewWithTag("phone.appearance.theme.option.ember").isSelected()
                                    && apply != null && apply.isEnabled() && variant.settings().equals(prefs.getString("settings", null)),
                            "Reselecting the retained Ember theme must preview Dunes before Apply");
                    apply.performClick();
                });
                PhoneStore retained = PhoneStore.read(a);
                check(retained.value(preset).equals("mihrab") && retained.value("appearance.theme").equals("ember")
                                && retained.value(background).equals("theme") && retained.background().equals("dunes")
                                && new JSONObject(prefs.getString("settings", "")).getInt("version") == variant.after().version,
                        "Apply must persist only the preset replacement while keeping the Ember theme and Dunes");
            }
        } finally {
            synchronized (PhoneStore.LOCK) {
                cache.set(null, live);
                check(prefs.edit().putString("settings", original).commit(), "Could not restore the Appearance test settings");
            }
            on(test, () -> {
                if (!a.phoneUi.back()) a.render();
            });
        }
    }

    static JSONObject emptyMigrationFixture(PhoneData live) throws org.json.JSONException {
        return new JSONObject(live.source.toString()).put("choiceMigrations", new JSONArray())
                .put("paletteChoiceMigrations", new JSONArray()).put("presetBackgroundMigrations", new JSONArray())
                .put("choiceMigrationDefaults", new JSONArray());
    }

    private static PhoneData presetBackgroundFixture(Catalog catalog, PhoneData live, int version, List<String> choices,
            JSONArray migrations, JSONArray frames) throws Exception {
        JSONArray backgrounds = new JSONArray(choices);
        JSONObject source = emptyMigrationFixture(live).put("backgrounds", backgrounds)
                .put("choiceMigrations", migrations).put("themeBackgrounds", new JSONArray(List.of("solid", "dunes")))
                .put("presetBackgroundMigrations", frames);
        JSONObject contract = source.getJSONObject("contract").put("version", version);
        for (String group : List.of("controls", "perPrayer")) {
            JSONArray installed = contract.getJSONArray(group);
            JSONArray present = new JSONArray();
            for (int index = 0; index < installed.length(); index++) {
                JSONObject control = installed.getJSONObject(index);
                if (control.optInt("since", 1) <= version) present.put(control);
            }
            contract.put(group, present);
        }
        appearanceFixtureControl(source, "appearance.background").put("choices", backgrounds).put("default", "plain");
        boolean includeEmber = catalog.data.getJSONObject("themes").has("ember");
        for (String id : List.of("appearance.preset", "appearance.theme")) {
            List<String> offered = live.options(live.controls.get(id));
            if (!offered.contains("mihrab")) offered.add("mihrab");
            if (!includeEmber) offered.remove("ember");
            else if (!offered.contains("ember")) offered.add("ember");
            appearanceFixtureControl(source, id).put("choices", new JSONArray(offered)).put("default", "mihrab");
        }
        JSONObject recipes = source.getJSONObject("backgroundArt").getJSONObject("recipes");
        if (includeEmber) recipes.put("ember", emberDunesRecipe());
        else recipes.remove("ember");
        return new PhoneData(catalog, source);
    }

    static JSONObject emberDunesRecipe() throws org.json.JSONException {
        return new JSONObject().put("dunes", new JSONArray("""
                [
                  {"mask":"base","role":"lapis-900","opacity":1},
                  {"mask":"glow","role":"gold-400","opacity":0.0756},
                  {"mask":"dunes","role":"lapis-950","opacity":1}
                ]
                """));
    }

    private static JSONObject appearanceFixtureControl(JSONObject source, String id) throws org.json.JSONException {
        JSONArray controls = source.getJSONObject("contract").getJSONArray("controls");
        for (int i = 0; i < controls.length(); i++) {
            JSONObject control = controls.getJSONObject(i);
            if (control.getString("id").equals(id)) return control;
        }
        throw new AssertionError("Missing Appearance fixture setting: " + id);
    }

    private static int backgroundPixels(LinearLayout tile) {
        return Arrays.hashCode(artworkRaster(tile.getChildAt(0)));
    }

    private static int[] artworkRaster(View frame) {
        android.graphics.drawable.Drawable swatch = frame.getBackground();
        android.graphics.Rect previous = new android.graphics.Rect(swatch.getBounds());
        Bitmap bitmap = Bitmap.createBitmap(240, 135, Bitmap.Config.ARGB_8888);
        swatch.setBounds(0, 0, 240, 135);
        swatch.draw(new android.graphics.Canvas(bitmap));
        swatch.setBounds(previous);
        int[] pixels = new int[240 * 135];
        bitmap.getPixels(pixels, 0, 240, 0, 0, 240, 135);
        bitmap.recycle();
        return pixels;
    }

    private static void backgroundChoices(MainActivity a, List<String> backgrounds) {
        JSONObject art = a.phoneUi.data.source.optJSONObject("backgroundArt");
        JSONObject labels = art.optJSONObject("labels");
        String original = a.phoneUi.settings.value("appearance.background");
        String prefix = "phone.appearance.background.option.";
        Set<Integer> images = new HashSet<>();
        String candidate = null;
        for (String id : backgrounds) {
            LinearLayout tile = a.body.findViewWithTag(prefix + id);
            check(tile != null, "Missing background tile " + id);
            if (!id.equals(original) && (candidate == null || id.equals("daylight"))) candidate = id;
            if (!id.equals("plain"))
                check(tile.getContentDescription().equals(labels.optJSONObject(id).optString(a.ar ? "ar" : "en")),
                        "Missing localized background " + id);
            if (art.optJSONObject("recipes").optJSONObject("mihrab").has(id) && !id.equals("daylight")) {
                check(images.add(backgroundPixels(tile)), "Duplicate rendered background " + id);
            }
        }
        check(candidate != null, "The carousel needs a second background choice");
        a.body.findViewWithTag(prefix + candidate).performClick();
        check(a.phoneUi.settings.value("appearance.background").equals(original), "Preview saved before Apply");
        a.body.findViewWithTag("phone.appearance.apply").performClick();
        check(a.phoneUi.settings.value("appearance.background").equals(candidate), "Background did not persist");
        a.body.findViewWithTag(prefix + original).performClick();
        a.body.findViewWithTag("phone.appearance.apply").performClick();
    }

    private static void dayOverrides(MainActivity a) {
        String original=a.phoneUi.settings.value("call.fajr.mode");
        a.phoneUi.open("days:fajr");
        for(int day=0;day<7;day++)check(a.body.findViewWithTag("phone.day."+day)!=null,"Missing day override row "+day);
        a.body.findViewWithTag("phone.day.2").performClick();
        check(a.section.equals("days:fajr"),"Tuesday override must expand without another page");
        check(a.body.findViewWithTag("phone.day.2.sound.silent").isEnabled(),"Enabling Tuesday must expose its controls immediately");
        a.body.findViewWithTag("phone.day.2.sound.silent").performClick();
        a.body.findViewWithTag("phone.day.2.vibrate").performClick();
        check(a.phoneUi.settings.value("call.fajr.day-2-sound").equals("silent")
                && a.phoneUi.settings.vibrateOnDay(0,2)
                && a.phoneUi.settings.value("call.fajr.day-0-sound").equals("inherit")
                && a.phoneUi.settings.value("call.fajr.mode").equals(original),"Day override changed another day or prayer default");
        a.phoneUi.open("fajr");a.phoneUi.open("days:fajr");
        check(a.body.findViewWithTag("phone.day.2.sound.silent").isSelected()
                && ((Switch)a.body.findViewWithTag("phone.day.2.vibrate")).isChecked(),"Day override did not survive re-entry");
        a.body.findViewWithTag("phone.day.2").performClick();
        check(a.phoneUi.settings.value("call.fajr.day-2-sound").equals("inherit")
                && a.body.findViewWithTag("phone.day.2.sound.silent")==null,"Disabling override failed to restore inheritance");
    }

    private static void migratedDayOverride(Instrumentation test, MainActivity a) throws Exception {
        String sound = "call.fajr.day-0-sound";
        JSONObject previous = emptyMigrationFixture(a.phoneUi.data);
        weekdaySoundChoices(previous, List.of("inherit", "adhan", "notification", "silent"));
        Catalog catalog = new Catalog(a);
        PhoneData previousData = new PhoneData(catalog, previous);
        Map<String, String> values = new LinkedHashMap<>(previousData.defaults);
        values.keySet().retainAll(previousData.idsAt(18));
        values.put("call.fajr.enabled", "true");
        values.put("call.fajr.mode", "adhan");
        values.put(sound, "notification");
        String record = new JSONObject().put("version", 18).put("values", new JSONObject(values)).toString();
        check(PhoneStore.parse(previousData, record).value(sound).equals("notification"),
                "Schema 18 weekday sound must be accepted by the previous reader");

        JSONObject updated = new JSONObject(previous.toString());
        updated.getJSONObject("contract").put("version", Math.max(previousData.version, 19));
        weekdaySoundChoices(updated, List.of("inherit", "adhan", "vibration", "silent"));
        updated.getJSONArray("choiceMigrations").put(new JSONObject().put("version", 19)
                .put("id", sound).put("from", "notification").put("to", "vibration"));
        PhoneData targetData = new PhoneData(catalog, updated);
        PhoneStore targetSettings = PhoneStore.parse(targetData, record);
        check(targetSettings.value(sound).equals("vibration"), "Schema 18 weekday sound was not migrated");

        on(test, () -> {
            a.phoneUi.open("days:fajr");
            PhoneData liveData = a.phoneUi.data;
            PhoneStore liveSettings = a.phoneUi.settings;
            try {
                a.phoneUi.data = targetData;
                a.phoneUi.settings = targetSettings;
                a.body.removeAllViews();
                a.phoneUi.render();
                RadioButton vibration = a.body.findViewWithTag("phone.day.0.sound.vibration");
                check(vibration != null && vibration.isShown() && vibration.isEnabled()
                                && vibration.isSelected() && vibration.isChecked()
                                && a.t("phone_vibration").contentEquals(vibration.getText())
                                && a.t("phone_vibration").contentEquals(vibration.getContentDescription()),
                        "The migrated weekday sound must show the selected localized vibration option");
                check(a.body.findViewWithTag("phone.day.0.sound.notification") == null
                                && a.body.findViewWithTag("phone.day.0.sound.inherit") == null,
                        "The weekday sound row offered a retired or inherited choice");
            } finally {
                a.phoneUi.data = liveData;
                a.phoneUi.settings = liveSettings;
                a.phoneUi.back();
            }
        });
    }

    private static void enableMigratedDayOverride(Instrumentation test, MainActivity a, String inheritedMode,
            List<String> choices, String overrideMode, int effectiveMode) throws Exception {
        String sound = "call.fajr.day-0-sound";
        String mode = "call.fajr.mode";
        PhoneData live = PhoneData.get(a);
        int version = live.version + 1;
        JSONObject source = emptyMigrationFixture(live);
        source.getJSONObject("contract").put("version", version);
        weekdaySoundChoices(source, choices);
        source.getJSONArray("choiceMigrations")
                .put(new JSONObject().put("version", version).put("id", sound).put("from", "silent").put("to", "off"))
                .put(new JSONObject().put("version", version).put("id", sound).put("from", "notification").put("to", "adhan"));
        PhoneData target = new PhoneData(a.catalog, source);
        Map<String, String> values = new LinkedHashMap<>(target.defaults);
        values.putAll(Map.of("call.fajr.enabled", "true", mode, inheritedMode,
                "reminders.enabled", "false", "prayer.location-ready", "false"));
        for (int day = 0; day < 7; day++) values.put("call.fajr.day-" + day + "-sound", "inherit");
        String fixture = new JSONObject().put("version", live.version).put("values", new JSONObject(values)).toString();
        SharedPreferences prefs = PhoneStore.preferences(a);
        String original = prefs.getString("settings", null);
        Field cache = cachedPhoneDataField();
        try {
            synchronized (PhoneStore.LOCK) {
                check(prefs.edit().putString("settings", fixture).commit(), "Could not seed inherited Fajr mode " + inheritedMode);
                cache.set(null, target);
            }
            PhoneStore before = PhoneStore.read(a);
            check(before.prayerEnabled(0) && before.value(mode).equals(inheritedMode) && before.value(sound).equals("inherit")
                            && before.effectiveMode(0, 0) == before.modes[0],
                    "Sunday must initially inherit the enabled Fajr mode " + inheritedMode);
            on(test, () -> {
                a.phoneUi.open("days:fajr");
                Switch sunday = a.body.findViewWithTag("phone.day.0");
                check(sunday != null && sunday.isShown() && sunday.isEnabled() && !sunday.isChecked(),
                        "The migrated weekday editor must initially inherit " + inheritedMode);
                sunday.performClick();
                RadioButton selected = a.body.findViewWithTag("phone.day.0.sound." + overrideMode);
                RadioButton adhan = a.body.findViewWithTag("phone.day.0.sound.adhan");
                check(selected != null && selected.isChecked()
                                && a.t("phone_" + overrideMode).contentEquals(selected.getContentDescription())
                                && adhan != null && adhan.isEnabled() && !adhan.isChecked(),
                        "Enabling the Sunday override from " + inheritedMode + " must select localized " + overrideMode
                                + " and leave Adhan for explicit selection");
            });
            PhoneStore saved = PhoneStore.read(a);
            check(saved.value(sound).equals(overrideMode) && saved.value(mode).equals(inheritedMode)
                            && saved.effectiveMode(0, 0) == effectiveMode,
                    "The Sunday override must persist " + overrideMode + " without changing Fajr's " + inheritedMode + " mode");
            for (int day = 1; day < 7; day++) {
                String daySetting = "call.fajr.day-" + day;
                check(saved.value(daySetting + "-sound").equals(before.value(daySetting + "-sound"))
                                && saved.value(daySetting + "-vibrate").equals(before.value(daySetting + "-vibrate"))
                                && saved.effectiveMode(0, day) == before.effectiveMode(0, day),
                        "The Sunday override changed another weekday");
            }
        } finally {
            synchronized (PhoneStore.LOCK) {
                cache.set(null, live);
                check(prefs.edit().putString("settings", original).commit(), "Could not restore the weekday test settings");
            }
            PhoneAlarms.rebuild(a);
            on(test, () -> {
                if (!a.phoneUi.back()) a.render();
            });
        }
    }

    static Field cachedPhoneDataField() throws NoSuchFieldException {
        Field cache = PhoneData.class.getDeclaredField("cached");
        cache.setAccessible(true);
        return cache;
    }

    private static void weekdaySoundChoices(JSONObject source, List<String> choices) throws Exception {
        JSONArray settings = source.getJSONObject("contract").getJSONArray("perPrayer");
        for (int index = 0; index < settings.length(); index++) {
            JSONObject setting = settings.getJSONObject(index);
            if (setting.getString("suffix").equals("day-0-sound")) {
                setting.put("choices", new JSONArray(choices)).put("default", "inherit");
                return;
            }
        }
        throw new AssertionError("The weekday sound setting is missing from the fixture");
    }

    private static void clockFormat(Instrumentation test, MainActivity a) throws Exception {
        String key = android.provider.Settings.System.TIME_12_24;
        String oldSystem = android.provider.Settings.System.getString(a.getContentResolver(), key);
        check(oldSystem == null || oldSystem.equals("12") || oldSystem.equals("24"), "Preserve the original system clock setting");
        String oldChoice = PhoneStore.read(a).value("display.clock");
        try {
            on(test, () -> {
                a.phoneUi.open("appearance");
                TextView system = a.body.findViewWithTag("phone.display.clock.choices.system");
                check(system != null && system.getText().toString().equals(a.t("phone_clock_system"))
                        && system.performClick(), "Clock shows the localized System option");
            });
            check(PhoneStore.read(a).value("display.clock").equals("system"), "System clock choice saves immediately");
            for (String system : new String[] {"12", "24"}) {
                PhoneRuntimeCheck.shell(test, "settings put system " + key + " " + system);
                check(system.equals(android.provider.Settings.System.getString(a.getContentResolver(), key)),
                        "Set the OS hour cycle on the emulator");
                on(test, () -> {
                    Calendar time = new GregorianCalendar(a.phoneUi.settings.zone());
                    time.clear();
                    time.set(2026, Calendar.NOVEMBER, 21, 13, 5);
                    long stamp = time.getTimeInMillis();
                    String pm = new java.text.DateFormatSymbols(a.phoneUi.locale()).getAmPmStrings()[1];
                    boolean h24 = system.equals("24");
                    String expected = a.phoneUi.digits(h24 ? "13:05" : "1:05 " + pm);
                    check(a.phoneUi.time(stamp).equals(expected), "Prayer times use the OS cycle and app language");
                    a.phoneUi.open("legacy-quiet");
                    TextView quiet = a.body.findViewWithTag("phone.quiet.start.edit");
                    check(quiet.getText().toString().startsWith(a.phoneUi.digits(h24 ? "21:30" : "9:30 " + pm)),
                            "Quiet-hours summary follows the system clock");
                    View widget = WidgetRenderer.create(a, new WidgetOptions(), 480, 480, stamp).apply(a, new FrameLayout(a));
                    TextView updated = widget.findViewById(R.id.widget_updated);
                    check(updated.getText().toString().endsWith(expected), "Widget uses the same system clock");
                    a.phoneUi.open("appearance");
                    String explicit = h24 ? "12" : "24";
                    check(a.body.findViewWithTag("phone.display.clock.choices." + explicit).performClick()
                            && a.phoneUi.time(stamp).equals(a.phoneUi.digits(h24 ? "1:05 " + pm : "13:05")),
                            "Explicit clock overrides the OS");
                    a.body.findViewWithTag("phone.display.clock.choices.system").performClick();
                });
            }
        } finally {
            PhoneRuntimeCheck.shell(test, "settings " + (oldSystem == null
                    ? "delete system " + key : "put system " + key + " " + oldSystem));
            on(test, () -> a.phoneUi.save("display.clock", oldChoice));
        }
    }

    private static void keyboardFooter(Instrumentation test, MainActivity a,
            String language, boolean capture) throws Exception {
        if (android.os.Build.VERSION.SDK_INT < 30) return;
        check(android.os.Build.HARDWARE.contains("ranchu")
                || android.os.Build.FINGERPRINT.contains("generic"), "Owned emulator keyboard check");
        String original;
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(
                new android.os.ParcelFileDescriptor.AutoCloseInputStream(test.getUiAutomation()
                        .executeShellCommand("settings get secure show_ime_with_hard_keyboard")),
                java.nio.charset.StandardCharsets.UTF_8))) {
            original = reader.readLine();
        }
        check(original == null || original.equals("null") || original.equals("0")
                || original.equals("1"), "Unexpected keyboard preference; preserve it unchanged");
        try {
            PhoneRuntimeCheck.shell(test, "settings put secure show_ime_with_hard_keyboard 1");
            on(test, () -> {
                a.phoneUi.open("default-audio");
                a.body.findViewWithTag("phone.reminders.volume.edit").performClick();
                EditText input = a.body.findViewWithTag("phone.reminders.volume.input");
                input.requestFocus();
                a.getSystemService(android.view.inputmethod.InputMethodManager.class)
                        .showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            });
            LiveUiCheck.untilUi(test, () -> a.getWindow().getDecorView().getRootWindowInsets()
                    .isVisible(android.view.WindowInsets.Type.ime())
                    && !a.contentRoot.isLayoutRequested() && !a.body.isLayoutRequested());
            capture(test,a,language+"-keyboard-footer",capture);
            on(test, () -> {
                check(!a.getSystemService(android.view.inputmethod.InputMethodManager.class)
                        .isFullscreenMode(), "IME fullscreen extraction hides the app footer");
                android.graphics.Rect available = new android.graphics.Rect();
                a.getWindow().getDecorView().getWindowVisibleDisplayFrame(available);
                for (String tag : new String[] {"phone.reminders.volume.plus",
                        "phone.reminders.volume.minus", "phone.reminders.volume.input"}) {
                    View control = a.getWindow().getDecorView().findViewWithTag(tag);
                    android.graphics.Rect bounds = new android.graphics.Rect();
                    check(control.getGlobalVisibleRect(bounds)
                            && bounds.height() == control.getHeight()
                            && available.contains(bounds), "Keyboard covers " + tag + " bounds=" + bounds + " height=" + control.getHeight() + " frame=" + available + " scroll=" + a.scroll.getHeight() + "/" + a.scroll.getScrollY());
                }
            });
        } finally {
            PhoneRuntimeCheck.shell(test, original == null || original.equals("null")
                    ? "settings delete secure show_ime_with_hard_keyboard"
                    : "settings put secure show_ime_with_hard_keyboard " + original);
            on(test, () -> {
                EditText input = a.body.findViewWithTag("phone.reminders.volume.input");
                if (input != null) input.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
            });
        }
    }

    private static void radioControls(Instrumentation test, MainActivity a) {
        on(test, () -> {
            a.getWindow().getDecorView().findViewWithTag("phone.radio.open").performClick();
            View popup = a.radio.popup.getWindow().getDecorView();
            Switch playback = popup.findViewWithTag("radio.playback");
            Switch resume = popup.findViewWithTag("radio.resume");
            check(playback.isShown() && !playback.isChecked() && !PhoneRadio.hasSession(),
                    "Opening Radio started a session");
            check(resume.isShown() && !resume.isChecked() && resume.getText().toString().equals(
                    a.ar ? "الاستئناف بعد الأذان" : "Resume after Adhan"), "Radio auto-resume must start off");
            resume.performClick();
            check(PhoneRadio.resumeAfterAdhan(a) && !PhoneRadio.hasSession(), "Resume preference started or failed to save");
            a.radio.dismiss();
        });
        on(test, () -> {
            a.getWindow().getDecorView().findViewWithTag("phone.radio.open").performClick();
            Switch resume = a.radio.popup.getWindow().getDecorView().findViewWithTag("radio.resume");
            check(resume.isChecked() && !PhoneRadio.hasSession(), "Opening Radio lost the saved preference");
            resume.performClick();
            a.radio.dismiss();
        });
    }

    static void on(Instrumentation test,Runnable action){Throwable[] failure={null};test.runOnMainSync(()->{try{action.run();}catch(Throwable error){failure[0]=error;}});if(failure[0]!=null)throw new AssertionError(failure[0]);test.waitForIdleSync();}

    private static void boundAlertPresentation(Instrumentation test, MainActivity a, PhoneUiCoverage coverage) throws Exception {
        PhoneStore original = PhoneStore.read(a);
        on(test, () -> {
            a.tab("phone-settings");
            a.phoneUi.open("audio");
            coverage.collect(a);
            PhoneUiCoverage.checkRejectedBinding(a.body, null, "scan-pairing-code", () -> coverage.collect(a),
                    "Unknown explicit native phone action scan-pairing-code");
            LinearLayout extraRow = new LinearLayout(a);
            extraRow.setTag("phone.reminders.full-screen");
            Switch extraSwitch = new Switch(a);
            extraSwitch.setTag("phone.reminders.full-screen.edit");
            extraRow.addView(extraSwitch);
            String language = a.ar ? "ar" : "en";
            PhoneUiCoverage.checkRejectedChild(a.body, extraRow, () -> coverage.collect(a),
                    "Duplicate native phone control reminders.full-screen in " + language);
            extraRow.removeView(extraSwitch);
            PhoneUiCoverage.checkRejectedChild(a.body.findViewWithTag("phone.reminders.full-screen"), extraSwitch,
                    () -> coverage.collect(a), "Duplicate native phone control reminders.full-screen.edit in " + language);
            Switch volumeKeys = a.body.findViewWithTag("phone.reminders.volume-keys.edit");
            ViewGroup volumeKeysRow = (ViewGroup) volumeKeys.getParent();
            int switchIndex = volumeKeysRow.indexOfChild(volumeKeys);
            ViewGroup.LayoutParams switchLayout = volumeKeys.getLayoutParams();
            TextView labelOnly = new TextView(a);
            labelOnly.setText(volumeKeys.getText());
            labelOnly.setTag(volumeKeys.getTag());
            volumeKeysRow.removeViewAt(switchIndex);
            try {
                volumeKeysRow.addView(labelOnly, switchIndex, switchLayout);
                PhoneUiCoverage.checkRejected(() -> coverage.collect(a),
                        "Native phone control reminders.volume-keys is missing its SWITCH editor in " + language);
            } finally {
                volumeKeysRow.removeView(labelOnly);
                volumeKeysRow.addView(volumeKeys, switchIndex, switchLayout);
            }
            Switch adhan = a.body.findViewWithTag("phone.reminders.adhan.edit");
            Switch spoken = a.body.findViewWithTag("phone.reminders.spoken.edit");
            check(adhan.isChecked() && !spoken.isChecked()
                    && spoken.getText().toString().equals(a.ar ? "تذكير صوتي" : "Spoken reminder"),
                    "New alert presentation did not preserve shipped defaults");
            Switch pauseMedia = a.body.findViewWithTag("phone.reminders.pause-media.edit");
            boolean savedPauseMedia = original.value("reminders.pause-media").equals("true");
            check(pauseMedia != null && pauseMedia.isEnabled() && pauseMedia.isChecked() == savedPauseMedia,
                    "Pause media switch does not reflect the saved setting");
            Object originalAction = pauseMedia.getTag(R.id.companion_action);
            pauseMedia.setTag(R.id.companion_action, "reminders.enabled");
            try {
                PhoneUiCoverage.checkRejected(() -> coverage.collect(a),
                        "Conflicting native phone bindings reminders.pause-media and reminders.enabled");
            } finally {
                pauseMedia.setTag(R.id.companion_action, originalAction);
            }
            var pauseRow = (ViewGroup) pauseMedia.getParent();
            PhoneUiCoverage.checkRejectedBinding(pauseRow, "phone.reminders.pause-media.plus", "reminders.pause-media",
                    () -> coverage.collect(a), "Unknown native phone binding reminders.pause-media.plus");
            for (String tag : List.of("phone.reminders.pause-media.edit", "reminders.pause-media.edit")) {
                Switch duplicate = new Switch(a);
                duplicate.setTag(tag);
                PhoneUiCoverage.checkRejectedChild(pauseRow, duplicate, () -> coverage.collect(a),
                        "Duplicate native phone editor phone.reminders.pause-media.edit");
            }
            Switch untagged = new Switch(a);
            untagged.setEnabled(false);
            PhoneUiCoverage.checkRejectedChild(pauseRow, untagged, () -> coverage.collect(a),
                    "Duplicate native phone switch editor phone.reminders.pause-media");
            untagged.setEnabled(true);
            untagged.setText(pauseMedia.getText());
            untagged.setChecked(pauseMedia.isChecked());
            String unboundSwitch = "Untagged native phone action on audio: Switch";
            PhoneUiCoverage.checkRejectedChild((ViewGroup) pauseRow.getParent(), untagged, () -> coverage.collect(a), unboundSwitch);
            PhoneUiCoverage.checkRejectedChild((ViewGroup) a.scroll.getParent(), untagged, () -> coverage.collect(a), unboundSwitch);
            LinearLayout mistyped = new LinearLayout(a);
            mistyped.setTag("phone.reminders.pause-meida");
            mistyped.addView(new Switch(a));
            PhoneUiCoverage.checkRejectedChild(a.body, mistyped, () -> coverage.collect(a),
                    "Unknown native phone binding reminders.pause-meida");
            mistyped.setTag(a.body.getTag());
            PhoneUiCoverage.checkRejectedChild(a.body, mistyped, () -> coverage.collect(a),
                    "Unknown native phone binding " + a.body.getTag());
        });
        volumeKeysRoundTrip(test, a);
        toggleAlertPresentation(test, a, "reminders.pause-media");
        on(test, () -> {
            a.body.findViewWithTag("phone.reminders.before.edit").performClick();
            ListView choices = a.phoneUi.choiceDialog.getWindow().getDecorView().findViewWithTag("phone.choice.list");
            check(choices.getCount() == 6, "Default lead did not use shared choices");
            choices.performItemClick(null, 2, 2);
            check(a.phoneUi.settings.number("reminders.before") == 15
                    && a.phoneUi.settings.before[0] == (original.value("call.fajr.before-explicit").equals("true")
                        ? original.before[0] : 15), "Default edit replaced a per-prayer choice");
        });
        toggleAlertPresentation(test, a, "reminders.adhan");
        toggleAlertPresentation(test, a, "reminders.spoken");
        toggleAlertPresentation(test, a, "reminders.announce");
        on(test, () -> {
            check(a.phoneUi.settings.enabled == original.enabled
                    && a.phoneUi.settings.value("reminders.adhan").equals("false")
                    && a.phoneUi.settings.value("reminders.spoken").equals("true")
                    && a.phoneUi.settings.value("reminders.announce").equals("true"),
                    "Presentation switches overwrote the schedule or each other");
            a.body.findViewWithTag("phone.reminders.per-prayer").performClick();
            coverage.collect(a);
            check(a.body.findViewWithTag("phone.prayer.adhan-sunrise.edit") == null, "Sunrise offered an Adhan switch");
        });
        List<String> prayers = List.of("fajr", "dhuhr", "asr", "maghrib", "isha");
        Map<String, String> baseline = PhoneStore.read(a).values;
        for (String prayer : prayers) {
            String key = "prayer.adhan-" + prayer;
            String tag = "phone." + key + ".edit";
            on(test, () -> {
                Switch item = a.body.findViewWithTag(tag);
                check(item != null && item.isShown() && item.isEnabled() && item.isChecked()
                                && baseline.get(key).equals("true"), "Missing enabled Adhan switch for " + prayer);
                item.performClick();
            });
            Map<String, String> expected = new LinkedHashMap<>(baseline);
            expected.put(key, "false");
            check(PhoneStore.read(a).values.equals(expected), "Turning off " + key + " did not save it independently");
            on(test, () -> {
                a.getWindow().getDecorView().findViewWithTag("navigation.back").performClick();
                a.body.findViewWithTag("phone.reminders.per-prayer").performClick();
                for (String name : prayers) {
                    Switch reopened = a.body.findViewWithTag("phone.prayer.adhan-" + name + ".edit");
                    check(reopened != null && reopened.isShown() && reopened.isEnabled()
                                    && reopened.isChecked() == !name.equals(prayer),
                            "Reopened " + name + " switch did not reflect the saved change to " + prayer);
                }
                a.body.findViewWithTag(tag).performClick();
            });
            check(PhoneStore.read(a).values.equals(baseline), "Turning on " + key + " did not restore it independently");
        }
        on(test, () -> {
            check(a.phoneUi.save(Map.of("reminders.before", original.value("reminders.before"),
                    "reminders.adhan", original.value("reminders.adhan"), "reminders.spoken", original.value("reminders.spoken"),
                    "reminders.announce", original.value("reminders.announce"),
                    "reminders.pause-media", original.value("reminders.pause-media")), false),
                    "Could not restore alert presentation fixture");
            a.tab("prayers");
        });
    }

    private static void volumeKeysRoundTrip(Instrumentation test, MainActivity a) throws Exception {
        String key = "reminders.volume-keys";
        String tag = "phone." + key + ".edit";
        Map<String, String> original = PhoneStore.read(a).values;
        boolean checked = original.get(key).equals("true");
        try {
            on(test, () -> {
                Switch item = a.body.findViewWithTag(tag);
                check(item != null && item.isShown() && item.isEnabled() && item.isChecked() == checked,
                        "Volume keys switch does not reflect the saved setting");
                item.setOnCheckedChangeListener(null);
                item.performClick();
                check(item.isChecked() != checked, "Callback-free Volume keys fixture did not toggle");
            });
            check(PhoneStore.read(a).values.equals(original), "Callback-free Volume keys changed saved settings");
            reopenAudioVolumeKeys(test, a, tag, checked);

            Map<String, String> updated = toggleAlertPresentation(test, a, key);
            reopenAudioVolumeKeys(test, a, tag, !checked);
            check(PhoneStore.read(a).values.equals(updated), "Reopening Audio changed the saved Volume keys state");
            toggleAlertPresentation(test, a, key);
            check(PhoneStore.read(a).values.equals(original), "Volume keys did not restore the original saved settings");
        } finally {
            String originalValue = original.get(key);
            if (!PhoneStore.read(a).value(key).equals(originalValue))
                on(test, () -> check(a.phoneUi.save(Map.of(key, originalValue), false),
                        "Could not restore the Volume keys fixture"));
        }
    }

    private static void reopenAudioVolumeKeys(Instrumentation test, MainActivity a, String tag, boolean checked) {
        on(test, () -> {
            View back = a.getWindow().getDecorView().findViewWithTag("navigation.back");
            check(back != null && back.performClick() && a.page.equals("phone-settings") && a.section.isEmpty(),
                    "Could not close Audio");
            View audio = a.body.findViewWithTag("phone.section.audio");
            check(audio != null && audio.performClick() && a.section.equals("audio"), "Could not reopen Audio");
            Switch reopened = a.body.findViewWithTag(tag);
            check(reopened != null && reopened.isShown() && reopened.isEnabled() && reopened.isChecked() == checked,
                    "Reopened Volume keys switch does not reflect the saved setting");
        });
    }

    private static Map<String, String> toggleAlertPresentation(Instrumentation test, MainActivity a, String key)
            throws Exception {
        Map<String, String> expected = new LinkedHashMap<>(PhoneStore.read(a).values);
        boolean checked = expected.get(key).equals("true");
        on(test, () -> {
            Switch item = a.body.findViewWithTag("phone." + key + ".edit");
            check(item != null && item.isAttachedToWindow() && item.isShown() && item.isEnabled()
                            && item.isClickable() && item.isChecked() == checked,
                    "Alert presentation switch does not reflect the saved setting: " + key);
            item.performClick();
        });
        expected.put(key, Boolean.toString(!checked));
        check(PhoneStore.read(a).values.equals(expected), "Changing " + key + " did not save it independently");
        return expected;
    }

    static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    static void capture(Instrumentation test,android.content.Context a,String name,boolean enabled)throws Exception {
        if(!enabled)return;
        if(a instanceof MainActivity)on(test,()->{MainActivity activity=(MainActivity)a;if(activity.toast!=null)activity.toast.cancel();});
        android.os.SystemClock.sleep(500);Bitmap screenshot=test.getUiAutomation().takeScreenshot();check(screenshot!=null,"Screenshot unavailable");
        try {
            saveCapture(a, name, screenshot);
        } finally {
            screenshot.recycle();
        }
    }

    static void saveCapture(Context context, String name, Bitmap screenshot) throws IOException {
        try (FileOutputStream file = new FileOutputStream(new File(context.getExternalFilesDir(null), name + ".png"))) {
            check(screenshot.compress(Bitmap.CompressFormat.PNG, 100, file), "Could not save screenshot " + name);
        }
    }
}
