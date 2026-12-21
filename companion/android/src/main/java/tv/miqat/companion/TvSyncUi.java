package tv.miqat.companion;

import android.util.Log;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.*;

import tv.miqat.companion.core.*;
import tv.miqat.installer.InstallerPalette;
import tv.miqat.installer.Timeline;

/** Foreground phone-to-TV sync selection and its installation-style timeline. */
final class TvSyncUi {
    private static final String TAG = "MiqatTvSyncUi";
    private final MainActivity a;
    private TvSyncProgress runningSync;
    private TvSyncProgressSnapshot syncProgress;
    private String syncTv = "";
    private Timeline syncTimeline;
    private TextView syncPercent;
    private List<TvSyncProgressRow> displayedSyncRows = Collections.emptyList();

    TvSyncUi(MainActivity activity) {
        a = activity;
    }

    void hide() {
        syncTimeline = null;
        syncPercent = null;
    }

    void render(LanTv tv) {
        if (tv.peerMessage != null) {
            a.body.addView(a.views.text(a.t(tv.peerMessage), 14, a.accent));
            return;
        }
        String key = "sync-categories-" + tv.key;
        Set<String> selected = new LinkedHashSet<>(a.prefs().getStringSet(key,
                new LinkedHashSet<>(TvSync.INSTANCE.getDefaults())));
        syncTimeline = null;
        syncPercent = null;
        if (tv.grantKey.equals(syncTv) && syncProgress != null) {
            LinearLayout header = a.views.horizontal(a.body);
            TextView title = a.views.heading(a.t("tv_sync_progress"));
            title.setTag("tv.sync.progress-title");
            header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            syncPercent = a.views.text("", 16, a.accent);
            syncPercent.setTag("tv.sync.percent");
            LinearLayout.LayoutParams percentSize = new LinearLayout.LayoutParams(-2, -2);
            percentSize.setMarginStart(a.views.dp(12));
            header.addView(syncPercent, percentSize);
            InstallerPalette palette = new InstallerPalette(a.ground, a.surface, a.color("lapis-700"),
                    a.accent, a.color("gold-200"), a.ink, a.muted);
            String[] labels = syncProgress.getRows().stream().map(row -> a.t("tv_sync_" + row.getId()))
                    .toArray(String[]::new);
            syncTimeline = new Timeline(a, palette, a.views::motionEnabled, labels);
            syncTimeline.setTag("tv.sync.timeline");
            LinearLayout.LayoutParams timelineSize = new LinearLayout.LayoutParams(-1, -2);
            timelineSize.bottomMargin = a.views.dp(12);
            a.body.addView(syncTimeline, timelineSize);
            displayedSyncRows = Collections.emptyList();
            updateSyncView();
            if (a.networkBusy) return;
        }
        LinearLayout group = a.views.navigationGroup(a.body);
        Button now = a.views.button(a.body, a.t("tv_sync_now"),
                () -> syncPhone(tv, new ArrayList<>(selected)));
        for (String category : TvSync.INSTANCE.getCategories()) {
            Switch toggle = a.views.toggle(group, a.t("tv_sync_" + category), selected.contains(category), enabled -> {
                if (enabled) selected.add(category);
                else selected.remove(category);
                a.prefs().edit().putStringSet(key, new LinkedHashSet<>(selected)).apply();
                now.setEnabled(!selected.isEmpty() && !a.networkBusy);
            });
            toggle.setPaddingRelative(a.views.dp(16), a.views.dp(6), a.views.dp(16), a.views.dp(6));
            toggle.setSwitchPadding(a.views.dp(12));
            toggle.setTag("tv.sync." + category);
        }
        now.setEnabled(!selected.isEmpty() && !a.networkBusy);
        now.setTag("tv.sync.now");
    }

    private void updateSyncView() {
        if (syncTimeline == null) return;
        syncPercent.setText(syncValue(syncProgress.getPercent()));
        List<TvSyncProgressRow> rows = syncProgress.getRows();
        for (int i = 0; i < rows.size(); i++) {
            TvSyncProgressRow row = rows.get(i);
            if (i < displayedSyncRows.size() && row.equals(displayedSyncRows.get(i))) continue;
            syncTimeline.set(i, Timeline.State.valueOf(row.getState().name()));
            Integer percent = row.getPercent();
            if (percent != null) syncTimeline.progress(i, percent);
            String note = row.getMessage().isEmpty() ? null : a.t(row.getMessage());
            syncTimeline.note(i, percent == null ? note : note + " · " + syncValue(percent));
        }
        displayedSyncRows = rows;
    }

    private String syncValue(int percent) {
        String value = percent + "%";
        return a.phoneUi.settings == null ? value : a.phoneUi.digits(value);
    }

    private void syncProgress(LanTv tv, TvSyncProgress progress) {
        TvSyncProgressSnapshot report = progress.snapshot();
        a.runOnUiThread(() -> {
            if (a.isDestroyed() || runningSync != progress || a.real() != tv) return;
            syncProgress = report;
            updateSyncView();
        });
    }

    private void syncPhone(LanTv tv, List<String> categories) {
        if (a.real() != tv || a.networkBusy) return;
        Map<String, String> phoneValues = new LinkedHashMap<>();
        Map<String, java.io.File> recordings = new LinkedHashMap<>();
        Set<String> expectedRecordings = new LinkedHashSet<>();
        try {
            PhoneStore phone = PhoneStore.read(a);
            String location = phone.value("prayer.location");
            String city = PhoneStore.detectedCityId(location);
            if (phone.locationReady && !city.equals("custom") && !city.equals("detected"))
                phoneValues.put("prayer.location", city);
            phoneValues.put("prayer.method", tv.phone.profile.equals("android")
                    ? phone.value("prayer.method") : phone.effectiveMethod.name());
            for (String id : new String[] {"prayer.asr", "reminders.voice",
                    "reminders.volume", "appearance.theme",
                    "display.clock", "display.digits", "display.size"}) phoneValues.put(id, phone.value(id));
            phoneValues.put("appearance.background", phone.background());
            phoneValues.put("prayer.hijri", phone.value("prayer.hijri-offset"));
            phoneValues.put("appearance.sky-motion", phone.value("appearance.sky-motion"));
            phoneValues.put("appearance.prayer-glow", phone.value("appearance.prayer-glow"));
            phoneValues.put("appearance.reduce-motion", phone.value("display.reduce-motion"));
            phoneValues.put("reminders.adhan", Boolean.toString(phone.enabled));
            phoneValues.put("reminders.fajr-voice", phone.voice(0));
            if (categories.contains("custom")) {
                for (String id : new String[]{"reminders.voice", "reminders.fajr-voice"}) {
                    if (!"custom".equals(phoneValues.get(id))) continue;
                    expectedRecordings.add(id);
                    boolean defaults = id.equals("reminders.voice") || phone.value("call.fajr.voice").equals("inherit");
                    try { recordings.put(id, PhoneAudio.file(a, phone, 0, defaults)); }
                    catch (java.io.IOException unavailable) { Log.w(TAG, "Sync slot unavailable", unavailable); }
                }
            }
            phoneValues.put("display.language", a.prefs().getString("language", "system"));
            phoneValues.put("radio.station", PhoneRadio.selected(a, phone.data));
            for (int i = 0; i < PhoneStore.PRAYERS.length; i++) {
                String prayer = PhoneStore.PRAYERS[i];
                phoneValues.put("offsets." + prayer, Integer.toString(phone.offsets[i]));
                if (i != 1) phoneValues.put("prayer.adhan-" + prayer,
                        Boolean.toString(phone.enabled && phone.prayerEnabled(i) && phone.modes[i] == 2));
            }
        } catch (Exception invalid) {
            Log.e(TAG, "Sync settings failed", invalid);
            a.notice("phone_settings_failed");
            return;
        }
        TvSyncProgress progress = new TvSyncProgress(categories);
        runningSync = progress;
        syncTv = tv.grantKey;
        syncProgress = progress.snapshot();
        a.network(() -> {
            if (!tv.connect()) throw new java.io.IOException("TV unavailable");
            SettingsSnapshot current = tv.read();
            Map<String, List<String>> choices = new LinkedHashMap<>();
            for (SettingSpec spec : tv.getSpecs()) {
                if (spec.getKind().equals("choice")) choices.put(spec.getId(), spec.getOptions());
            }
            List<String> uploads = tv.customAdhanSync ? new ArrayList<>(recordings.keySet()) : Collections.emptyList();
            TvSync.Result patch = TvSync.INSTANCE.patch(categories, phoneValues, current.getValues(), choices,
                    tv.customSlots, uploads);
            progress.settingsRead(patch);
            syncProgress(tv, progress);
            SaveResult result = patch.getChanges().isEmpty()
                    ? new SaveResult("saved", current, Collections.emptyList())
                    : tv.apply(current.getValues(), patch.getChanges());
            if (!result.getStatus().equals("saved")) {
                progress.settingsRejected(result.getStatus());
                return result.getSnapshot();
            }
            progress.settingsWritten(patch);
            syncProgress(tv, progress);
            if (categories.contains("custom") &&
                    syncRecordings(tv, progress, expectedRecordings, recordings, uploads)) {
                return tv.read();
            }
            return result.getSnapshot();
        }, saved -> {
            a.cacheReal(tv);
            if (a.real() != tv) return;
            syncProgress(tv, progress);
            runningSync = null;
            a.settingsUi.snapshot = saved;
            a.render();
        }, () -> {
            if (a.real() != tv) return;
            progress.failUnfinished(tv.needsRefresh ? "read_failed" : "tv_sync_failed");
            syncProgress(tv, progress);
            runningSync = null;
            a.render();
        });
        ScrollView started = a.scroll;
        started.post(() -> { if (a.scroll == started) started.scrollTo(0, 0); });
    }

    private boolean syncRecordings(LanTv tv, TvSyncProgress progress, Set<String> expected,
            Map<String, java.io.File> recordings, List<String> uploads) throws Exception {
        Set<String> failed = new LinkedHashSet<>(expected);
        boolean copied = false;
        for (int i = 0; i < uploads.size(); i++) {
            final int completed = i;
            String id = uploads.get(i);
            progress.recordingProgress(id, 0, completed, uploads.size());
            syncProgress(tv, progress);
            try {
                if (tv.syncRecording(id, recordings.get(id), percent -> {
                    progress.recordingProgress(id, percent, completed, uploads.size());
                    syncProgress(tv, progress);
                })) {
                    copied = true;
                    failed.remove(id);
                }
            } catch (Exception failure) {
                if (tv.peerMessage != null || Thread.currentThread().isInterrupted()) throw failure;
                Log.w(TAG, "TV recording sync failed", failure);
            }
        }
        progress.recordingsFinished(tv.customAdhanSync, new ArrayList<>(expected), new ArrayList<>(failed));
        return copied;
    }
}
