package tv.miqat.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ThemePaletteTest {
    @Test
    fun requiresOpaqueHexAndReadableTextAcrossPanels() {
        val colors = mapOf("lapis-950" to "#080808", "lapis-900" to "#101010", "lapis-800" to "#222222",
            "lapis-700" to "#181818", "gold-400" to "#AAbbCC", "plaster-100" to "#FFFFFF", "mist-400" to "#BBBBBB")
        assertTrue(ThemePalette.readable(colors, "glass", .86f))
        assertFalse(ThemePalette.readable(colors + ("lapis-700" to "#AAAAAA"), "classic", .86f))
        assertFalse(ThemePalette.readable(colors + ("gold-400" to "#101010"), "classic", .86f))
        val whiteGrounds = colors.mapValues { (role, _) -> if (role.startsWith("lapis-")) "#FFFFFF" else "#000000" }
        assertFalse(ThemePalette.readable(whiteGrounds, "classic", .86f))
        assertFalse(ThemePalette.validColor("#FFAABBCC"))
        assertFalse(ThemePalette.validColor("#XYZABC"))
        assertFalse(ThemePalette.validColor("#AABBCC\n"))
    }

    @Test
    fun glassChecksThePanelOverWhiteArtwork() {
        val colors = mapOf("lapis-950" to "#080808", "lapis-900" to "#101010", "lapis-800" to "#303030",
            "lapis-700" to "#181818", "gold-400" to "#A8A8A8", "plaster-100" to "#FFFFFF", "mist-400" to "#AAAAAA")
        assertTrue(ThemePalette.readable(colors, "classic", .86f))
        assertFalse(ThemePalette.readable(colors, "glass", .86f))
    }

    @Test
    fun detectsDuplicateFieldsLostDuringJsonDecoding() {
        assertTrue(ThemePalette.hasUniqueFields("""{"version":1,"colors":{"gold\u002d400":"#8EDBD2"}}""", 3))
        assertTrue(ThemePalette.hasUniqueFields("""{"version":1,"surface":"\":\"\\"}""", 2))
        assertFalse(ThemePalette.hasUniqueFields("""{"version":1,"version":1}""", 1))
        assertFalse(ThemePalette.hasUniqueFields("""{"version":1,"\u0076ersion":1}""", 1))
        assertFalse(ThemePalette.hasUniqueFields("""{"version":1,"colors":{"gold-400":"#8EDBD2","gold-400":"#8EDBD2"}}""", 3))
        assertFalse(ThemePalette.hasUniqueFields("""{"version":1,"colors":{"gold-400":"#8EDBD2","gold\u002d400":"#8EDBD2"}}""", 3))
    }
}
