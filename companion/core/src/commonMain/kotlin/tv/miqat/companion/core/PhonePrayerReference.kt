package tv.miqat.companion.core

import kotlin.math.abs
import tv.miqat.core.PrayerComparison

class PhonePrayerReference(
    val civilDay: String,
    private val noonUtc: Double,
    private val latitude: Double,
    private val longitude: Double,
    private val authority: Int,
    private val hanafi: Boolean,
    highLatitude: String,
    calculated: DoubleArray,
) {
    private val calculated = calculated.copyOf()
    private val adjustment = when (highLatitude) {
        "seventh" -> 2
        "angle" -> 3
        else -> 1
    }
    private val day = civilDay.substring(8) + "-" + civilDay.substring(5, 7) + "-" + civilDay.substring(0, 4)
    val url: String = "https://api.aladhan.com/v1/timings/$day?latitude=$latitude&longitude=$longitude" +
        "&method=$authority&school=${if (hanafi) 1 else 0}" +
        "&latitudeAdjustmentMethod=$adjustment&shafaq=general&iso8601=true"

    fun matches(
        code: Int,
        date: String,
        latitude: Double,
        longitude: Double,
        authority: Int,
        school: String,
        adjustment: String,
        shafaq: String?,
        timezone: String,
    ): Boolean =
        code == 200 && date == day &&
            abs(latitude - this.latitude) <= 0.00001 && abs(longitude - this.longitude) <= 0.00001 &&
            authority == this.authority && school == (if (hanafi) "HANAFI" else "STANDARD") &&
            adjustment == (if (authority == 15) "NONE" else listOf("MIDDLE_OF_THE_NIGHT", "ONE_SEVENTH", "ANGLE_BASED")[this.adjustment - 1]) &&
            (authority != 15 || shafaq == "general") && timezone.matches(ZONE)

    fun acceptsTime(value: String, index: Int): Boolean {
        val match = ISO.matchEntire(value) ?: return false
        val (yearText, monthText, dayText, offsetHours, offsetMinutes) = match.destructured
        val year = yearText.toInt()
        val month = monthText.toInt()
        val day = dayText.toInt()
        val leap = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)
        val monthDays = when (month) {
            2 -> if (leap) 29 else 28
            4, 6, 9, 11 -> 30
            else -> 31
        }
        return year >= 2000 && day <= monthDays && offsetHours.toInt() * 60 + offsetMinutes.toInt() <= 840 &&
            (index == 0 || index == 5 || value.startsWith(civilDay))
    }

    fun compare(reference: DoubleArray): PhonePrayerReport? {
        if (calculated.size != 6 || calculated.any { !it.isFinite() || abs(it - noonUtc) > 129_600_000 } ||
            reference.size != 6 || reference.any { !it.isFinite() || abs(it - noonUtc) > 129_600_000 } ||
            (1..5).any { reference[it] <= reference[it - 1] }) return null
        return PhonePrayerReport(calculated.copyOf(), reference.copyOf(), PrayerComparison.minutes(calculated, reference))
    }

    companion object {
        const val MAX_BYTES = 32768
        const val DEADLINE_SECONDS = 12
        private val ZONE = Regex("[A-Za-z0-9_+/\\-]{1,80}")
        private val ISO = Regex("([0-9]{4})-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])" +
            "T(?:[01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9][+-]([01][0-9]):([0-5][0-9])")
    }
}

class PhonePrayerReport(val calculated: DoubleArray, val reference: DoubleArray, val differences: IntArray)
