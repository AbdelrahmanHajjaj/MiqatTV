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
    fun recipeTheme(theme: String, preset: String?): String = recipeThemeForCatalog(theme, preset, UiCatalog.builtInThemeIds)

    fun recipeThemeForCatalog(theme: String, preset: String?, available: Array<String>): String {
        val candidate = if (theme == "custom") preset else theme
        return if (candidate != null && candidate != "custom" && candidate in available) candidate else "mihrab"
    }

    fun resolve(selected: String, preset: String?, defaultScene: String): String {
        val scene = if (selected == "theme") preset ?: defaultScene else selected
        return choiceScene(scene)
    }

    fun presetChoice(scene: String, choices: Array<String>, defaultChoice: String): String = when {
        scene in choices -> scene
        "theme" in choices -> "theme"
        else -> defaultChoice
    }

    fun migratedThemeBackground(
        saved: AppearanceDraft,
        migrated: AppearanceDraft,
        recipeScene: String?,
    ): String =
        if (saved.theme != "custom" && saved.theme == migrated.theme &&
            saved.background == recipeScene && saved.background != "theme" && saved.background != migrated.background
        ) "theme" else migrated.background

    fun widgetChoice(scene: String, drawable: Boolean): String = when {
        drawable || scene == "app" || scene == "theme" -> scene
        else -> "plain"
    }

    fun choiceScene(scene: String): String = if (scene == "solid") "plain" else scene

    fun paletteScene(scene: String): String = if (scene == "plain") "solid" else scene
}
