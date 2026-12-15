package tv.miqat.companion;

import android.app.AlertDialog;
import android.content.Intent;
import android.util.Log;
import android.view.*;
import android.widget.*;

import java.util.*;

/** Draft voice selection, bounded audition and private audio import. */
final class PhoneSound {
    private static final String TAG = "MiqatPhoneSound";
    private final MainActivity a;
    private final PhoneUi ui;
    String audioImport = "";

    PhoneSound(MainActivity activity, PhoneUi phoneUi) {
        a = activity;
        ui = phoneUi;
    }

    void length(String id) {
        String base = id.substring(0, id.lastIndexOf('.') + 1);
        boolean defaults = id.startsWith("reminders.");
        int prayer = defaults ? 0 : Arrays.asList(PhoneStore.PRAYERS).indexOf(id.split("\\.")[1]);
        boolean inherited = !defaults && ui.settings.value(base + "default-audio").equals("true");
        int percent =
                inherited ? ui.settings.number("reminders.length-percent") : ui.settings.number(id);
        LinearLayout panel = a.views.card(a.body);
        panel.setTag("phone." + id);
        TextView label =
                a.views.text(a.t("phone_length") + " · " + ui.digits(percent + "%"), 14, a.ink);
        panel.addView(label);
        LinearLayout track = a.views.horizontal(panel);
        SeekBar slider =
                new SeekBar(a) {
                    @Override
                    public boolean performAccessibilityAction(int action, android.os.Bundle args) {
                        if (!isEnabled()) return false;
                        if (action
                                == android.view.accessibility.AccessibilityNodeInfo
                                        .AccessibilityAction.ACTION_SET_PROGRESS
                                        .getId()) {
                            String key =
                                    android.view.accessibility.AccessibilityNodeInfo
                                            .ACTION_ARGUMENT_PROGRESS_VALUE;
                            if (args == null || !args.containsKey(key)) return false;
                            float requested = args.getFloat(key);
                            if (!Float.isFinite(requested)) return false;
                            PhonePlayback.stopPreview(a);
                            ui.save(
                                    id,
                                    Integer.toString(
                                            Math.max(
                                                    5,
                                                    Math.min(
                                                            100, Math.round(requested / 5f) * 5))));
                            return true;
                        }
                        boolean handled = super.performAccessibilityAction(action, args);
                        if (handled
                                && (action
                                                == android.view.accessibility.AccessibilityNodeInfo
                                                        .ACTION_SCROLL_FORWARD
                                        || action
                                                == android.view.accessibility.AccessibilityNodeInfo
                                                        .ACTION_SCROLL_BACKWARD)) {
                            PhonePlayback.stopPreview(a);
                            ui.save(
                                    id,
                                    Integer.toString(
                                            Math.max(5, Math.round(getProgress() / 5f) * 5)));
                        }
                        return handled;
                    }
                };
        slider.setMin(5);
        slider.setMax(100);
        slider.setKeyProgressIncrement(5);
        slider.setProgress(percent);
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(a.accent));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(a.accent));
        slider.setContentDescription(a.t("phone_length"));
        slider.setTag("phone." + id + ".edit");
        track.addView(slider, new LinearLayout.LayoutParams(0, a.views.dp(48), 1));
        slider.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {
                    public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                        int value = Math.max(5, Math.round(progress / 5f) * 5);
                        label.setText(String.join(" · ", a.t("phone_length"), ui.digits(value + "%")));
                        if (user) PhonePlayback.stopPreview(a);
                    }

                    public void onStartTrackingTouch(SeekBar bar) {
                        PhonePlayback.stopPreview(a);
                    }

                    public void onStopTrackingTouch(SeekBar bar) {
                        ui.save(
                                id,
                                Integer.toString(
                                        Math.max(5, Math.round(bar.getProgress() / 5f) * 5)));
                    }
                });
        slider.setOnKeyListener((v, key, event) -> {
            if (event.getAction() == android.view.KeyEvent.ACTION_UP
                    && (key == android.view.KeyEvent.KEYCODE_DPAD_LEFT
                            || key == android.view.KeyEvent.KEYCODE_DPAD_RIGHT)) {
                ui.save(
                        id,
                        Integer.toString(Math.max(5, Math.round(slider.getProgress() / 5f) * 5)));
                return true;
            }
            return false;
        });
        a.views
                .iconButton(
                        track,
                        "play",
                        a.t("phone_audio_preview_length"),
                        () -> {
                            try {
                                if (PhonePlayback.scheduled()) {
                                    a.notice("phone_stop_first");
                                    return;
                                }
                                if (!PhoneAlarms.notifications(a)) {
                                    ui.open("permissions");
                                    return;
                                }
                                String voice =
                                        defaults
                                                ? ui.settings.value("reminders.voice")
                                                : ui.settings.voice(prayer);
                                a.startForegroundService(
                                        PhonePlayback.intent(
                                                        a,
                                                        prayer,
                                                        voice,
                                                        true,
                                                        "preview:" + System.nanoTime())
                                                .putExtra("default-audio", defaults)
                                                .putExtra(
                                                        "default-voice",
                                                        defaults
                                                                || ui.settings
                                                                        .value(base + "voice")
                                                                        .equals("inherit"))
                                                .putExtra("length-preview", true)
                                                .putExtra(
                                                        "length-percent",
                                                        Math.max(
                                                                5,
                                                                Math.round(
                                                                                slider.getProgress()
                                                                                        / 5f)
                                                                        * 5)));
                            } catch (Exception failed) {
                                Log.e(TAG, "Audio preview failed", failed);
                                a.notice("phone_audio_failed");
                            }
                        })
                .setTag("phone.length.preview");
        a.views
                .iconButton(track, "close", a.t("phone_stop"), () -> PhonePlayback.stopPreview(a))
                .setTag("phone.length.stop");
        panel.addView(a.views.text(a.t("phone_length_hint"), 12, a.muted));
        int oldLimit = ui.settings.audioDuration(defaults ? -1 : prayer);
        if (oldLimit > 0)
            panel.addView(
                    a.views.text(
                            String.format(
                                    ui.locale(),
                                    a.t("phone_legacy_duration"),
                                    ui.digits(Integer.toString(oldLimit))),
                            12,
                            a.accent));
        if (inherited) {
            slider.setEnabled(false);
            slider.setAlpha(.4f);
        }
    }

    void choose(String id, List<Choices.Option> options) throws Exception {
        choose(id, options, null, "");
    }

    private void choose(String id, List<Choices.Option> options, String draft, String query)
            throws Exception {
        if (ui.choiceDialog != null) ui.choiceDialog.dismiss();
        List<Choices.Option> voices = new ArrayList<>();
        for (Choices.Option option : options) if (!option.value.equals("custom")) voices.add(option);
        try {
            for (PhoneAudioLibrary.Entry entry : PhoneAudio.library(a))
                voices.add(new Choices.Option("library:" + entry.hash, entry.name));
        } catch (Exception unavailable) { Log.w(TAG, "Custom audio unavailable", unavailable); a.notice("phone_custom_audio_failed"); }
        String selectedVoice = ui.data.presentedValue(ui.data.controls.get(id), ui.settings.value(id));
        if (selectedVoice.equals("custom")) {
            String hash = ui.settings.value("audio.custom." + PhoneAudio.slot(id));
            selectedVoice = "library:" + hash;
        }
        String[] candidate = {draft == null ? selectedVoice : draft};
        boolean shortWindow = a.getResources().getDisplayMetrics().heightPixels
                < a.views.dp(480) * Math.max(1f, a.getResources().getConfiguration().fontScale);
        LinearLayout layout = a.views.column();
        layout.setPadding(a.views.dp(16), a.views.dp(8), a.views.dp(16), a.views.dp(8));
        layout.setLayoutDirection(a.ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        EditText search = a.views.searchField();
        search.setTag("phone.voice.search");
        layout.addView(search);
        layout.setFocusableInTouchMode(true);
        layout.requestFocus();
        ListView list = new ListView(a);
        list.setTag("phone.voice.list");
        list.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        list.setItemsCanFocus(true);
        ArrayAdapter<Choices.Option> adapter = new ArrayAdapter<Choices.Option>(
                a, android.R.layout.simple_list_item_single_choice, voices) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                VoiceRow row = recycled == null ? new VoiceRow(list, id,
                        option -> confirmRemove(id, options, option, candidate[0], search.getText().toString()))
                        : (VoiceRow) recycled;
                row.bind(getItem(position), list.isItemChecked(position));
                return row;
            }
        };
        list.setAdapter(adapter);
        a.views.filterChoices(search, list, adapter, () -> candidate[0]);
        for (int i = 0; i < voices.size(); i++) {
            if (!voices.get(i).value.equals(candidate[0])) continue;
            list.setItemChecked(i, true);
            list.setSelection(i);
            break;
        }
        if (!query.isEmpty()) search.setText(query);
        layout.addView(
                list,
                new LinearLayout.LayoutParams(
                        -1,
                        shortWindow ? a.views.dp(52) : Math.max(a.views.dp(52), Math.min(
                                a.views.dp(300),
                                a.getResources().getDisplayMetrics().heightPixels / 3) - a.views.dp(64))));
        LinearLayout actions = a.views.horizontal(layout);
        a.views
                .iconButton(actions, "stop", a.t("phone_stop"), () -> PhonePlayback.stopPreview(a))
                .setTag("phone.voice.stop");
        AlertDialog dialog =
                a.views
                        .dialog()
                        .setTitle(shortWindow ? null : a.t(ui.data.controls.get(id).getString("label")))
                        .setView(layout)
                        .setNegativeButton(a.t("cancel"), null)
                        .setPositiveButton(a.t("apply"), (d, which) -> applyVoice(id, candidate[0]))
                        .create();
        Button imported =
                a.views.button(
                        actions,
                        a.t("phone_import_audio"),
                        () -> {
                            dialog.dismiss();
                            importAudio(id);
                        });
        a.views.flex(imported);
        if (shortWindow) {
            search.setContentDescription(a.t(ui.data.controls.get(id).getString("label")) + ", " + a.t("phone_search"));
        }
        imported.setTag("phone.voice.import");
        Runnable update =
                () -> {
                    boolean available = true;
                    if (candidate[0].startsWith("library:")) {
                        try { PhoneAudio.file(a, candidate[0].substring(8)); }
                        catch (Exception unavailable) { Log.w(TAG, "Custom audio check failed", unavailable); available = false; }
                    }
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(available);
                };
        list.setOnItemClickListener((parent, view, position, row) -> {
            PhonePlayback.stopPreview(a);
            candidate[0] = adapter.getItem(position).value;
            list.setItemChecked(position, true);
            update.run();
        });
        ui.choiceDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            PhonePlayback.stopPreview(a);
            if (ui.choiceDialog == dialog) ui.choiceDialog = null;
        });
        dialog.show();
        dialog.getWindow().setGravity(Gravity.BOTTOM);
        dialog.getWindow().setLayout(-1, -2);
        update.run();
    }

    private final class VoiceRow extends LinearLayout implements Checkable {
        private final CheckedTextView label;
        private final Button listen, remove;
        private Choices.Option option;

        VoiceRow(ListView list, String id, java.util.function.Consumer<Choices.Option> confirmRemoval) {
            super(a);
            setGravity(Gravity.CENTER_VERTICAL);
            label = (CheckedTextView) a.getLayoutInflater().inflate(
                    android.R.layout.simple_list_item_single_choice, this, false);
            a.views.styleChoice(label);
            label.setMaxLines(2);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            label.setOnClickListener(view -> {
                int position = list.getPositionForView(this);
                if (position != ListView.INVALID_POSITION)
                    list.performItemClick(this, position, list.getItemIdAtPosition(position));
            });
            label.setFocusable(true);
            addView(label, new LayoutParams(0, -2, 1));
            listen = a.views.iconButton(this, "play", a.t("phone_listen"), () -> preview(id, option.value));
            listen.setTag("phone.voice.preview");
            remove = a.views.iconButton(this, "close", a.t("remove"), () -> confirmRemoval.accept(option));
            remove.setTag("phone.voice.remove");
        }

        void bind(Choices.Option option, boolean checked) {
            this.option = option;
            label.setText(option.toString());
            setChecked(checked);
            listen.setContentDescription(a.t("phone_listen") + ", " + option);
            remove.setContentDescription(a.t("remove") + ", " + option);
            remove.setVisibility(option.value.startsWith("library:") ? View.VISIBLE : View.GONE);
        }

        @Override public boolean isChecked() { return label.isChecked(); }

        @Override public void setChecked(boolean checked) { label.setChecked(checked); }

        @Override public void toggle() { label.toggle(); }
    }

    private void confirmRemove(String id, List<Choices.Option> options, Choices.Option option,
            String draft, String query) {
        AlertDialog picker = ui.choiceDialog;
        a.views.dialog().setTitle(a.t("remove")).setMessage(option.toString())
                .setNegativeButton(a.t("cancel"), null)
                .setPositiveButton(a.t("remove"), (dialog, which) -> {
                    if (ui.choiceDialog != picker) return;
                    picker.dismiss();
                    a.network(() -> {
                        PhoneAudio.remove(a, option.value.substring(8));
                        return true;
                    }, removed -> {
                        PhoneAlarms.rebuild(a);
                        reopenVoicePicker(id, options, option.value.equals(draft) ? null : draft, query);
                    }, () -> {
                        reopenVoicePicker(id, options, draft, query);
                        a.notice("phone_save_failed");
                    });
                }).show();
    }

    private void reopenVoicePicker(String id, List<Choices.Option> options, String draft, String query) {
        a.render();
        try { choose(id, options, draft, query); }
        catch (Exception unavailable) { Log.e(TAG, "Saving sound failed", unavailable); a.notice("phone_save_failed"); }
    }

    void importAudio(String id) {
        audioImport = id;
        try {
            a.startActivityForResult(
                    new Intent(Intent.ACTION_OPEN_DOCUMENT)
                            .setType("audio/*")
                            .addCategory(Intent.CATEGORY_OPENABLE),
                    79);
        } catch (android.content.ActivityNotFoundException missing) {
            Log.w(TAG, "Audio picker unavailable", missing);
            audioImport = "";
            a.notice("phone_permission_missing");
        }
    }

    void audioResult(android.net.Uri uri) {
        String id = audioImport;
        audioImport = "";
        if (uri == null || id.isEmpty()) return;
        EditText name = new EditText(a);
        name.setSingleLine(true);
        name.setHint(a.t("phone_audio_name"));
        name.setText(importName(uri));
        name.setSelectAllOnFocus(true);
        name.setTag("phone.audio.name");
        LinearLayout panel = a.views.column();
        panel.setPadding(a.views.dp(20), a.views.dp(8), a.views.dp(20), 0);
        panel.addView(name);
        AlertDialog dialog = a.views.dialog().setTitle(a.t("phone_audio_import_name"))
                .setView(panel).setNegativeButton(a.t("cancel"), null)
                .setPositiveButton(a.t("done"), null).create();
        dialog.setOnDismissListener(ignored -> { if (ui.choiceDialog == dialog) ui.choiceDialog = null; });
        ui.choiceDialog = dialog;
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(ignored -> {
            String label;
            try { label = PhoneAudioLibrary.validName(name.getText().toString()); }
            catch (IllegalArgumentException invalid) { Log.w(TAG, "Audio name invalid", invalid); name.setError(a.t("invalid")); return; }
            dialog.dismiss();
            a.network(
                    () -> {
                        PhoneAudio.importFile(a, a.getContentResolver().openInputStream(uri), id, label);
                        return true;
                    },
                    done -> {
                        PhoneAlarms.rebuild(a);
                        a.render();
                        ui.editorFocus(id);
                    },
                    () -> {
                        a.notice("phone_custom_audio_failed");
                        a.render();
                    });
        });
    }

    private String importName(android.net.Uri uri) {
        String display = null;
        try (android.database.Cursor cursor = a.getContentResolver().query(uri,
                new String[] {android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) display = cursor.getString(0);
        } catch (Exception unavailable) { Log.w(TAG, "Audio display name unavailable", unavailable); }
        if (display == null) display = a.t("phone_audio_import_default");
        int extension = display.lastIndexOf('.');
        if (extension > 0) display = display.substring(0, extension);
        display = display.replaceAll("[\\p{Cntrl}]", " ").trim();
        if (display.isEmpty()) display = a.t("phone_audio_import_default");
        return display.length() > 80 ? display.substring(0, 80) : display;
    }

    private void applyVoice(String id, String candidate) {
        if (!candidate.startsWith("library:")) { ui.save(id, candidate); return; }
        try {
            String hash = candidate.substring(8);
            PhoneAudio.file(a, hash);
            Map<String,String> edits = new LinkedHashMap<>();
            edits.put(id, "custom");
            edits.put("audio.custom." + PhoneAudio.slot(id), hash);
            if (ui.save(edits, false)) ui.editorFocus(id);
        } catch (Exception unavailable) { Log.e(TAG, "Custom audio failed", unavailable); a.notice("phone_custom_audio_failed"); }
    }

    void preview(String id, String candidate) {
        if (!PhoneAlarms.notifications(a)) {
            if (ui.choiceDialog != null) ui.choiceDialog.dismiss();
            ui.open("permissions");
            return;
        }
        try {
            if (PhonePlayback.scheduled()) {
                a.notice("phone_stop_first");
                return;
            }
            int prayer =
                    id.startsWith("call.")
                            ? Arrays.asList(PhoneStore.PRAYERS).indexOf(id.split("\\.")[1])
                            : 0;
            boolean defaults = !id.startsWith("call.") || candidate.equals("inherit");
            String voice = candidate.startsWith("library:") ? "custom"
                    : candidate.equals("inherit") ? ui.settings.value("reminders.voice") : candidate;
            Intent intent = PhonePlayback.intent(a, prayer, voice, true, "preview:" + System.nanoTime())
                    .putExtra("default-audio", !id.startsWith("call."))
                    .putExtra("default-voice", defaults);
            if (candidate.startsWith("library:")) intent.putExtra("custom-audio-hash", candidate.substring(8));
            a.startForegroundService(intent);
        } catch (Exception error) {
            Log.e(TAG, "Audio preview failed", error);
            a.notice("phone_audio_failed");
        }
    }
}
