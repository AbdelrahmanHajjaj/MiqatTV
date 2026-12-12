package tv.miqat.core

import kotlin.test.*

class DisplayTextTest {
    @Test fun followsDeviceLanguageWhenSelected() {
        assertEquals("ar", DisplayText.language("system", "ar-EG"))
        assertEquals("ar", DisplayText.language("system", "AR_SA"))
        assertEquals("en", DisplayText.language("system", "en-GB"))
        assertEquals("en", DisplayText.language("system", "fr-FR"))
        assertEquals("ar", DisplayText.language("system", ""))
        assertEquals("en", DisplayText.language("en", "ar-EG"))
        assertEquals("ar", DisplayText.language("ar", "en-GB"))
    }

    @Test fun givesExplicitClockSettingsPriorityAndFallsBackToTwelveHours() {
        assertEquals("24", DisplayText.clock("system", "24", "12"))
        assertEquals("12", DisplayText.clock("system", "12", "24"))
        assertEquals("24", DisplayText.clock("system", "locale", "24"))
        assertEquals("12", DisplayText.clock("system", "locale", "12"))
        assertEquals("12", DisplayText.clock("system", "", ""))
        assertEquals("12", DisplayText.clock("system", "unknown", ""))
        assertEquals("24", DisplayText.clock("24", "12", "12"))
        assertEquals("12", DisplayText.clock("12", "24", "24"))
    }

    @Test fun pairedTvPreviewUsesVerifiedSystemClockAndPreservesTheTwentyFourHourDefault() {
        for (format in listOf(null, "12", "24", "", "unknown")) {
            assertTrue(DisplayText.previewTwelveHourClock("12", format))
            assertFalse(DisplayText.previewTwelveHourClock("24", format))
            assertEquals(format == "12", DisplayText.previewTwelveHourClock("system", format))
        }
        assertFalse(DisplayText.previewTwelveHourClock(null, "12"))
        assertFalse(DisplayText.previewTwelveHourClock("unknown", "12"))
    }

    @Test fun normalizesSavedTvDigitChoicesIncludingLegacyValues() {
        assertEquals("auto", DisplayText.digitChoice(""))
        assertEquals("auto", DisplayText.digitChoice("auto"))
        assertEquals("eastern", DisplayText.digitChoice("eastern"))
        assertEquals("western", DisplayText.digitChoice("western"))
        assertEquals("western", DisplayText.digitChoice("retired"))
    }

    @Test fun automaticDigitsFollowLanguageAndExplicitDigitsStayFixed() {
        for (arabic in listOf(false, true)) {
            assertEquals(arabic, DisplayText.easternDigits("auto", arabic))
            assertTrue(DisplayText.easternDigits("eastern", arabic))
            assertFalse(DisplayText.easternDigits("western", arabic))
        }
    }

    @Test fun mixedArabicAndWesternClocksKeepTheirTextAndSeparators() {
        val mixed = "الفجر 05:٣۰ · ۱۲ AM"
        assertEquals("الفجر ٠٥:٣٠ · ١٢ AM", DisplayText.digits(mixed, true))
        assertEquals("الفجر 05:30 · 12 AM", DisplayText.digits(mixed, false))
        assertEquals("", DisplayText.digits("", true))
    }
}
