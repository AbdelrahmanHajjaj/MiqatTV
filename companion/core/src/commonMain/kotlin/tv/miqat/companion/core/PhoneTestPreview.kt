package tv.miqat.companion.core

import tv.miqat.core.PrayerRules

enum class PhoneTestPreview(val controlId: String, val maxSeconds: Int, val noticeKind: String?) {
    ADHAN_SHORT("tests.adhan-short", 12, null),
    ADHAN_FULL("tests.adhan-full", 0, null),
    SPOKEN("tests.spoken", 0, "before"),
    ANNOUNCEMENT("tests.announcement", 0, "call");

    companion object {
        const val defaultPrayer = 2

        fun isPrayer(index: Int): Boolean = PrayerRules.isPrayer(index.toDouble())
    }
}
