package tv.miqat.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AladhanReferenceTest {
    private val day = "2026-11-12"
    private val noon = 1_794_484_800_000.0
    private val latitude = 51.5074
    private val longitude = -0.1278

    private fun request(highLatitude: String = "middle", authority: Int = 3, hanafi: Boolean = false) =
        AladhanReference(day, noon, latitude, longitude, authority, hanafi,
            AladhanReference.Adjustment.fromPreference(highLatitude))

    @Test
    fun requestUsesTheSelectedLatitudeAdjustment() {
        val adjustments = listOf("middle" to "MIDDLE_OF_THE_NIGHT", "seventh" to "ONE_SEVENTH", "angle" to "ANGLE_BASED")
        adjustments.forEachIndexed { index, (setting, expected) ->
            val request = request(highLatitude = setting)
            assertEquals("https://api.aladhan.com/v1/timings/12-11-2026?latitude=51.5074&longitude=-0.1278" +
                "&method=3&school=0&latitudeAdjustmentMethod=${index + 1}&shafaq=general&iso8601=true", request.url)
            assertTrue(request.matches(200, "12-11-2026", latitude, longitude, 3, "STANDARD", expected, null, "Europe/London"))
            val wrong = adjustments[(index + 1) % adjustments.size].second
            assertFalse(request.matches(200, "12-11-2026", latitude, longitude, 3, "STANDARD", wrong, null, "Europe/London"))
        }
    }

    @Test
    fun responseMustIdentifyTheRequestedCivilDayLocationAndMethod() {
        val request = request()
        fun matches(
            code: Int = 200,
            date: String = "12-11-2026",
            latitude: Double = this.latitude,
            longitude: Double = this.longitude,
            authority: Int = 3,
            school: String = "STANDARD",
            zone: String = "Europe/London",
        ) = request.matches(code, date, latitude, longitude, authority, school, "MIDDLE_OF_THE_NIGHT", null, zone)

        assertTrue(matches(latitude = latitude + 0.000009, longitude = longitude - 0.000009, zone = "Etc/GMT+3"))
        assertFalse(matches(code = 201))
        assertFalse(matches(date = "13-11-2026"))
        assertFalse(matches(latitude = latitude + 0.000011))
        assertFalse(matches(longitude = longitude - 0.000011))
        assertFalse(matches(latitude = Double.NaN))
        assertFalse(matches(longitude = Double.POSITIVE_INFINITY))
        assertFalse(matches(authority = 5))
        assertFalse(matches(school = "HANAFI"))
        assertFalse(matches(zone = "a b"))
        assertFalse(matches(zone = "a".repeat(81)))
    }

    @Test
    fun moonsightingRequiresGeneralShafaqAndNoResponseAdjustment() {
        val request = request(highLatitude = "seventh", authority = 15, hanafi = true)
        assertTrue(request.url.endsWith("&method=15&school=1&latitudeAdjustmentMethod=2&shafaq=general&iso8601=true"))
        fun matches(adjustment: String = "NONE", shafaq: String? = "general") =
            request.matches(200, "12-11-2026", latitude, longitude, 15, "HANAFI", adjustment, shafaq, "Europe/London")
        assertTrue(matches())
        assertFalse(matches(adjustment = "ONE_SEVENTH"))
        assertFalse(matches(shafaq = "ahmer"))
        assertFalse(matches(shafaq = null))
    }

    @Test
    fun parsesTimingsInPrayerOrderAndAllowsRolloverAtTheEdges() {
        val request = request()
        assertEquals(listOf("Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha"), (0..5).map(request::timingName))
        assertTrue(request.acceptsTime("2026-11-11T23:59:00+00:00", 0))
        assertTrue(request.acceptsTime("2026-11-13T00:01:00+00:00", 5))
        for (index in 1..4) {
            assertTrue(request.acceptsTime("2026-11-12T06:30:00+14:00", index))
            assertFalse(request.acceptsTime("2026-11-11T23:59:00+00:00", index))
            assertFalse(request.acceptsTime("2026-11-13T00:01:00+00:00", index))
        }
        assertTrue(request.acceptsTime("2024-02-29T06:30:00-14:00", 0))
        for (invalid in listOf("2026-02-29T06:30:00+00:00", "2026-11-12T24:30:00+00:00",
            "2026-11-12T06:30:00+14:01", "2026-11-12T06:30:00Z", "2026-11-12T06:30:00.000+00:00",
            "1999-11-12T06:30:00+00:00")) {
            assertFalse(request.acceptsTime(invalid, 0))
        }
    }

    @Test
    fun referenceInstantsMustBeStrictlyOrderedWithinTheUtcWindow() {
        val request = request()
        val times = doubleArrayOf(noon - 129_600_000, noon, noon + 1, noon + 2, noon + 3, noon + 129_600_000)
        assertTrue(request.acceptsReferenceTimes(times))
        assertTrue(request.acceptsDayTimes(times.reversedArray()))
        assertFalse(request.acceptsReferenceTimes(times.reversedArray()))
        assertFalse(request.acceptsReferenceTimes(times.copyOf(5)))
        assertFalse(request.acceptsReferenceTimes(times.copyOf().apply { this[0] -= 1.0 }))
        assertFalse(request.acceptsReferenceTimes(times.copyOf().apply { this[5] += 1.0 }))
        assertFalse(request.acceptsReferenceTimes(times.copyOf().apply { this[1] = this[2] }))
        assertFalse(request.acceptsReferenceTimes(times.copyOf().apply { this[2] = Double.NaN }))
    }
}
