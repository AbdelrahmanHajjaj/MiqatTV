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
            "prayer.asr" to "hanafi", "prayer.hijri" to "0", "appearance.theme" to "mihrab")
        val phone = mapOf("prayer.location" to "london", "prayer.method" to "MUSLIM_WORLD_LEAGUE",
            "prayer.asr" to "shafi", "prayer.hijri" to "1", "appearance.theme" to "aurora")
        val sync = TvSync.patch(listOf("location"), phone, tv,
            mapOf("prayer.location" to listOf("cairo", "london")), emptyList(), emptyList())
        assertEquals(mapOf("prayer.location" to "london", "prayer.method" to "EGYPTIAN",
            "prayer.asr" to "hanafi"), sync.changes)
        assertEquals(setOf("location"), sync.writing)
        assertFalse(sync.skipped)
    }

    @Test
    fun cityAndMatchingCalculationUseTheHijriValueToPreserveThePhoneMethod() {
        val tv = mapOf("prayer.location" to "cairo", "prayer.method" to "EGYPTIAN",
            "prayer.asr" to "hanafi", "prayer.hijri" to "0")
        val phone = tv + ("prayer.location" to "makkah")
        val sync = TvSync.patch(listOf("location", "calculation"), phone, tv,
            mapOf("prayer.method" to listOf("EGYPTIAN", "UMM_AL_QURA")), emptyList(), emptyList())

        assertEquals(phone, sync.changes)
        assertEquals(setOf("location", "calculation"), sync.writing)
        assertFalse(sync.skipped)
    }

    @Test
    fun matchingCityDefaultDoesNotWriteAnUnchangedHijriAdjustment() {
        val tv = mapOf("prayer.location" to "cairo", "prayer.method" to "city-default",
            "prayer.asr" to "hanafi", "prayer.hijri" to "0")
        val phone = tv + ("prayer.location" to "makkah")
        val sync = TvSync.patch(listOf("location", "calculation"), phone, tv,
            mapOf("prayer.method" to listOf("city-default", "UMM_AL_QURA")), emptyList(), emptyList())

        assertEquals(phone - "prayer.hijri", sync.changes)
        assertEquals(setOf("location"), sync.writing)
        assertFalse(sync.skipped)
    }

    @Test
    fun cityAndDifferentMethodDoNotResendAnUnchangedHijriValue() {
        val tv = mapOf("prayer.location" to "cairo", "prayer.method" to "EGYPTIAN",
            "prayer.asr" to "hanafi", "prayer.hijri" to "0")
        val phone = tv + mapOf("prayer.location" to "makkah", "prayer.method" to "UMM_AL_QURA")
        val sync = TvSync.patch(listOf("location", "calculation"), phone, tv,
            mapOf("prayer.method" to listOf("EGYPTIAN", "UMM_AL_QURA")), emptyList(), emptyList())

        assertEquals(phone - "prayer.hijri", sync.changes)
        assertEquals(setOf("location", "calculation"), sync.writing)
        assertFalse(sync.skipped)
    }

    @Test
    fun unavailableMethodOrAsrKeepsTheLegacyLocationEchoWithoutAddingHijri() {
        val tv = mapOf("prayer.location" to "cairo", "prayer.method" to "EGYPTIAN",
            "prayer.asr" to "hanafi", "prayer.hijri" to "0")
        val phone = tv + ("prayer.location" to "makkah")
        val choices = mapOf("prayer.method" to listOf("EGYPTIAN", "UMM_AL_QURA"), "prayer.asr" to listOf("hanafi", "shafi"))
        val unavailable = listOf(phone - "prayer.method", phone + ("prayer.method" to "KARACHI"), phone - "prayer.asr")
        for (settings in unavailable) {
            val sync = TvSync.patch(listOf("location", "calculation"), settings, tv, choices, emptyList(), emptyList())

            assertEquals(phone - "prayer.hijri", sync.changes)
            assertEquals(setOf("location"), sync.writing)
            assertEquals(setOf("calculation"), sync.unavailable)
        }
    }

    @Test
    fun matchingCalculationDoesNotSendHijriWhenTheTvDoesNotOfferIt() {
        val tv = mapOf("prayer.location" to "cairo", "prayer.method" to "EGYPTIAN", "prayer.asr" to "hanafi")
        val phone = tv + mapOf("prayer.location" to "makkah", "prayer.hijri" to "0")
        val sync = TvSync.patch(listOf("location", "calculation"), phone, tv,
            mapOf("prayer.method" to listOf("EGYPTIAN", "UMM_AL_QURA")), emptyList(), emptyList())

        assertEquals(phone - "prayer.hijri", sync.changes)
        assertEquals(setOf("location"), sync.writing)
        assertEquals(setOf("calculation"), sync.unavailable)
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
    fun customPhoneThemeStaysPrivateEvenWhenTheTvOffersCustom() {
        val tv = mapOf("appearance.theme" to "aurora", "appearance.custom-theme" to "tv",
            "appearance.background" to "miqat_signature", "appearance.reduce-motion" to "false")
        val phone = mapOf("appearance.theme" to "custom", "appearance.custom-theme" to "local",
            "appearance.background" to "moon_lake", "appearance.reduce-motion" to "false")
        val sync = TvSync.patch(listOf("appearance"), phone, tv,
            mapOf("appearance.theme" to listOf("mihrab", "aurora", "custom"),
                "appearance.background" to listOf("miqat_signature", "moon_lake")), emptyList(), emptyList())
        assertEquals(mapOf("appearance.background" to "moon_lake"), sync.changes)
        assertEquals(setOf("appearance"), sync.unavailable)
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
