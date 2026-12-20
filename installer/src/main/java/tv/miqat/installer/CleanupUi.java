package tv.miqat.installer;

import android.app.AlertDialog;
import android.content.Context;
import android.util.Log;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tv.miqat.companion.core.TvServiceUse;

/** Review and recovery, shared by the setup and paired TV entry points. */
final class CleanupUi {
    private record Row(String id, String name, Setup.Bloat app, Tv.AppState state, boolean owned, boolean protectedApp,
                       String use) {
        boolean selectable() { return state == Tv.AppState.ON && !protectedApp && app != null; }
        boolean recommended() { return selectable() && app.suggested; }
        boolean restorable() { return state == Tv.AppState.OFF && owned; }
    }

    private record Review(List<Row> rows, Set<String> last, boolean matched, boolean available, boolean checkedServices) {}

    private final MainActivity a;
    private final Tv tv;
    private final Runnable exit;
    private final boolean setup;
    private final Set<String> selected = new LinkedHashSet<>();
    private boolean expanded;
    private boolean statusExpanded;
    private boolean attempted;
    private volatile boolean paused;
    private TextView apply;
    private volatile Setup.Catalogue catalogue;
    private volatile String reviewedFirmware;

    CleanupUi(MainActivity a, Tv tv, boolean setup, Runnable exit) {
        this.a = a;
        this.tv = tv;
        this.setup = setup;
        this.exit = exit;
    }

    void open() {
        if (!setup) { scan(); return; }
        frame(R.string.cleanup_intro);
        a.foot(Ui.primary(a, a.getString(R.string.cleanup_review), v -> a.go(this::scan)));
        finishAction();
    }

    void pause() { paused = true; }

    private void scan() {
        frame(R.string.clean_loading);
        a.add(a.waiting(a.getString(R.string.clean_loading)), 18);
        finishAction();
        int generation = a.gen;
        a.work.execute(() -> {
            try {
                Review review = read();
                a.post(generation, () -> {
                    selected.clear();
                    for (Row row : review.rows()) if (row.recommended()) selected.add(row.id());
                    render(review);
                });
            } catch (Exception unavailable) {
                Log.w("MiqatInstaller", "Could not scan the TV apps", unavailable);
                a.post(generation, () -> {
                    frame(R.string.clean_connection);
                    a.foot(Ui.primary(a, a.getString(R.string.try_again), v -> a.go(this::scan)));
                    finishAction();
                });
            }
        });
    }

    private Review read() throws Exception {
        Tv.Inventory inventory = tv.inventory();
        String firmware = tv.cleanupFirmware();
        Setup.Catalogue source = catalogue(a, firmware);
        catalogue = source;
        reviewedFirmware = firmware;
        Map<String, String> names = new HashMap<>();
        Set<String> protectedApps = new LinkedHashSet<>(source.keepEnabled);
        TvServiceUse services = null;
        boolean applyAvailable;
        try {
            services = tv.serviceUse();
            boolean miqatHome = Safety.sameHome(tv.home(), "tv.miqat.home/.MainActivity");
            protectedApps.addAll(tv.wantedApps());
            applyAvailable = miqatHome && inventory.installed().stream().noneMatch(pkg -> pkg.startsWith("com.cvte."));
        } catch (Exception unavailable) {
            Log.w("MiqatInstaller", "Could not inspect the TV for cleanup", unavailable);
            applyAvailable = false;
        }
        try {
            JSONArray list = tv.list("apps");
            boolean ar = Ui.arabic(a);
            for (int i = 0; i < list.length(); i++) {
                JSONObject app = list.getJSONObject(i);
                String label = app.optString(ar ? "ar" : "en");
                if (!label.trim().isEmpty()) names.put(app.getString("p"), label);
            }
        } catch (Exception unavailable) {
            Log.w("MiqatInstaller", "Could not read app names from the TV", unavailable);
        }
        Map<String, Setup.Bloat> relevant = new LinkedHashMap<>();
        for (Setup.Bloat app : source.apps) if (inventory.installed().contains(app.pkg)) relevant.put(app.pkg, app);
        for (String pkg : source.keepEnabled) if (inventory.installed().contains(pkg)) relevant.putIfAbsent(pkg, null);
        for (String pkg : inventory.disabled()) if (Safety.packageName(pkg)) relevant.putIfAbsent(pkg, null);
        for (String pkg : inventory.history()) relevant.putIfAbsent(pkg, null);
        List<Row> rows = new ArrayList<>();
        for (Map.Entry<String, Setup.Bloat> item : relevant.entrySet()) {
            String pkg = item.getKey();
            String use = services == null ? "" : serviceUse(services, pkg, names);
            rows.add(new Row(pkg, names.getOrDefault(pkg, fallbackName(pkg)), item.getValue(), inventory.state(pkg),
                    inventory.history().contains(pkg), !applyAvailable || protectedApps.contains(pkg) || Safety.protectedPackage(pkg)
                            || services.protectedApp(pkg), use));
        }
        Set<String> last = tv.recovery == null ? Collections.emptySet() : tv.recovery.lastCleanup();
        return new Review(rows, last, source.matched, source.available, services != null);
    }

    private String serviceUse(TvServiceUse services, String pkg, Map<String, String> names) {
        List<String> lines = new ArrayList<>();
        if (services.screensaver(pkg)) lines.add(a.getString(R.string.cleanup_screensaver));
        for (String client : services.usedBy(pkg)) {
            String label = names.getOrDefault(client, client);
            if (services.screensaver(client)) label = a.getString(R.string.cleanup_screensaver) + " · " + label;
            lines.add(a.getString(R.string.cleanup_used_by) + " " + label);
        }
        return String.join("\n", lines);
    }

    static Setup.Catalogue catalogue(Context context, String firmware) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("clean-catalog.tsv"), StandardCharsets.UTF_8))) {
            StringBuilder text = new StringBuilder();
            for (String line; (line = reader.readLine()) != null;) text.append(line).append('\n');
            return Setup.parseCatalogue(text.toString(), firmware);
        } catch (IOException unavailable) {
            Log.w("MiqatInstaller", "Could not read the cleanup catalogue", unavailable);
            return Setup.parseCatalogue(null, firmware);
        }
    }

    private void render(Review review) {
        List<Row> recommended = new ArrayList<>(), optional = new ArrayList<>(), off = new ArrayList<>();
        for (Row row : review.rows()) {
            if (row.recommended()) recommended.add(row);
            else if (row.state() != Tv.AppState.ON) off.add(row);
            else optional.add(row);
        }
        frame(!review.checkedServices() ? R.string.cleanup_services_unavailable
                : !review.available() ? R.string.clean_offline : !review.matched() ? R.string.cleanup_no_profile
                : recommended.isEmpty() ? R.string.cleanup_no_recommendations : R.string.cleanup_exact);
        if (!recommended.isEmpty()) section(R.string.clean_recommended, recommended);
        List<Row> owned = new ArrayList<>(), previous = new ArrayList<>();
        for (Row row : off) {
            if (row.restorable()) owned.add(row);
            else previous.add(row);
        }
        if (!owned.isEmpty()) section(R.string.cleanup_miqat_off, owned);
        if (!previous.isEmpty()) disclosure(previous, true);
        List<Row> last = new ArrayList<>();
        for (Row row : off) if (row.restorable() && review.last().contains(row.id())) last.add(row);
        if (!last.isEmpty()) a.add(Ui.secondary(a, a.getString(R.string.cleanup_undo_last),
                v -> confirm(R.string.cleanup_undo_last, last, true)), 12);
        if (!optional.isEmpty()) {
            optional.sort(java.util.Comparator.comparing(row -> row.app() == null || row.app().guidance == null));
            disclosure(optional, false);
        }
        if (review.rows().isEmpty() && review.available())
            a.add(Ui.small(a, a.getString(R.string.cleanup_empty_review)), 14);
        apply = Ui.primary(a, a.getString(R.string.clean_review), v -> {
            List<Row> changes = new ArrayList<>();
            for (Row row : review.rows()) if (row.selectable() && selected.contains(row.id())) changes.add(row);
            if (!changes.isEmpty()) confirm(R.string.clean_review, changes, false);
        });
        updateApply();
        if (setup && recommended.isEmpty()) finishAction(true);
        a.foot(apply);
        if (!setup || !recommended.isEmpty()) finishAction();
        if (!setup) a.add(Ui.secondary(a, a.getString(R.string.try_again), v -> a.go(this::scan)), 10);
    }

    private void disclosure(List<Row> rows, boolean status) {
        LinearLayout extra = Ui.column(a);
        boolean open = status ? statusExpanded : expanded;
        int title = status ? R.string.cleanup_off_heading : R.string.cleanup_other;
        TextView disclosure = Ui.secondary(a, a.getString(title), v -> {
            boolean opening = extra.getVisibility() != View.VISIBLE;
            if (status) statusExpanded = opening; else expanded = opening;
            v.setSelected(opening);
            extra.setVisibility(opening ? View.VISIBLE : View.GONE);
        });
        disclosure.setSelected(open);
        a.add(disclosure, 16);
        for (Row row : rows) extra.addView(row(row), Ui.wide(a, 8));
        extra.setVisibility(open ? View.VISIBLE : View.GONE);
        a.add(extra, 0);
    }

    private void section(int heading, List<Row> rows) {
        LinearLayout card = Ui.card(a);
        card.addView(Ui.label(a, a.getString(heading)));
        for (Row row : rows) card.addView(row(row), Ui.wide(a, 8));
        a.add(card, 14);
    }

    private View row(Row row) {
        LinearLayout box = Ui.column(a);
        if (row.selectable()) {
            CheckBox choice = new CheckBox(a);
            choice.setText(row.name());
            choice.setContentDescription(row.name() + " · " + a.getString(R.string.cleanup_on));
            choice.setTextColor(Ui.palette(a).ink);
            choice.setMinHeight(Ui.dp(a, 48));
            choice.setChecked(selected.contains(row.id()));
            choice.setOnCheckedChangeListener((button, checked) -> {
                if (checked) selected.add(row.id()); else selected.remove(row.id());
                updateApply();
            });
            box.addView(choice);
        } else box.addView(Ui.label(a, row.name()));
        if (row.use().isEmpty() || row.state() != Tv.AppState.ON) box.addView(Ui.small(a, a.getString(status(row))));
        if (!row.use().isEmpty()) box.addView(Ui.small(a, row.use()));
        if (row.selectable() || row.app() != null && row.app().guidance != null)
            box.addView(Ui.small(a, explanation(row)), Ui.wide(a, 2));
        box.addView(Ui.secondary(a, a.getString(R.string.clean_package_details), v -> {
            new AlertDialog.Builder(a).setTitle(row.name()).setMessage(row.id())
                    .setPositiveButton(android.R.string.ok, null).show();
        }), Ui.wide(a, 4));
        if (row.restorable()) box.addView(Ui.secondary(a, a.getString(R.string.cleanup_restore_one),
                v -> confirm(R.string.cleanup_restore_one, Collections.singletonList(row), true)), Ui.wide(a, 4));
        return box;
    }

    private String explanation(Row row) {
        if (row.app().guidance != null) return row.app().guidance.text(Ui.arabic(a));
        return a.getString(row.recommended() ? impact(row.app().kind) : R.string.cleanup_impact_optional);
    }

    private int status(Row row) {
        return switch (row.state()) {
            case UNKNOWN -> R.string.cleanup_unknown;
            case OFF -> row.owned() ? R.string.cleanup_miqat_off : R.string.cleanup_already_off;
            case ON -> row.protectedApp() ? R.string.cleanup_protected : R.string.cleanup_on;
        };
    }

    private static int impact(String kind) {
        return switch (kind) {
            case "tracking" -> R.string.cleanup_impact_tracking;
            case "ads" -> R.string.cleanup_impact_ads;
            case "demo" -> R.string.cleanup_impact_demo;
            default -> R.string.cleanup_impact_optional;
        };
    }

    private void updateApply() {
        if (apply == null) return;
        apply.setEnabled(!selected.isEmpty());
        apply.setText(selected.isEmpty() ? a.getString(R.string.clean_review)
                : a.getString(R.string.clean_button, String.valueOf(selected.size())));
    }

    private void confirm(int title, List<Row> rows, boolean restoring) {
        List<String> names = new ArrayList<>();
        for (Row row : rows) names.add(restoring ? row.name() : row.name() + "\n" + explanation(row));
        new AlertDialog.Builder(a).setTitle(title).setMessage(String.join("\n\n", names))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(restoring ? R.string.cleanup_restore_one : R.string.cleanup_confirm_turn_off,
                        (dialog, which) -> a.go(() -> change(rows, restoring))).show();
    }

    private void change(List<Row> rows, boolean restoring) {
        attempted = true;
        paused = false;
        frame(restoring ? R.string.restoring_title : R.string.cleaning_title);
        a.back = null;
        a.add(a.waiting(a.getString(R.string.clean_loading)), 14);
        int generation = a.gen;
        a.work.execute(() -> {
            Map<Row, Tv.Outcome> results = new LinkedHashMap<>();
            if (!restoring && tv.recovery != null) tv.recovery.beginCleanup();
            try {
                for (Row row : rows) {
                    Tv.Outcome outcome;
                    try {
                        if (paused || Thread.currentThread().isInterrupted()) outcome = Tv.Outcome.NOT_CHANGED;
                        else if (restoring) outcome = tv.restoreCleaned(row.id());
                        else if (!reviewedFirmware.equals(tv.cleanupFirmware())) outcome = Tv.Outcome.UNKNOWN;
                        else if (catalogue.keepEnabled.contains(row.id())) outcome = Tv.Outcome.PROTECTED;
                        else outcome = tv.disable(row.id());
                    } catch (Exception unavailable) { Log.w("MiqatInstaller", "Could not disable a TV app", unavailable); outcome = Tv.Outcome.UNKNOWN; }
                    results.put(row, outcome);
                }
            } finally {
                if (!restoring && tv.recovery != null) tv.recovery.endCleanup();
            }
            a.post(generation, () -> result(results));
        });
    }

    private void result(Map<Row, Tv.Outcome> results) {
        frame(R.string.cleanup_results);
        for (Map.Entry<Row, Tv.Outcome> entry : results.entrySet()) {
            Row row = entry.getKey();
            LinearLayout card = Ui.card(a);
            card.addView(Ui.label(a, row.name()));
            card.addView(Ui.small(a, a.getString(switch (entry.getValue()) {
                case OFF -> R.string.cleanup_miqat_off;
                case ON -> R.string.cleanup_on;
                case PROTECTED -> R.string.cleanup_protected;
                case NOT_CHANGED -> R.string.cleanup_unchanged;
                case UNKNOWN -> R.string.cleanup_unknown;
            })));
            if (entry.getValue() == Tv.Outcome.OFF) card.addView(Ui.secondary(a,
                    a.getString(R.string.cleanup_restore_one), v -> confirm(R.string.cleanup_restore_one, Collections.singletonList(row), true)));
            a.add(card, 10);
        }
        a.foot(Ui.primary(a, a.getString(R.string.cleanup_review), v -> a.go(this::scan)));
        finishAction();
    }

    private String fallbackName(String pkg) {
        return switch (pkg) {
            case "com.google.android.feedback" -> a.getString(R.string.clean_name_feedback);
            case "com.google.android.tvrecommendations" -> a.getString(R.string.clean_name_recommendations);
            case "com.google.android.partnersetup" -> a.getString(R.string.clean_name_partner);
            case "com.google.android.tungsten.setupwraith" -> a.getString(R.string.clean_name_tv_setup);
            case "com.google.android.katniss" -> a.getString(R.string.clean_name_assistant);
            default -> pkg.substring(pkg.lastIndexOf('.') + 1).replace('_', ' ')
                    .replaceAll("(?<=[a-z])(?=[A-Z])", " ");
        };
    }

    private void frame(int lead) {
        apply = null;
        a.frame(MainActivity.PERSONAL, Hero.Mode.CLEAN, a.getString(R.string.cleanup_manage), a.getString(lead));
        View status = a.leadView;
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        a.back = exit;
    }

    private void finishAction() {
        finishAction(false);
    }

    private void finishAction(boolean primary) {
        String label = a.getString(setup && !attempted ? R.string.cleanup_later : R.string.cleanup_done);
        a.foot(primary ? Ui.primary(a, label, v -> a.go(exit)) : Ui.secondary(a, label, v -> a.go(exit)));
    }
}
