package tv.miqat.core

/** Hue, saturation and lightness conversions shared by the palette builders. */
internal object PaletteColor {
    fun rgb(value: String): Int = value.substring(1).toInt(16)

    fun hex(value: Int): String = "#" + value.toString(16).uppercase().padStart(6, '0')

    fun hsl(rgb: Int): DoubleArray {
        val red = ((rgb shr 16) and 255) / 255.0
        val green = ((rgb shr 8) and 255) / 255.0
        val blue = (rgb and 255) / 255.0
        val high = maxOf(red, green, blue)
        val low = minOf(red, green, blue)
        val span = high - low
        val lightness = (high + low) / 2
        if (span == 0.0) return doubleArrayOf(0.0, 0.0, lightness)
        val saturation = if (lightness > .5) span / (2 - high - low) else span / (high + low)
        val hue = when (high) {
            red -> (green - blue) / span + if (green < blue) 6 else 0
            green -> (blue - red) / span + 2
            else -> (red - green) / span + 4
        }
        return doubleArrayOf(hue / 6, saturation, lightness)
    }

    fun color(hue: Double, saturation: Double, lightness: Double): Int {
        val high = if (lightness < .5) lightness * (1 + saturation) else lightness + saturation - lightness * saturation
        val low = 2 * lightness - high
        fun channel(offset: Double): Int {
            val turn = (hue + offset + 1) % 1.0
            val value = when {
                turn < 1 / 6.0 -> low + (high - low) * 6 * turn
                turn < .5 -> high
                turn < 2 / 3.0 -> low + (high - low) * (2 / 3.0 - turn) * 6
                else -> low
            }
            return (value * 255 + .5).toInt().coerceIn(0, 255)
        }
        return (channel(1 / 3.0) shl 16) or (channel(0.0) shl 8) or channel(-1 / 3.0)
    }
}
