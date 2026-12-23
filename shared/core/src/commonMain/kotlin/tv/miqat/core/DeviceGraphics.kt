package tv.miqat.core

/** Which devices start with still, lighter graphics. A device sold with 2 GB reports a little less. */
object DeviceGraphics {
    const val LIGHT_MEMORY = 2304L * 1024 * 1024

    fun light(totalMemory: Long, lowRam: Boolean): Boolean = lowRam || totalMemory in 1L..LIGHT_MEMORY
}
