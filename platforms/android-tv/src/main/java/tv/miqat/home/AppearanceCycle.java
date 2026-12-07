package tv.miqat.home;

import java.util.Random;
import tv.miqat.core.AppearanceRotation;
import tv.miqat.core.RotationSelection;

/** Rotation policy, independent of clocks, preferences and Android lifecycle. */
final class AppearanceCycle {
    static final int[] MINUTES = AppearanceRotation.INSTANCE.intervals();

    static int minutes(int value) { return AppearanceRotation.INSTANCE.minutes(value); }
    static long next(long now, int value) { return (long) AppearanceRotation.INSTANCE.next(now, value); }
    static boolean needsStart(long now, long at, int value) {
        return AppearanceRotation.INSTANCE.needsStart(now, at, value);
    }
    static boolean due(long now, long at, int value) { return AppearanceRotation.INSTANCE.due(now, at, value); }

    static RotationSelection choose(String[] themes, String[] backgrounds, String theme, String background, Random random) {
        AppearanceRotation rotation = AppearanceRotation.INSTANCE;
        return rotation.chooseIndexed(theme, background, rotation.choices(themes, backgrounds), random::nextInt);
    }
}
