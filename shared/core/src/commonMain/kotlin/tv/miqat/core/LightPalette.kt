package tv.miqat.core

/** Turns a dark theme palette into its light counterpart: same hues, readable on light panels. */
object LightPalette {
    private const val GROUND = 0.96
    private const val SIDE = 0.935
    private const val PANEL = 0.995
    private const val RAISED = 0.895

    /** [colors] needs the eight theme roles as opaque hex. Extra roles are dropped. */
    fun of(colors: Map<String, String>): Map<String, String> {
        val base = hsl(rgb(colors.getValue("lapis-900")))
        val tint = minOf(base[1], .34)
        val grounds = linkedMapOf(
            "lapis-950" to color(base[0], tint, SIDE),
            "lapis-900" to color(base[0], tint, GROUND),
            "lapis-800" to color(base[0], tint, PANEL),
            "lapis-700" to color(base[0], tint, RAISED)
        )
        val accent = hsl(rgb(colors.getValue("gold-400")))
        val strong = readable(accent[0], minOf(accent[1], .82), .42, grounds.values)
        val pressed = color(accent[0], minOf(accent[1], .82), maxOf(0.0, hsl(strong)[2] - .06))
        return (grounds + linkedMapOf(
            "gold-400" to strong,
            "gold-200" to pressed,
            "plaster-100" to readable(base[0], minOf(base[1], .5), .13, grounds.values),
            "mist-400" to readable(base[0], minOf(base[1], .24), .36, grounds.values)
        )).mapValues { (_, value) -> hex(value) }
    }

    /** True when a palette's page colour needs dark system icons and text. */
    fun isLight(ground: Int): Boolean =
        ThemeContrast.ratio(ground and 0xFFFFFF, 0) > ThemeContrast.ratio(ground and 0xFFFFFF, 0xFFFFFF)

    private fun readable(hue: Double, saturation: Double, start: Double, grounds: Collection<Int>): Int {
        var lightness = start
        var result = color(hue, saturation, lightness)
        while (lightness > 0 && grounds.any { ThemeContrast.ratio(it, result) < ThemeContrast.MINIMUM_TEXT_RATIO }) {
            lightness = maxOf(0.0, lightness - .01)
            result = color(hue, saturation, lightness)
        }
        return result
    }

    private fun rgb(value: String): Int = value.substring(1).toInt(16)

    private fun hex(value: Int): String = "#" + value.toString(16).uppercase().padStart(6, '0')

    private fun hsl(rgb: Int): DoubleArray {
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

    private fun color(hue: Double, saturation: Double, lightness: Double): Int {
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
