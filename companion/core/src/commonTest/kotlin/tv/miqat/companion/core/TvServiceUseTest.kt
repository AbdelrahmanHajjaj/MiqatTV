package tv.miqat.companion.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TvServiceUseTest {
    @Test fun cleanupProtectsScreensaverServicesAndOtherLiveDependencies() {
        val settings = "tv.photos/.Dream,tv.art/.Dream\r\ntv.default/.Clock\r\n"
        val scan = settings + "ACTIVITY MANAGER SERVICES (dumpsys activity services)"
        val end = "\nMIQAT_SERVICES_COMPLETE"
        val use = assertNotNull(TvServiceScan.parse(scan + "\n" + """
            binding=AppBindRecord{abc tv.images/.Cache:tv.art:worker}
            binding=AppBindRecord{123 tv.images/.Cache:tv.art}
            binding=AppBindRecord{004 tv.images/.Store:tv.player}
            binding=AppBindRecord{456 tv.player/.Self:tv.player:worker}
        """.trimIndent() + end))
        for (name in listOf("tv.photos", "tv.art", "tv.default", "tv.images")) assertTrue(use.protectedApp(name))
        assertEquals(listOf("tv.art", "tv.art:worker", "tv.player"), use.clientProcesses("tv.images"))
        assertEquals(listOf("tv.player:worker"), use.clientProcesses("tv.player"))
        assertTrue(use.protectedApp("tv.player"))
        assertFalse(assertNotNull(TvServiceScan.parse(scan + end)).protectedApp("tv.images"))
        assertNull(TvServiceScan.parse(scan + "\nFailed to read while dumping service activity" + end))
        assertNull(TvServiceScan.parse(scan + "\nbinding=AppBindRecord{abc tv.images/.Cache:tv.art}"))
        assertNull(TvServiceScan.parse(scan + "\nbinding=AppBindRecord{abc tv.images/.Cache:tv.art}\n*** SERVICE 'activity' DUMP TIMEOUT ***" + end))
        assertNull(TvServiceScan.parse(settings))
        assertNull(TvServiceScan.parse(scan + "\nbinding=AppBindRecord{unknown}" + end))
    }
}
