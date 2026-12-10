package tv.miqat.home;

import java.util.Arrays;
import java.util.Random;

public final class AppearanceCycleCheck {
    public static void main(String[] args) {
        long now = 1_800_000_000_000L;
        for (int minutes : new int[]{15, 30}) {
            long at = AppearanceCycle.next(now, minutes);
            check(at - now == minutes * 60_000L, "interval");
            check(!AppearanceCycle.due(at - 1, at, minutes), "not early");
            check(AppearanceCycle.due(at, at, minutes), "exact boundary");
            check(AppearanceCycle.due(at + 86_400_000L, at, minutes), "return after a day away");
            check(!AppearanceCycle.due(at, AppearanceCycle.next(at, minutes), minutes), "one rotation only");
            check(AppearanceCycle.needsStart(now, 0, minutes), "missing schedule");
            check(AppearanceCycle.needsStart(now - 60_000, at, minutes), "clock moved back");
            check(!AppearanceCycle.needsStart(now, at, minutes), "saved deadline survives restart");
        }
        for (int value : new int[]{0, -1, 1, 60, Integer.MAX_VALUE}) {
            check(AppearanceCycle.next(now, value) == 0, "off or unsupported");
            check(!AppearanceCycle.due(now, now - 1, value), "off never rotates");
        }
        check(AppearanceCycle.next(now, 30) - AppearanceCycle.next(now, 15) == 900_000, "interval change");
        Random random = new Random(42);
        String[] backgrounds = {"solid", "lattice"};
        for (int count : new int[]{16, 20}) {
            String[] themes = new String[count + 1];
            for (int i = 0; i < count; i++) themes[i] = "theme-" + i;
            themes[count] = "custom";
            var order = Arrays.asList(themes);
            for (int current = -1; current <= count; current++) {
                String theme = current < 0 ? "unavailable" : themes[current];
                boolean[] seen = new boolean[count];
                for (int i = 0; i < 1000; i++) {
                    var selected = AppearanceCycle.choose(themes, backgrounds, theme, "solid", random);
                    int picked = order.indexOf(selected.getTheme());
                    check(picked >= 0 && picked < count && picked != current, "valid non-repeating choice");
                    check(selected.getBackground().equals("lattice"), "uses the resolved background mode");
                    seen[picked] = true;
                }
                for (int i = 0; i < count; i++) if (i != current) check(seen[i], "all alternatives reachable");
            }
        }
        String[] themes = {"sand", "rose", "mihrab", "custom"};
        String[] modes = {"lattice", "solid", "daylight"};
        String[] eligibleModes = {"lattice", "daylight"};
        Random expected = new Random(42);
        Random actual = new Random(42);
        for (int i = 0; i < 20; i++) {
            var selected = AppearanceCycle.choose(themes, modes, "custom", "solid", actual);
            check(selected.getTheme().equals(themes[expected.nextInt(3)])
                    && selected.getBackground().equals(eligibleModes[expected.nextInt(2)]),
                    "Random draws theme before background, with the original bounds and order");
        }
    }
    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
