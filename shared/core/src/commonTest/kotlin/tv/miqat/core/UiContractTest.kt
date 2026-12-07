package tv.miqat.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class UiContractTest {
    @Test fun dockTimeoutAcceptsOnlyTheCatalogDurations() {
        for (seconds in listOf(0, 10, 20, 30))
            assertEquals(seconds, UiContract.dockTimeoutSeconds(seconds.toString()))
        for (invalid in listOf("", "1", "-10", "010", "40", "manual"))
            assertEquals(0, UiContract.dockTimeoutSeconds(invalid))
    }

    @Test fun appearanceKeepsCustomizationInsideTheDisclosureAndApplyLast() {
        assertContentEquals(
            arrayOf("appearance.presets", "appearance.advanced", "appearance.apply"),
            UiContract.appearanceRows(false),
        )
        assertContentEquals(
            arrayOf("appearance.presets", "appearance.advanced", "appearance.theme", "appearance.background", "appearance.apply"),
            UiContract.appearanceRows(true),
        )
    }
    @Test fun mihrabOpacityKeepsUserBoundsAndRecommendedDefault() {
        assertEquals(85, UiContract.MIHRAB_OPACITY_DEFAULT)
        assertContentEquals(
            UiCatalog.controls.single { it.id == "appearance.mihrab-opacity" }.bounds,
            intArrayOf(UiContract.MIHRAB_OPACITY_MIN, UiContract.MIHRAB_OPACITY_MAX, UiContract.MIHRAB_OPACITY_STEP),
        )
        assertEquals(50, UiContract.minimum("appearance.mihrab-opacity"))
        assertEquals(100, UiContract.maximum("appearance.mihrab-opacity"))
        for (value in 50..100 step 5) assertEquals(value, UiContract.mihrabOpacity(value.toDouble()))
        for (value in listOf(Double.NaN, Double.POSITIVE_INFINITY, 49.0, 101.0, 82.0, 85.5))
            assertEquals(85, UiContract.mihrabOpacity(value))
    }

    @Test fun choiceEditorsKeepShortInlineControlsAndCatalogPickersDistinct() {
        for (id in listOf("prayer.asr", "reminders.close", "radio.screen-off", "display.language",
            "display.digits", "display.clock", "display.bar-position", "display.bar-timeout",
            "appearance.countdown", "appearance.position", "appearance.prayers", "appearance.favourites", "appearance.cycle")) {
            assertEquals("segments", UiContract.choiceEditor(id))
        }
        for (id in listOf("prayer.location", "prayer.method", "prayer.zone", "reminders.voice",
            "radio.station", "display.bar-mode")) assertEquals("list", UiContract.choiceEditor(id))
        for (id in listOf("appearance.theme", "appearance.background")) {
            assertEquals("carousel", UiContract.choiceEditor(id))
        }
        assertFailsWith<IllegalArgumentException> { UiContract.choiceEditor("reminders.adhan") }
    }

    @Test fun fivePrayerControlsExcludeSunriseAndKeepTheirIndexes() {
        val prayerIds = UiContract.prayerIds()
        assertContentEquals(arrayOf("fajr", "sunrise", "dhuhr", "asr", "maghrib", "isha"), prayerIds)
        prayerIds[1] = "changed"
        assertEquals("sunrise", UiContract.prayerIds()[1])
        for (prayer in listOf(0, 2, 3, 4, 5)) {
            val control = UiContract.bind(UiContract.prayerAdhanId(prayer.toDouble()), "toggle")
            assertEquals("prayerNames:$prayer", control.labelKey)
            assertEquals("prayer-day", control.section)
        }
        assertEquals(5, UiContract.controls().count { it.id.startsWith("prayer.adhan-") })
        for (index in listOf(1.0, -1.0, 6.0, 0.5, Double.NaN)) {
            assertFailsWith<IllegalArgumentException> { UiContract.prayerAdhanId(index) }
        }
    }

    @Test fun prayerAlertModesKeepTheirStableIndexes() {
        listOf("off", "notification", "adhan", "vibration", "silent").forEachIndexed { index, id ->
            assertEquals(index, UiContract.prayerMode(id))
        }
        assertEquals(-1, UiContract.prayerMode("inherit"))
        assertEquals(-1, UiContract.prayerMode("unknown"))
    }

    @Test fun choiceValuesAreSemanticAndCoverageAccountsForExplicitGaps() {
        assertEquals(listOf("mihrab", "compact", "hidden"), UiContract.choices("appearance.countdown").toList())
        assertEquals(listOf("two_rows", "classic"), UiContract.choices("appearance.favourites").toList())
        UiContract.validateChoices("appearance.position", arrayOf("top", "bottom"))
        UiContract.validateChoiceCoverage("display.language", arrayOf("ar", "en"), arrayOf("system"))
        assertFailsWith<IllegalArgumentException> { UiContract.validateChoiceCoverage("display.language", arrayOf("ar", "en"), emptyArray()) }
        assertFailsWith<IllegalArgumentException> { UiContract.validateChoiceCoverage("display.language", arrayOf("ar", "en"), arrayOf("en", "system")) }
        assertFailsWith<IllegalArgumentException> { UiContract.validateChoices("display.language", arrayOf("ar", "ar")) }
        assertFailsWith<IllegalArgumentException> { UiContract.validateChoices("display.language", arrayOf("unknown")) }
        assertFailsWith<IllegalArgumentException> { UiContract.choices("appearance.lighting") }
        val copy = UiContract.choices("display.language")
        copy[0] = "changed"
        assertEquals("system", UiContract.choices("display.language")[0])
    }

    @Test fun numberRangesUseExistingDomainLimits() {
        for (name in arrayOf("fajr", "sunrise", "dhuhr", "asr", "maghrib", "isha")) {
            assertEquals(-PrayerRules.MAX_OFFSET_MINUTES, UiContract.minimum("offsets.$name"))
            assertEquals(PrayerRules.MAX_OFFSET_MINUTES, UiContract.maximum("offsets.$name"))
        }
        assertEquals(-PrayerRules.MAX_HIJRI_OFFSET_DAYS, UiContract.minimum("prayer.hijri"))
        assertEquals(PrayerRules.MAX_HIJRI_OFFSET_DAYS, UiContract.maximum("prayer.hijri"))
        assertEquals(0, UiContract.minimum("prayer.facing"))
        assertEquals(359, UiContract.maximum("prayer.facing"))
        for (id in arrayOf("reminders.volume", "appearance.lighting")) {
            assertEquals(0, UiContract.minimum(id))
            assertEquals(100, UiContract.maximum(id))
        }
        assertFailsWith<IllegalArgumentException> { UiContract.maximum("appearance.theme") }
    }

    @Test fun allNumericEditorsShareStepsBoundsAndDraftAdjustment() {
        for (control in UiCatalog.controls.filter { it.kind == "number" }) {
            val id = control.id
            val low = UiContract.minimum(id)
            val high = UiContract.maximum(id)
            val step = when (id) { "display.size" -> 10; "reminders.volume", "prayer.facing", "appearance.mihrab-opacity" -> 5; else -> 1 }
            assertEquals(step, UiContract.numberStep(id))
            assertContentEquals(control.bounds, intArrayOf(low, high, UiContract.numberStep(id)), id)
            assertEquals(if (id == "prayer.facing") "bearing" else "inline", UiContract.numberEditor(id))
            assertEquals(low, UiContract.adjustNumber(id, low.toDouble(), -1.0))
            assertEquals(high, UiContract.adjustNumber(id, high.toDouble(), 1.0))
            assertEquals(low + step, UiContract.adjustNumber(id, low.toDouble(), 1.0))
            assertEquals(high, UiContract.adjustNumber(id, Double.MAX_VALUE, 0.0))
            for (invalid in listOf(Double.NaN, Double.POSITIVE_INFINITY, 0.5)) {
                assertFailsWith<IllegalArgumentException> { UiContract.adjustNumber(id, invalid, 1.0) }
            }
            assertFailsWith<IllegalArgumentException> { UiContract.adjustNumber(id, low.toDouble(), 2.0) }
        }
        assertFailsWith<IllegalArgumentException> { UiContract.numberEditor("prayer.online") }
        assertFailsWith<IllegalArgumentException> { UiContract.numberStep("unknown.control") }
        assertEquals(100, UiContract.adjustNumber("display.size", 101.0, 1.0))
    }

    @Test fun bindingsUseSemanticTypesAndSeparateStorageConcepts() {
        assertEquals("choice", UiContract.bind("appearance.favourites", "choice").kind)
        assertNotEquals(UiContract.control("appearance.favourites").id, UiContract.control("appearance.countdown").id)
        assertEquals("immediate", UiContract.control("appearance.countdown").save)
        assertEquals("miqat_signature", UiContract.choices("appearance.background")[0])
        assertEquals("mihrab", UiContract.choices("appearance.theme")[0])
        for (id in listOf("appearance.presets", "appearance.theme", "appearance.background"))
            assertEquals("apply", UiContract.control(id).save)
        assertContentEquals(UiContract.choices("appearance.theme").filter { it != "custom" }.toTypedArray(),
            UiContract.choices("appearance.presets"))
        assertEquals("immediate", UiContract.control("display.language").save)
        assertFailsWith<IllegalArgumentException> { UiContract.bind("appearance.favourites", "toggle") }
        assertFailsWith<IllegalArgumentException> { UiContract.control("unknown.control") }
    }

    @Test fun actualBindingsAndDeclaredGapsMustCoverTheWholeCatalogExactlyOnce() {
        val ids = UiContract.controls().map { it.id }.toTypedArray()
        UiContract.validateCoverage(ids, emptyArray())
        UiContract.validateCoverage(ids.take(4).toTypedArray(), ids.drop(4).toTypedArray())
        assertFailsWith<IllegalArgumentException> { UiContract.validateCoverage(ids.drop(1).toTypedArray(), emptyArray()) }
        assertFailsWith<IllegalArgumentException> { UiContract.validateCoverage(ids, arrayOf(ids[0])) }
        assertFailsWith<IllegalArgumentException> { UiContract.validateCoverage(ids, arrayOf("unknown.control")) }
    }
}
