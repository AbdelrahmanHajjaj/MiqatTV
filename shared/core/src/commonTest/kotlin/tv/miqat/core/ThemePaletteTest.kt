package tv.miqat.core

import kotlin.test.Test
import kotlin.test.assertEquals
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
    fun artworkKeepsTheBaseShadeWhenTheTextAlreadyReadsOverBothExtremes() {
        assertEquals(153, ThemePalette.artworkOpacity(0x101010, 0xFFFFFF, 0xFFFFFF, 0xFFFFFF, 153))
    }

    @Test
    fun artworkShadeAccountsForTheDarkestAndLightestPossibleArtwork() {
        assertEquals(253, ThemePalette.artworkOpacity(0x767676, 0x000000, 0x000000, 0x000000, 153))
        assertTrue(ThemeContrast.ratio(0x000000, 0x747474) < 4.5)
        assertTrue(ThemeContrast.ratio(0x000000, 0x757575) >= 4.5)
        assertEquals(245, ThemePalette.artworkOpacity(0x707070, 0xFFFFFF, 0xFFFFFF, 0xFFFFFF, 153))
        assertTrue(ThemeContrast.ratio(0xFFFFFF, 0x777777) < 4.5)
        assertTrue(ThemeContrast.ratio(0xFFFFFF, 0x767676) >= 4.5)
    }

    @Test
    fun artworkCanRequireAnOpaqueShadeForAReadablePalette() {
        val colors = mapOf("lapis-950" to "#767676", "lapis-900" to "#767676", "lapis-800" to "#767676",
            "lapis-700" to "#767676", "gold-400" to "#FFFFFF", "plaster-100" to "#FFFFFF", "mist-400" to "#000000")
        assertTrue(ThemePalette.readable(colors, "classic", .86f))
        assertEquals(255, ThemePalette.artworkOpacity(0x767676, 0xFFFFFF, 0x000000, 0xFFFFFF, 153))
    }

    @Test
    fun surfaceOpacityKeepsOnlyReadableMixtures() {
        val shade = ThemePalette.artworkOpacity(0x008900, 0, 0, 0, 0)
        assertTrue(ThemeContrast.ratio(0, 0x008900) >= 4.5)
        assertTrue(ThemeContrast.ratio(0, 0xEE0000) >= 4.5)
        assertEquals(255, ThemePalette.surfaceOpacity(0x008900, 0xEE0000, 0, 0, 0, shade, 128))
        assertEquals(255, ThemePalette.surfaceOpacity(0x008900, 0xEE0000, 0, 0, 0, shade, 191))
        assertEquals(128, ThemePalette.surfaceOpacity(0x008900, 0x008900, 0, 0, 0, shade, 128))
    }

    @Test
    fun translucentMihrabChecksItsFillAgainstTheShadedHomeBackground() {
        val ground = 0xEC0000
        val surface = 0x008900
        for (color in listOf(ground, surface)) {
            assertTrue(ThemeContrast.ratio(color, 0) >= 4.5)
            assertTrue(ThemeContrast.ratio(color, 0xFFFFFF) >= 4.5)
        }
        assertFalse(ThemePalette.mihrabNeedsTextSurface(ground, surface, 0xFFFFFF, 0, 0, 209, 0))
        assertTrue(ThemePalette.mihrabNeedsTextSurface(ground, surface, 0xFFFFFF, 0, 0, 209, 50))
        assertFalse(ThemePalette.mihrabNeedsTextSurface(0x101010, 0x222222, 0xFFFFFF, 0xBBBBBB, 0xAABBCC, 209, 85))
    }

    @Test
    fun widgetUnderlaysHandleArtworkWallpaperAndTheSelectedFillSeparately() {
        for (minimumShade in listOf(153, 255)) {
            for (highlightAlpha in listOf(16, 20, 44)) {
                val contrast = ThemePalette.widgetContrast(0x767676, 0xFFFFFF, 0, 0xFFFFFF, minimumShade,
                    0xFFFFFF, highlightAlpha)
                assertEquals(255, contrast.shade)
                assertEquals(255, contrast.minimumOpacity)
                assertTrue(contrast.minimumHighlightOpacity > 255)
            }
        }
        val dark = ThemePalette.widgetContrast(0, 0xFFFFFF, 0xFFFFFF, 0xFFFFFF, 153, 0xFFFFFF, 20)
        assertEquals(153, dark.shade)
        assertTrue(dark.minimumOpacity in 1..254)
        assertTrue(dark.minimumHighlightOpacity in dark.minimumOpacity + 1..255)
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
