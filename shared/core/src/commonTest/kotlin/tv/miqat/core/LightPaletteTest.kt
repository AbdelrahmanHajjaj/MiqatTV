package tv.miqat.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LightPaletteTest {
    private val roles = listOf("lapis-950", "lapis-900", "lapis-800", "lapis-700",
        "gold-400", "gold-200", "plaster-100", "mist-400")

    private fun palette(ground: String, accent: String) = mapOf("lapis-950" to ground, "lapis-900" to ground,
        "lapis-800" to ground, "lapis-700" to ground, "gold-400" to accent, "gold-200" to accent,
        "plaster-100" to "#FFFFFF", "mist-400" to "#CCCCCC")

    @Test
    fun everyHueStaysReadableOnLightPanels() {
        for (ground in listOf("#0A2D33", "#000000", "#101010", "#2A0A14", "#1C2A0A", "#0A0A3A", "#3A1C00"))
            for (accent in listOf("#E3C07D", "#FFFF00", "#00FFCC", "#FF66AA", "#99CCFF", "#FFFFFF", "#66FF66")) {
                val light = LightPalette.of(palette(ground, accent))
                assertEquals(roles.toSet(), light.keys)
                assertTrue(light.values.all(ThemePalette::validColor), "$light")
                assertTrue(ThemePalette.readable(light, "classic", 1f, whiteControls = false), "$ground $accent $light")
                for (role in roles.take(4)) assertTrue(LightPalette.isLight(light.getValue(role).drop(1).toInt(16)))
            }
    }

    @Test
    fun keepsTheAccentHue() {
        val light = LightPalette.of(palette("#101010", "#FF0000")).getValue("gold-400").drop(1).toInt(16)
        assertTrue((light shr 16) > ((light shr 8) and 255) && (light shr 16) > (light and 255))
    }

    @Test
    fun darkGroundsAreNotLight() {
        assertFalse(LightPalette.isLight(0x0A2D33))
        assertTrue(LightPalette.isLight(0xF7F8F4))
    }
}
