@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport
import kotlin.js.JsExport.Ignore

@JsExport
object ThemePalette {
    fun readablePalette(roles: Array<String>, values: Array<String>): Boolean {
        if (roles.size != values.size || values.any { !validColor(it) }) return false
        return readable(roles.zip(values).toMap(), "classic", 1f)
    }

    @Ignore
    fun completePalette(roles: List<String>, colors: Map<String, String>): Boolean =
        colors.keys == roles.toSet() && colors.values.all(::validColor) && readable(colors, "classic", 1f)

    fun importLimit(): Int = 16_384

    private val groundRoles = listOf("lapis-950", "lapis-900", "lapis-800", "lapis-700")
    private val textRoles = listOf("plaster-100", "mist-400", "gold-400")
    fun validColor(value: String): Boolean =
        value.length == 7 && value[0] == '#' && (1..6).all { value[it] in "0123456789abcdefABCDEF" }

    @Ignore
    fun readable(colors: Map<String, String>, surface: String?, glassOpacity: Float): Boolean =
        readable(colors, surface, glassOpacity, true)

    @Ignore
    fun readable(colors: Map<String, String>, surface: String?, glassOpacity: Float, whiteControls: Boolean): Boolean {
        fun rgb(role: String): Int? = colors[role]?.takeIf(::validColor)?.substring(1)?.toInt(16)
        val grounds = groundRoles.map { rgb(it) ?: return false }
        val text = textRoles.map { rgb(it) ?: return false }
        val panels = if (surface == "glass") {
            grounds + ThemeContrast.onWhite(rgb("lapis-800") ?: return false, glassOpacity)
        } else {
            grounds
        }
        return (!whiteControls || grounds.all { ThemeContrast.ratio(it, 0xFFFFFF) >= ThemeContrast.MINIMUM_TEXT_RATIO }) &&
            panels.all { panel -> text.all { ThemeContrast.ratio(panel, it) >= ThemeContrast.MINIMUM_TEXT_RATIO } }
    }

    /** The light counterpart of a dark palette, in the order of [roles]. */
    fun light(roles: Array<String>, values: Array<String>): Array<String> =
        ordered(roles, LightPalette.of(palette(roles, values)))

    fun accentChoices(): Array<String> = CustomPalette.accents.toTypedArray()

    fun pageChoices(): Array<String> = CustomPalette.backgrounds.toTypedArray()

    fun withAccent(roles: Array<String>, values: Array<String>, accent: String): Array<String> =
        ordered(roles, CustomPalette.withAccent(palette(roles, values), accent))

    fun withPage(roles: Array<String>, values: Array<String>, page: String): Array<String> =
        ordered(roles, CustomPalette.withBackground(palette(roles, values), page))

    fun hue(color: String): Int = CustomPalette.hue(color)

    fun accentOf(hue: Int): String = CustomPalette.accentOf(hue)

    fun pageOf(hue: Int): String = CustomPalette.backgroundOf(hue)

    private fun palette(roles: Array<String>, values: Array<String>) = roles.zip(values).toMap()

    private fun ordered(roles: Array<String>, colors: Map<String, String>) =
        Array(roles.size) { colors.getValue(roles[it]) }

    fun artworkOpacity(ground: Int, ink: Int, muted: Int, accent: Int, minimum: Int): Int =
        ThemeContrast.artworkOpacity(ground, intArrayOf(ink, muted, accent), minimum).coerceAtMost(255)

    fun surfaceOpacity(ground: Int, panel: Int, ink: Int, muted: Int, accent: Int, shade: Int, requested: Int): Int =
        ThemeContrast.surfaceOpacity(ground, panel, intArrayOf(ink, muted, accent), shade.coerceIn(0, 255), requested)

    @Ignore
    class WidgetContrast(val shade: Int, val minimumOpacity: Int, val minimumHighlightOpacity: Int)

    @Ignore
    fun widgetContrast(ground: Int, ink: Int, muted: Int, accent: Int, minimumShade: Int,
                       highlight: Int, highlightAlpha: Int): WidgetContrast {
        val text = intArrayOf(ink, muted, accent)
        val shade = artworkOpacity(ground, ink, muted, accent, minimumShade)
        val dark = ThemeContrast.artworkExtreme(ground, shade, false)
        val light = ThemeContrast.artworkExtreme(ground, shade, true)
        val opacity = ThemeContrast.backdropOpacity(dark, light, text, 0, 0, 0).coerceAtMost(255)
        val highlightOpacity = ThemeContrast.backdropOpacity(dark, light, text, opacity, highlight, highlightAlpha)
        return WidgetContrast(shade, opacity, highlightOpacity)
    }
}
