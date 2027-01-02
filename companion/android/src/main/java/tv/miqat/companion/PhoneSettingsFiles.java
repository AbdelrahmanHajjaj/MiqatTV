package tv.miqat.companion;

import android.content.res.ColorStateList;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import java.io.*;
import java.nio.file.Files;
import java.text.DateFormatSymbols;
import java.util.*;
import org.json.*;
import tv.miqat.companion.core.PhoneSettingsFile;
import tv.miqat.ui.AndroidUiBinding.Widget;

final class PhoneSettingsFiles {
    static final int OPEN = 84, CREATE = 85;
    private static final String MIME = "application/json", TAG = "MiqatSettings";
    private final PhoneUi ui;
    private final MainActivity a;
    private final Map<String, String> values = new LinkedHashMap<>();
    private final Set<String> selected = new LinkedHashSet<>();
    private final Map<String, Map<String, String>> groups = new LinkedHashMap<>();
    private boolean importing, skipped;
    private int picker, generation;

    PhoneSettingsFiles(PhoneUi ui) {
        this.ui = ui;
        a = ui.a;
    }

    void save(Bundle state) {
        if (!active()) return;
        Bundle items = new Bundle();
        values.forEach(items::putString);
        state.putBundle("file-settings", items);
        state.putStringArrayList("file-selected", new ArrayList<>(selected));
        state.putBoolean("file-import", importing);
        state.putBoolean("file-skipped", skipped);
        state.putInt("file-picker", picker);
    }

    void restore(Bundle state) {
        Bundle items = state.getBundle("file-settings");
        if (items == null) return;
        for (String key : items.keySet()) values.put(key, items.getString(key));
        selected.addAll(state.getStringArrayList("file-selected"));
        importing = state.getBoolean("file-import");
        skipped = state.getBoolean("file-skipped");
        picker = state.getInt("file-picker");
    }

    private boolean active() {
        return a.page.equals("phone-settings") && a.section.equals("settings_files");
    }

    void clear() {
        generation++;
        picker = 0;
        values.clear();
        groups.clear();
        selected.clear();
        importing = skipped = false;
    }

    boolean back() {
        boolean editing = !values.isEmpty();
        clear();
        if (editing) a.render();
        return editing;
    }

    void render() throws JSONException {
        String save = PhoneControls.id("files.export", Widget.BUTTON);
        String load = PhoneControls.id("files.import", Widget.BUTTON);
        if (values.isEmpty()) {
            a.views.button(a.body, a.t(ui.data.actionLabel(save)), this::export).setTag(save);
            a.views.button(a.body, a.t(ui.data.actionLabel(load)), () -> pick(OPEN)).setTag(load);
            a.body.addView(a.views.text(a.t("phone_settings_excluded"), 14, a.muted));
            return;
        }
        if (skipped) a.body.addView(a.views.text(a.t("phone_settings_skipped"), 14, a.muted));
        groups.clear();
        for (var entry : ui.data.controls.entrySet()) {
            String id = entry.getKey();
            if (!values.containsKey(id)) continue;
            JSONObject control = entry.getValue();
            String section = control.getString("section");
            if (section.equals("adhan-prayers")) section = id.substring("prayer.adhan-".length());
            if (section.equals("offsets")) section = "calculation";
            if (id.startsWith("quiet.")) section = "quiet_title";
            int index = Arrays.asList(PhoneStore.PRAYERS).indexOf(section);
            String category = index >= 0 ? ui.data.prayerName(index, a.ar)
                    : a.t(PhoneUi.sectionLabel(section));
            String label = a.t(control.getString("label"));
            if (id.contains(".day-")) {
                int day = id.charAt(id.indexOf(".day-") + 5) - '0';
                label = new DateFormatSymbols(ui.locale()).getWeekdays()[day + 1] + " · " + label;
            }
            add(category, id, label);
        }
        add(a.t("phone_display_language"), "display.language", a.t(ui.data.actionLabel("display.language")));
        add(a.t("phone_radio"), "radio.station", a.t("phone_radio_station"));
        add(a.t("phone_radio"), "radio.resume", a.t("phone_radio_resume_after_adhan"));
        boolean all = groups.values().stream().allMatch(group -> selected.containsAll(group.keySet()));
        String selection = all ? PhoneControls.id("files.clear", Widget.BUTTON) : PhoneControls.id("files.select-all", Widget.BUTTON);
        a.views.button(a.body, a.t(ui.data.actionLabel(selection)), () -> {
            selected.clear();
            if (!all) for (var group : groups.values()) selected.addAll(group.keySet());
            a.render();
        }).setTag(selection);
        LinearLayout rows = a.views.navigationGroup(a.body);
        for (var group : groups.entrySet()) {
            var items = group.getValue();
            CheckBox check = new CheckBox(a);
            check.setText(group.getKey());
            check.setTag(PhoneControls.id("files.category", Widget.BUTTON) + "." + items.keySet().iterator().next());
            check.setChecked(selected.containsAll(items.keySet()));
            check.setTextColor(a.ink);
            check.setTextSize(16);
            check.setTypeface(a.regular);
            check.setButtonTintList(ColorStateList.valueOf(check.isChecked() ? a.accent : a.muted));
            check.setPaddingRelative(a.views.dp(8), 0, a.views.dp(12), 0);
            check.setMinHeight(a.views.dp(52));
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
            size.setMarginStart(a.views.dp(12));
            rows.addView(check, size);
            check.setOnClickListener(button -> {
                if (check.isChecked()) selected.addAll(items.keySet());
                else selected.removeAll(items.keySet());
                a.render();
            });
        }
        Button action = a.views.button(a.body, a.t(ui.data.actionLabel(importing ? load : save)),
                () -> { if (importing) confirm(); else pick(CREATE); });
        action.setTag(importing ? load : save);
        action.setEnabled(!selected.isEmpty());
        if (!importing) {
            String id = PhoneControls.id("files.share", Widget.BUTTON);
            Button share = a.views.button(a.body, a.t(ui.data.actionLabel(id)), this::share);
            share.setTag(id);
            share.setEnabled(!selected.isEmpty());
        }
    }

    private void add(String category, String id, String label) throws JSONException {
        String value = values.get(id);
        if (value == null) return;
        if (!importing) {
            groups.computeIfAbsent(category, ignored -> new LinkedHashMap<>()).put(id, label);
            return;
        }
        String display;
        if (id.equals("display.language"))
            display = value.equals("ar") ? "العربية" : value.equals("en") ? "English" : a.t("system");
        else if (id.equals("radio.station")) display = PhoneRadio.stationName(ui.data.station(value), a.ar);
        else if (value.equals("true") || value.equals("false")) display = a.t(value.equals("true") ? "on" : "off");
        else if (value.equals("inherit") && !id.endsWith(".voice")) display = a.t("phone_use_defaults");
        else if (id.endsWith("-sound")) display = a.t("phone_" + value);
        else if (id.contains(".day-") && (id.endsWith("-volume") || id.endsWith("-length-percent")))
            display = value.equals(ui.data.defaults.get(id)) ? a.t("phone_use_defaults") : ui.digits(value) + "%";
        else if (id.endsWith(".length-percent")) display = ui.digits(value) + "%";
        else if (id.equals("appearance.lighting") || id.endsWith(".offset") || id.endsWith("-offset")
                || id.startsWith("call.") && (id.endsWith(".before") || id.endsWith(".after"))
                || id.equals("fasting.suhoor-minutes")) display = ui.digits(value);
        else if (id.equals("appearance.preset")) display = ui.value("appearance.theme", value);
        else display = ui.value(id, value);
        groups.computeIfAbsent(category, ignored -> new LinkedHashMap<>()).put(id, label + " · " + display);
    }

    private void export() {
        clear();
        try {
            values.putAll(PhoneSettingsDocument.exportable(a, ui.settings));
            a.render();
        } catch (JSONException invalid) {
            Log.w(TAG, "Export settings", PhoneFailure.redact(invalid));
            a.notice("phone_settings_export_failed");
        }
    }

    private Map<String, String> selection() {
        return new LinkedHashMap<>(PhoneSettingsFile.INSTANCE.selection(values, selected));
    }

    void preview(Map<String, String> input) throws JSONException {
        var supported = PhoneSettingsDocument.compatible(ui.data, input);
        clear();
        importing = true;
        int metadata = supported.containsKey(PhoneSettingsFile.FAJR_VOICE) && input.containsKey(PhoneSettingsFile.FAJR_SOURCE) ? 1 : 0;
        skipped = input.size() != supported.size() + metadata;
        values.putAll(supported);
        a.render();
    }

    private void confirm() {
        Map<String, String> chosen = selection();
        if (chosen.isEmpty()) return;
        var changes = PhoneSettingsFile.INSTANCE.changes(chosen);
        StringBuilder summary = new StringBuilder();
        for (var group : groups.entrySet()) {
            boolean first = true;
            for (var row : group.getValue().entrySet()) if (chosen.containsKey(row.getKey())) {
                if (first) summary.append(group.getKey()).append('\n');
                first = false;
                summary.append(row.getValue()).append('\n');
                if (row.getKey().endsWith(".length-percent")) {
                    String limit = row.getKey().replace(".length-percent", ".duration");
                    if (!chosen.containsKey(limit) && "0".equals(changes.get(limit)) && ui.settings.number(limit) > 0)
                        summary.append(String.format(ui.locale(), a.t("phone_settings_remove_limit"),
                                ui.digits(ui.settings.value(limit)))).append('\n');
                }
            }
            if (!first) summary.append('\n');
        }
        String overwrite = PhoneControls.id("files.overwrite", Widget.BUTTON);
        ui.showEditor(a.views.dialog().setTitle(a.t("phone_settings_overwrite")).setMessage(summary.toString().trim())
                .setNegativeButton(a.t("cancel"), null)
                .setPositiveButton(a.t(ui.data.actionLabel(overwrite)), (dialog, which) -> apply(new LinkedHashMap<>(changes))).create());
        ui.choiceDialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setTag(overwrite);
    }

    private void apply(Map<String, String> changes) {
        String language = changes.remove("display.language");
        String station = changes.remove("radio.station");
        String resume = changes.remove("radio.resume");
        if (!changes.isEmpty() && !ui.save(changes, false)) return;
        if (language != null) a.prefs().edit().putString("language", language).apply();
        if (station != null && !station.equals(PhoneRadio.selected(a, ui.data))) {
            a.prefs().edit().putString(PhoneRadio.STATION_PREFERENCE, station).apply();
            PhoneRadio.stop();
        }
        if (resume != null) PhoneRadio.setResumeAfterAdhan(a, Boolean.parseBoolean(resume));
        clear();
        if (language != null || changes.containsKey("display.size")) a.recreate();
        else a.render();
        a.notice("phone_settings_saved");
    }

    private void pick(int request) {
        Intent intent = new Intent(request == OPEN ? Intent.ACTION_OPEN_DOCUMENT : Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(MIME);
        if (request == CREATE) intent.putExtra(Intent.EXTRA_TITLE, "miqat-settings.json");
        try {
            picker = request;
            a.startActivityForResult(intent, request);
        } catch (ActivityNotFoundException missing) {
            picker = 0;
            Log.w(TAG, "Open settings picker", PhoneFailure.redact(missing));
            a.notice(request == OPEN ? "phone_settings_invalid" : "phone_settings_export_failed");
        }
    }

    void result(int request, Uri uri) {
        if (request != picker || !active()) return;
        picker = 0;
        if (uri == null) return;
        if (!"content".equals(uri.getScheme())) {
            a.notice("phone_settings_invalid");
            return;
        }
        int revision = ++generation;
        var chosen = selection();
        a.io.execute(() -> {
            try {
                if (request == OPEN) {
                    Map<String, String> input;
                    try (InputStream stream = a.getContentResolver().openInputStream(uri)) {
                        input = PhoneSettingsDocument.read(stream);
                    }
                    a.runOnUiThread(() -> {
                        if (stale(revision)) return;
                        try {
                            preview(input);
                        } catch (JSONException | IllegalArgumentException invalid) {
                            Log.w(TAG, "Validate settings", PhoneFailure.redact(invalid));
                            a.notice("phone_settings_invalid");
                        }
                    });
                } else {
                    byte[] bytes = PhoneSettingsDocument.encode(chosen);
                    try (OutputStream stream = a.getContentResolver().openOutputStream(uri, "wt")) {
                        if (stream == null) throw new IOException("No settings destination");
                        stream.write(bytes);
                    }
                    a.runOnUiThread(() -> { if (!stale(revision)) a.notice("phone_settings_saved"); });
                }
            } catch (IOException | JSONException | IllegalArgumentException | IllegalStateException | SecurityException error) {
                Log.w(TAG, request == OPEN ? "Read settings" : "Write settings", PhoneFailure.redact(error));
                a.runOnUiThread(() -> {
                    if (!stale(revision)) a.notice(request == OPEN ? "phone_settings_invalid" : "phone_settings_export_failed");
                });
            }
        });
    }

    private boolean stale(int revision) {
        return generation != revision || a.isDestroyed() || a.isFinishing() || !active();
    }

    private void share() {
        try {
            File directory = new File(a.getCacheDir(), "shared-settings");
            Files.createDirectories(directory.toPath());
            File file = File.createTempFile("miqat-settings-", ".json", directory);
            Files.write(file.toPath(), PhoneSettingsDocument.encode(selection()));
            Uri uri = SettingsFileProvider.getUriForFile(a, "tv.miqat.companion.settings", file);
            Intent intent = new Intent(Intent.ACTION_SEND).setType(MIME).putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.setClipData(ClipData.newRawUri(file.getName(), uri));
            a.startActivity(Intent.createChooser(intent, a.t(ui.data.actionLabel("files.share"))));
        } catch (IOException | JSONException | ActivityNotFoundException | IllegalArgumentException | SecurityException error) {
            Log.w(TAG, "Share settings", PhoneFailure.redact(error));
            a.notice("phone_settings_export_failed");
        }
    }
}
