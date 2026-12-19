package tv.miqat.companion;

import android.content.Intent;
import android.os.Bundle;
import android.widget.*;

import org.json.*;
import tv.miqat.companion.lan.LanClient;
import tv.miqat.companion.lan.Pairing;

/** One entry journey for installation and pairing; transports keep their own guards. */
final class TvSetup {
    static final int REQUEST_SETUP = 72;
    static final int REQUEST_MANAGE_APPS = 83;
    private final MainActivity a;
    private String platform = "";
    String targetHost;
    String targetPin;
    String targetGrant;
    String channel = "production";
    private int step;
    private boolean local;

    TvSetup(MainActivity activity) {
        a = activity;
    }

    void restore(Bundle state) {
        platform = state.getString("setup-platform", "");
        targetHost = state.getString("setup-target-host");
        targetPin = state.getString("setup-target-pin");
        targetGrant = state.getString("setup-target-grant");
        channel = "staging".equals(state.getString("setup-channel")) ? "staging" : "production";
        step = Math.max(0, Math.min(1, state.getInt("setup-step")));
        if (!(platform.equals("android") || platform.equals("lg"))) {
            platform = "";
            step = 0;
        }
        local = state.getBoolean("setup-local");
    }

    void save(Bundle state) {
        state.putString("setup-platform", platform);
        state.putString("setup-target-host", targetHost);
        state.putString("setup-target-pin", targetPin);
        state.putString("setup-target-grant", targetGrant);
        state.putString("setup-channel", channel);
        state.putInt("setup-step", step);
        state.putBoolean("setup-local", local);
    }

    void open() {
        step = 0;
        platform = "";
        targetHost = null;
        targetPin = null;
        targetGrant = null;
        channel = "production";
        local = false;
        a.navigate("tv-setup");
    }

    void back() {
        if (targetPin != null) {
            LanTv selected = a.real();
            if (selected == null || !targetPin.equals(selected.phone.pin)) a.navigate("tvs");
            else if (!Pairing.equal(targetGrant, selected.grantKey)) a.navigate("pair");
            else a.tvUpdates.backFromGuide(channel, targetGrant);
        } else if (step == 0) a.navigate("tvs");
        else {
            step = 0;
            a.navigate("tv-setup");
        }
    }

    String locationKey() {
        return "tv-setup:" + platform + ":" + step + ":" + local;
    }

    void render() {
        if (step == 0) {
            platforms();
            return;
        }
        guide();
        source();
    }

    void openPlatform(String id, Phones.Phone paired, String sourceChannel, boolean localSource) {
        if (paired != null && "android".equals(id)) {
            a.tvUpdates.open();
            return;
        }
        String host = paired == null ? null : java.net.URI.create(paired.url).getHost();
        String pin = paired == null ? null : paired.pin;
        boolean targetChanged = !platform.equals(id) || !java.util.Objects.equals(targetHost, host)
                || !java.util.Objects.equals(targetPin, pin);
        if (targetChanged || paired != null) {
            local = localSource;
            channel = sourceChannel;
        }
        platform = id;
        targetHost = host;
        targetPin = pin;
        targetGrant = paired == null ? null : paired.grantKey();
        step = 1;
        if (id.equals("lg")) {
            if (a.lgSetup != null) a.lgSetup.close();
            a.lgSetup = new LgSetup(a, channel, local);
            a.navigate("lg-setup");
        } else a.navigate("tv-setup");
    }

    void withVerifiedTarget(String host, Runnable next) {
        withVerifiedTarget(host, verified -> next.run());
    }

    void withVerifiedTarget(String host, java.util.function.Consumer<String> next) {
        if (targetHost == null) {
            next.accept(null);
            return;
        }
        String page = a.page;
        String pin = targetPin;
        String profile = platform;
        String selectedHost = targetHost;
        String selectedGrant = targetGrant;
        a.network(() -> {
            if (!selectedHost.equals(host)) throw new LanClient.PairingRejected("TV setup address changed");
            LanTv.verifySetupTarget(a, a.phones, pin, host, profile, selectedGrant);
            return selectedGrant;
        }, verified -> {
            if (a.page.equals(page) && selectedHost.equals(targetHost) && java.util.Objects.equals(pin, targetPin)
                    && java.util.Objects.equals(selectedGrant, targetGrant)) {
                next.accept(verified);
            }
        }, failure -> {
            if (!a.page.equals(page) || !selectedHost.equals(targetHost) || !java.util.Objects.equals(pin, targetPin)
                    || !java.util.Objects.equals(selectedGrant, targetGrant)) return;
            if (LanTv.isPairingRejected(failure)) a.navigate("pair");
            else {
                a.render();
                a.notice("disconnected");
            }
        });
    }

    private void platforms() {
        JSONArray platforms = a.catalog.data.optJSONArray("setupPlatforms");
        for (int i = 0; i < platforms.length(); i++) {
            JSONObject item = platforms.optJSONObject(i);
            String id = item.optString("id");
            if (!(id.equals("android") || id.equals("lg")) || item.isNull("setup")) continue;
            LinearLayout row =
                    a.views.navigationRow(
                            a.body,
                            "tv",
                            a.catalog.label(item, a.ar),
                            "",
                            () -> openPlatform(id, null, "production", false));
            row.setTag("setup.platform." + id);
            row.setContentDescription(a.catalog.label(item, a.ar));
        }
    }

    void lgGuide() {
        platform = "lg";
        step = 1;
        guide();
        source();
    }

    private void guide() {
        if (targetHost == null) a.views.button(a.body, a.t("tv_already"), () -> a.navigate("pair")).setTag("setup.pair");
        boolean paired = targetHost != null;
        String steps = platform.equals("android")
                ? "tv_android_steps"
                : (paired ? "tv_lg_paired_steps" : "tv_lg_steps");
        a.views.numberedSteps(a.body, a.t(steps), "setup.instruction");
    }

    void footer(LinearLayout shell) {
        if (step == 0 || local) return;
        a.views
                .primaryAction(a.views.actionBar(shell), a.t("tv_continue"), this::proceed)
                .setTag("setup.continue");
    }

    private void updateSource() {
        if (platform.equals("lg") && a.lgSetup != null) a.lgSetup.source(channel, local);
        a.render();
    }

    private void source() {
        LinearLayout heading = a.views.horizontal(a.body);
        TextView title = a.views.text(a.t("tv_source"), 14, a.muted);
        heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        a.views
                .iconButton(
                        heading,
                        "gear",
                        a.t("phone_advanced"),
                        () -> {
                            local = !local;
                            updateSource();
                        })
                .setTag("setup.advanced");
        if (local) {
            a.body.addView(
                    a.views.text(
                            a.t("tv_local") + " · " + (platform.equals("android") ? "APK" : "IPK"),
                            16,
                            a.ink));
            a.views.button(a.body, a.t("tv_local"), this::chooseFile).setTag("setup.local");
            a.views.button(
                    a.body,
                    a.t("tv_public"),
                    () -> {
                        local = false;
                        updateSource();
                    });
            return;
        }
        java.util.List<Choices.Option> channels = new java.util.ArrayList<>();
        for (String id : new String[] {"production", "staging"})
            channels.add(new Choices.Option(id, a.t("tv_channel_" + id)));
        a.views.segmentedChoices(
                a.body,
                "setup.channel",
                channels,
                channel,
                selected -> {
                    channel = selected;
                    updateSource();
                });
    }

    private void proceed() {
        if (platform.equals("android"))
            a.startActivityForResult(
                    new Intent(a, SetupActivity.class)
                            .putExtra("release-channel", channel)
                            .putExtra("prepared", true),
                    REQUEST_SETUP);
        else {
            a.lgSetup = new LgSetup(a, channel, local);
            a.navigate("lg-setup");
        }
    }

    private void chooseFile() {
        if (platform.equals("android"))
            a.startActivityForResult(
                    new Intent(a, SetupActivity.class)
                            .putExtra("choose-local", true)
                            .putExtra("prepared", true),
                    REQUEST_SETUP);
        else {
            if (a.lgSetup == null) a.lgSetup = new LgSetup(a, channel, local);
            a.lgSetup.source(channel, local);
            a.startActivityForResult(
                    new Intent(Intent.ACTION_OPEN_DOCUMENT)
                            .setType("*/*")
                            .addCategory(Intent.CATEGORY_OPENABLE),
                    73);
        }
    }
}
