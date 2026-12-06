package tv.miqat.companion.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhonePrayerReferenceTest {
    private val noon = 1_794_484_800_000.0
    private val calculated = DoubleArray(6) { noon + it * 3_600_000 }

    @Test
    fun requestUsesOnlyComparisonParametersAndValidatesReferenceIdentity() {
        val request = PhonePrayerReference("2026-11-12", noon, 51.5074, -0.1278, 3, false, "angle", calculated)
        assertEquals("https://api.aladhan.com/v1/timings/12-11-2026?latitude=51.5074&longitude=-0.1278" +
            "&method=3&school=0&latitudeAdjustmentMethod=3&shafaq=general&iso8601=true", request.url)
        fun matches(latitude: Double = 51.5074, adjustment: String = "ANGLE_BASED", zone: String = "Europe/London") =
            request.matches(200, "12-11-2026", latitude, -0.1278, 3, "STANDARD", adjustment, null, zone)
        assertTrue(matches())
        assertFalse(matches(latitude = 51.5))
        assertFalse(matches(adjustment = "MIDDLE_OF_THE_NIGHT"))
        assertFalse(matches(zone = "a b"))
    }

    @Test
    fun referenceKeepsCivilTimesAndRejectsInvalidOrdering() {
        val request = PhonePrayerReference("2026-11-12", noon, 51.5074, -0.1278, 3, false, "middle", calculated)
        assertTrue(request.acceptsTime("2026-11-12T06:30:00+00:00", 1))
        assertTrue(request.acceptsTime("2026-11-11T23:59:00+00:00", 0))
        assertFalse(request.acceptsTime("2026-11-11T23:59:00+00:00", 1))
        assertFalse(request.acceptsTime("2026-02-29T06:30:00+00:00", 0))
        assertFalse(request.acceptsTime("2026-11-12T06:30:00+14:01", 1))
        assertFalse(request.acceptsTime("2026-11-12T24:30:00+00:00", 1))
        assertNull(request.compare(calculated.reversedArray()))
        assertNull(request.compare(DoubleArray(6) { noon + 129_600_001 }))
        val reference = DoubleArray(6) { calculated[it] + (it - 2) * 60_000 }
        val result = request.compare(reference)!!
        assertContentEquals(calculated, result.calculated)
        assertContentEquals(reference, result.reference)
        assertContentEquals(intArrayOf(-2, -1, 0, 1, 2, 3), result.differences)
    }
}
