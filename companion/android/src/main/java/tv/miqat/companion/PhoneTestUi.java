package tv.miqat.companion;

import android.view.View;
import android.widget.*;
import java.util.ArrayList;
import tv.miqat.companion.core.PhoneTestPreview;
import tv.miqat.core.UiContract;
import tv.miqat.ui.AndroidUiBinding.Widget;

/** Foreground controls for explicit OS-delivery checks, separate from real prayer configuration. */
final class PhoneTestUi {
    private static final String TEST_PRAYER = "tests.prayer";

    static void render(MainActivity a, LinearLayout parent, boolean previews) {
        boolean pending = PhoneAlertTest.pending(a), running = running();
        if (!pending && !running && previews) renderSamples(a, parent);
        if (!pending && !running && !previews) for (boolean adhan : new boolean[] {true, false}) {
            View action = a.views.navigationRow(parent, adhan ? "mihrab" : "bell",
                    label(a, adhan ? "tests.phone-adhan" : "tests.phone-notification"), a.t("phone_test_delay"), () -> {
                        String result = PhoneAlertTest.schedule(a, adhan);
                        if (!PhoneAlertTest.pending(a)) a.notice(result);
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
        return PhoneAlertTest.previewing() || PhonePlayback.currentId().startsWith("phone:test:");
    }

    private static void renderSamples(MainActivity a, LinearLayout parent) {
        var chooser = PhoneControls.INSTANCE.binding(TEST_PRAYER).require(Widget.LIST);
        int stored = a.prefs().getInt(TEST_PRAYER, PhoneTestPreview.defaultPrayer);
        int prayer = PhoneTestPreview.Companion.isPrayer(stored) ? stored : PhoneTestPreview.defaultPrayer;
        String current = Integer.toString(prayer);
        var choices = new ArrayList<Choices.Option>();
        for (String choice : UiContract.INSTANCE.choices(chooser.getId()))
            choices.add(new Choices.Option(choice, a.phoneUi.data.prayerName(Integer.parseInt(choice), a.ar)));
        a.views.navigationRow(parent, "clock", a.t(chooser.getLabelKey()), a.phoneUi.data.prayerName(prayer, a.ar),
                () -> a.phoneUi.picker(a.t(chooser.getLabelKey()), choices, current, id -> {
                    a.prefs().edit().putInt(TEST_PRAYER, Integer.parseInt(id)).apply();
                    a.render();
                })).setTag(TEST_PRAYER);
        for (PhoneTestPreview kind : PhoneTestPreview.values()) {
            String id = PhoneControls.id(kind.getControlId(), Widget.BUTTON);
            a.views.navigationRow(parent, "bell", label(a, id), "", () -> {
                String result = PhoneAlertTest.preview(a, prayer, kind);
                if (!result.isEmpty()) a.notice(result);
            }).setTag(id);
        }
        String background = PhoneControls.id("tests.background", Widget.BUTTON);
        a.views.navigationRow(parent, "clock", label(a, background), "", () -> {
            String result = PhoneAlertTest.schedule(a, prayer);
            if (!PhoneAlertTest.pending(a)) a.notice(result);
            a.render();
        }).setTag(background);
    }
    private static String label(MainActivity a, String id) {
        return a.t(a.phoneUi.data.actionLabel(id));
    }
}
