package tv.miqat.companion;

import android.view.View;
import android.widget.*;
import java.util.ArrayList;
import tv.miqat.companion.core.PhoneTestPreview;
import tv.miqat.core.UiContract;
import tv.miqat.ui.AndroidUiBinding.Widget;

/** Foreground controls for explicit OS-delivery checks, separate from real prayer configuration. */
final class PhoneTestUi {
    static void render(MainActivity a, LinearLayout parent, boolean previews) {
        boolean pending = PhoneAlertTest.pending(a), running = running();
        if (!pending && !running && previews) renderSamples(a, parent);
        if (!pending && !running && !previews) for (boolean adhan : new boolean[] {true, false}) {
            View action = a.views.navigationRow(parent, adhan ? "mihrab" : "bell",
                    label(a, adhan ? "tests.phone-adhan" : "tests.phone-notification"), a.t("phone_test_delay"), () -> {
                        PhoneAlertTest.Result result = PhoneAlertTest.schedule(a, adhan);
                        if (!PhoneAlertTest.pending(a)) a.notice(result.messageKey);
                        a.render();
                    });
            action.setTag(adhan ? "phone.test.adhan" : "phone.test.notification");
            action.setTag(R.id.companion_action, adhan ? "tests.phone-adhan" : "tests.phone-notification");
        }
        if (pending || running) {
            TextView status = a.views.text("", 13, a.accent);parent.addView(status);
            status.setTag("phone.test.pending");
            Runnable refresh = new Runnable() {
                public void run() {
                    if (!status.isAttachedToWindow()) return;
                    boolean waiting = PhoneAlertTest.pending(a), playing = running();
                    if (!waiting && !playing) { a.render();return; }
                    long seconds = PhoneAlertTest.remainingSeconds(a);
                    status.setText(a.t(playing ? "phone_test_running" : seconds == 0 ? "phone_test_waiting" : "phone_test_pending")
                            .replace("%s", a.phoneUi.digits(Long.toString(seconds))));
                    status.postDelayed(this, 1000);
                }
            };
            status.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                public void onViewAttachedToWindow(View v) { status.post(refresh); }
                public void onViewDetachedFromWindow(View v) { status.removeCallbacks(refresh); }
            });
            if (status.isAttachedToWindow()) status.post(refresh);
            View cancel = a.views.navigationRow(parent, "close",
                    PhoneAlertTest.previewing() ? a.t("phone_stop") : label(a, "tests.cancel"),
                    "", () -> {PhoneAlertTest.cancel(a);a.render();});
            cancel.setTag("phone.test.cancel");cancel.setTag(R.id.companion_action,PhoneControls.id("tests.cancel", Widget.BUTTON));
            if (!PhoneAlarms.exact(a)) parent.addView(a.views.text(a.t("phone_alerts_approximate"), 12, a.muted));
        } else {
            String result = PhoneStore.preferences(a).getString("test-result", "");
            if (!result.isEmpty()) {
                TextView status = a.views.text(a.t(result), 13, a.muted);
                status.setTag("phone.test.result");
                parent.addView(status);
            }
        }
    }

    private static boolean running() {
        return PhonePlayback.testPlaying();
    }

    private static void renderSamples(MainActivity a, LinearLayout parent) {
        String prayerId = PhoneControls.id("tests.prayer", Widget.LIST);
        int stored = a.prefs().getInt(prayerId, PhoneTestPreview.defaultPrayer);
        int prayer = PhoneTestPreview.Companion.isPrayer(stored) ? stored : PhoneTestPreview.defaultPrayer;
        String current = Integer.toString(prayer);
        var choices = new ArrayList<Choices.Option>();
        for (String choice : UiContract.INSTANCE.choices(prayerId))
            choices.add(new Choices.Option(choice, a.phoneUi.data.prayerName(Integer.parseInt(choice), a.ar)));
        a.views.navigationRow(parent, "clock", label(a, prayerId), a.phoneUi.data.prayerName(prayer, a.ar),
                () -> a.phoneUi.picker(label(a, prayerId), choices, current, id -> {
                    a.prefs().edit().putInt(prayerId, Integer.parseInt(id)).apply();
                    a.render();
                })).setTag(prayerId);
        String shortAdhan = PhoneControls.id("tests.adhan-short", Widget.BUTTON);
        a.views.navigationRow(parent, "bell", label(a, shortAdhan), "",
                preview(a, prayer, PhoneTestPreview.ADHAN_SHORT)).setTag(shortAdhan);
        String fullAdhan = PhoneControls.id("tests.adhan-full", Widget.BUTTON);
        a.views.navigationRow(parent, "bell", label(a, fullAdhan), "",
                preview(a, prayer, PhoneTestPreview.ADHAN_FULL)).setTag(fullAdhan);
        String spoken = PhoneControls.id("tests.spoken", Widget.BUTTON);
        a.views.navigationRow(parent, "bell", label(a, spoken), "",
                preview(a, prayer, PhoneTestPreview.SPOKEN)).setTag(spoken);
        String announcement = PhoneControls.id("tests.announcement", Widget.BUTTON);
        a.views.navigationRow(parent, "bell", label(a, announcement), "",
                preview(a, prayer, PhoneTestPreview.ANNOUNCEMENT)).setTag(announcement);
        String background = PhoneControls.id("tests.background", Widget.BUTTON);
        a.views.navigationRow(parent, "clock", label(a, background), "", () -> {
            PhoneAlertTest.Result result = PhoneAlertTest.schedule(a, prayer);
            if (!PhoneAlertTest.pending(a)) a.notice(result.messageKey);
            a.render();
        }).setTag(background);
    }

    private static Runnable preview(MainActivity a, int prayer, PhoneTestPreview kind) {
        return () -> {
            PhoneAlertTest.Result result = PhoneAlertTest.preview(a, prayer, kind);
            if (result != PhoneAlertTest.Result.STARTED) a.notice(result.messageKey);
        };
    }

    private static String label(MainActivity a, String id) {
        return a.t(a.phoneUi.data.actionLabel(id));
    }
}
