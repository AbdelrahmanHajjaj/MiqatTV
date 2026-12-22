package tv.miqat.companion;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.RippleDrawable;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import tv.miqat.ui.AndroidUiBinding.Widget;

final class PhoneRadioUi {
    private final MainActivity a;
    private final PhoneData data;
    AlertDialog popup;
    private Button homeControl, control;
    private TextView station, status;
    private View stationRow;

    PhoneRadioUi(MainActivity a, PhoneData data) {
        this.a = a;
        this.data = data;
    }

    void addHomeControls(LinearLayout toolbar) {
        a.views.iconButton(toolbar, "radio", a.t("phone_radio"), this::show)
                .setTag("phone.radio.open");
        homeControl = a.views.iconButton(toolbar, "play", "", this::toggle);
        homeControl.setTag("phone.radio.quick");
        refresh();
    }

    void show() {
        if (popup != null) return;
        LinearLayout body = a.views.column();
        body.setTag("radio.popup");
        body.setLayoutDirection(a.ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        body.setPadding(a.views.dp(20), a.views.dp(14), a.views.dp(20), a.views.dp(16));
        LinearLayout title = a.views.horizontal(body);
        android.widget.ImageView emblem = new android.widget.ImageView(a);
        emblem.setImageDrawable(Icons.get(a, "radio", a.accent));
        emblem.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams mark = new LinearLayout.LayoutParams(a.views.dp(32), a.views.dp(32));
        mark.setMarginEnd(a.views.dp(10));
        title.addView(emblem, mark);
        TextView heading = a.views.text(a.t("phone_radio"), 21, a.ink);
        heading.setTypeface(a.heading);
        title.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        a.views.iconButton(title, "close", a.t("done"), this::dismiss).setTag("radio.close");
        player(body);
        String resumeId = PhoneControls.id("radio.resume", Widget.SWITCH);
        a.views.toggle(body, a.t("phone_radio_resume_after_adhan"), PhoneRadio.resumeAfterAdhan(a),
                enabled -> PhoneRadio.setResumeAfterAdhan(a, enabled)).setTag(resumeId);
        popup = a.views.dialog().setView(body).create();
        popup.setOnDismissListener(ignored -> {
            popup = null;
            control = null;
            station = null;
            status = null;
            stationRow = null;
        });
        refresh();
        popup.show();
    }

    /** One card: the only transport button, then the station with its live state. */
    private void player(LinearLayout body) {
        LinearLayout card = a.views.horizontal(body);
        card.setBackground(a.views.background(a.ground, 22));
        card.setPaddingRelative(a.views.dp(12), a.views.dp(12), a.views.dp(6), a.views.dp(12));
        LinearLayout.LayoutParams size = (LinearLayout.LayoutParams) card.getLayoutParams();
        size.topMargin = a.views.dp(12);
        size.bottomMargin = a.views.dp(8);
        control = a.views.iconButton(card, "play", "", this::toggle);
        LinearLayout.LayoutParams disc = new LinearLayout.LayoutParams(a.views.dp(56), a.views.dp(56));
        disc.setMarginEnd(a.views.dp(8));
        control.setLayoutParams(disc);
        control.setForegroundTintList(ColorStateList.valueOf(a.ground));
        control.setBackground(new RippleDrawable(
                ColorStateList.valueOf((a.ground & 0xffffff) | 0x33000000), a.views.background(a.accent, 28), null));

        LinearLayout row = a.views.horizontal(card);
        row.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        row.setMinimumHeight(a.views.dp(56));
        row.setPaddingRelative(a.views.dp(8), 0, a.views.dp(6), 0);
        row.setBackground(new RippleDrawable(ColorStateList.valueOf((a.accent & 0xffffff) | 0x22000000),
                null, a.views.background(android.graphics.Color.WHITE, 16)));
        row.setFocusable(true);
        row.setOnClickListener(view -> pickStation());
        row.setTag(PhoneControls.id("radio.station", Widget.LIST));
        stationRow = row;
        LinearLayout labels = a.views.column();
        row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        station = a.views.text("", 15, a.ink);
        station.setTypeface(a.regular, android.graphics.Typeface.BOLD);
        station.setPadding(0, 0, 0, a.views.dp(2));
        station.setMaxLines(2);
        station.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(station);
        status = a.views.text("", 12, a.muted);
        status.setPadding(0, 0, 0, 0);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setTag("radio.status");
        labels.addView(status);
        android.widget.ImageView arrow = new android.widget.ImageView(a);
        arrow.setImageDrawable(Icons.get(a, "back", a.accent));
        arrow.setRotation(a.ar ? 0 : 180);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(arrow, new LinearLayout.LayoutParams(a.views.dp(20), a.views.dp(20)));
    }

    void dismiss() {
        if (popup != null) popup.dismiss();
    }

    void refresh() {
        boolean running = PhoneRadio.requested();
        if (homeControl != null) {
            homeControl.setVisibility(PhoneRadio.hasSession() ? View.VISIBLE : View.GONE);
            updateControl(homeControl, running, a.barAccent);
        }
        if (popup == null) return;
        String name = PhoneRadio.stationName(data.station(selected()), a.ar);
        String message = PhoneRadio.status();
        station.setText(name);
        stationRow.setContentDescription(label("radio.station") + ", " + name);
        status.setText(a.t(message.isEmpty() ? "phone_radio_stopped" : message));
        status.setTextColor(running ? a.accent : a.muted);
        control.setTag(running ? PhoneControls.id("radio.stop", Widget.BUTTON) : PhoneControls.id("radio.play", Widget.BUTTON));
        updateControl(control, running, a.ground);
    }

    private void updateControl(Button button, boolean running, int tint) {
        String description = running ? label("radio.stop")
                : PhoneRadio.notifications(a) ? label("radio.play") : a.t("phone_radio_allow_notifications");
        button.setContentDescription(description);
        button.setTooltipText(description);
        button.setForeground(Icons.get(a, running ? "stop" : "play", tint));
        button.setEnabled(running || !PhonePlayback.playing());
    }

    private String label(String id) {
        return a.t(data.actionLabel(id));
    }

    private String selected() {
        return PhoneRadio.selected(a, data);
    }

    private void pickStation() {
        List<Choices.Option> stations = new ArrayList<>();
        for (int i = 0; i < data.stations.length(); i++) {
            JSONObject option = data.stations.optJSONObject(i);
            stations.add(new Choices.Option(option.optString("id"), PhoneRadio.stationName(option, a.ar)));
        }
        a.phoneUi.picker(label("radio.station"), stations, selected(), id -> {
            if (selected().equals(id)) return;
            a.prefs().edit().putString(PhoneRadio.STATION_PREFERENCE, id).apply();
            PhoneRadio.stop();
            refresh();
        });
    }

    private void toggle() {
        if (PhoneRadio.requested()) PhoneRadio.stop();
        else playSelected();
    }

    private void playSelected() {
        if (!PhoneRadio.notifications(a)) {
            a.startActivity(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, a.getPackageName())
                    .putExtra(Settings.EXTRA_CHANNEL_ID, PhoneRadio.CHANNEL));
        } else if (!PhonePlayback.playing()) {
            a.startService(new Intent(a, PhoneRadio.class).putExtra("station", selected()));
        }
    }
}
