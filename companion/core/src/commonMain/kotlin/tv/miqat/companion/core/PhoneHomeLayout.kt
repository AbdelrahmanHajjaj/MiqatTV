package tv.miqat.companion.core

class PhoneHomeLayout(val countdown: String, val position: String, private val prayers: String) {
    val showsCountdown: Boolean get() = countdown != "hidden"
    val showsMihrab: Boolean get() = countdown == "mihrab"
    val afterPrayers: Boolean get() = position == "bottom"
    fun side(rightToLeft: Boolean): Int = when (position) {
        "left" -> -1
        "right" -> 1
        "auto" -> if (rightToLeft) 1 else -1
        else -> 0
    }

    fun prayerRows(current: Int, next: Int): IntArray = when (prayers) {
        "all" -> intArrayOf(0, 1, 2, 3, 4, 5)
        "current" -> intArrayOf(current)
        "next" -> intArrayOf(next)
        "both" -> intArrayOf(current, next)
        else -> intArrayOf()
    }.filter { it in 0..5 }.distinct().toIntArray()
}
