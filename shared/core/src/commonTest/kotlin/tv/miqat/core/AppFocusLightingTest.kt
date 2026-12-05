package tv.miqat.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppFocusLightingTest {
    @Test fun samplePrefersVividColoursAndIgnoresTransparentPixels() {
        assertNull(AppFocusLighting.sample(intArrayOf(0, 0x7fff0000)))
        assertEquals(0x8000ccff.toInt(), AppFocusLighting.sample(intArrayOf(
            0x7fff0000, 0xff000040.toInt(), 0x8000ccff.toInt(), 0xffaaaaaa.toInt(),
        )))
        assertEquals(0xff507080.toInt(), AppFocusLighting.sample(intArrayOf(
            0xff507080.toInt(), 0xff507080.toInt(),
        )))
    }

    @Test fun sampleAveragesMutedArtworkAndStrengthUsesAndroidAlpha() {
        assertEquals(0xff8c8c8c.toInt(), AppFocusLighting.sample(intArrayOf(
            0xffaaaaaa.toInt(), 0xff6e6e6e.toInt(),
        )))
        assertEquals(listOf(0, 24, 70), listOf(0, 35, 100).map(AppFocusLighting::alpha))
    }
}
