package tv.miqat.companion.core

import tv.miqat.core.DisplayText
import tv.miqat.core.PrayerRules
import tv.miqat.core.PrayerSelection
import tv.miqat.core.ReminderEvent

class PhoneAdhanAudio(val volume: Int, val percent: Int, val duration: Int)

class PhonePrayerSelection(val today: DoubleArray?, val current: Int, val next: PrayerSelection?)

/** Phone policy only; shells supply astronomy, civil days, clocks and durable claims. */
object PhonePrayerRules {
    const val LATE_WINDOW_MS = 120000.0
    const val ALERTS_CHANNEL = "phone-prayers"
    const val REMINDERS_CHANNEL = "phone-reminders"
    const val ALERTS_VIBRATION_CHANNEL = "phone-prayers-vibrate"
    const val REMINDERS_VIBRATION_CHANNEL = "phone-reminders-vibrate"
    const val VIBRATION_CHANNEL = "phone-vibration"
    const val SILENT_CHANNEL = "phone-silent"
    private val decimalCoordinate = Regex("[+-]?(?:[0-9]+\\.?[0-9]*|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?")

    private val prayerModes = listOf("off", "notification", "adhan", "vibration", "silent")
    private val quietModes = mapOf("off" to 0, "vibration" to 3, "silent" to 4)

    fun prayerMode(value: String): Int = prayerModes.indexOf(value)

    fun prayerModeName(mode: Int): String = prayerModes[mode]

    fun quietMode(value: String): Int = quietModes[value] ?: quietModes.getValue("silent")

    fun supportsQuietMode(value: String): Boolean = value in quietModes

    fun defaultWeekdaySound(prayerMode: String, choices: List<String>): String =
        when {
            prayerMode in prayerModes && prayerMode in choices -> prayerMode
            "silent" in choices -> "silent"
            "vibration" in choices -> "vibration"
            "off" in choices -> "off"
            else -> throw IllegalArgumentException("Weekday sound needs a non-audible option")
        }

    fun parseCoordinate(value: String): Double? {
        val text = DisplayText.digits(value.trim(), eastern = false).replace('٫', '.').replace('−', '-')
        if (!decimalCoordinate.matches(text)) return null
        return text.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    fun noticeChannel(mode: Int, vibrate: Boolean, reminder: Boolean): String {
        require(mode in 1..4)
        return when {
            mode == 3 || mode == 4 && vibrate -> VIBRATION_CHANNEL
            mode == 4 -> SILENT_CHANNEL
            reminder -> if (vibrate) REMINDERS_VIBRATION_CHANNEL else REMINDERS_CHANNEL
            else -> if (vibrate) ALERTS_VIBRATION_CHANNEL else ALERTS_CHANNEL
        }
    }

    fun volumeIndex(percent: Int, maximum: Int): Int {
        require(percent in 0..100 && maximum > 0)
        return if (percent == 0) 0 else maxOf(1, ((maximum.toLong() * percent + 50) / 100).toInt())
    }

    fun validate(latitude: Double, longitude: Double, modes: IntArray, before: IntArray,
        after: IntArray, volume: Int, durationSeconds: Int) {
        require(latitude.isFinite() && latitude in -90.0..90.0 && longitude.isFinite() && longitude in -180.0..180.0)
        require(modes.size == 6 && before.size == 6 && after.size == 6)
        require(modes.all { it in 0..4 } && modes[1] == 0 && before[1] == 0 && after[1] == 0)
        require(before.all { it in 0..60 } && after.all { it in 0..60 })
        require(volume in 0..100 && durationSeconds in 0..600 && durationSeconds % 30 == 0)
    }

    fun nextEvent(days: Array<DoubleArray>, now: Double, modes: IntArray, before: IntArray,
        after: IntArray, handled: Array<String>): ReminderEvent? {
        validate(0.0, 0.0, modes, before, after, 100, 0)
        require(days.size <= 9 && now.isFinite())
        var next: ReminderEvent? = null
        fun add(kind: String, prayer: Int, time: Double, prayerTime: Double) {
            if (time <= now - LATE_WINDOW_MS) return
            val id = "phone:$kind:$prayer:${prayerTime.toLong()}"
            if (id in handled || next?.let { time >= it.time } == true) return
            next = ReminderEvent(id, kind, prayer, time, prayerTime)
        }
        for (times in days) {
            require(times.size == 6 && times.all { it.isFinite() && it % 1.0 == 0.0 && it in -9007199254740991.0..9007199254740991.0 })
            for (prayer in times.indices) {
                if (!PrayerRules.isPrayer(prayer.toDouble()) || modes[prayer] == 0) continue
                val time = times[prayer]
                if (before[prayer] > 0) add("before", prayer, time - before[prayer] * 60000.0, time)
                add("call", prayer, time, time)
                if (after[prayer] > 0) add("after", prayer, time + after[prayer] * 60000.0, time)
            }
        }
        return next
    }

    fun selection(today: DoubleArray?, tomorrow: DoubleArray?, now: Double): PhonePrayerSelection {
        require(now.isFinite())
        val times = today ?: tomorrow ?: return PhonePrayerSelection(null, -1, null)
        val selected = PrayerRules.upcoming(times, tomorrow?.get(0) ?: now, now)
        return PhonePrayerSelection(today, if (today == null) -1 else selected.current, selected.takeIf { it.nextTime > now })
    }

    /** The next prayer, or the sunrise that ends Fajr. Alerts use nextEvent instead. */
    fun nextPrayer(today: DoubleArray?, tomorrow: DoubleArray?, now: Double): PrayerSelection? =
        selection(today, tomorrow, now).next

    /** Ask again at the boundary, switching schedules for a Fajr in tomorrow's row. */
    fun following(today: DoubleArray?, tomorrow: DoubleArray?, first: PrayerSelection): PrayerSelection? {
        val target = first.nextTime
        return if (tomorrow != null && target >= tomorrow[0]) nextPrayer(tomorrow, null, target)
        else nextPrayer(today, tomorrow, target)
    }

    /** Batch of future events for shells that hand off a bounded schedule to the OS. */
    fun futureDayEvents(times: DoubleArray, now: Double, modes: IntArray, before: IntArray,
        after: IntArray): List<ReminderEvent> = buildList {
        val days = arrayOf(times)
        val seen = mutableListOf<String>()
        while (true) {
            val event = nextEvent(days, now, modes, before, after, seen.toTypedArray()) ?: break
            seen.add(event.id)
            if (event.time > now) add(event)
        }
    }

    /** A weekday override changes sound only; it can never enable a disabled prayer. */
    fun effectiveMode(mode: Int, enabled: Boolean, dayMode: Int): Int {
        require(mode in 0..4 && dayMode in -1..4)
        return if (!enabled || mode == 0) 0 else if (dayMode < 0) mode else dayMode
    }

    /** Inherit each field independently. A chosen percentage replaces a legacy seconds cap. */
    fun weekdayAudio(dayMode: Int, volume: Int, percent: Int, duration: Int,
        dayVolume: Int, dayPercent: Int): PhoneAdhanAudio {
        if (dayMode != 2) return PhoneAdhanAudio(volume, percent, duration)
        return PhoneAdhanAudio(
            if (dayVolume < 0) volume else dayVolume,
            if (dayPercent == 0) percent else dayPercent,
            if (dayPercent == 0) duration else 0
        )
    }

    fun beforeMinutes(prayerMinutes: Int, explicit: Boolean, defaultMinutes: Int): Int =
        if (explicit) prayerMinutes else defaultMinutes

    fun callMode(mode: Int, adhan: Boolean, prayerAdhan: Boolean, audibleAdhan: Boolean): Int =
        if (mode != 2 || adhan && prayerAdhan) mode else if (audibleAdhan) 1 else 4

    fun announcementClip(kind: String, mode: Int, prayer: Int, friday: Boolean,
        spoken: Boolean, announce: Boolean): String? {
        val name = when (prayer) {
            0 -> "fajr"
            2 -> if (friday) "jumuah" else "dhuhr"
            3 -> "asr"
            4 -> "maghrib"
            5 -> "isha"
            else -> return null
        }
        return when {
            kind == "before" && spoken && mode in 1..2 -> "before_$name"
            kind == "call" && announce && mode == 1 -> "now_$name"
            else -> null
        }
    }

    /** The legacy seconds cap survives upgrades until the user edits recording-relative length. */
    fun cutoffMillis(recordingMillis: Int, percent: Int, legacySeconds: Int): Int {
        require(recordingMillis > 0 && percent in 5..100 && percent % 5 == 0)
        require(legacySeconds in 0..600)
        val cutoff = recordingMillis.toLong() * percent / 100
        return minOf(cutoff, if (legacySeconds == 0) cutoff else legacySeconds * 1000L).toInt()
    }

    fun due(time: Double, now: Double): Boolean {
        require(time.isFinite() && now.isFinite())
        return now >= time && now - time < LATE_WINDOW_MS
    }

    fun callScreenDeadline(openedAtMillis: Long, minutes: Int): Long =
        if (minutes > 0) openedAtMillis + minutes * 60_000L else 0L

    fun closeCallScreen(deadline: Long, nowMillis: Long, playing: Boolean): Boolean =
        if (deadline > 0) nowMillis >= deadline else !playing
}
