package tv.miqat.companion;

import android.app.Instrumentation;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import tv.miqat.companion.core.CompanionContract;
import tv.miqat.core.UiContract;
import tv.miqat.ui.AndroidUiBinding;

import static tv.miqat.companion.PhoneUiCheck.check;

final class PhoneUiCoverage {
    private static final Map<String, String> NATIVE_ALIASES = Map.of(
            "phone.language", "display.language",
            "phone.section.about", "device.about",
            "phone.section.offsets", "prayer.offsets",
            "phone.location.zone", "prayer.zone",
            "phone.playback-wave", "playback.controls",
            "phone.test.adhan", "tests.phone-adhan",
            "phone.test.notification", "tests.phone-notification",
            "phone.test.cancel", "tests.cancel");
    private static final Set<String> STRUCTURAL_TAGS = Set.of(
            "navigation.group", "location.fields", "screen.actions", "calendar.selected-day",
            "navigation", "navigation.back", "nav.prayers", "nav.calendar", "qibla.open", "widgets.open", "nav.tvs", "nav.phone-settings", "location.settings",
            "section.calculation", "section.audio", "section.fasting", "section.health",
            "section.appearance", "section.display", "section.widgets",
            "calendar.grid", "calendar.previous", "calendar.next",
            "calendar.selected.previous-day", "calendar.selected.next-day",
            "country", "location.advanced", "location.confirm", "location.detect", "coordinates.save",
            "phone_latitude", "phone_longitude", "length.preview", "length.stop", "day-overrides", "power-settings",
            "health.location-settings", "health.notification-permission", "health.notification-settings", "health.timing-permission",
            "theme.edit", "theme.import", "theme.own", "appearance.cancel");
    private static final Map<String, Set<String>> SETTINGS_ROUTES = Map.ofEntries(
            Map.entry("files.open", Set.of("phone-settings")),
            Map.entry("device.about", Set.of("phone-settings")),
            Map.entry("device.health", Set.of("phone-settings")),
            Map.entry("display.language", Set.of("display")),
            Map.entry("reminders.enabled", Set.of("health")),
            Map.entry("reminders.voice", Set.of("default-audio")),
            Map.entry("reminders.volume", Set.of("default-audio")),
            Map.entry("reminders.length-percent", Set.of("default-audio")),
            Map.entry("prayer.zone", Set.of("advanced-location")),
            Map.entry("prayer.today", Set.of("calendar")),
            Map.entry("playback.controls", Set.of("prayers")),
            Map.entry("tests.open", Set.of("audio")),
            Map.entry("tests.cancel", Set.of("audio", "tests")));
    private final PhoneData data;
    private final String language;
    private final Map<String, AndroidUiBinding> bindings = new LinkedHashMap<>();
    private final Map<String, String> sections = new LinkedHashMap<>();
    private final Set<String> expected = new LinkedHashSet<>();
    private final Set<String> found = new LinkedHashSet<>();

    static PhoneUiCoverage settings(MainActivity activity) {
        return new PhoneUiCoverage(activity, false);
    }

    static PhoneUiCoverage tests(MainActivity activity) {
        return new PhoneUiCoverage(activity, true);
    }

    private PhoneUiCoverage(MainActivity activity, boolean tests) {
        data = activity.phoneUi.data;
        language = activity.ar ? "ar" : "en";
        var actions = data.source.optJSONObject("contract").optJSONArray("actions");
        for (int i = 0; i < actions.length(); i++) {
            var action = actions.optJSONObject(i);
            String id = action.optString("id");
            sections.put(id, action.optString("section"));
        }
        data.controls.forEach((id, definition) -> sections.put(semanticId(id), definition.optString("section")));
        for (String id : data.presentedIds) {
            var binding = PhoneControls.INSTANCE.binding(id);
            bindings.put(id, binding);
            String section = binding.control().getSection();
            if (!section.equals("radio") && section.equals("tests") == tests)
                expected.add(id);
        }
    }

    Set<String> collect(MainActivity activity) {
        String screen = activity.section.isEmpty() ? activity.page : activity.section;
        View content = activity.findViewById(android.R.id.content);
        return collect(content, content, activity.body, screen);
    }

    Set<String> collect(View root, String screen) {
        View custom = root.findViewById(android.R.id.custom);
        return collect(root, custom, custom, screen);
    }

    private Set<String> collect(View root, View appContent, View body, String screen) {
        check(shown(root) && shown(body), "Native phone route is not attached in " + language);
        Set<String> route = new LinkedHashSet<>();
        Set<String> enabled = new LinkedHashSet<>();
        Set<String> segments = new LinkedHashSet<>();
        Map<String, View> localEditors = new LinkedHashMap<>();
        forEachShown(root, view -> {
            String id = controlId(view, view == body);
            if (segmentedOwner(view, id) != null)
                check(segments.add(id), "Duplicate native phone segmented editor " + id);
            String control = knownControl(id) ? id : editorOwner(view, id);
            if (control == null || !control.equals(id) && bindings.containsKey(control)) return;
            check(route.add(id), "Duplicate native phone control " + id + " in " + language);
            check(belongsOn(control, screen), "Native phone control " + control + " is misplaced on " + screen);
            if (bindings.containsKey(id)) {
                boolean belongsToSuite = expected.contains(id);
                check(belongsToSuite || id.equals("tests.cancel") && screen.equals("audio"),
                        "Native phone control " + id + " was captured in a different suite");
                if (hasEnabledEditor(id, view) && belongsToSuite) enabled.add(id);
            } else if (control.equals(id) && data.controls.containsKey(id)) {
                localEditors.put(id, view);
            } else if (id.equals("tests.phone-notification")) {
                check(clickable(view, true), "Native phone notification test is missing its enabled action in " + language);
            }
        });
        localEditors.forEach(this::checkLocalEditor);
        Set<String> utilityActions = new LinkedHashSet<>();
        forEachShown(appContent, view -> {
            if (view.getTag() instanceof String || view.getTag(R.id.companion_action) != null || !actionable(view)) return;
            String utility = settingsUtility(view, body, screen);
            check(utility != null, "Untagged native phone action on " + screen + ": " + view.getClass().getSimpleName());
            check(utilityActions.add(utility), "Duplicate native phone action " + utility + " on " + screen);
        });
        found.addAll(enabled);
        return enabled;
    }

    private String settingsUtility(View view, View body, String screen) {
        if (!clickable(view, false)) return null;
        CharSequence title;
        List<String> keys;
        if (view.getClass() == Button.class && onPage(view, body)) {
            title = ((Button) view).getText();
            keys = switch (screen) {
                case "phone-settings" -> List.of("phone_reset");
                case "calculation" -> List.of("phone_location_settings", "phone_app_settings");
                case "fasting" -> List.of("phone_location_needed", "phone_permission_notifications",
                        "phone_channel_settings", "phone_permission_exact");
                default -> List.of();
            };
        } else if (view instanceof LinearLayout row && row.getChildAt(1) instanceof TextView label) {
            title = label.getText();
            if (screen.equals("phone-settings") && row.getParent() instanceof View group
                    && group != body && onPage(row, body))
                keys = List.of("setup_again");
            else if (screen.equals("audio") && onPage(row, body))
                keys = List.of("phone_default_audio_title", "phone_full_screen_access", "phone_legacy_quiet");
            else return null;
        } else return null;
        for (String key : keys) if (data.text(key, language.equals("ar")).contentEquals(title)) return key;
        return null;
    }

    /** Directly on the page, in one of its cards, or in an inset block inside a card. */
    private static boolean onPage(View view, View body) {
        View parent = (View) view.getParent();
        if (parent != body && !"navigation.group".equals(parent.getTag())) parent = (View) parent.getParent();
        return parent == body || "navigation.group".equals(parent.getTag()) && parent.getParent() == body;
    }

    private boolean belongsOn(String id, String screen) {
        Set<String> routes = SETTINGS_ROUTES.get(id);
        if (routes != null) return routes.contains(screen);
        if (id.startsWith("offsets.") && screen.equals("offsets")) return true;
        if (id.startsWith("tests.") && bindings.containsKey(id)) return screen.equals("tests");
        if (id.startsWith("quiet.")) return screen.equals("legacy-quiet");
        return screen.equals(sections.get(id));
    }

    View fileAction(MainActivity activity, String tag) {
        String id = tag.startsWith("files.category.") ? "files.category" : tag;
        View view = id.equals("files.overwrite") ? activity.phoneUi.choiceDialog.getButton(-1) : activity.body.findViewWithTag(tag);
        check(activity.section.equals("settings_files") && "files".equals(sections.get(id))
                && shown(view) && tag.equals(view.getTag()) && hasEnabledEditor(id, view), "Missing settings action " + tag);
        if (id.equals("files.category")) check(view instanceof android.widget.CheckBox, "Expected a category checkbox");
        found.add(id);
        return view;
    }

    void verify() {
        Set<String> missing = new LinkedHashSet<>(expected);
        missing.removeAll(found);
        check(missing.isEmpty(), "Missing enabled native phone editors in " + language + ": " + missing);
    }

    static void forEachShown(View view, Consumer<View> visit) {
        if (!shown(view)) return;
        visit.accept(view);
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) forEachShown(group.getChildAt(i), visit);
    }

    static void showChoiceRow(Instrumentation test, ListView choices, int position) throws Exception {
        PhoneUiCheck.on(test, () -> {
            if (choiceRow(choices, position) == null) choices.setSelection(position);
        });
        LiveUiCheck.untilUi(test, () -> choiceRow(choices, position) != null);
    }

    static View choiceRow(ListView choices, int position) {
        check(choices.isEnabled(), "Native choice list is disabled");
        View row = choices.getChildAt(position - choices.getFirstVisiblePosition());
        return shown(row) ? row : null;
    }

    static void checkRejectedBinding(ViewGroup root, String tag, String action, Runnable collect, String expected) {
        Button extra = new Button(root.getContext());
        extra.setTag(tag);
        extra.setTag(R.id.companion_action, action);
        extra.setOnClickListener(ignored -> {});
        checkRejectedChild(root, extra, collect, expected);
    }

    static void checkRejectedChild(ViewGroup root, View extra, Runnable collect, String expected) {
        root.addView(extra);
        try {
            checkRejected(collect, expected);
        } finally {
            root.removeView(extra);
        }
    }

    static void checkRejected(Runnable action, String expected) {
        try {
            action.run();
        } catch (AssertionError error) {
            if (!expected.equals(error.getMessage())) throw error;
            return;
        }
        throw new AssertionError("Invalid native phone control passed: " + expected);
    }

    private String controlId(View view, boolean routeRoot) {
        String ordinary = ordinaryControlId(view, routeRoot);
        Object action = view.getTag(R.id.companion_action);
        if (action == null) return ordinary;
        check(action instanceof String, "Invalid native phone action " + action);
        String id = (String) action;
        var control = data.controls.get(id);
        String keyed = bindings.containsKey(id) || control == null ? id : control.optString("semanticId", id);
        check(knownControl(keyed), "Unknown explicit native phone action " + id);
        String owner = editorOwner(view, ordinary);
        String identified = owner == null ? ordinary : owner;
        check(!knownControl(identified) || identified.equals(keyed),
                "Conflicting native phone bindings " + identified + " and " + keyed);
        return owner == null ? keyed : ordinary;
    }

    private String ordinaryControlId(View view, boolean routeRoot) {
        if (!(view.getTag() instanceof String tag)) return "";
        String alias = NATIVE_ALIASES.get(tag);
        if (alias != null) return alias;
        String id = semanticId(storageTag(tag));
        if (id.startsWith("call.")) {
            if (knownPart(id, ".enabled.edit", ".edit"))
                return id.substring(0, id.length() - ".edit".length());
            if (knownPart(id, ".mode.choices", ".choices"))
                return id.substring(0, id.length() - ".choices".length());
            if (knownPart(id, ".before.default", ".default"))
                return id.substring(0, id.length() - ".default".length()) + "-explicit";
        }
        check(knownControl(id) || routeRoot && CompanionContract.INSTANCE.getScreens().contains(id)
                        || structuralTag(view, id) || editorOwner(view, id) != null || !hasAction(view),
                "Unknown native phone binding " + id);
        return id;
    }

    private String semanticId(String storageId) {
        var control = data.controls.get(storageId);
        return control == null ? storageId : control.optString("semanticId", storageId);
    }

    private boolean knownControl(String id) {
        return bindings.containsKey(id) || sections.containsKey(id) || data.controls.containsKey(id);
    }

    static boolean actionable(View view) {
        return view.isClickable() || view.hasOnClickListeners() || view.isLongClickable() || view.isContextClickable()
                || view instanceof Button || view instanceof EditText || view instanceof SeekBar
                || view instanceof android.widget.AdapterView<?>;
    }

    private static boolean hasAction(View view) {
        if (actionable(view)) return true;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (shown(child) && hasAction(child)) return true;
            }
        }
        return false;
    }

    private boolean structuralTag(View view, String id) {
        return STRUCTURAL_TAGS.contains(id)
                || view instanceof Button && id.matches("calendar\\.day\\.(?:[1-9]|[12][0-9]|3[01])")
                || view instanceof ViewGroup && id.matches("calendar\\.event\\.(?:[1-9]|[12][0-9]|3[01])")
                || id.startsWith("prayer-settings.")
                        && knownControl("call." + id.substring("prayer-settings.".length()) + ".mode");
    }

    private String editorOwner(View view, String id) {
        String segmented = segmentedOwner(view, id);
        if (segmented != null) return semanticId(segmented);
        if (cityEditor(view)) return "prayer.location";
        for (var parent = view.getParent(); parent instanceof View ancestor; parent = ancestor.getParent()) {
            if (ancestor.getTag() instanceof String tag) {
                String control = storageTag(tag);
                if (!id.startsWith(control + ".")) continue;
                if (ancestor instanceof RadioGroup && view instanceof RadioButton) {
                    segmented = segmentedOwner(ancestor, control);
                    if (segmented != null) return semanticId(segmented);
                    String alias = NATIVE_ALIASES.get(tag);
                    if (alias != null && editorWidget(alias) == AndroidUiBinding.Widget.SEGMENTS) return alias;
                }
                if (!knownControl(control)) continue;
                String part = id.substring(control.length());
                if (rowEditorPart(view, ancestor, control, part)) return semanticId(control);
            }
        }
        return null;
    }

    private static boolean cityEditor(View view) {
        return view instanceof Button && "phone.city".equals(view.getTag())
                && view.getParent() instanceof View row && "prayer.location".equals(row.getTag(R.id.companion_action));
    }

    private AndroidUiBinding.Widget editorWidget(String control) {
        var binding = bindings.get(semanticId(control));
        if (binding != null) return binding.widget();
        var definition = data.controls.get(control);
        if (definition == null) return null;
        return switch (definition.optString("kind")) {
            case "toggle" -> AndroidUiBinding.Widget.SWITCH;
            case "number" -> definition.optString("editor").equals("time")
                    ? AndroidUiBinding.Widget.LIST : AndroidUiBinding.Widget.STEPPER;
            case "choice" -> {
                var choices = definition.optJSONArray("choices");
                boolean segmented = definition.optString("component").equals("segments")
                        || control.startsWith("call.") && control.endsWith(".mode")
                        || !definition.has("component") && !control.endsWith(".voice")
                        && choices != null && choices.length() <= 5;
                yield segmented ? AndroidUiBinding.Widget.SEGMENTS : AndroidUiBinding.Widget.LIST;
            }
            default -> null;
        };
    }

    private void checkLocalEditor(String id, View view) {
        String tag = String.valueOf(view.getTag());
        String expectedEditor;
        boolean present;
        if (data.controls.get(id).optString("editor").equals("weekdays")) {
            expectedEditor = "weekday buttons";
            present = true;
            for (int day = 0; day < 7; day++) {
                View button = uniqueEditor(view, tag + "." + day);
                present &= button instanceof Button && clickable(button, false);
            }
        } else if (id.endsWith(".length-percent")) {
            expectedEditor = "length slider";
            present = uniqueEditor(view, tag + ".edit") instanceof SeekBar;
        } else if (id.endsWith(".before-explicit") && tag.endsWith(".before.default")) {
            expectedEditor = "Use default button";
            present = view instanceof Button && clickable(view, false);
        } else {
            var widget = editorWidget(id);
            expectedEditor = String.valueOf(widget);
            present = widget != null && matchesEditor(view, widget, false);
        }
        check(present, "Native phone control " + id + " is missing its " + expectedEditor + " editor in " + language);
    }

    private boolean rowEditorPart(View view, View row, String control, String part) {
        var definition = data.controls.get(control);
        String editor = definition == null ? "" : definition.optString("editor");
        if (editor.equals("weekdays"))
            return view instanceof Button && part.matches("\\.[0-6]");
        if (editor.equals("time")) return part.equals(".edit") && view instanceof TextView;
        if (control.endsWith(".length-percent")) return part.equals(".edit") && view instanceof SeekBar;
        AndroidUiBinding.Widget widget = editorWidget(control);
        if (widget == null) return false;
        return switch (widget) {
            case SWITCH -> part.equals(".edit") && view instanceof Switch;
            case LIST -> part.equals(".edit") && view instanceof TextView;
            case STEPPER -> switch (part) {
                case ".edit" -> view instanceof ViewGroup;
                case ".input" -> view instanceof EditText;
                case ".minus", ".plus" -> view instanceof Button;
                default -> false;
            };
            case CAROUSEL -> view instanceof ViewGroup && part.startsWith(".option.")
                    && view.getParent() == carouselTrack(row);
            default -> false;
        };
    }

    private String segmentedOwner(View view, String id) {
        String suffix = ".choices";
        if (!(view instanceof RadioGroup) || !knownPart(id, suffix, suffix)) return null;
        String control = id.substring(0, id.length() - suffix.length());
        var widget = editorWidget(control);
        if (widget != AndroidUiBinding.Widget.SEGMENTS
                && (widget != AndroidUiBinding.Widget.LIST || bindings.containsKey(semanticId(control)))) return null;
        if (control.startsWith("call.") && control.endsWith(".mode")) return control;
        for (var parent = view.getParent(); parent instanceof View ancestor; parent = ancestor.getParent()) {
            if (ancestor.getTag() instanceof String tag && storageTag(tag).equals(control)) return control;
        }
        return null;
    }

    private boolean knownPart(String id, String ending, String part) {
        return id.endsWith(ending) && knownControl(id.substring(0, id.length() - part.length()));
    }

    private static String storageTag(String tag) {
        return tag.startsWith("phone.") ? tag.substring("phone.".length()) : tag;
    }

    private boolean hasEnabledEditor(String id, View view) {
        var binding = bindings.get(id);
        check(binding != null, "Missing presented phone binding " + id + " in " + language);
        if (binding.widget() == AndroidUiBinding.Widget.SEGMENTS) checkSegmentChoices(id, view);
        if (binding.widget() == AndroidUiBinding.Widget.CAROUSEL)
            checkChoiceIds(id, view, carouselPrefix(view), carouselOptions(view));
        if (matchesEditor(view, binding.widget(), true)) return true;
        check(matchesEditor(view, binding.widget(), false),
                "Native phone control " + id + " is missing its " + binding.widget() + " editor in " + language);
        return false;
    }

    static boolean matchesEditor(View view, AndroidUiBinding.Widget widget, boolean requireEnabled) {
        if (!available(view, requireEnabled)) return false;
        String tag = String.valueOf(view.getTag());
        return switch (widget) {
            case BUTTON, DISCLOSURE -> clickable(view, requireEnabled);
            case LIST -> hasListEditor(view, tag, requireEnabled);
            case SWITCH -> hasSwitchEditor(view, tag, requireEnabled);
            case STEPPER -> hasStepperEditor(view, tag, requireEnabled);
            case SEGMENTS -> hasSegments(segmentGroup(view), requireEnabled);
            case CAROUSEL -> view instanceof HorizontalScrollView && hasCarouselOptions(view, requireEnabled);
            case COMPASS, HIDDEN -> false;
        };
    }

    private void checkSegmentChoices(String id, View view) {
        View editor = segmentGroup(view);
        check(editor instanceof RadioGroup && editor.getTag() instanceof String,
                "Missing native phone segmented editor " + id);
        RadioGroup group = (RadioGroup) editor;
        check(group.getOrientation() == RadioGroup.HORIZONTAL, "Single-row choice group " + id);
        String prefix = storageTag((String) group.getTag()) + ".";
        var choices = new ArrayList<View>();
        for (int i = 0; i < group.getChildCount(); i++) {
            View choice = group.getChildAt(i);
            if (shown(choice)) choices.add(choice);
        }
        checkChoiceIds(id, view, prefix, choices);
    }

    private void checkChoiceIds(String id, View view, String prefix, List<View> choices) {
        String failure = "Native phone choice IDs differ for " + id;
        var definition = data.controls.get(storageTag(String.valueOf(view.getTag())));
        var resolved = definition == null ? null : definition.optJSONArray("choices");
        var expectedChoices = new ArrayList<String>();
        if (resolved == null) expectedChoices.addAll(List.of(UiContract.INSTANCE.choices(id)));
        else for (int i = 0; i < resolved.length(); i++) expectedChoices.add(resolved.optString(i));
        var visibleChoices = new ArrayList<String>();
        for (View choice : choices) {
            String tag = storageTag(String.valueOf(choice.getTag()));
            check(tag.startsWith(prefix), failure);
            visibleChoices.add(tag.substring(prefix.length()));
        }
        check(visibleChoices.equals(expectedChoices), failure);
    }

    private static View segmentGroup(View view) {
        return view instanceof RadioGroup ? view : uniqueEditor(view, view.getTag() + ".choices");
    }

    private static View uniqueEditor(View row, String tag) {
        String id = storageTag(tag);
        var editors = new ArrayList<View>();
        forEachShown(row, view -> {
            if (view.getTag() instanceof String candidate && id.equals(storageTag(candidate))) editors.add(view);
        });
        check(editors.size() <= 1, "Duplicate native phone editor " + tag);
        return editors.isEmpty() ? null : editors.get(0);
    }

    private static boolean hasStepperEditor(View row, String tag, boolean requireEnabled) {
        View track = uniqueEditor(row, tag + ".edit");
        View field = uniqueEditor(row, tag + ".input");
        View minus = uniqueEditor(row, tag + ".minus");
        View plus = uniqueEditor(row, tag + ".plus");
        if (!(track instanceof ViewGroup) || track.getParent() != row || !(field instanceof EditText input)
                || !(minus instanceof Button) || !(plus instanceof Button)
                || input.getParent() != track || minus.getParent() != track || plus.getParent() != track) return false;
        check(!track.isLongClickable() && !track.isContextClickable(), "Unexpected native phone stepper action " + tag);
        var targets = new ArrayList<View>();
        forEachShown(row, target -> {
            if (target != track && (target.isClickable() || target instanceof Button || target instanceof EditText))
                targets.add(target);
        });
        var expected = List.of(minus, input, plus);
        check(targets.size() <= expected.size(), "Unexpected native phone stepper action " + tag);
        return targets.equals(expected) && available(track, requireEnabled)
                && (clickable(input, requireEnabled) || available(input, requireEnabled) && input.isFocusable())
                && clickable(minus, requireEnabled) && clickable(plus, requireEnabled);
    }

    private static boolean hasListEditor(View view, String tag, boolean requireEnabled) {
        View named = uniqueEditor(view, tag + ".edit");
        View city = "prayer.location".equals(view.getTag(R.id.companion_action)) ? uniqueEditor(view, "phone.city") : null;
        var targets = new ArrayList<View>();
        forEachShown(view, candidate -> {
            if (clickable(candidate, false)) targets.add(candidate);
        });
        check(targets.size() <= 1, "Duplicate native phone list editor " + tag);
        if (targets.isEmpty()) return false;
        View target = targets.get(0);
        return (target == view || target == named && target instanceof TextView || target == city && cityEditor(target))
                && available(target, requireEnabled);
    }

    private static boolean hasSegments(View view, boolean requireEnabled) {
        if (!(view instanceof RadioGroup group) || !available(group, requireEnabled) || group.getChildCount() == 0)
            return false;
        Set<String> tags = new LinkedHashSet<>();
        for (int i = 0; i < group.getChildCount(); i++) {
            View option = group.getChildAt(i);
            if (!(option instanceof RadioButton) || !clickable(option, requireEnabled)
                    || !(option.getTag() instanceof String tag)) return false;
            check(tags.add(storageTag(tag)), "Duplicate native phone choice " + tag);
        }
        return true;
    }

    private static boolean hasCarouselOptions(View view, boolean requireEnabled) {
        var options = carouselOptions(view);
        return !options.isEmpty() && options.stream().allMatch(option -> clickable(option, requireEnabled));
    }

    private static String carouselPrefix(View view) {
        return storageTag(String.valueOf(view.getTag())) + ".option.";
    }

    private static ViewGroup carouselTrack(View view) {
        if (view instanceof HorizontalScrollView scroll && scroll.getChildCount() == 1
                && scroll.getChildAt(0) instanceof ViewGroup track && shown(track)) return track;
        return null;
    }

    private static List<View> carouselOptions(View view) {
        var options = new ArrayList<View>();
        ViewGroup track = carouselTrack(view);
        if (track == null) return options;
        Set<String> tags = new LinkedHashSet<>();
        String optionPrefix = carouselPrefix(view);
        String nestedAction = "Nested native phone carousel action for " + storageTag(String.valueOf(view.getTag()));
        for (int i = 0; i < track.getChildCount(); i++) {
            View tile = track.getChildAt(i);
            if (!shown(tile)) continue;
            if (tile instanceof ViewGroup group) {
                for (int j = 0; j < group.getChildCount(); j++) {
                    View child = group.getChildAt(j);
                    check(!shown(child) || !hasAction(child), nestedAction);
                }
            }
            if (tile.getTag() instanceof String tag) {
                String id = storageTag(tag);
                if (id.startsWith(optionPrefix)) check(tags.add(id), "Duplicate native phone choice " + tag);
            }
            options.add(tile);
        }
        return options;
    }

    private static boolean hasSwitchEditor(View row, String tag, boolean requireEnabled) {
        View named = row instanceof Switch ? row : uniqueEditor(row, tag + ".edit");
        var switches = new ArrayList<Switch>();
        forEachShown(row, view -> {
            if (view instanceof Switch toggle) switches.add(toggle);
        });
        check(switches.size() <= 1, "Duplicate native phone switch editor " + tag);
        return !switches.isEmpty() && switches.get(0) == named
                && available(named, requireEnabled) && named.isClickable();
    }

    private static boolean clickable(View view, boolean requireEnabled) {
        return available(view, requireEnabled) && view.isClickable() && view.hasOnClickListeners();
    }

    private static boolean available(View view, boolean requireEnabled) {
        return shown(view) && (!requireEnabled || view.isEnabled());
    }

    private static boolean shown(View view) {
        return view != null && view.isAttachedToWindow() && view.isShown();
    }
}
