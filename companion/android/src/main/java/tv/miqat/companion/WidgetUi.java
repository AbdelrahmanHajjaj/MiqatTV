package tv.miqat.companion;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.*;
import android.os.*;
import android.util.Log;
import android.widget.*;

import java.util.*;

/** The same preview/customization for launcher configuration and the in-app widget gallery. */
final class WidgetUi {
    private static final String TAG = "MiqatWidgetUi";
    private final MainActivity a;
    private WidgetOptions draft;
    private int id = AppWidgetManager.INVALID_APPWIDGET_ID;
    private boolean configuring, editingExisting, customizing;
    private String style = "appearance.theme", origin = "prayers";

    WidgetUi(MainActivity activity) {
        a = activity;
    }

    boolean configure(Intent intent) {
        if (!AppWidgetManager.ACTION_APPWIDGET_CONFIGURE.equals(intent.getAction())) return false;
        id =
                intent.getIntExtra(
                        AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        configuring = true;
        a.setResult(android.app.Activity.RESULT_CANCELED);
        if (!PrayerWidget.owns(a, id)) {
            a.finish();
            return true;
        }
        draft = WidgetOptions.read(a, id);
        editingExisting = PhoneStore.preferences(a).contains("widget-" + id);
        a.page = "widgets";
        return true;
    }

    /** Opens the gallery and remembers where Back returns to. */
    void open() {
        origin = a.page;
        a.navigate("widgets");
    }

    String origin() {
        return origin;
    }

    /** Android opened this page to set up one widget. */
    boolean configuring() {
        return configuring;
    }

    void leave() {
        if (configuring) return;
        close();
        customizing = false;
        origin = "prayers";
    }

    private void close() {
        id = AppWidgetManager.INVALID_APPWIDGET_ID;
        draft = null;
    }

    /** Back: closes Android's setup, or returns from a placed widget to the gallery. */
    boolean cancel() {
        boolean placed = id != AppWidgetManager.INVALID_APPWIDGET_ID;
        if (configuring) a.finish();
        else {
            close();
            if (placed) a.render();
        }
        return placed;
    }

    void save(Bundle state) {
        if (draft != null) state.putString("widget-draft", draft.encode());
        state.putInt("widget-edit-id", id);
        state.putString("widget-style-tab", style);
        state.putString("widget-origin", origin);
        state.putBoolean("widget-customizing", customizing);
        state.putBoolean("widget-existing", editingExisting);
    }

    void restore(Bundle state) {
        style = state.getString("widget-style-tab", "appearance.theme");
        origin = state.getString("widget-origin", origin);
        customizing = state.getBoolean("widget-customizing");
        editingExisting = state.getBoolean("widget-existing", editingExisting);
        if (state.containsKey("widget-draft"))
            draft = WidgetOptions.from(a, state.getString("widget-draft"));
        int saved = state.getInt("widget-edit-id", AppWidgetManager.INVALID_APPWIDGET_ID);
        if (saved == AppWidgetManager.INVALID_APPWIDGET_ID || PrayerWidget.owns(a, saved))
            id = saved;
    }

    void render() {
        if (draft == null) draft = defaults();
        PhoneUi ui = a.phoneUi;
        ui.startPage();
        android.view.View preview = preview();
        types();

        ui.group(a.t("widget_style"));
        a.views.segmentedChoices(ui.block(), "widget.treatment", Arrays.asList(
                new Choices.Option("landscape", a.t("widget_landscape")),
                new Choices.Option("paper", a.t("widget_paper")),
                new Choices.Option("dial", a.t("widget_dial"))), draft.treatment, value -> {
            draft.treatment = value;
            draft.scene = value.equals("landscape") ? "miqat_signature" : "plain";
            changed();
        });
        Button customize = a.views.button(ui.block(), a.t("widget_customize") + (customizing ? "  −" : "  +"), () -> {
            customizing = !customizing;
            a.render();
        });
        customize.setTag("widget.customize");
        if (customizing) {
            appearance(ui.block(), preview);
            details(ui.block());
        }
        ui.endGroup();
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) placed();
    }

    private void types() {
        a.body.addView(a.views.groupTitle(a.t("widget_type")));
        WidgetType selected = WidgetType.of(draft);
        LinearLayout row = null;
        for (WidgetType type : WidgetType.values()) {
            if (type.ordinal() % 3 == 0) {
                row = a.views.horizontal(a.body);
                row.setGravity(android.view.Gravity.FILL_VERTICAL);
            }
            tile(row, type, type == selected);
        }
        TextView hint = a.views.text(a.t("widget_resize_hint"), 12, a.muted);
        hint.setPadding(a.views.dp(4), a.views.dp(6), a.views.dp(4), 0);
        a.body.addView(hint);
    }

    private void tile(LinearLayout row, WidgetType type, boolean selected) {
        LinearLayout tile = a.views.column();
        tile.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        tile.setPadding(a.views.dp(6), a.views.dp(10), a.views.dp(6), a.views.dp(10));
        android.graphics.drawable.GradientDrawable panel = a.views.panel(18);
        if (selected) panel.setStroke(a.views.dp(2), a.accent);
        tile.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf((a.accent & 0xffffff) | 0x22000000), panel, null));
        tile.addView(type.sketch(a, a.muted, a.accent), new LinearLayout.LayoutParams(-1, a.views.dp(48)));
        TextView name = a.views.text(a.t(type.label), 13, selected ? a.accent : a.ink);
        name.setGravity(android.view.Gravity.CENTER);
        name.setTextAlignment(android.view.View.TEXT_ALIGNMENT_CENTER);
        name.setMaxLines(2);
        tile.addView(name);
        TextView size = a.views.text(cells(type), 11, a.muted);
        size.setGravity(android.view.Gravity.CENTER);
        size.setTextAlignment(android.view.View.TEXT_ALIGNMENT_CENTER);
        tile.addView(size);
        tile.setTag(type.tag());
        tile.setContentDescription(a.t(type.label) + ", " + cells(type));
        tile.setFocusable(true);
        tile.setSelected(selected);
        tile.setOnClickListener(ignored -> {
            if (selected) return;
            draft.layout = type.layout;
            draft.format = type.format;
            changed();
        });
        LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(0, -1, 1);
        slot.setMargins(a.views.dp(3), a.views.dp(3), a.views.dp(3), a.views.dp(3));
        row.addView(tile, slot);
    }

    private String cells(WidgetType type) {
        return "\u2066" + a.phoneUi.digits(type.columns + " × " + type.rows) + "\u2069";
    }

    private void details(LinearLayout parent) {
        if (draft.drawsRing())
            a.views.toggle(parent, a.t("counterclockwise"), draft.counterclockwise, checked -> {
                draft.counterclockwise = checked;
                changed();
            }).setTag("widget.counterclockwise");
        for (String key : new String[] {"widget_hijri", "widget_date"})
            a.views.toggle(parent, a.t(key), key.equals("widget_date") ? draft.date : draft.hijri, checked -> {
                if (key.equals("widget_date")) draft.date = checked;
                else draft.hijri = checked;
                changed();
            }).setTag("widget." + key);
        if (WidgetType.of(draft) == WidgetType.NEXT)
            a.views.toggle(parent, a.t("widget_fixed"), draft.format.equals("one"), fixed -> {
                draft.format = fixed ? "one" : "auto";
                changed();
            }).setTag("widget.format.one");
        parent.addView(a.views.text(a.t("widget_text_size"), 13, a.muted));
        a.views.segmentedChoices(
                parent,
                "widget.size",
                Arrays.asList(
                        new Choices.Option("100", a.phoneUi.digits("100%")),
                        new Choices.Option("120", a.phoneUi.digits("120%"))),
                Integer.toString(draft.size),
                value -> {
                    draft.size = Integer.parseInt(value);
                    changed();
                });
    }

    private int width() {
        if (draft != null && draft.layout.equals("next")
                && (draft.format.equals("auto") || draft.format.equals("one"))) return 80;
        if (draft != null && draft.layout.equals("circle")) return WidgetOptions.CIRCLE_SIZE;
        return Math.max(140, page());
    }

    /** The placed widget's own size, limited to what fits on this page. */
    private int[] placedSize() {
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID || configuring && !editingExisting) return null;
        Bundle bounds = AppWidgetManager.getInstance(a).getAppWidgetOptions(id);
        int width = bounds.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH);
        int height = bounds.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT);
        if (width <= 0 || height <= 0) return null;
        return new int[] {Math.min(width, page()), Math.min(height, 420)};
    }

    private int page() {
        android.util.DisplayMetrics screen = a.getResources().getDisplayMetrics();
        return Math.round(screen.widthPixels / screen.density) - 48;
    }

    private android.view.View preview() {
        LinearLayout preview = a.views.column();
        preview.setTag("widget.preview");
        preview.setPadding(a.views.dp(4), a.views.dp(8), a.views.dp(4), a.views.dp(8));
        preview.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        int[] placed = placedSize();
        if (placed != null) {
            // A placed widget previews at the size it has on the home screen.
            android.view.View rendered = WidgetRenderer.create(a.getApplicationContext(), draft, placed[0], placed[1])
                    .apply(a.getApplicationContext(), preview);
            preview.addView(rendered, new LinearLayout.LayoutParams(a.views.dp(placed[0]), a.views.dp(placed[1])));
            a.body.addView(preview);
            return rendered;
        }
        boolean fixedPreview = draft.layout.equals("next") || draft.layout.equals("circle");
        int height = fixedPreview ? draft.height() :
                Math.round(
                        draft.height() * draft.size / 100f
                                * Math.max(
                                        1f,
                                        a.getApplicationContext()
                                                .getResources()
                                                .getConfiguration()
                                                .fontScale));
        android.view.View rendered =
                WidgetRenderer.initial(a.getApplicationContext(), draft, width(), height)
                        .apply(a.getApplicationContext(), preview);
        preview.addView(rendered, new LinearLayout.LayoutParams(fixedPreview ? a.views.dp(width()) : -1, a.views.dp(height)));
        a.body.addView(preview);
        return rendered;
    }

    private void appearance(LinearLayout parent, android.view.View preview) {
        parent.addView(a.views.text(a.t("lookRow"), 13, a.muted));
        a.views.segmentedChoices(parent, "widget.look", Arrays.asList(
                new Choices.Option("app", a.t("widget_match_app")),
                new Choices.Option("light", a.t("phone_look_light")),
                new Choices.Option("dark", a.t("phone_look_dark"))), draft.look, value -> {
            draft.look = value;
            changed();
        });
        boolean circle = draft.layout.equals("circle");
        List<Choices.Option> styles = new ArrayList<>(Arrays.asList(
                new Choices.Option("appearance.theme", a.t("widget_theme")),
                new Choices.Option("appearance.background", a.t("widget_background"))));
        if (!circle) styles.add(new Choices.Option("shape", a.t("widget_shape")));
        String selectedStyle = circle && style.equals("shape") ? "appearance.theme" : style;
        a.views.segmentedChoices(
                parent,
                "widget.style",
                styles,
                selectedStyle,
                selected -> {
                    style = selected;
                    a.render();
                });
        try {
            if (selectedStyle.equals("shape")) {
                List<Choices.Option> shapes = new ArrayList<>();
                for (String shape : WidgetOptions.SHAPES)
                    shapes.add(new Choices.Option(shape, a.t("widget_shape_" + shape)));
                a.views.segmentedChoices(
                        parent,
                        "widget.shape",
                        shapes,
                        draft.shape,
                        value -> {
                            draft.shape = value;
                            changed();
                        });
            } else
                a.phoneUi.appearance.picker.widget(
                        parent,
                        selectedStyle,
                        selectedStyle.equals("appearance.theme") ? draft.theme : draft.scene,
                        selected -> {
                            draft.treatment = "custom";
                            if (selectedStyle.equals("appearance.theme")) draft.theme = selected;
                            else draft.scene = selected;
                            changed();
                        });
        } catch (Exception unavailable) {
            Log.w(TAG, "Widget settings failed", unavailable);
            a.notice("phone_settings_failed");
        }
        opacity(parent, preview);
    }

    private void opacity(LinearLayout parent, android.view.View preview) {
        TextView opacity =
                a.views.text(
                        String.format(
                                a.phoneUi.locale(),
                                a.t("widget_opacity_value"),
                                a.phoneUi.digits(Integer.toString(draft.opacity))),
                        14,
                        a.muted);
        parent.addView(opacity);
        SeekBar slider = new SeekBar(a);
        slider.setId(android.view.View.generateViewId());
        opacity.setLabelFor(slider.getId());
        slider.setContentDescription(a.t("widget_opacity"));
        slider.setMax(100);
        slider.setProgress(draft.opacity);
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(a.accent));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(a.accent));
        slider.setTag("widget.opacity");
        parent.addView(slider, new LinearLayout.LayoutParams(-1, a.views.dp(48)));
        slider.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {
                    private boolean tracking;

                    public void onStartTrackingTouch(SeekBar bar) { tracking = true; }

                    public void onStopTrackingTouch(SeekBar bar) {
                        tracking = false;
                        if (!persist()) a.render();
                    }

                    public void onProgressChanged(SeekBar bar, int value, boolean user) {
                        draft.opacity = value;
                        opacity.setText(
                                String.format(
                                        a.phoneUi.locale(),
                                        a.t("widget_opacity_value"),
                                        a.phoneUi.digits(Integer.toString(value))));
                        ((ImageView) preview.findViewById(R.id.widget_backdrop))
                                .setImageAlpha(value * 255 / 100);
                        if (!tracking && !persist()) a.render();
                    }
                });
    }

    private void placed() {
        int[] ids = PrayerWidget.ids(a);
        if (ids.length == 0) return;
        a.phoneUi.group(a.t("widget_yours"));
        Map<WidgetType, Integer> seen = new EnumMap<>(WidgetType.class);
        for (int placed : ids) {
            WidgetType type = WidgetType.of(WidgetOptions.read(a, placed));
            int number = seen.merge(type, 1, Integer::sum);
            String name = a.t(type.label) + (number == 1 ? "" : " " + a.phoneUi.digits(Integer.toString(number)));
            a.views.navigationRow(a.body, "widgets", name, "", () -> {
                id = placed;
                draft = WidgetOptions.read(a, placed);
                a.render();
            }).setTag("widget.placed." + placed);
        }
        a.phoneUi.endGroup();
    }

    private WidgetOptions defaults() {
        return WidgetOptions.from(a, PhoneStore.preferences(a).getString("widget-default", "{}"));
    }

    // Confirm storage before updating a widget or completing Android Add.
    @android.annotation.SuppressLint("ApplySharedPref")
    private boolean persist() {
        boolean placed = id != AppWidgetManager.INVALID_APPWIDGET_ID;
        if (placed && !PrayerWidget.owns(a, id)) {
            a.notice("phone_save_failed");
            return false;
        }
        boolean saved = placed ? draft.save(a, id)
                : PhoneStore.preferences(a).edit().putString("widget-default", draft.encode()).commit();
        if (!saved) {
            draft = placed ? WidgetOptions.read(a, id) : defaults();
            a.notice("phone_save_failed");
            return false;
        }
        if (placed) PrayerWidget.update(a, id);
        return true;
    }

    private void changed() {
        persist();
        a.render();
    }

    void footer(LinearLayout shell) {
        LinearLayout actions = a.views.actionBar(shell);
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID && !configuring) {
            a.views.primaryAction(actions, a.t("done"), this::cancel).setTag("widget.done");
            return;
        }
        a.views.primaryAction(actions, a.t(editingExisting ? "widget_update" : "widget_add"), this::add).setTag("widget.add");
    }

    private void add() {
        if (!persist()) return;
        if (configuring) {
            a.setResult(android.app.Activity.RESULT_OK,
                    new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id));
            a.finish();
            return;
        }
        AppWidgetManager manager = AppWidgetManager.getInstance(a);
        if (!manager.isRequestPinAppWidgetSupported()) {
            a.info(a.t("phone_widgets"), a.t("widget_manual"));
            return;
        }
        Intent pinned =
                new Intent(a, PrayerWidget.class)
                        .setAction(PrayerWidget.PINNED)
                        .putExtra("options", draft.encode());
        int flags =
                PendingIntent.FLAG_UPDATE_CURRENT
                        | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
        PendingIntent callback =
                PendingIntent.getBroadcast(a, (int) SystemClock.uptimeMillis(), pinned, flags);
        Bundle extras = new Bundle();
        extras.putParcelable(
                AppWidgetManager.EXTRA_APPWIDGET_PREVIEW,
                PrayerWidget.preview(a, draft, width(), draft.height()));
        manager.requestPinAppWidget(PrayerWidget.component(a, draft), extras, callback);
    }
}
