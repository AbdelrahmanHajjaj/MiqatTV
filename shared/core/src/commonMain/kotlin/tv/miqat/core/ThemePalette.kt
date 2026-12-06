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

    fun importLimit(): Int = 16_384

    private val groundRoles = listOf("lapis-950", "lapis-900", "lapis-800", "lapis-700")
    private val textRoles = listOf("plaster-100", "mist-400", "gold-400")
    private val hex = Regex("#[0-9a-fA-F]{6}")

    fun validColor(value: String): Boolean = hex.matches(value)

    fun hasUniqueFields(document: String, decodedFieldCount: Int): Boolean {
        var fieldCount = 0
        var quoted = false
        var escaped = false
        for (character in document) {
            when {
                escaped -> escaped = false
                quoted && character == '\\' -> escaped = true
                character == '"' -> quoted = !quoted
                !quoted && character == ':' -> fieldCount++
            }
        }
        return fieldCount == decodedFieldCount
    }

    @Ignore
    fun readable(colors: Map<String, String>, surface: String?, glassOpacity: Float): Boolean {
        fun rgb(role: String): Int? = colors[role]?.takeIf(::validColor)?.substring(1)?.toInt(16)
        val grounds = groundRoles.map { rgb(it) ?: return false }
        val text = textRoles.map { rgb(it) ?: return false }
        val panels = if (surface == "glass") {
            grounds + ThemeContrast.onWhite(rgb("lapis-800") ?: return false, glassOpacity)
        } else {
            grounds
        }
        return grounds.all { ThemeContrast.ratio(it, 0xFFFFFF) >= ThemeContrast.MINIMUM_TEXT_RATIO } &&
            panels.all { panel -> text.all { ThemeContrast.ratio(panel, it) >= ThemeContrast.MINIMUM_TEXT_RATIO } }
    }

    fun artworkOpacity(ground: Int, ink: Int, muted: Int, accent: Int, minimum: Int): Int =
        ThemeContrast.artworkOpacity(ground, intArrayOf(ink, muted, accent), minimum).coerceAtMost(255)

    fun surfaceOpacity(ground: Int, panel: Int, ink: Int, muted: Int, accent: Int, shade: Int, requested: Int): Int =
        ThemeContrast.surfaceOpacity(ground, panel, intArrayOf(ink, muted, accent), shade.coerceIn(0, 255), requested)

    @Ignore
    fun mihrabNeedsTextSurface(ground: Int, surface: Int, ink: Int, muted: Int, accent: Int,
                              minimumShade: Int, percent: Int): Boolean {
        val text = intArrayOf(ink, muted, accent)
        val shade = ThemeContrast.artworkOpacity(ground, text, minimumShade).coerceAtMost(255)
        val dark = ThemeContrast.artworkExtreme(ground, shade, false)
        val light = ThemeContrast.artworkExtreme(ground, shade, true)
        val opacity = (percent.coerceIn(0, 100) * 255 + 99) / 100
        return (1..opacity).any { alpha -> ThemeContrast.backdropOpacity(dark, light, text, 255, surface, alpha) > 255 }
    }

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
