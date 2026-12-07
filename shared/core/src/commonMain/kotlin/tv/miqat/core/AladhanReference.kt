package tv.miqat.core

import kotlin.math.abs

class AladhanReference(
    private val civilDay: String,
    private val noonUtc: Double,
    private val latitude: Double,
    private val longitude: Double,
    private val authority: Int,
    private val hanafi: Boolean,
    private val adjustment: Adjustment,
) {
    enum class Adjustment(val query: Int) {
        MIDDLE_OF_THE_NIGHT(1),
        ONE_SEVENTH(2),
        ANGLE_BASED(3);

        companion object {
            fun fromPreference(value: String): Adjustment = when (value) {
                "seventh" -> ONE_SEVENTH
                "angle" -> ANGLE_BASED
                else -> MIDDLE_OF_THE_NIGHT
            }
        }
    }

    val day: String = civilDay.takeLast(2) + "-" + civilDay.takeLast(5).take(2) + "-" + civilDay.dropLast(6)
    val url: String = "https://api.aladhan.com/v1/timings/$day?latitude=$latitude&longitude=$longitude" +
        "&method=$authority&school=${if (hanafi) 1 else 0}" +
        "&latitudeAdjustmentMethod=${adjustment.query}&shafaq=general&iso8601=true"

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
            abs(latitude - this.latitude) <= COORDINATE_TOLERANCE &&
            abs(longitude - this.longitude) <= COORDINATE_TOLERANCE &&
            authority == this.authority && school == (if (hanafi) "HANAFI" else "STANDARD") &&
            (if (authority == 15) adjustment == "NONE" && shafaq == "general" else adjustment == this.adjustment.name) &&
            timezone.matches(ZONE)

    fun timingName(index: Int): String = TIMINGS[index]

    fun acceptsTime(value: String, index: Int): Boolean {
        if (index !in TIMINGS.indices) return false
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
            (index == 0 || index == TIMINGS.lastIndex || value.startsWith(civilDay))
    }

    fun acceptsDayTimes(times: DoubleArray): Boolean =
        times.size == TIMINGS.size && times.all { it.isFinite() && abs(it - noonUtc) <= DAY_WINDOW_MILLIS }

    fun acceptsReferenceTimes(times: DoubleArray): Boolean =
        acceptsDayTimes(times) && (1..TIMINGS.lastIndex).all { times[it] > times[it - 1] }

    private companion object {
        const val DAY_WINDOW_MILLIS = 129_600_000
        const val COORDINATE_TOLERANCE = 0.00001
        val TIMINGS = arrayOf("Fajr", "Sunrise", "Dhuhr", "Asr", "Maghrib", "Isha")
        val ZONE = Regex("[A-Za-z0-9_+/\\-]{1,80}")
        val ISO = Regex("([0-9]{4})-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])" +
            "T(?:[01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9][+-]([01][0-9]):([0-5][0-9])")
    }
}
