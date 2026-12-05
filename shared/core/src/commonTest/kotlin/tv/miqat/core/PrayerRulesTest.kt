package tv.miqat.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PrayerRulesTest {
    @Test fun civilDatesUseTheOffsetAtTheInstantAcrossDstAndMidnight() {
        assertEquals(20519, PrayerRules.civilEpochDay(1772945999000.0, -5 * 3600))
        assertEquals(20520, PrayerRules.civilEpochDay(1772946000000.0, -5 * 3600))
        assertEquals(20521, PrayerRules.civilEpochDay(1773028800000.0, -4 * 3600))
        assertEquals(20520, PrayerRules.civilEpochDay(1773028800000.0, -5 * 3600))
        assertEquals(20758, PrayerRules.civilEpochDay(1793505600000.0, -4 * 3600))
        assertEquals(20759, PrayerRules.civilEpochDay(1793595600000.0, -5 * 3600))
        assertEquals(-1, PrayerRules.civilEpochDay(-1.0, 0))
        assertFailsWith<IllegalArgumentException> { PrayerRules.civilEpochDay(Double.NaN, 0) }
        for (choice in UiContract.choices("prayer.zone")) assertEquals(choice, PrayerRules.zoneChoice(choice))
        for (invalid in listOf("", "17", "-735", "855", "GMT+1", "+60")) assertEquals("system", PrayerRules.zoneChoice(invalid))
    }

    @Test fun prayersCrossingCivilMidnightKeepTheirSolarDay() {
        assertEquals(-1, PrayerRules.prayerDayShift(12.0, 10.0, 13.0, 18.0, 42.0, 2.0))
        assertEquals(-1, PrayerRules.prayerDayShift(13.0, 10.0, 13.0, 18.0, 42.0, 2.0))
        assertEquals(-1, PrayerRules.prayerDayShift(10.0, 10.0, 9.0, 18.0, 42.0, 2.0))
        assertEquals(0, PrayerRules.prayerDayShift(11.0, 10.0, 9.0, 18.0, 42.0, 2.0))
        assertEquals(0, PrayerRules.prayerDayShift(12.0, 10.0, 18.0, 18.0, 42.0, 2.0))
        assertEquals(0, PrayerRules.prayerDayShift(12.0, 10.0, 19.0, 18.0, 42.0, 2.0))
        assertEquals(0, PrayerRules.prayerDayShift(18.0, 10.0, null, 18.0, 42.0, 2.0))
        assertEquals(1, PrayerRules.prayerDayShift(42.0, 34.0, null, 18.0, 42.0, 2.0))
    }

    @Test fun cityDefaultTracksTheCityAndExplicitMethodsStayDistinct() {
        for (saved in listOf(null, "", "unknown", "city-default")) {
            assertEquals("city-default", PrayerRules.methodChoice(saved))
            assertEquals("EGYPTIAN", PrayerRules.effectiveMethod(saved, "EGYPTIAN"))
            assertEquals("UMM_AL_QURA", PrayerRules.effectiveMethod(saved, "UMM_AL_QURA"))
        }
        for (method in UiContract.choices("prayer.method").filter { it != "city-default" }) {
            assertEquals(method, PrayerRules.methodChoice(method))
            assertEquals(method, PrayerRules.effectiveMethod(method, "UMM_AL_QURA"))
        }
    }

    @Test fun selectingAPhoneCityKeepsCityDefaultOrAppliesTheExistingCityPreset() {
        assertEquals("city-default", PrayerRules.methodAfterCitySelection("city-default", "KARACHI"))
        assertEquals("KARACHI", PrayerRules.methodAfterCitySelection("EGYPTIAN", "KARACHI"))
    }

    @Test fun pairedMethodKeepsCityDefaultForALocationOnlyEcho() {
        val cityDefault = PrayerRules.CITY_DEFAULT_METHOD
        assertFalse(PrayerRules.hasPairedMethodOverride(cityDefault, true, "EGYPTIAN", "hanafi", "EGYPTIAN", "hanafi", false))
        assertFalse(PrayerRules.hasPairedMethodOverride(cityDefault, true, "EGYPTIAN", "hanafi", null, null, false))
        assertFalse(PrayerRules.hasPairedMethodOverride(cityDefault, true, "EGYPTIAN", "hanafi", null, null, true))
        assertTrue(PrayerRules.hasPairedMethodOverride(cityDefault, true, "EGYPTIAN", "hanafi", "EGYPTIAN", "hanafi", true))
        assertTrue(PrayerRules.hasPairedMethodOverride(cityDefault, true, "EGYPTIAN", "hanafi", "KARACHI", "hanafi", false))
        assertTrue(PrayerRules.hasPairedMethodOverride(cityDefault, true, "EGYPTIAN", "hanafi", "EGYPTIAN", "shafi", false))
        assertTrue(PrayerRules.hasPairedMethodOverride(cityDefault, true, "EGYPTIAN", "hanafi", "EGYPTIAN", null, false))
        assertTrue(PrayerRules.hasPairedMethodOverride(cityDefault, false, "EGYPTIAN", "hanafi", "EGYPTIAN", "hanafi", false))
        assertTrue(PrayerRules.hasPairedMethodOverride(cityDefault, false, "EGYPTIAN", "hanafi", "EGYPTIAN", null, false))
        assertTrue(PrayerRules.hasPairedMethodOverride("EGYPTIAN", true, "EGYPTIAN", "hanafi", "EGYPTIAN", "hanafi", false))
    }

    @Test fun prayerMinutesAlwaysRoundDown() {
        for ((time, expected) in listOf(30000.0 to 0.0, 59999.0 to 0.0, 60000.0 to 60000.0,
            -1.0 to -60000.0, -30000.0 to -60000.0, -60000.0 to -60000.0)) {
            assertEquals(expected, PrayerRules.floorToMinute(time))
        }
        for (time in listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { PrayerRules.floorToMinute(time) }
        }
    }

    @Test fun onlyFiveExactIndexesArePrayers() {
        for (index in listOf(0.0, 2.0, 3.0, 4.0, 5.0)) assertEquals(true, PrayerRules.isPrayer(index))
        for (index in listOf(-1.0, 1.0, 6.0, 0.5, 4294967297.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertEquals(false, PrayerRules.isPrayer(index))
        }
    }

    private val times = doubleArrayOf(1000.0, 2000.0, 4000.0, 6000.0, 8000.0, 10000.0)

    @Test
    fun selectsAcrossPrayerAndSunriseBoundaries() {
        val moments = doubleArrayOf(999.0, 1000.0, 1999.0, 2000.0, 3999.0, 4000.0, 9999.0, 10000.0, 10001.0)
        val current = intArrayOf(-1, 0, 0, -1, -1, 2, 4, 5, 5)
        val next = intArrayOf(0, 2, 2, 2, 2, 3, 5, 0, 0)
        for (i in moments.indices) {
            val result = PrayerRules.select(times, 12000.0, moments[i])
            assertEquals(current[i], result.current, "current at ${moments[i]}")
            assertEquals(next[i], result.next, "next at ${moments[i]}")
            assertEquals(if (moments[i] >= 10000.0) 12000.0 else times[next[i]], result.nextTime)
        }
        assertContentEquals(doubleArrayOf(1000.0, 2000.0, 4000.0, 6000.0, 8000.0, 10000.0), times)
    }

    @Test
    fun preservesEpochMillisecondsAcrossHosts() {
        val epoch = 1794355200000.0
        val result = PrayerRules.select(DoubleArray(6) { epoch + times[it] }, epoch + 12000, epoch + 10000)
        assertEquals(epoch + 12000, result.nextTime)
    }

    @Test
    fun validatesAllSixOffsetsWithoutChangingThem() {
        val offsets = intArrayOf(-30, 30, 0, -1, 1, 0)
        PrayerRules.validateOffsets(offsets)
        assertContentEquals(intArrayOf(-30, 30, 0, -1, 1, 0), offsets)
        for (invalid in listOf(intArrayOf(), IntArray(5), intArrayOf(31, 0, 0, 0, 0, 0), intArrayOf(Int.MIN_VALUE, 0, 0, 0, 0, 0))) {
            assertFailsWith<IllegalArgumentException> { PrayerRules.validateOffsets(invalid) }
        }
    }

    @Test
    fun normalizesSavedOffsetsWithoutIntegerOverflowOrFractionTruncation() {
        val inputs = doubleArrayOf(-31.0, -30.0, -1.0, 0.0, 30.0, 31.0,
            Int.MIN_VALUE.toDouble(), Int.MAX_VALUE.toDouble(), 4294967297.0,
            Double.MAX_VALUE, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 1.5)
        val expected = intArrayOf(-30, -30, -1, 0, 30, 30, -30, 30, 30, 30, 0, 0, 0, 0)
        for (i in inputs.indices) assertEquals(expected[i], PrayerRules.normalizeOffset(inputs[i]))
        assertEquals(2, PrayerRules.MAX_HIJRI_OFFSET_DAYS)
    }

    @Test
    fun rejectsUnavailableTimesBeforeSelectingAnAlert() {
        assertFailsWith<IllegalArgumentException> { PrayerRules.select(DoubleArray(5), 12000.0, 0.0) }
        assertFailsWith<IllegalArgumentException> { PrayerRules.select(times, Double.NaN, 0.0) }
        assertFailsWith<IllegalArgumentException> { PrayerRules.select(times, 12000.0, Double.POSITIVE_INFINITY) }
        for (invalid in doubleArrayOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { PrayerRules.select(times, invalid, 0.0) }
            for (i in times.indices) {
                assertFailsWith<IllegalArgumentException> { PrayerRules.select(times.copyOf().also { it[i] = invalid }, 12000.0, 0.0) }
            }
        }
    }
}
