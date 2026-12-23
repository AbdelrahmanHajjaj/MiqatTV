@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport
import kotlin.math.floor

@JsExport
class PrayerSelection(val current: Int, val next: Int, val nextTime: Double)

@JsExport
object PrayerRules {
    const val CITY_DEFAULT_METHOD = "city-default"
    const val MAX_OFFSET_MINUTES = 30
    const val MAX_HIJRI_OFFSET_DAYS = 2

    fun zoneChoice(saved: String): String =
        if (saved in UiContract.control("prayer.zone").options) saved else "system"

    fun civilEpochDay(epochMilliseconds: Double, offsetSeconds: Int): Int {
        require(epochMilliseconds in -8640000000000000.0..8640000000000000.0 && offsetSeconds in -64800..64800) { "Invalid civil time" }
        return floor((epochMilliseconds / 1000.0 + offsetSeconds) / 86400.0).toInt()
    }

    fun prayerDayShift(now: Double, civilMidnight: Double, previousIsha: Double?, todayFajr: Double, tomorrowFajr: Double, deliveryWindow: Double): Int = when {
        now >= tomorrowFajr -> 1
        now < todayFajr && previousIsha != null && previousIsha < todayFajr &&
            (previousIsha >= civilMidnight || now - previousIsha < deliveryWindow) -> -1
        else -> 0
    }

    fun methodChoice(saved: String?): String =
        if (saved != null && saved in UiContract.control("prayer.method").options) saved else CITY_DEFAULT_METHOD

    fun effectiveMethod(saved: String?, cityMethod: String): String {
        val choice = methodChoice(saved)
        return if (choice == CITY_DEFAULT_METHOD) cityMethod else choice
    }

    fun methodAfterCitySelection(saved: String, cityMethod: String): String =
        if (saved == CITY_DEFAULT_METHOD) saved else cityMethod

    fun floorToMinute(epochMilliseconds: Double): Double {
        require(epochMilliseconds.isFinite()) { "Invalid prayer time" }
        return floor(epochMilliseconds / 60000.0) * 60000.0
    }

    // Exact numeric matches keep untrusted JS fractions/large indexes from becoming prayers.
    fun isPrayer(index: Double): Boolean = when (index) {
        0.0, 2.0, 3.0, 4.0, 5.0 -> true
        else -> false
    }

    // Double keeps untrusted JS numbers intact until after validation and clamping.
    fun normalizeOffset(minutes: Double): Int {
        if (!minutes.isFinite() || minutes % 1.0 != 0.0) return 0
        return minutes.coerceIn(-MAX_OFFSET_MINUTES.toDouble(), MAX_OFFSET_MINUTES.toDouble()).toInt()
    }

    fun validateOffsets(offsets: IntArray) {
        require(offsets.size == 6) { "Expected six prayer offsets" }
        for (offset in offsets) {
            require(offset in -MAX_OFFSET_MINUTES..MAX_OFFSET_MINUTES) { "Prayer offset out of range" }
        }
    }

    // Epoch milliseconds stay numeric on JVM and ES5 without a Long/BigInt bridge.
    /** Elapsed share of the interval a countdown covers. */
    fun intervalProgress(previous: Double, target: Double, now: Double): Double {
        if (!previous.isFinite() || !target.isFinite() || !now.isFinite() || target <= previous) return 0.0
        return ((now - previous) / (target - previous)).coerceIn(0.0, 1.0)
    }

    /** Where the countdown to this time starts. Fajr ends at sunrise, so Dhuhr counts from there. */
    fun previousPrayer(index: Int): Int = when (index) {
        0 -> 5
        in 1..5 -> index - 1
        else -> -1
    }

    fun select(times: DoubleArray, tomorrowFajr: Double, now: Double): PrayerSelection {
        validateTimes(times)
        require(now.isFinite() && tomorrowFajr.isFinite()) { "Invalid prayer time" }

        var current = -1
        var next = -1
        for (i in times.indices) {
            if (times[i] <= now) current = i
            if (next == -1 && isPrayer(i.toDouble()) && times[i] > now) next = i
        }
        return PrayerSelection(
            if (isPrayer(current.toDouble())) current else -1,
            if (next == -1) 0 else next,
            if (next == -1) tomorrowFajr else times[next],
        )
    }

    /** What a countdown shows next: the next prayer, or the sunrise that ends Fajr. Never use it for alerts. */
    fun upcoming(times: DoubleArray, tomorrowFajr: Double, now: Double): PrayerSelection {
        val selected = select(times, tomorrowFajr, now)
        return if (selected.current == 0) PrayerSelection(0, 1, times[1]) else selected
    }

    internal fun validateTimes(times: DoubleArray) {
        require(times.size == 6) { "Expected six prayer times" }
        for (time in times) require(time.isFinite()) { "Invalid prayer time" }
    }
}
