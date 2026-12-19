package tv.miqat.companion.core

import kotlin.math.ceil

data class PhoneHomePrayer(val prayer: Int, val time: Double, val upcoming: Boolean)

class PhoneHomeLayout(countdown: String?, private val prayers: String) {
    val countdown = if (countdown == "hidden") "hidden" else "compact"
    val showsCountdown: Boolean get() = countdown != "hidden"

    fun nextRowRefreshAt(selection: PhonePrayerSelection): Long {
        if (selection.current != 0 || prayers != "current" && prayers != "both") return 0L
        val sunrise = selection.today?.getOrNull(1) ?: return 0L
        return ceil(sunrise).toLong()
    }

    fun prayerRows(selection: PhonePrayerSelection): List<PhoneHomePrayer>? {
        val today = selection.today
        val current = today?.getOrNull(selection.current)?.let { PhoneHomePrayer(selection.current, it, false) }
        val next = selection.next?.let { PhoneHomePrayer(it.next, it.nextTime, true) }
        return when (prayers) {
            "all" -> today?.mapIndexed { index, time ->
                PhoneHomePrayer(index, time, next?.prayer == index && next.time == time)
            }
            "current" -> today?.let { listOfNotNull(current) }
            "next" -> next?.let { listOf(it) }
            "both" -> listOfNotNull(current, next).distinctBy { it.prayer }.ifEmpty { null }
            else -> emptyList()
        }
    }
}
