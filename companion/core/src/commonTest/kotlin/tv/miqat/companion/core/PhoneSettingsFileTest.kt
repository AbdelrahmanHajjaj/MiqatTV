package tv.miqat.companion.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhoneSettingsFileTest {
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
