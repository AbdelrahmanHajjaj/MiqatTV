package tv.miqat.core

import kotlin.test.Test
import kotlin.test.assertEquals

class StillwaterTest {
    @Test fun progressIgnoresSunriseAndBoundsClockChanges() {
        assertEquals(5, PrayerRules.previousPrayer(0))
        assertEquals(0, PrayerRules.previousPrayer(2))
        assertEquals(-1, PrayerRules.previousPrayer(1))
        assertEquals(0.5, PrayerRules.intervalProgress(10.0, 20.0, 15.0))
        assertEquals(0.0, PrayerRules.intervalProgress(10.0, 20.0, 5.0))
        assertEquals(1.0, PrayerRules.intervalProgress(10.0, 20.0, 25.0))
        assertEquals(0.0, PrayerRules.intervalProgress(20.0, 20.0, 20.0))
        assertEquals(0.0, PrayerRules.intervalProgress(Double.NaN, 20.0, 15.0))
    }
}
