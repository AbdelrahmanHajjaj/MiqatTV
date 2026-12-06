@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport

/** Appearance values selected in an editor. The shell owns previews and persistence. */
@JsExport
data class AppearanceDraft(val preset: String, val theme: String, val background: String) {
    fun pickPreset(id: String, background: String) = AppearanceDraft(id, id, background)

    fun pickTheme(id: String, resolvedBackground: String) =
        if (id == theme) this
        else copy(theme = id, background = if (background == "theme") resolvedBackground else background)

    fun pickBackground(id: String) = copy(background = id)

    fun matchesPreset(presetBackground: String) =
        preset == theme && (background == "theme" || background == presetBackground)
}

@JsExport
object AppearanceCarousel {
    fun start(selected: Int, count: Int): Int = (selected - 1).coerceIn(0, (count - 3).coerceAtLeast(0))
}

@JsExport
object PhoneBackground {
    private val presets = UiContract.choices("appearance.presets").toSet()

    fun recipeTheme(theme: String, preset: String?): String {
        val candidate = if (theme == "custom") preset else theme
        return if (candidate != null && candidate in presets) candidate else "mihrab"
    }

    fun resolve(selected: String, preset: String?, defaultScene: String): String {
        val scene = if (selected == "theme") preset ?: defaultScene else selected
        return if (scene == "solid") "plain" else scene
    }
}
