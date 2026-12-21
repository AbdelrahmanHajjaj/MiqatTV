package tv.miqat.companion;

import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

import tv.miqat.companion.core.CompanionContract;

/** Native Miqat surfaces and accessible controls, shared by the phone journeys. */
final class CompanionViews {
    private final MainActivity a;

    CompanionViews(MainActivity activity) {
        a = activity;
    }

    AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(a) {
            @Override
            public AlertDialog create() {
                AlertDialog dialog = super.create();
                // Material initializes a narrower width in onCreate; finish that before sizing.
                dialog.create();
                dialog.getWindow().setBackgroundDrawable(background(a.surface, 24));
                WindowManager.LayoutParams window = dialog.getWindow().getAttributes();
                window.gravity = Gravity.BOTTOM;
                window.width = WindowManager.LayoutParams.MATCH_PARENT;
                window.height = WindowManager.LayoutParams.WRAP_CONTENT;
                dialog.getWindow().setAttributes(window);
                dialog.setOnShowListener(ignored -> styleDialog(dialog));
                return dialog;
            }
        };
    }

    void styleDialog(AlertDialog dialog) {
        bottomDialog(dialog, a.surface, a.accent);
    }

    static void bottomDialog(AlertDialog dialog, int surface, int accent) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(surface);
        shape.setCornerRadius(24 * dialog.getContext().getResources().getDisplayMetrics().density);
        dialog.getWindow().setBackgroundDrawable(shape);
        dialog.getWindow().setGravity(Gravity.BOTTOM);
        dialog.getWindow().setLayout(-1, -2);
        for (int which :
                new int[] {
                    AlertDialog.BUTTON_POSITIVE,
                    AlertDialog.BUTTON_NEGATIVE,
                    AlertDialog.BUTTON_NEUTRAL
                }) {
            Button button = dialog.getButton(which);
            if (button != null) button.setTextColor(accent);
        }
    }

    LinearLayout actionBar(LinearLayout shell) {
        LinearLayout footer = column();
        if (a.getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE)
            footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setTag("screen.actions");
        footer.setPadding(dp(16), dp(4), dp(16), dp(8));
        footer.setBackgroundColor(a.ground);
        shell.addView(footer, new LinearLayout.LayoutParams(-1, -2));
        return footer;
    }

    LinearLayout secondaryActions(LinearLayout footer) {
        LinearLayout row = horizontal(footer);
        if (footer.getOrientation() == LinearLayout.HORIZONTAL)
            row.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        return row;
    }

    Button secondaryAction(LinearLayout row, String label, Runnable action) {
        Button button = button(row, label, action);
        button.setMinWidth(0);
        button.setBackground(
                new RippleDrawable(
                        ColorStateList.valueOf((a.accent & 0xffffff) | 0x33000000),
                        background(Color.TRANSPARENT, 24),
                        null));
        flex(button);
        return button;
    }

    Button primaryAction(LinearLayout footer, String label, Runnable action) {
        Button button = button(footer, label, action);
        if (footer.getOrientation() == LinearLayout.HORIZONTAL) flex(button);
        button.setBackground(
                new RippleDrawable(
                        ColorStateList.valueOf((a.ground & 0xffffff) | 0x33000000),
                        background(a.accent, 24),
                        null));
        button.setTextColor(a.ground);
        return button;
    }

    <T> ArrayAdapter<T> choices(java.util.List<T> options) {
        return new ArrayAdapter<T>(
                a,
                android.R.layout.simple_list_item_single_choice,
                new java.util.ArrayList<>(options)) {
            @Override
            public View getView(int position, View recycled, ViewGroup parent) {
                TextView view = (TextView) super.getView(position, recycled, parent);
                styleChoice(view);
                return view;
            }
        };
    }

    void styleChoice(TextView view) {
        view.setTextColor(a.ink);
        view.setTypeface(a.regular);
        view.setTextSize(16);
        view.setTextDirection(a.ar ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        if (view instanceof CheckedTextView)
            ((CheckedTextView) view).setCheckMarkTintList(new ColorStateList(
                    new int[][] {{android.R.attr.state_checked}, {}}, new int[] {a.accent, a.muted}));
        view.setMinHeight(dp(52));
        view.setLayoutDirection(a.ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
    }

    int dp(float value) {
        return Math.round(a.getResources().getDisplayMetrics().density * value);
    }

    LinearLayout column() {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.START);
        return l;
    }

    TextView text(String value, int size, int color) {
        TextView v = new TextView(a);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setTypeface(a.regular);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
        v.setLayoutDirection(a.ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        v.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        v.setGravity(Gravity.START);
        v.setTextDirection(a.ar ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        v.setPadding(0, dp(5), 0, dp(5));
        return v;
    }

    TextView heading(String value) {
        TextView v = text(value, 26, a.ink);
        v.setTypeface(a.heading);
        return v;
    }

    GradientDrawable background(int fill, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radius));
        return g;
    }

    GradientDrawable panel(int radius) {
        GradientDrawable panel = background(a.surface, radius);
        panel.setStroke(dp(1), (a.muted & 0xffffff) | 0x26000000);
        return panel;
    }

    LinearLayout card(LinearLayout parent) {
        LinearLayout c = column();
        c.setBackground(panel(22));
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        parent.addView(c, lp);
        return c;
    }

    LinearLayout navigationGroup(LinearLayout parent) {
        LinearLayout group = column();
        group.setTag("navigation.group");
        group.setBackground(panel(22));
        group.setClipToOutline(true);
        group.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
        group.setDividerDrawable(new android.graphics.drawable.ColorDrawable((a.muted & 0xffffff) | 0x22000000) {
            @Override public int getIntrinsicHeight() { return dp(1); }
        });
        group.setDividerPadding(dp(14));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.bottomMargin = dp(12);
        parent.addView(group, size);
        return group;
    }

    Button button(LinearLayout parent, String label, Runnable action) {
        Button b = new Button(a);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(a.accent);
        b.setTypeface(a.regular);
        b.setMinHeight(dp(48));
        GradientDrawable shape = background(a.surface, 24);
        b.setBackgroundTintList(null);
        b.setBackground(
                new RippleDrawable(
                        ColorStateList.valueOf((a.accent & 0x00ffffff) | 0x33000000), shape, null));
        b.setElevation(0);
        b.setStateListAnimator(null);
        b.setTextColor(
                new ColorStateList(
                        new int[][] {new int[] {android.R.attr.state_enabled}, new int[] {}},
                        new int[] {a.accent, a.muted}));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(5);
        lp.bottomMargin = dp(5);
        parent.addView(b, lp);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    Switch toggle(
            LinearLayout parent,
            String label,
            boolean checked,
            java.util.function.Consumer<Boolean> changed) {
        Switch toggle = new Switch(a);
        toggle.setText(label);
        toggle.setTextColor(a.ink);
        toggle.setTextSize(15);
        toggle.setTypeface(a.regular);
        toggle.setMinHeight(dp(48));
        toggle.setChecked(checked);
        int[][] states = {new int[] {android.R.attr.state_checked}, new int[] {}};
        toggle.setThumbTintList(new ColorStateList(states, new int[] {a.accent, a.muted}));
        toggle.setTrackTintList(
                new ColorStateList(
                        states,
                        new int[] {
                            (a.accent & 0xffffff) | 0x66000000, (a.muted & 0xffffff) | 0x44000000
                        }));
        toggle.setContentDescription(label);
        parent.addView(toggle, new LinearLayout.LayoutParams(-1, -2));
        toggle.setOnCheckedChangeListener((button, value) -> changed.accept(value));
        return toggle;
    }

    void leadingIcon(Button button, String name) {
        android.graphics.drawable.Drawable icon = Icons.get(a, name, a.accent);
        button.setCompoundDrawablesRelative(icon, null, null, null);
        button.setCompoundDrawablePadding(dp(8));
        button.setGravity(Gravity.CENTER);
        button.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        button.setSingleLine(true);
        button.setEllipsize(android.text.TextUtils.TruncateAt.END);
        button.addOnLayoutChangeListener(
                (view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                    int width =
                            icon.getBounds().width()
                                    + button.getCompoundDrawablePadding()
                                    + Math.round(
                                            button.getPaint()
                                                    .measureText(button.getText().toString()));
                    int inset = Math.max(dp(16), (right - left - width) / 2);
                    if (button.getPaddingStart() != inset || button.getPaddingEnd() != inset)
                        button.setPaddingRelative(
                                inset, button.getPaddingTop(), inset, button.getPaddingBottom());
                });
    }

    <T extends View> T bindAction(T button, String id) {
        if (!CompanionContract.INSTANCE.getActions().contains(id))
            throw new IllegalArgumentException("Unknown companion action: " + id);
        button.setTag(R.id.companion_action, id);
        return button;
    }

    LinearLayout horizontal(LinearLayout parent) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    void square(View view) {
        view.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(48));
        lp.setMarginStart(dp(3));
        lp.setMarginEnd(dp(3));
        view.setLayoutParams(lp);
    }

    void flex(View view) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMarginStart(dp(3));
        lp.setMarginEnd(dp(3));
        view.setLayoutParams(lp);
    }

    Button iconButton(LinearLayout parent, String icon, String label, Runnable action) {
        Button button = button(parent, "", action);
        square(button);
        button.setContentDescription(label);
        button.setTooltipText(label);
        button.setForeground(Icons.get(a, icon, a.accent));
        button.setForegroundGravity(Gravity.CENTER);
        button.setForegroundTintList(
                new ColorStateList(
                        new int[][] {new int[] {android.R.attr.state_enabled}, new int[] {}},
                        new int[] {a.accent, a.muted}));
        button.setPadding(0, 0, 0, 0);
        button.setBackground(
                new RippleDrawable(
                        ColorStateList.valueOf((a.accent & 0x00ffffff) | 0x22000000),
                        background(Color.TRANSPARENT, 24),
                        null));
        return button;
    }

    LinearLayout navigationRow(
            LinearLayout parent, String icon, String title, String subtitle, Runnable action) {
        LinearLayout row = horizontal(parent);
        boolean grouped = "navigation.group".equals(parent.getTag());
        row.setMinimumHeight(dp(60));
        row.setPadding(dp(14), dp(6), dp(14), dp(6));
        row.setBackground(
                new RippleDrawable(
                        ColorStateList.valueOf((a.accent & 0x00ffffff) | 0x22000000),
                        grouped ? background(0, 16) : panel(20),
                        null));
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) row.getLayoutParams();
        lp.bottomMargin = "navigation.group".equals(parent.getTag()) ? 0 : dp(4);
        ImageView glyph = new ImageView(a);
        glyph.setImageDrawable(Icons.get(a, icon, a.accent));
        glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        glyph.setPadding(dp(7), dp(7), dp(7), dp(7));
        glyph.setBackground(background((a.accent & 0xffffff) | 0x19000000, 12));
        LinearLayout.LayoutParams image = new LinearLayout.LayoutParams(dp(36), dp(36));
        image.setMarginEnd(dp(12));
        row.addView(glyph, image);
        TextView label = text(title, 14, a.ink);
        label.setTypeface(a.regular, Typeface.BOLD);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        if (!subtitle.isEmpty()) {
            TextView value = text(subtitle, 11, a.muted);
            value.setMaxWidth(dp(140));
            value.setMaxLines(2);
            value.setEllipsize(android.text.TextUtils.TruncateAt.END);
            value.setGravity(Gravity.END);
            value.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_END);
            value.setPaddingRelative(dp(10), dp(5), dp(10), dp(5));
            row.addView(value, new LinearLayout.LayoutParams(-2, -2));
        }
        ImageView arrow = new ImageView(a);
        arrow.setImageDrawable(Icons.get(a, "back", a.muted));
        arrow.setRotation(a.ar ? 0 : 180);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(arrow, new LinearLayout.LayoutParams(dp(20), dp(20)));
        row.setFocusable(true);
        row.setContentDescription(title + (subtitle.isEmpty() ? "" : ", " + subtitle));
        row.setOnClickListener(v -> action.run());
        return row;
    }

    void filterChoices(
            EditText search,
            ListView list,
            ArrayAdapter<Choices.Option> adapter,
            java.util.function.Supplier<String> selected) {
        search.addTextChangedListener(
                MainActivity.watcher(text ->
                        adapter.getFilter()
                                .filter(
                                        text,
                                        count -> {
                                            list.clearChoices();
                                            for (int i = 0; i < adapter.getCount(); i++)
                                                if (adapter.getItem(i).value.equals(selected.get()))
                                                    list.setItemChecked(i, true);
                                        })));
    }

    EditText searchField() {
        EditText search = new EditText(a);
        search.setImeOptions(
                search.getImeOptions()
                        | android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN);
        search.setSingleLine(true);
        search.setTextColor(a.ink);
        search.setHintTextColor(a.muted);
        search.setTypeface(a.regular);
        search.setHint(a.t("phone_search"));
        search.setContentDescription(a.t("phone_search"));
        return search;
    }

    void numberedSteps(LinearLayout parent, String instructions, String tag) {
        int number = 0;
        for (String instruction : instructions.split("\n")) {
            LinearLayout row = horizontal(parent);
            row.setGravity(Gravity.TOP);
            row.setPadding(0, dp(6), 0, dp(6));
            TextView marker = text(a.phoneUi.digits(Integer.toString(++number)), 14, a.accent);
            row.addView(marker, new LinearLayout.LayoutParams(dp(30), -2));
            TextView detail = text(instruction.replaceFirst("^[0-9٠-٩]+[.、]?\\s*", ""), 14, a.ink);
            row.addView(detail, new LinearLayout.LayoutParams(0, -2, 1));
            row.setTag(tag + "." + number);
        }
    }

    void segmentedChoices(
            LinearLayout parent,
            String tag,
            java.util.List<Choices.Option> choices,
            String selected,
            java.util.function.Consumer<String> changed) {
        choiceButtons(parent, tag, choices, selected, changed, false);
    }

    void verticalChoices(
            LinearLayout parent,
            String tag,
            java.util.List<Choices.Option> choices,
            String selected,
            java.util.function.Consumer<String> changed) {
        choiceButtons(parent, tag, choices, selected, changed, true);
    }

    private void choiceButtons(
            LinearLayout parent,
            String tag,
            java.util.List<Choices.Option> choices,
            String selected,
            java.util.function.Consumer<String> changed,
            boolean vertical) {
        class ChoiceGroup extends RadioGroup {
            int minimumCellWidth;

            ChoiceGroup() { super(a); }

            @Override protected void onMeasure(int width, int height) {
                int available = MeasureSpec.getSize(width) - getPaddingLeft() - getPaddingRight();
                boolean stack = vertical || MeasureSpec.getMode(width) != MeasureSpec.UNSPECIFIED
                        && available < getChildCount() * minimumCellWidth;
                int orientation = stack ? VERTICAL : HORIZONTAL;
                if (getOrientation() != orientation) {
                    setOrientation(orientation);
                    for (int i = 0; i < getChildCount(); i++) {
                        LayoutParams size = (LayoutParams) getChildAt(i).getLayoutParams();
                        size.width = stack ? LayoutParams.MATCH_PARENT : 0;
                        size.height = stack ? LayoutParams.WRAP_CONTENT : LayoutParams.MATCH_PARENT;
                        size.weight = stack ? 0 : 1;
                    }
                }
                super.onMeasure(width, height);
            }
        }
        ChoiceGroup group = new ChoiceGroup();
        group.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        group.setTag(tag);
        group.setPadding(dp(4), dp(4), dp(4), dp(4));
        group.setBackground(background((a.ground & 0xffffff) | 0xbb000000, 20));
        LinearLayout.LayoutParams outer = new LinearLayout.LayoutParams(-1, -2);
        outer.topMargin = dp(4);
        outer.bottomMargin = dp(12);
        parent.addView(group, outer);
        for (Choices.Option option : choices) {
            RadioButton button = new RadioButton(a);
            button.setId(View.generateViewId());
            button.setButtonDrawable(null);
            button.setText(option.toString());
            button.setTypeface(a.regular);
            button.setTextSize(13);
            button.setMinHeight(dp(48));
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setPadding(dp(8), dp(10), dp(8), dp(10));
            button.setGravity(Gravity.CENTER);
            button.setContentDescription(option.toString());
            button.setTag(tag + "." + option.value);
            boolean active = option.value.equals(selected);
            button.setChecked(active);
            button.setSelected(active);
            button.setTextColor(active ? a.accent : a.muted);
            GradientDrawable fill = background(active ? a.surface : Color.TRANSPARENT, 16);
            fill.setStroke(dp(1), active ? a.accent : (a.muted & 0xffffff) | 0x33000000);
            button.setBackground(
                    new RippleDrawable(
                            ColorStateList.valueOf((a.accent & 0xffffff) | 0x33000000),
                            fill,
                            null));
            button.setElevation(active ? dp(2) : 0);
            RadioGroup.LayoutParams size =
                    new RadioGroup.LayoutParams(vertical ? -1 : 0, vertical ? -2 : -1, vertical ? 0 : 1);
            size.setMargins(dp(2), dp(2), dp(2), dp(2));
            if (!vertical) {
                int labelWidth = (int) Math.ceil(button.getPaint().measureText(option.toString())) + button.getCompoundPaddingLeft()
                        + button.getCompoundPaddingRight();
                int cellWidth = Math.max(dp(48), labelWidth) + size.leftMargin + size.rightMargin;
                group.minimumCellWidth = Math.max(group.minimumCellWidth, cellWidth);
            }
            group.addView(button, size);
            button.setOnClickListener(v -> changed.accept(option.value));
        }
    }

    String sectionIcon(String id) {
        switch (id) {
            case "prayer":
            case "prayer-day":
            case "offsets":
                return "compass";
            case "reminders":
            case "tests":
                return "bell";
            case "appearance":
                return "mihrab";
            case "display":
                return "sun";
            case "radio":
                return "radio";
            case "network":
                return "wifi";
            case "favourites":
                return "star";
            case "device":
                return "tv";
            default:
                return "gear";
        }
    }

    boolean motionEnabled() {
        return android.animation.ValueAnimator.areAnimatorsEnabled()
                && (a.phoneUi == null
                        || a.phoneUi.settings == null
                        || !a.phoneUi.settings.value("display.reduce-motion").equals("true"));
    }

    void disableContent(View view) {
        view.setEnabled(false);
        if (view instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++)
                disableContent(((ViewGroup) view).getChildAt(i));
    }
}
