package tv.miqat.core

import kotlin.test.*

class QiblaRulesTest {
    @Test fun knownDirectionsAndUndefinedOrigins() {
        assertEquals(136.1, QiblaRules.bearing(30.0444,31.2357)!!,0.2)
        assertEquals(119.0, QiblaRules.bearing(51.5074,-0.1278)!!,0.2)
        assertEquals(58.5, QiblaRules.bearing(40.7128,-74.0060)!!,0.2)
        assertNull(QiblaRules.bearing(21.4225,39.8262))
        assertNull(QiblaRules.bearing(-21.4225,-140.1738))
        assertNull(QiblaRules.bearing(90.0,0.0))
        assertFailsWith<IllegalArgumentException>{QiblaRules.bearing(Double.NaN,0.0)}
        assertFailsWith<IllegalArgumentException>{QiblaRules.bearing(0.0,181.0)}
    }

    @Test fun roomBearingUsesRelativeAnglesAndNearestOctants() {
        assertEquals(0.0, QiblaRules.normalizeBearing(360.0))
        assertEquals(41.25, QiblaRules.relativeBearing(136.25, 95))
        assertEquals(337.5, QiblaRules.relativeBearing(50.5, 73))
        assertEquals(0, QiblaRules.bearingOctant(-22.5))
        assertEquals(7, QiblaRules.bearingOctant(337.49))
        assertEquals(0, QiblaRules.bearingOctant(337.5))
        assertEquals(1, QiblaRules.bearingOctant(22.5))
    }

    @Test fun roomDraftStartsAtTheSavedAngleAndWrapsOrSnapsInEitherDirection() {
        assertEquals(0, QiblaRules.initialFacing(-1))
        assertEquals(73, QiblaRules.initialFacing(73))
        assertEquals(359, QiblaRules.initialFacing(359))
        assertEquals(73, QiblaRules.initialFacing(433))
        assertEquals(78, QiblaRules.adjustFacing(73, 1, false))
        assertEquals(68, QiblaRules.adjustFacing(73, -1, false))
        assertEquals(90, QiblaRules.adjustFacing(73, 1, true))
        assertEquals(45, QiblaRules.adjustFacing(73, -1, true))
        assertEquals(355, QiblaRules.adjustFacing(0, -1, false))
        assertEquals(4, QiblaRules.adjustFacing(359, 1, false))
        assertEquals(0, QiblaRules.adjustFacing(359, 1, true))
        assertEquals(315, QiblaRules.adjustFacing(0, -1, true))
        assertEquals(90, QiblaRules.adjustFacing(45, 1, true))
        assertEquals(0, QiblaRules.adjustFacing(45, -1, true))
        assertFailsWith<IllegalArgumentException> { QiblaRules.adjustFacing(-1, 1, false) }
        assertFailsWith<IllegalArgumentException> { QiblaRules.adjustFacing(360, 1, true) }
        assertFailsWith<IllegalArgumentException> { QiblaRules.adjustFacing(73, 0, true) }
    }
}
