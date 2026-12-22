package tv.miqat.core

/** Builds a readable dark palette from one or two picked colours. */
object CustomPalette {
    private val grounds = listOf("lapis-950" to .085, "lapis-900" to .115, "lapis-800" to .165, "lapis-700" to .225)

    val accents = listOf("#E6C281", "#F2A878", "#F29BB2", "#D3A8F0", "#9DBBFA", "#86D8D0", "#A9D98A", "#E8E4DA")
    val backgrounds = listOf("#0A2B31", "#0E1C38", "#20173A", "#331522", "#33200F", "#16291A", "#1B1D20", "#0B0B0B")

    /** The same palette with another accent, lightened only as far as reading needs. */
    fun withAccent(colors: Map<String, String>, accent: String): Map<String, String> {
        val panels = grounds.map { (role, _) -> PaletteColor.rgb(colors.getValue(role)) }
        val pick = PaletteColor.hsl(PaletteColor.rgb(accent))
        val strong = lighten(pick[0], pick[1], pick[2], panels)
        val soft = PaletteColor.color(pick[0], pick[1] * .8, minOf(.95, PaletteColor.hsl(strong)[2] + .1))
        return colors + mapOf("gold-400" to PaletteColor.hex(strong), "gold-200" to PaletteColor.hex(soft))
    }

    /** New page, panel and text colours from one background, keeping the accent. */
    fun withBackground(colors: Map<String, String>, background: String): Map<String, String> {
        val pick = PaletteColor.hsl(PaletteColor.rgb(background))
        val tint = minOf(pick[1], .55)
        // A near-black choice stays darker than a coloured one.
        val depth = if (pick[2] < .06) .5 else 1.0
        val panels = grounds.associate { (role, light) -> role to PaletteColor.color(pick[0], tint, light * depth) }
        val text = mapOf(
            "plaster-100" to lighten(pick[0], minOf(pick[1], .3), .94, panels.values),
            "mist-400" to lighten(pick[0], minOf(pick[1], .22), .7, panels.values)
        )
        return withAccent(colors + (panels + text).mapValues { (_, value) -> PaletteColor.hex(value) },
            colors.getValue("gold-400"))
    }

    fun hue(color: String): Int = (PaletteColor.hsl(PaletteColor.rgb(color))[0] * 360 + .5).toInt() % 360

    fun accentOf(hue: Int): String = PaletteColor.hex(PaletteColor.color(hue / 360.0, .68, .72))

    fun backgroundOf(hue: Int): String = PaletteColor.hex(PaletteColor.color(hue / 360.0, .5, .12))

    private fun lighten(hue: Double, saturation: Double, start: Double, panels: Collection<Int>): Int {
        var lightness = start
        var result = PaletteColor.color(hue, saturation, lightness)
        while (lightness < 1 && panels.any { ThemeContrast.ratio(it, result) < ThemeContrast.MINIMUM_TEXT_RATIO }) {
            lightness = minOf(1.0, lightness + .01)
            result = PaletteColor.color(hue, saturation, lightness)
        }
        return result
    }
}
