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

    @Test fun invalidPersistedDeadlinesRearmAtTheExactInterval() {
        val rule = AppearanceRotation
        val now = 1_800_000_000_000.0
        for (minutes in listOf(15, 30)) {
            val rearmed = rule.next(now, minutes)
            for (invalid in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 0.0, rearmed + 1)) {
                assertTrue(rule.needsStart(now, invalid, minutes))
                assertFalse(rule.due(now, invalid, minutes))
            }
            assertFalse(rule.needsStart(now, rearmed, minutes))
            assertFalse(rule.due(rearmed - 1, rearmed, minutes))
            assertTrue(rule.due(rearmed, rearmed, minutes))
        }
        assertEquals(now + 900_000, rule.next(now, 15))
        assertEquals(now + 1_800_000, rule.next(now, 30))
        assertFalse(rule.needsStart(now, Double.NaN, 0))
    }

    @Test fun persistedChoicesUseThemeThenResolvedBackgroundInCatalogOrder() {
        val rule = AppearanceRotation
        val choices = rule.choices(arrayOf("mihrab", "custom", "sand", "rose"),
            arrayOf("theme", "lattice", "solid", "daylight"))
        val bounds = mutableListOf<Int>()
        val native = rule.chooseIndexed("custom", "solid", choices) { count ->
            bounds.add(count)
            count - 1
        }
        assertEquals(listOf(3, 2), bounds)
        assertEquals("rose", native.theme)
        assertEquals("daylight", native.background)
        val samples = listOf(0.0, 0.999).iterator()
        val selected = rule.choose("sand", "unavailable", choices, samples::next)
        assertEquals("mihrab", selected.theme)
        assertEquals("daylight", selected.background)
        assertFalse(samples.hasNext())
    }

    @Test fun previewKeepsThemeBackgroundAndOmitsTheLeadingDefault() {
        val rule = AppearanceRotation
        val themes = arrayOf("mihrab", "custom", "sand")
        val backgrounds = arrayOf("miqat_signature", "theme", "solid", "dunes")
        val preview = rule.previewChoices(themes, backgrounds)
        val first = rule.choose("custom", "solid", preview) { 0.0 }
        val last = rule.choose("custom", "solid", preview) { 0.999 }
        assertEquals("mihrab", first.theme)
        assertEquals("theme", first.background)
        assertEquals("dunes", last.background)
        assertEquals("miqat_signature", rule.choose("custom", "solid", rule.choices(themes, backgrounds)) { 0.0 }.background)
    }

    @Test fun savedSelectionChangesRestartTheCycleAndHiddenHomeWaitsToStart() {
        val rule = AppearanceRotation
        val hidden = rule.prepare(null, "custom", "theme", 15, "sand", "dunes", 100.0, false)
        assertEquals("custom", hidden.theme)
        assertEquals("dunes", hidden.background)
        assertEquals(0.0, hidden.deadline)
        val start = rule.prepare(hidden, "custom", "theme", 15, "sand", "dunes", 500.0, true)
        assertEquals(900_500.0, start.deadline)
        val choices = rule.choices(arrayOf("custom", "sand", "rose"), arrayOf("theme", "dunes", "lattice"))
        assertSame(start, rule.advance(start, start.deadline - 1, choices) { error("early draw") })
        val next = rule.advance(start, start.deadline, choices) { 0.0 }
        assertEquals("sand", next.theme)
        assertEquals("lattice", next.background)
        assertEquals(1_800_500.0, next.deadline)
        assertSame(next, rule.prepare(next, "custom", "theme", 15, "sand", "dunes", start.deadline, true))
        val changed = rule.prepare(next, "custom", "theme", 15, "rose", "plain", start.deadline + 1, true)
        assertEquals("custom", changed.theme)
        assertEquals("plain", changed.background)
        assertEquals(next.deadline + 1, changed.deadline)
        val off = rule.prepare(changed, "sand", "plain", 0, null, "plain", 100.0, true)
        assertEquals(0.0, off.deadline)
        assertSame(off, rule.advance(off, next.deadline, choices) { error("disabled draw") })
    }

    @Test fun phoneRotationUsesTheRawBackgroundAndIndependentDrawsWithoutRepeats() {
        val rule = AppearanceRotation
        val choices = rule.choices(arrayOf("red", "custom", "blue", "green"), arrayOf("theme", "plain", "sky"))
        val base = rule.prepare(null, "blue", "theme", 30, null, "theme", 100.0, true)
        assertEquals("theme", base.background)
        val rolls = listOf(0.999, 0.0).iterator()
        val rotated = rule.advance(base, base.deadline + 60_000, choices, rolls::next)
        assertEquals("green", rotated.theme)
        assertEquals("plain", rotated.background)
        assertEquals(base.deadline + 60_000 + 1_800_000, rotated.deadline)
        val reset = rule.prepare(rotated, "blue", "sky", 15, null, "sky", 200.0, true)
        assertEquals("blue", reset.theme)
        assertEquals("sky", reset.background)
        assertEquals(900_200.0, reset.deadline)
        val empty = rule.choices(arrayOf("custom", "blue"), arrayOf("theme"))
        val kept = rule.advance(reset, reset.deadline, empty) { error("no alternatives") }
        assertEquals(reset.theme, kept.theme)
        assertEquals(reset.background, kept.background)
    }

    @Test fun unrelatedPresetEditsAndClockRewindsKeepTheRotatedAppearance() {
        val rule = AppearanceRotation
        val choices = rule.nativeChoices(listOf("sand", "custom", "rose"), listOf("plain", "theme", "sky"))
        val base = rule.prepare(null, "sand", "plain", 15, "sand", "plain", 1_000.0, true)
        val rotated = rule.advance(base, base.deadline, choices) { 0.0 }
        assertSame(rotated, rule.prepare(rotated, "sand", "plain", 15, "rose", "plain", base.deadline, true))
        val rewind = rule.prepare(rotated, "sand", "plain", 15, "rose", "plain", 500.0, true)
        assertEquals("rose", rewind.theme)
        assertEquals("sky", rewind.background)
        assertEquals(900_500.0, rewind.deadline)
        val changedTheme = rule.prepare(rewind, "rose", "plain", 15, "rose", "plain", 600.0, true)
        assertEquals("rose", changedTheme.theme)
        assertEquals("plain", changedTheme.background)
        assertEquals(900_600.0, changedTheme.deadline)
    }

    @Test fun ambientLightingPreservesTheSignedLegacyScale() {
        assertEquals(35, AppearanceLighting.DEFAULT)
        assertEquals(0.0, AppearanceLighting.ambient(-1, 28))
        assertEquals(-0.1, AppearanceLighting.ambient(0, 35))
        assertEquals(0.2, AppearanceLighting.ambient(100, 30))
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
