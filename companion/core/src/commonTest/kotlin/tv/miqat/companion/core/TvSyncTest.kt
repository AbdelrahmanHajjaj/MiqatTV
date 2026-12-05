package tv.miqat.companion.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TvSyncTest {
    @Test
    fun syncsResolvedBackgroundOnlyWhenTheTvOffersIt() {
        val current = mapOf("appearance.theme" to "mihrab", "appearance.background" to "miqat_signature",
            "appearance.reduce-motion" to "false")
        val other = mapOf("appearance.theme" to "ember", "appearance.reduce-motion" to "true")
        fun patch(selection: String, options: Map<String, List<String>>) = TvSync.patch(listOf("appearance"),
            other + ("appearance.background" to selection), current, options, emptyList(), emptyList())
        val full = mapOf("appearance.background" to listOf("miqat_signature", "dunes", "solid"))
        assertEquals(other + ("appearance.background" to "dunes"), patch("dunes", full).changes)
        assertEquals(other + ("appearance.background" to "solid"), patch("plain", full).changes)
        val limited = mapOf("appearance.background" to listOf("miqat_signature", "plain"))
        assertEquals(other + ("appearance.background" to "plain"), patch("plain", limited).changes)
        for (options in listOf(limited, emptyMap())) {
            val skipped = patch("dunes", options)
            assertEquals(other, skipped.changes)
            assertEquals(setOf("appearance"), skipped.unavailable)
        }
    }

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

    @Test
    fun timelineReportsWhatTheTvCanConfirmAndKeepsOverallTransferProgress() {
        val progress = TvSyncProgress(listOf("radio", "location", "custom"))
        val patch = TvSync.patch(listOf("radio", "location", "custom"),
            mapOf("prayer.location" to "london", "radio.station" to "makkah"),
            mapOf("prayer.location" to "cairo", "radio.station" to "cairo"),
            mapOf("prayer.location" to listOf("cairo")), emptyList(), emptyList())
        progress.settingsRead(patch)
        val rows = progress.snapshot().rows.associateBy { it.id }
        assertEquals(TvSyncProgressState.SKIPPED, rows.getValue("location").state)
        assertEquals(TvSyncProgressState.WORKING, rows.getValue("radio").state)
        assertEquals(TvSyncProgressState.WAITING, rows.getValue("custom").state)
        progress.settingsWritten(patch)
        progress.recordingProgress("reminders.voice", 98, 0, 2)
        val first = progress.snapshot().percent
        progress.recordingProgress("reminders.fajr-voice", 3, 1, 2)
        assertTrue(progress.snapshot().percent >= first)
        assertEquals(3, progress.snapshot().rows.single { it.id == "custom" }.percent)
        progress.recordingsFinished(true, listOf("reminders.voice", "reminders.fajr-voice"), listOf("reminders.fajr-voice"))
        assertEquals(100, progress.snapshot().percent)
        assertEquals(TvSyncProgressState.FAILED, progress.snapshot().rows.single { it.id == "custom" }.state)
        assertEquals("tv_sync_failed_fajr", progress.snapshot().rows.single { it.id == "custom" }.message)
        assertEquals(TvSyncProgressState.CHECKED, progress.snapshot().rows.single { it.id == "radio" }.state)
    }
}
