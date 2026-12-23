package tv.miqat.companion;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.io.IOException;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;
import tv.miqat.installer.PublicRelease;

/** Asks a paired Android TV to update itself and follows it until the new version answers. */
final class AndroidTvUpdateNow {
    private static final String TAG = "MiqatTvUpdateNow";
    private static final long POLL_MS = 2_000;
    /** The TV leaves the network while Android installs, or while someone approves on its screen. */
    private static final long INSTALL_WAIT_MS = 3 * 60_000, LOST_WAIT_MS = 30_000;

    private record Seen(String version, long code, boolean updates, String state, int percent) {
        boolean active() {
            return switch (state) {
                case "checking", "waiting", "downloading", "verifying", "installing", "approval" -> true;
                default -> false;
            };
        }
        boolean installing() { return active() && !state.equals("checking") && !state.equals("waiting"); }
    }
    private record Available(String version, long code) {}

    private final MainActivity a;
    private final Handler clock = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::poll;
    private String channel = "production";
    private int generation;
    private boolean started, loading, running, polling;
    private Seen seen;
    private Available available;
    private long before, quietSince;
    private String outcome = "";
    private TextView message;
    private ProgressBar bar;

    AndroidTvUpdateNow(MainActivity activity) { a = activity; }

    /** Forget what was read. The next render reads the TV and the release again. */
    void reset() {
        generation++;
        clock.removeCallbacks(poll);
        started = loading = running = polling = false;
        seen = null;
        available = null;
        outcome = "";
    }

    void pause() {
        clock.removeCallbacks(poll);
        if (polling) {
            generation++;
            polling = false;
        }
    }

    boolean running() { return running; }

    void render(LanTv target, String selected) {
        if (!channel.equals(selected) && !running) {
            reset();
            channel = selected;
        }
        if (!started) load(target);
        LinearLayout card = a.views.card(a.body);
        TextView installed = a.views.text(seen == null ? a.t(loading ? "loading_controls" : "tv_reopen_miqat")
                : a.t("tv_update_on_tv") + " \u2066" + seen.version + "\u2069", 16, a.ink);
        installed.setTag("tv.update.installed");
        card.addView(installed);
        if (available != null) {
            TextView latest = a.views.text(a.t(current() ? "tv_sync_current_item" : "aboutNewUpdate")
                    + (current() ? "" : " \u2066" + available.version + "\u2069"), 14, current() ? a.muted : a.accent);
            latest.setTag("tv.update.available");
            card.addView(latest);
        }
        message = a.views.text("", 15, a.accent);
        message.setTag("tv.update.status");
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        bar = null;
        if (running) {
            bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
            bar.setProgressTintList(android.content.res.ColorStateList.valueOf(a.accent));
            bar.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(a.accent));
            card.addView(message);
            card.addView(bar, new LinearLayout.LayoutParams(-1, a.views.dp(6)));
            progress();
            if (!polling) schedule();
        } else if (!outcome.isEmpty()) {
            message.setText(a.t(outcome));
            card.addView(message);
        }
    }

    /** The main action. An older TV cannot be told to update, so it says how instead. */
    void action(LanTv target) {
        if (running) return;
        if (seen == null) {
            if (!loading) a.views.button(a.body, a.t("refresh"), () -> {
                reset();
                a.render();
            }).setTag("tv.update.refresh");
        } else if (current()) {
            return;
        } else if (!seen.updates) {
            TextView old = a.views.text(a.t(seen.code > 0 ? "tv_update_store" : "tv_update_old_tv"), 14, a.muted);
            old.setTag("tv.update.old");
            a.body.addView(old);
        } else {
            a.views.primaryAction(a.body, a.t("tv_update_now"), () -> start(target)).setTag("tv.update.now");
            a.body.addView(a.views.text(a.t("tv_update_now_info"), 13, a.muted));
        }
    }

    private boolean current() {
        if (seen == null || available == null) return false;
        return seen.code > 0 ? available.code <= seen.code : channel.equals("production") && available.version.equals(seen.version);
    }

    private void load(LanTv target) {
        started = loading = true;
        String selected = channel;
        background(() -> read(target), found -> {
            loading = false;
            seen = found;
            running = found.active();
            quietSince = SystemClock.elapsedRealtime();
            before = found.code;
            a.render();
        }, failure -> {
            loading = false;
            a.render();
        });
        background(() -> {
            PublicRelease.Asset release = PublicRelease.latest(false, selected);
            return new Available(release.version(), release.code());
        }, found -> {
            available = found;
            a.render();
        }, failure -> {});
    }

    private static Seen read(LanTv target) throws Exception {
        String version = target.installedVersion();
        JSONObject remote = target.readRemote();
        JSONArray commands = remote.getJSONArray("commands");
        boolean updates = false;
        for (int i = 0; i < commands.length(); i++) if (commands.getString(i).equals("about.update-staging")) updates = true;
        JSONObject update = remote.optJSONObject("update");
        if (update == null) return new Seen(version, 0, false, "idle", -1);
        return new Seen(version, update.getLong("installed"), updates, update.getString("state"), update.getInt("percent"));
    }

    private void start(LanTv target) {
        if (running || seen == null) return;
        running = true;
        outcome = "";
        before = seen.code;
        quietSince = SystemClock.elapsedRealtime();
        seen = new Seen(seen.version, seen.code, true, "checking", -1);
        String command = channel.equals("staging") ? "about.update-staging" : "about.check-updates";
        polling = true;
        background(() -> target.command(command, "").getString("status"), result -> {
            polling = false;
            if (result.equals("unavailable")) finish("tv_update_store");
            else schedule();
        }, failure -> {
            polling = false;
            finish("tv_reopen_miqat");
        });
        a.render();
    }

    private void schedule() {
        clock.removeCallbacks(poll);
        clock.postDelayed(poll, POLL_MS);
    }

    private void poll() {
        LanTv target = a.real();
        if (!running || polling || target == null || !a.page.equals("updates")) return;
        polling = true;
        background(() -> read(target), found -> {
            polling = false;
            long now = SystemClock.elapsedRealtime();
            if (found.code > before) {
                seen = found;
                finish("tv_update_installed");
                return;
            }
            String ended = switch (found.state) {
                case "current" -> "tv_sync_current_item";
                case "cancelled" -> "tv_update_cancelled";
                case "failed" -> "tv_update_failed";
                // A moment before the TV opens its update page, or after a restart that installed nothing.
                case "idle" -> now - quietSince > LOST_WAIT_MS ? "tv_update_lost" : "";
                default -> "";
            };
            if (found.active()) {
                seen = found;
                quietSince = now;
            }
            if (!ended.isEmpty()) {
                seen = found;
                finish(ended);
                return;
            }
            progress();
            schedule();
        }, failure -> {
            polling = false;
            long lost = SystemClock.elapsedRealtime() - quietSince;
            if (LanTv.isPairingRejected(failure)) finish("pairing_rejected");
            else if (lost > (seen.installing() ? INSTALL_WAIT_MS : LOST_WAIT_MS)) finish("tv_update_lost");
            else schedule();
        });
    }

    private void finish(String result) {
        running = false;
        outcome = result;
        clock.removeCallbacks(poll);
        a.render();
    }

    private void progress() {
        if (bar == null || seen == null) return;
        String label = a.t(switch (seen.state) {
            case "waiting" -> "tv_update_waiting";
            case "downloading" -> "aboutDownloadingUpdate";
            case "verifying" -> "aboutVerifyingUpdate";
            case "installing" -> "tv_update_installing";
            case "approval" -> "tv_update_approve";
            default -> "aboutCheckingUpdates";
        });
        boolean measured = seen.percent >= 0;
        String text = measured ? String.join(" · ", label, NumberFormat
                .getPercentInstance(a.ar ? Locale.forLanguageTag("ar") : Locale.ENGLISH).format(seen.percent / 100d)) : label;
        if (!text.contentEquals(message.getText())) message.setText(text);
        bar.setIndeterminate(!measured && a.views.motionEnabled());
        if (measured) bar.setProgress(seen.percent);
        else if (!a.views.motionEnabled()) bar.setProgress(50);
    }

    /** These reads never lock the page, unlike the file and LG steps. */
    private <T> void background(Callable<T> task, Consumer<T> done, Consumer<Exception> failed) {
        int current = generation;
        a.io.submit(() -> {
            try {
                T result = task.call();
                a.runOnUiThread(() -> { if (current == generation && !a.isDestroyed()) done.accept(result); });
            } catch (Exception failure) {
                Log.w(TAG, "TV update step failed", PhoneFailure.redact(failure));
                if (failure instanceof IOException && Thread.currentThread().isInterrupted()) return;
                a.runOnUiThread(() -> { if (current == generation && !a.isDestroyed()) failed.accept(failure); });
            }
        });
    }
}
