package tv.miqat.home;

import java.util.Random;
import tv.miqat.core.AppearanceRotation;

/** Rotation policy, independent of clocks, preferences and Android lifecycle. */
final class AppearanceCycle {
    static final int[] MINUTES = AppearanceRotation.INSTANCE.intervals();

    static int minutes(int value) { return AppearanceRotation.INSTANCE.minutes(value); }
    static long next(long now, int value) { return (long) AppearanceRotation.INSTANCE.next(now, value); }
    static boolean needsStart(long now, long at, int value) {
        return AppearanceRotation.INSTANCE.needsStart(now, at, value);
    }
    static boolean due(long now, long at, int value) { return AppearanceRotation.INSTANCE.due(now, at, value); }

    /** Uniform selection without an immediate repeat; unknown/imported selections can pick any item. */
    static int pick(int count, int current, Random random) {
        if (count <= 1) return 0;
        return AppearanceRotation.INSTANCE.pick(count, current, random.nextInt(AppearanceRotation.INSTANCE.candidateCount(count, current)));
    }
}
