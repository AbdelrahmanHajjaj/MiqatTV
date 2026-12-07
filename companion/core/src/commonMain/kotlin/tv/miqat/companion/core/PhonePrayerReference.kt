package tv.miqat.companion.core

import tv.miqat.core.AladhanReference
import tv.miqat.core.PrayerComparison

class PhonePrayerReference(
    val civilDay: String,
    noonUtc: Double,
    latitude: Double,
    longitude: Double,
    authority: Int,
    hanafi: Boolean,
    highLatitude: String,
    calculated: DoubleArray,
) {
    private val calculated = calculated.copyOf()
    val request = AladhanReference(
        civilDay, noonUtc, latitude, longitude, authority, hanafi, AladhanReference.Adjustment.fromPreference(highLatitude),
    )
    val url: String get() = request.url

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
    ): Boolean = request.matches(code, date, latitude, longitude, authority, school, adjustment, shafaq, timezone)

    fun acceptsTime(value: String, index: Int): Boolean = request.acceptsTime(value, index)

    fun compare(reference: DoubleArray): PhonePrayerReport? {
        if (!request.acceptsDayTimes(calculated) || !request.acceptsReferenceTimes(reference)) return null
        return PhonePrayerReport(calculated.copyOf(), reference.copyOf(), PrayerComparison.minutes(calculated, reference))
    }
}

class PhonePrayerReport(val calculated: DoubleArray, val reference: DoubleArray, val differences: IntArray)
