package tv.miqat.core

import kotlin.test.Test
import kotlin.test.assertEquals

class DeviceGraphicsTest {
    @Test fun twoGigabyteAndLowRamDevicesAreLight() {
        val gigabyte = 1024L * 1024 * 1024
        assertEquals(true, DeviceGraphics.light(gigabyte, false))
        assertEquals(true, DeviceGraphics.light(2 * gigabyte, false))
        assertEquals(false, DeviceGraphics.light(2900L * 1024 * 1024, false))
        assertEquals(true, DeviceGraphics.light(4 * gigabyte, true))
        assertEquals(false, DeviceGraphics.light(0L, false), "Unknown memory keeps full graphics")
    }
}
