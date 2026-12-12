package tv.miqat.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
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
        assertTrue(ThemePalette.readable(whiteGrounds, "classic", .86f, whiteControls = false))
        assertFalse(ThemePalette.validColor("#FFAABBCC"))
        assertFalse(ThemePalette.validColor("#XYZABC"))
        assertFalse(ThemePalette.validColor("#AABBCC\n"))
    }

    @Test
    fun previewMetadataRequiresEveryCanonicalRoleAndReadableColors() {
        val colors = mapOf("lapis-950" to "#080808", "lapis-900" to "#101010", "lapis-800" to "#222222",
            "lapis-700" to "#181818", "gold-400" to "#AABBCC", "plaster-100" to "#FFFFFF",
            "mist-400" to "#BBBBBB", "gold-200" to "#FFFFFF")
        val roles = colors.keys.toList()
        assertTrue(ThemePalette.completePalette(roles, colors))
        assertFalse(ThemePalette.completePalette(roles, colors - "gold-200"))
        assertFalse(ThemePalette.completePalette(roles, colors + ("extra-role" to "#FFFFFF")))
        assertFalse(ThemePalette.completePalette(roles, colors + ("gold-200" to "white")))
        assertFalse(ThemePalette.completePalette(roles, colors + ("lapis-900" to "#FFFFFF")))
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
    fun themeImportMergesOnlySuppliedRolesAndKeepsMetadataOptional() {
        val input = """{"\u0076ersion":1,"colors":{"gold\u002d400":"#8EDBD2"},"lighting":3.5e1,"surface":"glass"}"""
        val theme = assertNotNull(ThemeDocument.parse(input, input.length))
        assertTrue(theme.supports(listOf("gold-400"), listOf("solid"), listOf("glass")))
        assertFalse(theme.supports(emptyList(), listOf("solid"), listOf("glass")))
        assertFalse(theme.supports(listOf("gold-400"), listOf("solid"), listOf("classic")))
        assertEquals(mapOf("gold-400" to "#8EDBD2", "mist-400" to "#FFFFFF"),
            theme.mergedColors(mapOf("gold-400" to "#EEEEEE", "mist-400" to "#FFFFFF")))
        assertEquals(35, theme.lighting)
        assertEquals(null, theme.background)
        val empty = assertNotNull(ThemeDocument.parse("""{"version":1}""", 13))
        assertEquals(null, empty.colors)
        assertEquals(null, empty.lighting)
        assertEquals(null, empty.surface)
        for (background in listOf("theme", "unknown")) {
            val custom = assertNotNull(ThemeDocument.parse("""{"version":1,"background":"$background"}""", 100))
            assertFalse(custom.supports(emptyList(), listOf("theme", "solid"), emptyList()))
        }
    }

    @Test
    fun themeImportPreservesIntegerTokenRequirementsByRoute() {
        val integralTokens = """{"version":1,"lighting":35}"""
        assertEquals(35, ThemeDocument.parse(integralTokens, 16384, ThemeDocument.IntegerPolicy.TOKEN, true)?.lighting)
        for (document in listOf(
            """{"version":1.0,"lighting":35}""", """{"version":1e0,"lighting":35}""",
            """{"version":1,"lighting":35.0}""", """{"version":1,"lighting":3.5e1}"""
        )) {
            assertEquals(null, ThemeDocument.parse(document, 16384, ThemeDocument.IntegerPolicy.TOKEN, true), document)
            assertEquals(35, ThemeDocument.parse(document, 16384, ThemeDocument.IntegerPolicy.EXACT_VALUE, true)?.lighting)
            assertEquals(35, ThemeDocument.parse(document, 16384)?.lighting)
        }
    }

    @Test
    fun themeImportCountsOnlyAnAllowedLeadingBomWithinItsLimit() {
        val plain = """{"version":1}"""
        val withBom = "\uFEFF$plain"
        val bytes = plain.length + 3
        val duplicate = "\uFEFF" + """{"version":1,"version":1}"""
        assertEquals(null, ThemeDocument.parse(withBom, bytes))
        for (policy in ThemeDocument.IntegerPolicy.entries) {
            assertNotNull(ThemeDocument.parse(withBom, bytes, policy, allowLeadingBom = true))
            assertEquals(null, ThemeDocument.parse(withBom, bytes - 1, policy, allowLeadingBom = true))
            assertEquals(null, ThemeDocument.parse(" $withBom", bytes + 1, policy, allowLeadingBom = true))
            assertEquals(null, ThemeDocument.parse("\uFEFF$withBom", bytes + 3, policy, allowLeadingBom = true))
            assertEquals(null, ThemeDocument.parse(duplicate, 16384, policy, allowLeadingBom = true))
        }
    }

    @Test
    fun savedThemeMatchesTheSubmittedValueAfterReencoding() {
        val submitted = """{"surface":"glass","lighting":35.0,"colors":{"mist-400":"#FFFFFF","gold-400":"#8EDBD2"},"version":1}"""
        val stored = """{"version":1,"lighting":35,"surface":"glass","colors":{"gold-400":"#8EDBD2","mist-400":"#FFFFFF"}}"""
        val legacy = stored.replace("\"lighting\":35", "\"lighting\":35.0")
        val changed = stored.replace("#8EDBD2", "#AABBCC")
        val invalid = stored.replace("35", "35,\"lighting\":35")
        val limit = submitted.length + 3
        assertTrue(ThemeDocument.matchesTvReadback(submitted, stored, limit))
        assertTrue(ThemeDocument.matchesTvReadback("\uFEFF$submitted", stored, limit))
        assertFalse(ThemeDocument.matchesTvReadback("\uFEFF$submitted", stored, limit - 1))
        assertTrue(ThemeDocument.matchesTvReadback(stored, "\uFEFF$stored", stored.length + 3))
        assertFalse(ThemeDocument.matchesTvReadback(stored, "\uFEFF$stored", stored.length + 2))
        assertFalse(ThemeDocument.matchesTvReadback(stored, legacy, limit))
        assertFalse(ThemeDocument.matchesTvReadback(submitted, changed, limit))
        assertFalse(ThemeDocument.matchesTvReadback(submitted, invalid, limit))
        assertFalse(ThemeDocument.matchesTvReadback(invalid, invalid, invalid.length))
    }

    @Test
    fun parsesJsonStringsBeforeCheckingFieldNames() {
        val input = """{"version":1,"surface":"a\":\"\\\/\b\f\n\r\t\u00e9"}"""
        assertEquals("a\":\"\\/\b\u000c\n\r\t\u00e9", ThemeDocument.parse(input, input.length)?.surface)
        val multibyte = "{\"version\":1,\"surface\":\"\u00e9\"}"
        assertEquals(null, ThemeDocument.parse(multibyte, multibyte.length))
        assertEquals("\u00e9", ThemeDocument.parse(multibyte, multibyte.length + 1)?.surface)
        for (invalid in listOf(
            """{"version":1,"version":1}""", """{"version":1,"\u0076ersion":1}""",
            """{"version":1,"colors":{"gold-400":"#8EDBD2","gold-400":"#8EDBD2"}}""",
            """{"version":1,"colors":{"gold-400":"#8EDBD2","gold\u002d400":"#8EDBD2"}}""",
            """{"version":1,"colors":{"gold-400":"#xyz123"}}""", """{"version":1,"colors":[]}""",
            """{"version":1,"surface":null}""", """{"version":1,"unknown":true}""",
            """{"version":1,"surface":"\w"}""", """{"version":1,"surface":"\u+123"}""",
            "{\"version\":1,\"surface\":\"\n\"}", """{"version":1,}""", """{"version":1}{}""",
            """{"version":"1"}""", """{"version":true}""", """{"version":2}""", """{}""",
            """{"version":01}""", """{"version":1.00000000000000000001}""",
            """{"version":1,"lighting":1e-10000}""", """{"version":1,"lighting":101}""",
            """{"version":1,"lighting":-1}""", "", "[{}]"
        )) assertEquals(null, ThemeDocument.parse(invalid, 16384), invalid)
    }
}
