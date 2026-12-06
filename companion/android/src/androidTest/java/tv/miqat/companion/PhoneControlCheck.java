package tv.miqat.companion;

import android.app.Instrumentation;
import android.widget.Button;
import android.widget.EditText;
import java.util.LinkedHashMap;
import java.util.Map;

/** Each numeric change survives moving to another control or page. No TV or playback. */
final class PhoneControlCheck {
    static void run(Instrumentation test) throws Exception {
        android.content.Context context = test.getTargetContext();
        PhoneStore original = PhoneStore.read(context);
        MainActivity a = null;
        try {
            Map<String,String> fixture = new LinkedHashMap<>();
            fixture.put("reminders.enabled", "false");
            fixture.put("call.fajr.enabled", "true");
            fixture.put("call.fajr.mode", "adhan");
            fixture.put("call.fajr.offset", "0");
            fixture.put("call.fajr.before", "0");
            fixture.put("call.fajr.after", "0");
            original.changed(fixture).save(context);
            a = LiveUiCheck.launch(test);
            check(test, a);
        } finally {
            if (a != null) PhoneUiCheck.on(test, a::finish);
            original.save(context);
            PhoneAlarms.rebuild(context);
        }
    }

    static void check(Instrumentation test, MainActivity a) throws Exception {
        PhoneStore original = PhoneStore.read(a);
        try {
            PhoneUiCheck.on(test, () -> {
                Map<String,String> values = new LinkedHashMap<>();
                values.put("call.fajr.enabled", "true");
                for (String suffix : new String[]{"offset", "before", "after"}) values.put("call.fajr." + suffix, "0");
                a.phoneUi.save(values, false);
                a.phoneUi.open("fajr");
                for (String suffix : new String[]{"offset", "before", "after"})
                    a.body.findViewWithTag("phone.call.fajr." + suffix + ".plus").performClick();
                verify(a, "call.fajr.offset", 1);
                verify(a, "call.fajr.before", 1);
                verify(a, "call.fajr.after", 1);
                preview(a, "call.fajr.offset", 0, 0);
                preview(a, "call.fajr.before", 0, -1);
                preview(a, "call.fajr.after", 0, 1);
                a.body.findViewWithTag("phone.call.fajr.before.edit").performClick();
                EditText input = a.body.findViewWithTag("phone.call.fajr.before.input");
                input.setText("٧");
                verify(a, "call.fajr.before", 7);
                preview(a, "call.fajr.before", 0, -7);
                PhoneUiCheck.check(input == a.body.findViewWithTag("phone.call.fajr.before.input"),
                        "Typing replaced the active field");
                a.body.findViewWithTag("phone.call.fajr.before.edit").performClick();
                PhoneUiCheck.check(input == a.body.findViewWithTag("phone.call.fajr.before.input")
                                && input.getText().toString().equals("٧"),
                        "Tapping an active number restored its stale value");
                input.setText("9999");
                verify(a, "call.fajr.before", 7);
                preview(a, "call.fajr.before", 0, -7);
                PhoneUiCheck.check(input.getError() != null, "Out-of-range entry lacked validation");
                a.body.findViewWithTag("phone.call.fajr.after.plus").performClick();
                verify(a, "call.fajr.before", 7);
                verify(a, "call.fajr.after", 2);
                a.phoneUi.pending = "call.fajr.before";
                a.phoneUi.draft = "9";
                a.render();
                ((EditText) a.body.findViewWithTag("phone.call.fajr.before.input"))
                        .onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
                verify(a, "call.fajr.before", 9);
                a.phoneUi.open("default-audio");
                a.phoneUi.save("reminders.volume", "70");
                a.body.findViewWithTag("phone.reminders.volume.minus").performClick();
                a.phoneUi.save("reminders.enabled", "false");
                a.phoneUi.open("");
                PhoneUiCheck.check(a.body.findViewWithTag("phone.section.offsets") == null,
                        "Offsets should open from Prayer alerts");
                a.body.findViewWithTag("phone.section.audio").performClick();
                PhoneUiCheck.check(a.body.findViewWithTag("phone.section.offsets").performClick(),
                        "Offsets must open when prayer alerts are off");
                for (String prayer : PhoneStore.PRAYERS) {
                    String id = prayer.equals("sunrise") ? "prayer.sunrise-offset" : "call." + prayer + ".offset";
                    PhoneUiCheck.check(a.body.findViewWithTag("phone." + id + ".plus") != null,
                            "Missing shared adjustment for " + prayer);
                }
                a.body.findViewWithTag("phone.call.fajr.offset.minus").performClick();
                verify(a, "call.fajr.offset", 0);
                a.phoneUi.save("prayer.sunrise-offset", "0");
                a.body.findViewWithTag("phone.prayer.sunrise-offset.plus").performClick();
                verify(a, "reminders.volume", 65);
                verify(a, "prayer.sunrise-offset", 1);
                preview(a, "prayer.sunrise-offset", 1, 0);
                verify(a, "call.fajr.before", 9);
                PhoneUiCheck.check(a.getWindow().getDecorView().findViewWithTag("phone.prayer.sunrise-offset.save") == null,
                        "Step controls still require Done");
                resetOffsets(a);
                a.back();
                PhoneUiCheck.check(a.section.equals("audio"), "Back from offsets should return to Prayer alerts");
                a.phoneUi.open("fajr");
                preview(a, "call.fajr.offset", 0, 0);
                a.phoneUi.open("appearance");
                a.phoneUi.save("display.clock", "24");
                a.phoneUi.save("appearance.theme", "dusk");
                PhoneUiCheck.check(a.getWindow().getDecorView().findViewWithTag("appearance.apply") == null
                                && a.getWindow().getDecorView().findViewWithTag("appearance.cancel") == null,
                        "Appearance still requires page confirmation");
                a.back();
                PhoneUiCheck.check(!a.section.equals("appearance"), "Back did not leave Appearance");
                PhoneUiCheck.check(a.phoneUi.settings.value("display.clock").equals("24")
                                && a.phoneUi.settings.value("appearance.theme").equals("dusk"),
                        "Leaving Appearance discarded immediate changes");
            });
        } finally {
            original.save(a);
            PhoneAlarms.rebuild(a);
            PhoneUiCheck.on(test, a::render);
        }
    }

    private static void resetOffsets(MainActivity a) {
        Map<String, String> offsets = new LinkedHashMap<>();
        for (int i = 0; i < PhoneStore.PRAYERS.length; i++) {
            String prayer = PhoneStore.PRAYERS[i];
            String id = i == 1 ? "prayer.sunrise-offset" : "call." + prayer + ".offset";
            offsets.put(id, Integer.toString(i % 2 == 0 ? i + 2 : -i - 2));
        }
        Map<String, String> fixture = new LinkedHashMap<>(offsets);
        fixture.put("prayer.hijri-offset", "1");
        PhoneUiCheck.check(a.phoneUi.save(fixture, false), "Save nonzero adjustments for reset");
        Map<String, String> expected = new LinkedHashMap<>(a.phoneUi.settings.values);
        offsets.keySet().forEach(id -> expected.put(id, "0"));
        Button reset = a.body.findViewWithTag("phone.offsets.reset");
        PhoneUiCheck.check(reset != null && reset.getText().toString().equals(a.t("resetOffsets"))
                        && reset.performClick(), "Reset adjustments must be available while alerts are off");
        try {
            PhoneUiCheck.check(PhoneStore.read(a).values.equals(expected),
                    "Reset must clear all six offsets and preserve every other saved setting");
        } catch (Exception invalid) { throw new AssertionError(invalid); }
        int index = 0;
        for (String id : offsets.keySet()) preview(a, id, index++, 0);
    }

    private static void preview(MainActivity a, String id, int prayer, int minutes) {
        PhoneStore settings = a.phoneUi.settings;
        android.widget.TextView preview = a.body.findViewWithTag("phone." + id + ".preview");
        String expected = settings.locationReady
                ? a.phoneUi.time(settings.day(System.currentTimeMillis(), 0).times[prayer] + minutes * 60_000L)
                : "—";
        PhoneUiCheck.check(preview.getText().toString().equals(expected), "Incorrect time preview for " + id);
    }

    private static void verify(MainActivity a, String id, int expected) {
        try {
            PhoneUiCheck.check(PhoneStore.read(a).number(id) == expected,
                    "Switching numeric controls lost " + id + " without Done");
        } catch (Exception invalid) { throw new AssertionError(invalid); }
    }
}
