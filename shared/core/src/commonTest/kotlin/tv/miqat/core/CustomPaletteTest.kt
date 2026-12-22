package tv.miqat.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CustomPaletteTest {
    private val start = mapOf("lapis-950" to "#071F24", "lapis-900" to "#0A2B31", "lapis-800" to "#143C43",
        "lapis-700" to "#1D4F57", "gold-400" to "#E6C281", "gold-200" to "#F4DEB0",
        "plaster-100" to "#F8F0DC", "mist-400" to "#A9C4C4")

    private fun readable(colors: Map<String, String>) = colors.keys == start.keys &&
        ThemePalette.readable(colors, "classic", 1f) && ThemePalette.readable(LightPalette.of(colors), "classic", 1f, false)

    @Test
    fun everyPairOfOfferedColoursIsReadable() {
        for (background in CustomPalette.backgrounds) for (accent in CustomPalette.accents) {
            val colors = CustomPalette.withAccent(CustomPalette.withBackground(start, background), accent)
            assertTrue(readable(colors), "$background $accent $colors")
        }
    }

    @Test
    fun everyHueIsReadable() {
        for (ground in 0 until 360 step 15) for (accent in 0 until 360 step 15) {
            val colors = CustomPalette.withBackground(
                CustomPalette.withAccent(start, CustomPalette.accentOf(accent)), CustomPalette.backgroundOf(ground))
            assertTrue(readable(colors), "$ground $accent $colors")
        }
    }

    @Test
    fun anyTypedColourIsReadable() {
        for (picked in listOf("#000000", "#FFFFFF", "#FF0000", "#0000FF", "#00FF00", "#777777"))
            assertTrue(readable(CustomPalette.withAccent(CustomPalette.withBackground(start, picked), picked)), picked)
    }

    @Test
    fun aNewAccentKeepsThePageAndAReadablePickIsUsedAsIs() {
        val colors = CustomPalette.withAccent(start, "#9DBBFA")
        assertEquals("#9DBBFA", colors["gold-400"])
        assertEquals(start - "gold-400" - "gold-200", colors - "gold-400" - "gold-200")
    }

    @Test
    fun huesSurviveTheSlider() {
        for (hue in 0 until 360 step 30) {
            assertTrue(kotlin.math.abs(CustomPalette.hue(CustomPalette.accentOf(hue)) - hue) <= 1)
        }
    }

    @Test
    fun arrayFormMatchesTheMapForm() {
        val roles = start.keys.toTypedArray()
        val values = start.values.toTypedArray()
        fun map(result: Array<String>) = roles.zip(result).toMap()
        assertEquals(LightPalette.of(start), map(ThemePalette.light(roles, values)))
        assertEquals(CustomPalette.withAccent(start, "#9DBBFA"), map(ThemePalette.withAccent(roles, values, "#9DBBFA")))
        assertEquals(CustomPalette.withBackground(start, "#20173A"), map(ThemePalette.withPage(roles, values, "#20173A")))
    }
}
