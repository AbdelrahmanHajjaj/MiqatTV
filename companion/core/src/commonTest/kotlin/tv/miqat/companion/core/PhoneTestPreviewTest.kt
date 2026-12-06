package tv.miqat.companion.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class PhoneTestPreviewTest {
    @Test fun testsUseOnlyPrayersWithAdhan() {
        assertEquals(listOf(0, 2, 3, 4, 5), (0..5).filter { PhoneTestPreview.isPrayer(it) })
        assertFalse(PhoneTestPreview.isPrayer(-1))
        assertFalse(PhoneTestPreview.isPrayer(6))
        assertEquals(2, PhoneTestPreview.defaultPrayer)
    }

    @Test fun previewKindsKeepTheFixedCapAndIndependentRecordingRoutes() {
        assertEquals(12, PhoneTestPreview.ADHAN_SHORT.maxSeconds)
        assertEquals(0, PhoneTestPreview.ADHAN_FULL.maxSeconds)
        assertEquals("before", PhoneTestPreview.SPOKEN.noticeKind)
        assertEquals("call", PhoneTestPreview.ANNOUNCEMENT.noticeKind)
    }
}
