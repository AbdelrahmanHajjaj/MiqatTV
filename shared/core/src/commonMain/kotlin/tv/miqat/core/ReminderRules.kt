@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport
import kotlin.math.floor

@JsExport
class ReminderEvent(val id: String, val kind: String, val prayer: Int, val time: Double, val prayerTime: Double)

@JsExport
/** Bell bits follow prayer indexes; Sunrise never alerts. Call windows exclude their endpoint. */
object ReminderRules {
    const val TEST_ADHAN_MS = 12_000
    const val TEST_BACKGROUND_DELAY_MS = 30_000

    private const val MAX_SAFE_EPOCH = 9007199254740991.0

    /** Modes: off=0, notification=1, adhan=2, vibration=3, silent=4. Weekday is Sunday=0. */
    fun alertMode(mode: Double, weekday: Double, daysMask: Double, minute: Double, quiet: Boolean,
        start: Double, end: Double, quietMode: Double): Int {
        require(listOf(mode,weekday,daysMask,minute,start,end,quietMode).all { it.isFinite() && it % 1.0 == 0.0 })
        require(mode in 0.0..4.0 && weekday in 0.0..6.0 && daysMask in 0.0..127.0 && minute in 0.0..1439.0)
        require(start in 0.0..1439.0 && end in 0.0..1439.0 && quietMode in listOf(0.0,3.0,4.0))
        if (mode == 0.0 || daysMask.toInt() and (1 shl weekday.toInt()) == 0) return 0
        val inside = if (start < end) minute >= start && minute < end else minute >= start || minute < end
        return (if (quiet && inside) quietMode else mode).toInt()
    }

    @kotlin.jvm.JvmOverloads
    fun dueCall(times: DoubleArray, now: Double, adhan: Boolean, bellMask: Int, windowMs: Double, enabled: Boolean = true): Int =
        if (enabled && adhan) duePrayer(times, now, bellMask, windowMs) else -1

    @kotlin.jvm.JvmOverloads
    fun dueAnnounce(times: DoubleArray, now: Double, adhan: Boolean, announce: Boolean, bellMask: Int, windowMs: Double, enabled: Boolean = true): Int =
        if (enabled && announce) duePrayer(times, now, if (adhan) bellMask.inv() else 63, windowMs) else -1

    private fun duePrayer(times: DoubleArray, now: Double, eligibleMask: Int, windowMs: Double): Int {
        PrayerRules.validateTimes(times)
        require(now.isFinite() && windowMs.isFinite() && windowMs > 0) { "Invalid reminder window" }
        for (i in times.indices) {
            val since = now - times[i]
            if (PrayerRules.isPrayer(i.toDouble()) && since >= 0 && since < windowMs && eligibleMask and (1 shl i) != 0) return i
        }
        return -1
    }

    @kotlin.jvm.JvmOverloads
    fun dueReminder(nextTime: Double, now: Double, minutes: Int, enabled: Boolean = true): Boolean {
        if (!enabled || minutes <= 0) return false
        val left = secondsUntil(nextTime, now)
        return left > 0 && left <= minutes * 60.0
    }

    fun minutesLeft(nextTime: Double, now: Double): Double = floor((secondsUntil(nextTime, now) + 59) / 60)

    /** Three raw days in adapter order; equal-time candidates keep that order. */
    fun nextScheduledEvent(days: Array<DoubleArray>, now: Double, minutes: Int, bellMask: Int,
        callEnabled: Boolean, handled: Array<String>): ReminderEvent? {
        require(days.size == 3 && now.isFinite() && minutes >= 0 && bellMask in 0..63) { "Invalid event inputs" }
        for (times in days) {
            PrayerRules.validateTimes(times)
            for (time in times) {
                require(time % 1.0 == 0.0 && time >= -MAX_SAFE_EPOCH && time <= MAX_SAFE_EPOCH) { "Invalid event epoch" }
            }
        }
        var best: ReminderEvent? = null
        fun add(kind: String, prayer: Int, time: Double, prayerTime: Double) {
            val previous = best
            if (time <= now || previous != null && time >= previous.time) return
            // Integer text preserves the installed LG's persisted IDs on JVM and JS.
            val id = "$kind:$prayer:${prayerTime.toLong()}"
            if (id !in handled) best = ReminderEvent(id, kind, prayer, time, prayerTime)
        }
        for (times in days) for (i in times.indices) {
            if (!PrayerRules.isPrayer(i.toDouble()) || bellMask and (1 shl i) == 0) continue
            if (minutes > 0) add("before", i, times[i] - minutes * 60000.0, times[i])
            if (callEnabled) add("call", i, times[i], times[i])
        }
        return best
    }

    /** Delivery includes both endpoints; the caller owns the clock and persisted claim. */
    fun deliveryState(time: Double, now: Double, maxAgeMs: Double): String {
        require(time.isFinite() && now.isFinite() && maxAgeMs.isFinite() && maxAgeMs >= 0) { "Invalid delivery window" }
        return if (now < time) "early" else if (now > time + maxAgeMs) "expired" else "due"
    }

    private fun secondsUntil(nextTime: Double, now: Double): Double {
        require(nextTime.isFinite() && now.isFinite()) { "Invalid reminder time" }
        return maxOf(0.0, floor((nextTime - now + 999) / 1000))
    }
}
