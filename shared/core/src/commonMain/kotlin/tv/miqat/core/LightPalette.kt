package tv.miqat.core

/** Turns a dark theme palette into its light counterpart: same hues, readable on light panels. */
object LightPalette {
    private const val GROUND = 0.96
    private const val SIDE = 0.935
    private const val PANEL = 0.995
    private const val RAISED = 0.895

    /** [colors] needs the eight theme roles as opaque hex. Extra roles are dropped. */
    fun of(colors: Map<String, String>): Map<String, String> {
        val base = PaletteColor.hsl(PaletteColor.rgb(colors.getValue("lapis-900")))
        val tint = minOf(base[1], .34)
        val grounds = linkedMapOf(
            "lapis-950" to PaletteColor.color(base[0], tint, SIDE),
            "lapis-900" to PaletteColor.color(base[0], tint, GROUND),
            "lapis-800" to PaletteColor.color(base[0], tint, PANEL),
            "lapis-700" to PaletteColor.color(base[0], tint, RAISED)
        )
        val accent = PaletteColor.hsl(PaletteColor.rgb(colors.getValue("gold-400")))
        val strong = readable(accent[0], minOf(accent[1], .82), .42, grounds.values)
        val pressed = PaletteColor.color(accent[0], minOf(accent[1], .82), maxOf(0.0, PaletteColor.hsl(strong)[2] - .06))
        return (grounds + linkedMapOf(
            "gold-400" to strong,
            "gold-200" to pressed,
            "plaster-100" to readable(base[0], minOf(base[1], .5), .13, grounds.values),
            "mist-400" to readable(base[0], minOf(base[1], .24), .36, grounds.values)
        )).mapValues { (_, value) -> PaletteColor.hex(value) }
    }

    /** True when a palette's page colour needs dark system icons and text. */
    fun isLight(ground: Int): Boolean =
        ThemeContrast.ratio(ground and 0xFFFFFF, 0) > ThemeContrast.ratio(ground and 0xFFFFFF, 0xFFFFFF)

    private fun readable(hue: Double, saturation: Double, start: Double, grounds: Collection<Int>): Int {
        var lightness = start
        var result = PaletteColor.color(hue, saturation, lightness)
        while (lightness > 0 && grounds.any { ThemeContrast.ratio(it, result) < ThemeContrast.MINIMUM_TEXT_RATIO }) {
            lightness = maxOf(0.0, lightness - .01)
            result = PaletteColor.color(hue, saturation, lightness)
        }
        return result
    }
}
