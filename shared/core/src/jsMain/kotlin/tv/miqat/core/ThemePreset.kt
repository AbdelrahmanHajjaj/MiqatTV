@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport

@JsExport
class ThemePreset internal constructor(
    val background: String?,
    val lighting: Int?,
    val surface: String?,
    val overrideRoles: Array<String>,
    val overrideColors: Array<String>,
    val palette: Array<String>,
)

@JsExport
fun parseThemePreset(
    document: String,
    roles: Array<String>,
    baseColors: Array<String>,
    backgrounds: Array<String>,
    surfaces: Array<String>,
): ThemePreset? {
    if (roles.size != baseColors.size) return null
    val theme = ThemeDocument.parse(document, ThemePalette.importLimit()) ?: return null
    if (!theme.supports(roles.asList(), backgrounds.asList(), surfaces.asList())) return null
    val overrides = theme.colors.orEmpty()
    val palette = theme.mergedColors(roles.zip(baseColors).toMap())
    return ThemePreset(
        theme.background, theme.lighting, theme.surface,
        overrides.keys.toTypedArray(), overrides.values.toTypedArray(),
        roles.map { palette.getValue(it) }.toTypedArray(),
    )
}
