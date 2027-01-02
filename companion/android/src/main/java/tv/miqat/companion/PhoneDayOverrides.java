package tv.miqat.companion;

import android.content.res.ColorStateList;
import android.view.Gravity;
import android.widget.*;
import java.util.*;
import tv.miqat.companion.core.PhonePrayerRules;

/** A prayer's weekday overrides expand in place; defaults never copy between days. */
final class PhoneDayOverrides {
    private final MainActivity a;
    private final PhoneUi ui;

    PhoneDayOverrides(MainActivity a, PhoneUi ui) {
        this.a = a;
        this.ui = ui;
    }

    private void level(LinearLayout card, String day, String id, String label, int value, int cap) {
        var field = ui.data.controls.get(id);
        int step = field.optInt("step"), min = field.optInt("minimum") + step, max = field.optInt("maximum");
        String tag = "phone." + id;
        TextView title = a.views.text("", 16, a.ink);
        title.setGravity(Gravity.CENTER);
        title.setTextAlignment(android.view.View.TEXT_ALIGNMENT_CENTER);
        card.addView(title);
        LinearLayout track = a.views.horizontal(card);
        track.setBackground(a.views.background(a.ground, 24));
        Button minus = adjust(track, id, day, label, -step, value, min);
        SeekBar bar = new SeekBar(a);
        bar.setMin(min);
        bar.setMax(max);
        bar.setProgress(value);
        bar.setKeyProgressIncrement(step);
        bar.setProgressTintList(ColorStateList.valueOf(a.accent));
        bar.setThumbTintList(ColorStateList.valueOf(a.accent));
        bar.setContentDescription(day + " · " + label);
        bar.setTag(tag + ".edit");
        track.addView(bar, new LinearLayout.LayoutParams(0, a.views.dp(52), 1));
        Button plus = adjust(track, id, day, label, step, value, max);
        title.setText(String.join(" · ", label, ui.digits(value + "%")));
        if (cap > 0) card.addView(a.views.text(String.format(ui.locale(), a.t("phone_seconds"),
                ui.digits(Integer.toString(cap))), 14, a.muted));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean dragging;

            public void onProgressChanged(SeekBar slider, int progress, boolean user) {
                int current = Math.round((float) progress / step) * step;
                title.setText(String.join(" · ", label, ui.digits(current + "%")));
                minus.setEnabled(current > min);
                plus.setEnabled(current < max);
                if (user && !dragging) ui.save(id, Integer.toString(current));
            }

            public void onStartTrackingTouch(SeekBar slider) { dragging = true; }

            public void onStopTrackingTouch(SeekBar slider) {
                dragging = false;
                ui.save(id, Integer.toString(Math.round((float) slider.getProgress() / step) * step));
            }
        });
    }

    private Button adjust(LinearLayout row, String id, String day, String label, int step, int value, int bound) {
        Button button = a.views.button(row, step < 0 ? "−" : "+",
                () -> ui.save(id, Integer.toString(value + step)));
        a.views.square(button);
        button.setTextSize(22);
        button.setEnabled(value != bound);
        button.setTag("phone." + id + (step < 0 ? ".minus" : ".plus"));
        button.setContentDescription(day + " · " + a.t(step < 0 ? "decrease" : "increase")
                + " " + label + " · " + ui.digits(value + "%"));
        return button;
    }

    void render(String prayer) throws Exception {
        int index = Arrays.asList(PhoneStore.PRAYERS).indexOf(prayer);
        if (index < 0 || index == 1) throw new IllegalArgumentException();
        a.body.addView(a.views.heading(ui.data.prayerName(index, a.ar)));
        String[] names = new java.text.DateFormatSymbols(ui.locale()).getWeekdays();
        for (int n = 0; n < 7; n++) {
            int day = ui.settings.weekdayAt(n);
            String base = "call." + prayer + ".", tag = "phone.day." + day;
            String sound = base + "day-" + day + "-sound", vibrate = base + "day-" + day + "-vibrate";
            List<String> modes = ui.data.options(ui.data.controls.get(sound));
            modes.remove("inherit");
            boolean overridden = !ui.settings.value(sound).equals("inherit");
            LinearLayout card = a.views.card(a.body);
            card.setPadding(a.views.dp(12), a.views.dp(8), a.views.dp(12), a.views.dp(8));
            ((LinearLayout.LayoutParams)card.getLayoutParams()).bottomMargin = a.views.dp(8);
            a.views.toggle(card, names[day + 1], overridden, enabled -> {
                Map<String, String> changed = new LinkedHashMap<>();
                String mode = ui.settings.value(base + "mode");
                changed.put(sound, enabled ? PhonePrayerRules.INSTANCE.defaultWeekdaySound(mode, modes) : "inherit");
                if (enabled) changed.put(vibrate, Boolean.toString(ui.settings.vibrate(index)));
                ui.save(changed, false);
            }).setTag(tag);
            if (!overridden) continue;
            android.graphics.drawable.GradientDrawable frame = a.views.background(a.surface, 22);
            frame.setStroke(a.views.dp(1), a.accent);
            card.setBackground(frame);
            List<Choices.Option> choices = new ArrayList<>();
            for (String mode : modes)
                choices.add(new Choices.Option(mode, a.t("phone_" + mode)));
            a.views.segmentedChoices(card, tag + ".sound", choices, ui.settings.value(sound),
                    selected -> ui.save(sound, selected));
            if ("adhan".equals(ui.settings.value(sound))) {
                String key = base + "day-" + day;
                String volume = key + "-volume", length = key + "-length-percent";
                var audio = ui.settings.audio(index, day);
                String name = names[day + 1];
                level(card, name, volume, a.t("appVolume"), audio.getVolume(), 0);
                level(card, name, length, a.t("phone_length"), audio.getPercent(), audio.getDuration());
                if (!ui.settings.value(volume).equals(ui.data.defaults.get(volume))
                        || !ui.settings.value(length).equals(ui.data.defaults.get(length)))
                    a.views.button(card, a.t("phone_use_defaults"), () -> ui.save(Map.of(
                            volume, ui.data.defaults.get(volume), length, ui.data.defaults.get(length)), false))
                            .setTag(tag + ".defaults");
            }
            a.views.toggle(card, a.t("phone_vibrate"), ui.settings.vibrateOnDay(index, day),
                    enabled -> ui.save(vibrate, Boolean.toString(enabled))).setTag(tag + ".vibrate");
        }
        if (!ui.settings.prayerEnabled(index)) {
            a.views.disableContent(a.body);
            a.body.setAlpha(.38f);
        }
    }
}
