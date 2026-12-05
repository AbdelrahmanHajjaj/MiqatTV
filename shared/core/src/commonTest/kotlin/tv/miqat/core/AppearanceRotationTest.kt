package tv.miqat.core

import kotlin.test.*

class AppearanceRotationTest {
    @Test fun deadlineStartsOnceAndRecoversFromClockChanges() {
        val now = 1_800_000_000_000.0
        assertContentEquals(intArrayOf(0, 15, 30), AppearanceRotation.intervals())
        for (minutes in listOf(15, 30)) {
            val at = AppearanceRotation.next(now, minutes)
            assertEquals(minutes * 60_000.0, at - now)
            assertFalse(AppearanceRotation.due(at - 1, at, minutes))
            assertTrue(AppearanceRotation.due(at, at, minutes))
            assertTrue(AppearanceRotation.due(at + 86_400_000, at, minutes))
            assertFalse(AppearanceRotation.due(at, AppearanceRotation.next(at, minutes), minutes))
            assertTrue(AppearanceRotation.needsStart(now, 0.0, minutes))
            assertTrue(AppearanceRotation.needsStart(now - 60_000, at, minutes))
            assertFalse(AppearanceRotation.needsStart(now, at, minutes))
        }
        for (minutes in listOf(0, -1, 60)) {
            assertEquals(0.0, AppearanceRotation.next(now, minutes))
            assertFalse(AppearanceRotation.due(now, now - 1, minutes))
        }
    }

    @Test fun pickExcludesOnlyTheCurrentChoice() {
        val count = 20
        for (current in -1..count) {
            val picks = (0 until AppearanceRotation.candidateCount(count, current)).map { AppearanceRotation.pick(count, current, it) }
            assertEquals((0 until count).filter { it != current }, picks)
        }
        assertEquals(0, AppearanceRotation.pick(1, 0, 0))
        assertFailsWith<IllegalArgumentException> { AppearanceRotation.pick(count, 0, count - 1) }
    }

    @Test fun lightingUsesPresetUntilTheUserSetsAValue() {
        assertEquals(28, AppearanceLighting.resolve(-1, 28))
        assertEquals(0, AppearanceLighting.resolve(0, 28))
        assertEquals(100, AppearanceLighting.resolve(100, 28))
        assertEquals(35, AppearanceLighting.focusStrength(-1, 0, 35))
        assertEquals(0, AppearanceLighting.focusStrength(0, 35, 35))
        assertEquals(28, AppearanceLighting.focusStrength(-1, 28, 35))
    }
}
