package tv.miqat.companion.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TvSyncTest {
    @Test
    fun cityOnlyKeepsTheTvsCalculationAndAppearance() {
        val tv = mapOf("prayer.location" to "cairo", "prayer.method" to "EGYPTIAN",
            "prayer.asr" to "hanafi", "appearance.theme" to "mihrab")
        val phone = mapOf("prayer.location" to "london", "prayer.method" to "MUSLIM_WORLD_LEAGUE",
            "prayer.asr" to "shafi", "appearance.theme" to "aurora")
        val sync = TvSync.patch(listOf("location"), phone, tv,
            mapOf("prayer.location" to listOf("cairo", "london")), emptyList(), emptyList())
        assertEquals(mapOf("prayer.location" to "london", "prayer.method" to "EGYPTIAN",
            "prayer.asr" to "hanafi"), sync.changes)
        assertFalse(sync.skipped)
    }

    @Test
    fun unsupportedChoiceDoesNotPreventOtherSelectedChanges() {
        val tv = mapOf("prayer.location" to "cairo", "radio.station" to "cairo")
        val phone = mapOf("prayer.location" to "london", "radio.station" to "makkah")
        val sync = TvSync.patch(listOf("location", "radio"), phone, tv,
            mapOf("prayer.location" to listOf("cairo"), "radio.station" to listOf("cairo", "makkah")),
            emptyList(), emptyList())
        assertEquals(mapOf("radio.station" to "makkah"), sync.changes)
        assertTrue(sync.skipped)
    }
}
