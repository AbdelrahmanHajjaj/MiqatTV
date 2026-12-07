package tv.miqat.companion.core

import kotlin.test.*

class SettingsTest {
    private fun spec(id: String, group: String = "") = SettingSpec(id, "choice", group, listOf("a", "b"), 0, 0, 1)
    private fun tv() = DemoTv(listOf(spec("one"), spec("two"), spec("theme", "appearance"), spec("layout", "appearance")),
        mapOf("one" to "a", "two" to "a", "theme" to "a", "layout" to "a"), emptyMap())

    @Test fun reconnectAndReadNeverWrite() {
        val tv = tv()
        repeat(3) { assertTrue(tv.connect()); tv.read() }
        assertEquals(0, tv.writeCount)
    }

    @Test fun unrelatedChangesSurviveAndSameSettingConflicts() {
        val tv = tv(); val base = tv.read()
        tv.apply(base.values, mapOf("one" to "b"))
        assertEquals("saved", tv.apply(base.values, mapOf("two" to "b")).status)
        val conflict = tv.apply(base.values, mapOf("one" to "a"))
        assertEquals("conflict", conflict.status)
        assertEquals("b", conflict.snapshot.values["one"])
        assertEquals("b", conflict.snapshot.values["two"])
    }

    @Test fun appearanceIsLocalUntilApplyAndGroupConflictIsAtomic() {
        val tv = tv(); val draft = SettingsDraft(tv.read())
        draft.set(tv.specs[2], "b")
        assertEquals("a", tv.read().values["theme"])
        draft.cancel(); assertTrue(draft.changes.isEmpty())
        draft.set(tv.specs[2], "b")
        tv.apply(draft.base.values, mapOf("layout" to "b"))
        assertEquals("conflict", tv.apply(draft.base.values, draft.changes).status)
        assertEquals("a", tv.read().values["theme"])
    }

    @Test fun failedAndDisconnectedSavesPreserveStateAndDraft() {
        val tv = tv(); val draft = SettingsDraft(tv.read()); draft.set(tv.specs[0], "b")
        tv.failNextSave = true
        assertEquals("failed", tv.apply(draft.base.values, draft.changes).status)
        assertEquals("a", tv.read().values["one"])
        assertEquals("b", draft.changes["one"])
        tv.online = false
        assertFalse(tv.connect())
        assertFailsWith<IllegalStateException> { tv.apply(draft.base.values, draft.changes) }
        tv.online = true
        assertEquals("saved", tv.apply(draft.base.values, draft.changes).status)
    }

    @Test fun malformedOrUnsupportedChangesNeverPartiallyWrite() {
        val tv = tv(); val base = tv.read()
        assertFailsWith<IllegalArgumentException> { tv.apply(base.values, mapOf("one" to "b", "two" to "bad")) }
        assertFailsWith<IllegalArgumentException> { tv.apply(base.values, mapOf("unknown" to "a")) }
        assertFailsWith<IllegalArgumentException> { tv.apply(emptyMap(), mapOf("one" to "b")) }
        assertEquals(base.values, tv.read().values)
    }

    @Test fun cityDefaultsAreConfirmedAndProtectedFromStaleOverwrite() {
        val city = SettingSpec("prayer.location", "choice", "", listOf("cairo", "dubai"), 0, 0, 1)
        val method = SettingSpec("prayer.method", "choice", "", listOf("egyptian", "dubai"), 0, 0, 1)
        val tv = DemoTv(listOf(city, method), mapOf(city.id to "cairo", method.id to "egyptian"),
            mapOf("dubai" to mapOf(method.id to "dubai")))
        val base = tv.read()
        assertEquals("dubai", tv.apply(base.values, mapOf(city.id to "dubai")).snapshot.values[method.id])
        assertEquals("conflict", tv.apply(base.values, mapOf(city.id to "cairo")).status)
    }

    @Test fun numberAndOrderedListBoundaries() {
        val size = SettingSpec("display.size", "number", "", emptyList(), 80, 150, 10)
        assertEquals("150", size.adjust("150", 1))
        assertFailsWith<IllegalArgumentException> { size.validate("95") }
        assertFailsWith<IllegalArgumentException> { size.validate("999999999999") }
        val list = SettingSpec("apps", "list", "", listOf("a", "b"), 0, 2, 1)
        list.validate(""); list.validate("b,a")
        assertFailsWith<IllegalArgumentException> { list.validate("a,a") }
        assertFailsWith<IllegalArgumentException> { list.validate("c") }
    }
    @Test fun numericStepsClampAtIntMaximum() {
        val high = Int.MAX_VALUE
        val setting = SettingSpec("offset", "number", "", emptyList(), high - 10, high, 5)
        assertEquals(high.toString(), setting.adjust(high.toString(), 1))
        assertEquals((high - 5).toString(), setting.adjust(high.toString(), -1))
        assertEquals(high.toString(), setting.adjust((high - 5).toString(), 1))
    }

    @Test fun numericStepsClampAtIntMinimum() {
        val low = Int.MIN_VALUE
        val setting = SettingSpec("offset", "number", "", emptyList(), low, low + 10, 5)
        assertEquals(low.toString(), setting.adjust(low.toString(), -1))
        assertEquals((low + 5).toString(), setting.adjust(low.toString(), 1))
        assertEquals(low.toString(), setting.adjust((low + 5).toString(), -1))
    }

    @Test fun mihrabOpacityUsesPortableBoundsAndFivePercentSteps() {
        val opacity = SettingSpec("appearance.mihrab-opacity", "number", "appearance", emptyList(), 50, 100, 5)
        opacity.validate("50"); opacity.validate("100")
        assertEquals("90", opacity.adjust("85", 1))
        assertFailsWith<IllegalArgumentException> { opacity.validate("86") }
        assertFailsWith<IllegalArgumentException> { opacity.validate("49") }
    }

    @Test fun themeEditorPairsOnlyNonemptyPalettesWithCustomActivation() {
        val palette = "appearance.custom-theme"
        val theme = "appearance.theme"
        val document = """{"version":1}"""
        val changes = TvSettingEdits.changesFor(palette, document)
        assertEquals(listOf(palette to document, theme to "custom"), changes.toList())
        assertEquals(mapOf(palette to ""), TvSettingEdits.changesFor(palette, ""))
        assertEquals(mapOf(theme to "custom"), TvSettingEdits.changesFor(theme, "custom"))
        assertEquals(mapOf("display.clock" to "24"), TvSettingEdits.changesFor("display.clock", "24"))
    }

    @Test fun aPartialThemeReadbackCannotLoseThePaletteOnRetry() {
        val palette = "appearance.custom-theme"
        val theme = "appearance.theme"
        val requested = """{"version":1.0,"lighting":3.5e1}"""
        val saved = """{"lighting":35,"version":1}"""
        val different = """{"lighting":40,"version":1}"""
        val limit = 128
        val changes = TvSettingEdits.changesFor(palette, requested)
        val partial = mapOf(palette to saved, theme to "mihrab")
        val retry = TvSettingEdits.remaining(changes, partial, limit)
        assertEquals(changes.toList(), retry.toList())

        val controls = listOf(
            SettingSpec(palette, "text", "appearance", emptyList(), 0, limit, 1),
            SettingSpec(theme, "choice", "appearance", listOf("mihrab", "custom"), 0, 0, 1),
        )
        val tv = DemoTv(controls, partial, emptyMap())
        assertEquals("saved", tv.apply(partial, TvSettingEdits.changesFor(palette, different)).status)
        val conflict = tv.apply(partial, retry)
        assertEquals("conflict", conflict.status)
        assertEquals(changes, TvSettingEdits.remaining(retry, conflict.snapshot.values, limit))
        assertTrue(TvSettingEdits.remaining(retry, mapOf(palette to saved, theme to "custom"), limit).isEmpty())
    }

    @Test fun readbackRequiresStrictTokensWithinTheOfferedLimitAndKeepsOtherEditsIndependent() {
        val palette = "appearance.custom-theme"
        val theme = "appearance.theme"
        val clock = "display.clock"
        val document = """{"version":1,"lighting":35}"""
        val changes = TvSettingEdits.changesFor(palette, document) + (clock to "24")
        val readback = mapOf(palette to "\uFEFF$document", theme to "custom", clock to "12")
        val limit = document.length + 3
        assertEquals(mapOf(clock to "24"), TvSettingEdits.remaining(changes, readback, limit))
        assertEquals(changes, TvSettingEdits.remaining(changes, readback, limit - 1))
        val legacy = readback + (palette to document.replace("\"lighting\":35", "\"lighting\":35.0"))
        assertEquals(changes, TvSettingEdits.remaining(changes, legacy, limit))
        val clear = TvSettingEdits.changesFor(palette, "")
        assertEquals(clear, TvSettingEdits.remaining(clear, emptyMap(), limit))
        assertTrue(TvSettingEdits.remaining(clear, mapOf(palette to ""), limit).isEmpty())
    }

    @Test fun androidSavedChoicesUpgradeOncePerVersionAndOnlyForSavedKeys() {
        val mode = "call.fajr.mode"
        val unrelated = "call.dhuhr.mode"
        val saved = mapOf(mode to "old", unrelated to "old")
        val migrations = listOf(
            AndroidPhoneChoiceMigration(17, mode, "old", "middle"),
            AndroidPhoneChoiceMigration(17, mode, "middle", "early"),
            AndroidPhoneChoiceMigration(17, "call.isha.mode", "old", "adhan"),
            AndroidPhoneChoiceMigration(18, mode, "middle", "adhan"),
        )
        fun apply(version: Int, values: Map<String, String> = saved) =
            AndroidPhoneChoiceMigrations.apply(version, 18, values, migrations)
        assertEquals(mapOf(mode to "adhan", unrelated to "old"), apply(16))
        assertEquals(mapOf(mode to "early", unrelated to "old"), apply(16, saved + (mode to "middle")))
        assertEquals(mapOf(mode to "adhan", unrelated to "old"), apply(17, saved + (mode to "middle")))
        assertEquals(saved, apply(17))
        assertEquals(saved, apply(18))
        assertEquals("old", saved[mode])
    }

    @Test fun androidSavedChoiceMigrationRejectsInvalidHistory() {
        val mode = "call.fajr.mode"
        val valid = AndroidPhoneChoiceMigration(17, mode, "old", "middle")
        val invalid = listOf(
            listOf(valid, AndroidPhoneChoiceMigration(17, mode, "old", "adhan")),
            listOf(valid, AndroidPhoneChoiceMigration(16, mode, "middle", "adhan")),
            listOf(AndroidPhoneChoiceMigration(19, mode, "old", "adhan")),
            listOf(AndroidPhoneChoiceMigration(1, mode, "old", "adhan")),
            listOf(AndroidPhoneChoiceMigration(17, "invalid", "old", "adhan")),
            listOf(AndroidPhoneChoiceMigration(17, mode, "old", "old")),
        )
        for (migrations in invalid) {
            assertFailsWith<IllegalArgumentException> {
                AndroidPhoneChoiceMigrations.apply(16, 18, mapOf(mode to "old"), migrations)
            }
        }
    }

    @Test fun androidSavedChoicesMigrateTheNormalizedLegacyVoice() {
        val saved = mapOf(
            "reminders.voice" to "alafasy",
            "call.fajr.voice" to "alafasy",
            "call.dhuhr.voice" to "inherit",
        )
        val migrations = listOf(AndroidPhoneChoiceMigration(19, "reminders.voice", "almalki", "alarkani"))
        assertEquals(
            mapOf("reminders.voice" to "alarkani", "call.fajr.voice" to "chebae_fajr", "call.dhuhr.voice" to "inherit"),
            AndroidPhoneChoiceMigrations.apply(1, 19, saved, migrations),
        )
        assertEquals(
            mapOf("reminders.voice" to "almalki", "call.fajr.voice" to "chebae_fajr", "call.dhuhr.voice" to "inherit"),
            AndroidPhoneChoiceMigrations.apply(18, 18, saved, emptyList()),
        )
    }
}
