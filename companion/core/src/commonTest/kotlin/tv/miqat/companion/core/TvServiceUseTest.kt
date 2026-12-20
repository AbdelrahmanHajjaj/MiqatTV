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
        val use = assertNotNull(TvServiceScan.parse(settings + """
            binding=AppBindRecord{abc tv.images/.Cache:tv.art:worker}
            binding=AppBindRecord{123 tv.images/.Cache:tv.art}
            binding=AppBindRecord{004 tv.images/.Store:tv.player}
            binding=AppBindRecord{456 tv.player/.Self:tv.player:worker}
        """.trimIndent()))
        for (name in listOf("tv.photos", "tv.art", "tv.default", "tv.images")) assertTrue(use.protectedApp(name))
        assertEquals(listOf("tv.art", "tv.player"), use.usedBy("tv.images"))
        assertFalse(use.protectedApp("tv.player"))
        assertNull(TvServiceScan.parse(settings))
        assertNull(TvServiceScan.parse(settings + "binding=AppBindRecord{unknown}"))
    }
}
