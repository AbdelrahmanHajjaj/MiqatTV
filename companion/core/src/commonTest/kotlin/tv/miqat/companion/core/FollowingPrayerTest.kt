package tv.miqat.companion.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FollowingPrayerTest {
    @Test fun nextTwoAcrossSunriseAndMidnight() {
        val rules = PhonePrayerRules
        val today = doubleArrayOf(5.0, 6.0, 12.0, 15.0, 18.0, 20.0)
        val tomorrow = DoubleArray(6) { today[it] + 24 }
        fun following(now: Double) = rules.following(today, tomorrow, rules.nextPrayer(today, tomorrow, now)!!)
        assertEquals(6.0, following(4.0)?.nextTime)
        assertEquals(12.0, following(5.0)?.nextTime)
        assertEquals(29.0, following(19.0)?.nextTime)
        assertEquals(30.0, following(21.0)?.nextTime)
        assertNull(rules.following(today, null, rules.nextPrayer(today, null, 19.0)!!))
    }
}
