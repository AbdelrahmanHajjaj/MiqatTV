package tv.miqat.companion.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhoneRadioResumeTest {
    @Test
    fun resumesAnInterruptedSessionOnlyOnce() {
        val resume = PhoneRadioResume()
        assertFalse(PhoneRadioResume.defaultEnabled)
        resume.interrupt(false, adhan = true, enabled = true)
        assertFalse(resume.pending)
        resume.interrupt(true, adhan = true, enabled = true)
        resume.interrupt(false, adhan = true, enabled = true)
        assertTrue(resume.pending)
        assertTrue(resume.finish(enabled = true, sameStation = true))
        assertFalse(resume.finish(enabled = true, sameStation = true))
    }

    @Test
    fun rejectsPreviewOptOutStopAndStationChange() {
        val resume = PhoneRadioResume()
        resume.interrupt(true, adhan = true, enabled = false)
        assertFalse(resume.finish(enabled = true, sameStation = true))
        resume.interrupt(true, adhan = false, enabled = true)
        assertFalse(resume.pending)
        resume.interrupt(true, adhan = true, enabled = true)
        resume.interrupt(false, adhan = false, enabled = true)
        assertFalse(resume.pending)
        resume.interrupt(true, adhan = true, enabled = true)
        assertFalse(resume.finish(enabled = false, sameStation = true))
        resume.interrupt(true, adhan = true, enabled = true)
        assertFalse(resume.finish(enabled = true, sameStation = false))
        resume.interrupt(true, adhan = true, enabled = true)
        resume.cancel()
        assertFalse(resume.finish(enabled = true, sameStation = true))
    }
}
