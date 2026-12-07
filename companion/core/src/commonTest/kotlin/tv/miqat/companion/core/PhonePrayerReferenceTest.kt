package tv.miqat.companion.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNull

class PhonePrayerReferenceTest {
    private val noon = 1_794_484_800_000.0
    private val calculated = DoubleArray(6) { noon + it * 3_600_000 }

    private fun snapshot(times: DoubleArray) =
        PhonePrayerReference("2026-11-12", noon, 51.5074, -0.1278, 3, false, "middle", times)

    @Test
    fun comparesWithTheCapturedPhoneScheduleAndReturnsIndependentArrays() {
        val input = calculated.copyOf()
        val request = snapshot(input)
        input[0] += 30 * 60_000
        val reference = DoubleArray(6) { calculated[it] + (it - 2) * 60_000 }
        val result = request.compare(reference)!!
        assertContentEquals(calculated, result.calculated)
        assertContentEquals(reference, result.reference)
        assertContentEquals(intArrayOf(-2, -1, 0, 1, 2, 3), result.differences)

        result.calculated[0] += 60_000
        result.reference[0] += 60_000
        assertContentEquals(calculated, request.compare(reference)!!.calculated)
        assertContentEquals(reference, request.compare(reference)!!.reference)
        assertNull(request.compare(reference.reversedArray()))
    }

    @Test
    fun rejectsAnUnavailableOrOutOfRangePhoneSchedule() {
        assertNull(snapshot(calculated.copyOf(5)).compare(calculated))
        assertNull(snapshot(calculated.copyOf().apply { this[0] = Double.NaN }).compare(calculated))
        assertNull(snapshot(calculated.copyOf().apply { this[0] = noon - 129_600_001 }).compare(calculated))
    }
}
