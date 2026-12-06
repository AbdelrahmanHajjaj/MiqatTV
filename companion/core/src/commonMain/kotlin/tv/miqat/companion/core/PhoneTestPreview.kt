package tv.miqat.companion.core

import tv.miqat.core.PrayerRules

enum class PhoneTestPreview(val maxSeconds: Int, val noticeKind: String?) {
    ADHAN_SHORT(12, null),
    ADHAN_FULL(0, null),
    SPOKEN(0, "before"),
    ANNOUNCEMENT(0, "call");

    companion object {
        const val defaultPrayer = 2

        fun isPrayer(index: Int): Boolean = PrayerRules.isPrayer(index.toDouble())
    }
}
