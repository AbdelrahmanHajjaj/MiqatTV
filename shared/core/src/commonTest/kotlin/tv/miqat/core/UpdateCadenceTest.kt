package tv.miqat.core

import kotlin.test.Test
import kotlin.test.assertEquals

class UpdateCadenceTest {
    @Test fun sixHoursWithoutSlidingOrReplayingMissedIntervals() {
        val now = 1700000000000L
        val next = UpdateCadence.deadline(now, 0L)
        assertEquals(now + 21600000L, next)
        assertEquals(next, UpdateCadence.deadline(now + 900000L, next))
        assertEquals(next, UpdateCadence.deadline(now, now + 86400000L))
        assertEquals(now - 1L, UpdateCadence.deadline(now, now - 1L))
    }
}
