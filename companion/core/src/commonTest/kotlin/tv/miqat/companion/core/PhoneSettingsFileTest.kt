package tv.miqat.companion.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhoneSettingsFileTest {
    @Test fun reviewKeepsMutedAlertsInaudibleBeforeApplyingSelectedCategories() {
        val muted = mapOf("call.isha.mode" to "off", "call.isha.enabled" to "true",
            "call.fajr.mode" to "vibration", "call.fajr.enabled" to "true",
            "quiet.mode" to "vibration", "quiet.enabled" to "true")
        val review = PhoneSettingsFile.review(muted, null, ios = true)
        assertEquals(mapOf("call.isha.enabled" to "false", "call.fajr.mode" to "silent",
            "call.fajr.enabled" to "true", "quiet.mode" to "silent", "quiet.enabled" to "true"), review)
        assertEquals(muted, PhoneSettingsFile.review(muted, null, ios = false))
        assertEquals(mapOf("call.fajr.enabled" to "false"), PhoneSettingsFile.review(
            mapOf("call.isha.enabled" to "true", "quiet.enabled" to "true", "call.fajr.enabled" to "false"), null, true))
    }

    @Test fun inheritedFajrRetainsItsSourceOnlyOnTheSamePlatform() {
        val policy = PhoneSettingsFile
        val voice = PhoneSettingsFile.FAJR_VOICE
        val marker = PhoneSettingsFile.FAJR_SOURCE
        val audio = mapOf(voice to "almalki")
        for (ios in listOf(true, false)) {
            val source = policy.fajrSource(ios)
            val values = audio + (marker to source) + (source to "almalki")
            assertEquals(audio + (marker to source), policy.selection(values, setOf(voice)))
            assertEquals(mapOf(source to "almalki"), policy.selection(values, setOf(source)))
            assertTrue(policy.selection(values, emptySet()).isEmpty())
            assertEquals(mapOf(voice to "inherit"), policy.review(audio, source, ios))
            assertEquals(audio, policy.review(audio, source, !ios))
            assertEquals(audio, policy.review(audio, null, ios))
            assertEquals(audio, policy.review(audio, "unknown", ios))
        }
    }

    @Test fun importedPercentagesReplaceLegacyLimitsUnlessIncluded() {
        val values = mapOf("reminders.length-percent" to "100", "call.fajr.length-percent" to "85",
            "call.isha.duration" to "30", "call.isha.length-percent" to "50")
        assertEquals(values + mapOf("reminders.duration" to "0", "call.fajr.duration" to "0"),
            PhoneSettingsFile.changes(values))
    }

    @Test fun selectedChangesPreserveInheritanceAndRejectNonportableValues() {
        val before = SettingSpec("call.fajr.before", "number", "", emptyList(), 0, 60, 1)
        val volume = SettingSpec("reminders.volume", "number", "", emptyList(), 0, 100, 5)
        assertTrue(PhoneSettingsFile.accepts(before, "inherit"))
        assertFalse(PhoneSettingsFile.accepts(volume, "inherit"))
        assertFalse(PhoneSettingsFile.accepts(volume, "43"))
        assertFalse(PhoneSettingsFile.portable("about.auto-updates"))
        assertFalse(PhoneSettingsFile.portable("prayer.background-location"))
        assertEquals(mapOf("call.fajr.before-explicit" to "false", "reminders.volume" to "40"),
            PhoneSettingsFile.changes(mapOf(before.id to "inherit", volume.id to "40")))
    }
}
