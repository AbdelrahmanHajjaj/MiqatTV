package tv.miqat.home;

import android.app.Instrumentation;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import tv.miqat.core.UiControl;
import static tv.miqat.home.UiContractDeviceCheck.field;
import static tv.miqat.home.UiContractDeviceCheck.key;
import static tv.miqat.home.UiContractDeviceCheck.onMain;
import static tv.miqat.home.UiContractDeviceCheck.waitFocus;

/** Exercises actual arrange menus and replacement mode without launching or uninstalling an app. */
final class FavouriteUiDeviceCheck {
    /** Home has one radio button: Play while off, Stop while on. */
    private static void radioCard(Instrumentation test, MainActivity home, Set<String> bound) throws Exception {
        java.lang.reflect.Field wanted = Radio.class.getDeclaredField("wanted");
        wanted.setAccessible(true);
        try {
            for (boolean on : new boolean[] {false, true}) {
                wanted.setBoolean(null, on);
                onMain(test, () -> {
                    if (!on) ((View[]) field(home, "nodes"))[FavouriteChoice.RADIO].performClick();
                    else home.styleRadio();
                    View button = (View) field(home, "cardPlay");
                    String id = ((UiControl) button.getTag()).getId();
                    check(id.equals(on ? "radio.stop" : "radio.play") && button.isShown() && button.isClickable(), "One radio button: " + id);
                    bound.add(id);
                });
            }
        } finally {
            wanted.setBoolean(null, false);
        }
        key(test, home, KeyEvent.KEYCODE_BACK);
    }

    static Set<String> run(Instrumentation test) throws Exception {
        SharedPreferences prefs = Prefs.of(test.getTargetContext());
        Map<String, ?> before = prefs.getAll();
        Set<String> bound = new LinkedHashSet<>();
        AllAppsActivity[] apps = new AllAppsActivity[1];
        MainActivity[] home = new MainActivity[1];
        String fixture = test.getContext().getPackageName();
        Apps.invalidate();
        List<String> installed = Apps.installed(test.getTargetContext());
        check(installed.contains(fixture) && Apps.canUninstall(test.getTargetContext(), fixture), "Launchable removable test fixture is installed");
        List<String> original = new ArrayList<>(installed);
        original.remove(fixture);
        check(original.size() >= 4, "Four real apps are needed for the minimum favourite slots");
        original = new ArrayList<>(original.subList(0, 4));
        try {
            check(prefs.edit().putBoolean("hide_system_apps", false).putBoolean("repair_service", false).putInt("appearance_cycle", 0).commit(), "Set bounded UI prerequisites");
            check(prefs.edit().remove("favourites").commit(), "Clear favourite choices in the owned fixture");
            List<String> available = Apps.favourites(test.getTargetContext());
            available.retainAll(installed);
            check(Apps.slots(test.getTargetContext()).equals(available),
                    "Missing favourites must not bring unrelated apps onto Home");
            Apps.saveFavourites(test.getTargetContext(), original);
            apps[0] = start(test);

            headerNavigation(test, apps[0]);

            Set<String> menu = open(test, apps[0], original.get(0), bound);
            int[] refreshGeneration = new int[1];
            onMain(test, () -> {
                Object activeMenu = field(apps[0], "menu");
                refreshGeneration[0] = (Integer) field(apps[0], "loadGeneration");
                apps[0].build();
                check(field(apps[0], "menu") == activeMenu, "Catalog refresh preserves the active arrange menu");
            });
            check(!menu.contains("favourites.remove") && !menu.contains("favourites.move-earlier"), "Minimum and first-slot boundaries");
            key(test, apps[0], KeyEvent.KEYCODE_BACK);
            onMain(test, () -> check((Integer) field(apps[0], "loadGeneration") > refreshGeneration[0], "Deferred catalog refresh runs after the menu closes"));
            verifyOrder(test, original, apps[0], original.get(0));

            String last = original.get(3);
            menu = open(test, apps[0], last, bound);
            check(!menu.contains("favourites.move-later"), "Last slot has no later action");
            choose(test, apps[0], "favourites.move-earlier");
            List<String> earlier = new ArrayList<>(original);
            Collections.swap(earlier, 2, 3);
            verifyOrder(test, earlier, apps[0], last);
            open(test, apps[0], last, bound);
            choose(test, apps[0], "favourites.move-later");
            verifyOrder(test, original, apps[0], last);

            menu = open(test, apps[0], fixture, bound);
            check(menu.contains("apps.uninstall") && menu.contains("favourites.add") && menu.contains("favourites.replace"), "Actual removable non-favourite actions");
            choose(test, apps[0], "favourites.cancel");
            verifyOrder(test, original, apps[0], fixture);
            open(test, apps[0], fixture, bound);
            choose(test, apps[0], "favourites.add");
            List<String> added = new ArrayList<>(original); added.add(fixture);
            verifyOrder(test, added, apps[0], fixture);
            menu = open(test, apps[0], fixture, bound);
            check(menu.contains("favourites.remove") && !menu.contains("favourites.add"), "Added favourite changes its actual actions");
            choose(test, apps[0], "favourites.remove");
            verifyOrder(test, original, apps[0], fixture);

            home[0] = replace(test, apps[0], fixture, bound); apps[0] = null;
            key(test, home[0], KeyEvent.KEYCODE_DPAD_UP);
            checkFocusedSlot(test, home[0], original.get(0));
            key(test, home[0], home[0].rtl ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT);
            checkFocusedSlot(test, home[0], original.get(1));
            key(test, home[0], KeyEvent.KEYCODE_BACK);
            check(Apps.favourites(test.getTargetContext()).equals(original), "Back cancels replacement without saving");
            onMain(test, () -> check(field(home[0], "replacementPackage") == null, "Cancel leaves replacement mode"));
            checkFocusedSlot(test, home[0], original.get(1));
            radioCard(test, home[0], bound);
            test.runOnMainSync(home[0]::finish); test.waitForIdleSync(); home[0] = null;

            apps[0] = start(test);
            home[0] = replace(test, apps[0], fixture, bound); apps[0] = null;
            key(test, home[0], home[0].rtl ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT);
            checkFocusedSlot(test, home[0], original.get(1));
            key(test, home[0], KeyEvent.KEYCODE_DPAD_CENTER);
            List<String> replaced = new ArrayList<>(original); replaced.set(1, fixture);
            check(Apps.favourites(test.getTargetContext()).equals(replaced), "OK replaces exactly the chosen slot");
            onMain(test, () -> {
                check(field(home[0], "replacementPackage") == null, "Save leaves replacement mode");
                View[] nodes = (View[]) field(home[0], "nodes");
                check(home[0].getCurrentFocus() == nodes[FavouriteChoice.F0 + 1], "Replacement returns focus to the chosen slot");
                check(((String[]) field(home[0], "nodePackage"))[FavouriteChoice.F0 + 1].equals(fixture), "Focused slot contains the replacement");
            });
            return bound;
        } finally {
            if (apps[0] != null) test.runOnMainSync(apps[0]::finish);
            if (home[0] != null) test.runOnMainSync(home[0]::finish);
            test.waitForIdleSync();
            SharedPreferences.Editor restore = prefs.edit();
            for (String name : new String[] {"favourites", "hide_system_apps", "repair_service", "appearance_cycle"}) {
                Object value = before.get(name);
                if (!before.containsKey(name)) restore.remove(name);
                else if (value instanceof Boolean) restore.putBoolean(name, (Boolean) value);
                else if (value instanceof Integer) restore.putInt(name, (Integer) value);
                else restore.putString(name, (String) value);
            }
            check(restore.commit() && prefs.getAll().equals(before), "Restore every original favourite/UI preference exactly");
        }
    }

    private static AllAppsActivity start(Instrumentation test) {
        AllAppsActivity activity = (AllAppsActivity) test.startActivitySync(new Intent(test.getTargetContext(), AllAppsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        test.waitForIdleSync(); waitFocus(activity);
        test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP); test.waitForIdleSync();
        until(test, () -> !packages(activity).isEmpty(), "Actual app catalog loaded");
        test.waitForIdleSync();
        return activity;
    }

    private static void headerNavigation(Instrumentation test, AllAppsActivity apps) {
        until(test, () -> {
            List<?> tiles = (List<?>) field(apps, "tiles");
            if (tiles.isEmpty()) return false;
            View back = (View) field(apps, "backButton");
            View prayer = (View) field(apps, "chip");
            View settings = (View) field(apps, "settingsButton");
            // Keep these view references and key assertions in one snapshot despite a queued refresh.
            apps.root.post(apps::build);
            java.util.function.IntConsumer press = code -> {
                apps.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
                apps.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
            };
            for (int i = 0; i < Math.min(5, tiles.size()); i++) {
                View tile = (View) tiles.get(i);
                check(tile.requestFocus() && apps.getCurrentFocus() == tile, "First-row tile accepts focus");
                press.accept(KeyEvent.KEYCODE_DPAD_UP);
                check(apps.getCurrentFocus() == back, "Every first-row column moves Up to Back");
            }
            int end = apps.rtl ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
            int start = apps.rtl ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
            for (View target : new View[] {prayer, settings, back}) {
                press.accept(end);
                check(apps.getCurrentFocus() == target, "Logical end stays within the Apps header");
            }
            for (View target : new View[] {settings, prayer, back}) {
                press.accept(start);
                check(apps.getCurrentFocus() == target, "Logical start stays within the Apps header");
            }
            press.accept(KeyEvent.KEYCODE_DPAD_DOWN);
            check(apps.getCurrentFocus() == tiles.get(0), "Back Down returns to the first app");
            if (tiles.size() > 5) {
                View lower = (View) tiles.get(5);
                check(lower.requestFocus() && apps.getCurrentFocus() == lower, "Lower-row tile accepts focus");
                press.accept(KeyEvent.KEYCODE_DPAD_UP);
                check(apps.getCurrentFocus() == tiles.get(0), "Lower-row Up stays in app content");
            }
            return true;
        }, "Loaded app catalog supports header navigation");
    }

    @SuppressWarnings("unchecked")
    private static List<String> packages(AllAppsActivity apps) { return (List<String>) field(apps, "apps"); }

    private static String focusedPackage(AllAppsActivity apps) {
        View focus = apps.getCurrentFocus();
        int index = focus == null ? -1 : ((List<?>) field(apps, "tiles")).indexOf(focus);
        return index < 0 ? null : packages(apps).get(index);
    }

    private static Set<String> open(Instrumentation test, AllAppsActivity apps, String pkg, Set<String> bound) throws Exception {
        until(test, () -> packages(apps).contains(pkg), "Requested app is loaded");
        int limit = packages(apps).size() + 5;
        for (int guard = 0; guard < limit; guard++) {
            until(test, () -> packages(apps).contains(pkg), "Catalog ready before remote input");
            int[] position = new int[2];
            onMain(test, () -> {
                View focus = apps.getCurrentFocus();
                position[0] = focus == null ? -1 : ((List<?>) field(apps, "tiles")).indexOf(focus);
                position[1] = packages(apps).indexOf(pkg);
            });
            if (position[0] == position[1]) break;
            int key = position[0] < 0 || position[0] / 5 < position[1] / 5 ? KeyEvent.KEYCODE_DPAD_DOWN
                : position[0] / 5 > position[1] / 5 ? KeyEvent.KEYCODE_DPAD_UP
                : (position[0] < position[1]) != apps.rtl ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT;
            key(test, apps, key);
        }
        Map<String, ?> before = Prefs.of(apps).getAll();
        until(test, () -> {
            if (!pkg.equals(focusedPackage(apps))) return false;
            long time = SystemClock.uptimeMillis();
            apps.dispatchKeyEvent(new KeyEvent(time, time, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0));
            apps.dispatchKeyEvent(KeyEvent.changeFlags(new KeyEvent(time, time + 600, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 1), KeyEvent.FLAG_LONG_PRESS));
            apps.dispatchKeyEvent(new KeyEvent(time, time + 610, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0));
            check(field(apps, "menu") != null, "Long OK opens the actual menu");
            return true;
        }, "Remote focuses requested app: " + pkg);
        check(Prefs.of(apps).getAll().equals(before), "Opening OK release does not choose an action");
        Set<String> found = new LinkedHashSet<>();
        onMain(test, () -> {
            for (Object item : (List<?>) field(apps, "menuItems")) {
                FocusTile tile = (FocusTile) item;
                check(tile.getTag() instanceof UiControl, "Actual menu item has a shared binding");
                UiControl control = (UiControl) tile.getTag();
                check(control.getKind().equals("action") && found.add(control.getId()), "Unique action binding in actual menu");
                try {
                    java.lang.reflect.Method method = Text.class.getDeclaredMethod(control.getLabelKey()); method.setAccessible(true);
                    check(((TextView) tile.getChildAt(0)).getText().toString().equals(method.invoke(apps.t)), "Canonical action label");
                } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
            }
        });
        org.json.JSONObject layout = UiContractDeviceCheck.layout(test);
        onMain(test, () -> UiContractDeviceCheck.checkOrder("app-menu", UiContractDeviceCheck.controls((View) field(apps, "menu")), layout));
        bound.addAll(found);
        return found;
    }

    private static void choose(Instrumentation test, AllAppsActivity apps, String id) {
        int[] index = {-1};
        onMain(test, () -> {
            List<?> items = (List<?>) field(apps, "menuItems");
            for (int i = 0; i < items.size(); i++) if (((UiControl) ((View) items.get(i)).getTag()).getId().equals(id)) index[0] = i;
        });
        check(index[0] >= 0, "Requested action exists: " + id);
        for (int i = 0; i < index[0]; i++) key(test, apps, KeyEvent.KEYCODE_DPAD_DOWN);
        key(test, apps, KeyEvent.KEYCODE_DPAD_CENTER);
    }

    private static void verifyOrder(Instrumentation test, List<String> expected, AllAppsActivity apps, String focused) {
        check(Apps.favourites(apps).equals(expected), "Exact stored favourite order");
        BooleanSupplier restored = () -> {
            if (field(apps, "menu") != null || !expected.equals(field(apps, "favs")) || !focused.equals(focusedPackage(apps))) return false;
            FocusTile tile = (FocusTile) apps.getCurrentFocus();
            boolean star = false;
            for (int i = 0; i < tile.getChildCount(); i++) star |= apps.t.favourite().equals(tile.getChildAt(i).getContentDescription());
            check(star == expected.contains(focused), "Actual tile's favourite marker matches saved state: " + focused);
            return true;
        };
        until(test, restored, "Rebuild restores app focus and favourite markers");
        // Complete this fixture's extra catalog refresh before the next remote navigation.
        onMain(test, apps::build);
        until(test, restored, "Catalog refresh preserves app focus and favourite markers");
    }

    private static MainActivity replace(Instrumentation test, AllAppsActivity apps, String pkg, Set<String> bound) throws Exception {
        open(test, apps, pkg, bound);
        Instrumentation.ActivityMonitor monitor = test.addMonitor(MainActivity.class.getName(), null, false);
        MainActivity home;
        try {
            choose(test, apps, "favourites.replace");
            home = (MainActivity) test.waitForMonitorWithTimeout(monitor, 5000);
            check(home != null, "Replace opens actual Home selection");
        } finally { test.removeMonitor(monitor); }
        test.waitForIdleSync(); waitFocus(home);
        onMain(test, () -> {
            check(pkg.equals(field(home, "replacementPackage")), "Replacement retains selected package");
            View[] nodes = (View[]) field(home, "nodes");
            for (int i = 0; i < nodes.length; i++) if (nodes[i] != null) {
                boolean candidate = i >= FavouriteChoice.F0 && i < FavouriteChoice.M0;
                check(nodes[i].isFocusable() == candidate && nodes[i].isEnabled() == candidate, "Replacement confines focus to real favourite slots");
                if (candidate) check(((UiControl) nodes[i].getTag()).getId().equals("favourites.replace"), "Actual replacement target binding");
            }
        });
        return home;
    }

    private static void checkFocusedSlot(Instrumentation test, MainActivity home, String pkg) {
        onMain(test, () -> {
            View[] nodes = (View[]) field(home, "nodes");
            int index = java.util.Arrays.asList(nodes).indexOf(home.getCurrentFocus());
            check(index >= 0 && pkg.equals(((String[]) field(home, "nodePackage"))[index]), "Remote input/save/cancel preserves the expected favourite focus");
        });
    }

    private static void until(Instrumentation test, BooleanSupplier condition, String message) {
        long until = SystemClock.uptimeMillis() + 5000;
        boolean[] ready = {false};
        do {
            onMain(test, () -> ready[0] = condition.getAsBoolean());
            if (ready[0]) return;
            SystemClock.sleep(25);
        } while (SystemClock.uptimeMillis() < until);
        throw new AssertionError(message);
    }

    private static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
