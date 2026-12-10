@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport

@JsExport
class RotationChoices internal constructor(themes: Array<String>, internal val backgrounds: List<String>) {
    internal val themes = themes.filter { it != "custom" }
}

@JsExport
class RotationSelection(val theme: String, val background: String)

@JsExport
@ConsistentCopyVisibility
data class RotationState internal constructor(
    internal val savedTheme: String,
    internal val savedBackground: String,
    internal val recipePreset: String?,
    val minutes: Int,
    val theme: String,
    val background: String,
    val deadline: Double,
) {
    fun matches(theme: String, background: String, minutes: Int, preset: String?) =
        savedTheme == theme && savedBackground == background && this.minutes == minutes &&
            (theme != "custom" || background != "theme" || recipePreset == preset)

    fun due(now: Double) = AppearanceRotation.due(now, deadline, minutes)
}

@JsExport
object AppearanceRotation {
    private val allowed = UiContract.choices("appearance.cycle").map(String::toInt).toIntArray()

    fun intervals(): IntArray = allowed.copyOf()
    fun minutes(value: Int): Int = if (value in allowed) value else 0
    fun next(now: Double, value: Int): Double = if (minutes(value) == 0) 0.0 else now + minutes(value) * 60_000
    fun needsStart(now: Double, at: Double, value: Int): Boolean =
        minutes(value) != 0 && (!at.isFinite() || at <= 0 || at > next(now, value))
    fun due(now: Double, at: Double, value: Int): Boolean = minutes(value) != 0 && at > 0 && now >= at

    fun choices(themes: Array<String>, backgrounds: Array<String>) =
        RotationChoices(themes, backgrounds.filter { it != "theme" })

    fun previewChoices(themes: Array<String>, backgrounds: Array<String>) =
        RotationChoices(themes, backgrounds.drop(1))

    @JsExport.Ignore
    fun nativeChoices(themes: List<String>, backgrounds: List<String>) =
        choices(themes.toTypedArray(), backgrounds.toTypedArray())

    fun prepare(previous: RotationState?, theme: String, background: String, minutes: Int, preset: String?,
                initialBackground: String, now: Double, active: Boolean): RotationState {
        val state = previous?.takeIf { it.matches(theme, background, minutes, preset) }
            ?: RotationState(theme, background, preset, minutes, theme, initialBackground, 0.0)
        return if (active && needsStart(now, state.deadline, minutes)) state.copy(deadline = next(now, minutes)) else state
    }

    fun advance(state: RotationState, now: Double, choices: RotationChoices, draw: () -> Double): RotationState {
        if (!state.due(now)) return state
        val selected = choose(state.theme, state.background, choices, draw)
        return state.copy(theme = selected.theme, background = selected.background, deadline = next(now, state.minutes))
    }

    fun choose(theme: String, background: String, choices: RotationChoices, draw: () -> Double): RotationSelection =
        chooseIndexed(theme, background, choices) { count ->
            val sample = draw()
            require(sample >= 0 && sample < 1)
            (sample * count).toInt()
        }

    @JsExport.Ignore
    fun chooseIndexed(theme: String, background: String, choices: RotationChoices, draw: (Int) -> Int): RotationSelection {
        fun select(options: List<String>, current: String): String {
            if (options.size <= 1) return current
            val index = options.indexOf(current)
            val slot = draw(candidateCount(options.size, index))
            return options[pick(options.size, index, slot)]
        }
        return RotationSelection(select(choices.themes, theme), select(choices.backgrounds, background))
    }

    fun candidateCount(count: Int, current: Int): Int = if (current in 0 until count) count - 1 else count

    fun pick(count: Int, current: Int, draw: Int): Int {
        if (count <= 1) return 0
        require(draw in 0 until candidateCount(count, current))
        return if (current in 0 until count && draw >= current) draw + 1 else draw
    }
}

@JsExport
object AppearanceLighting {
    const val DEFAULT = 35
    private const val AMBIENT_SCALE = 350.0
    private const val CONTROL = "appearance.lighting"

    fun resolve(saved: Int, preset: Int): Int =
        if (saved in UiContract.minimum(CONTROL)..UiContract.maximum(CONTROL)) saved else preset

    fun focusStrength(saved: Int, preset: Int, defaultLighting: Int): Int =
        if (saved < 0 && preset == 0) defaultLighting else resolve(saved, preset)

    fun ambient(saved: Int, preset: Int): Double = (resolve(saved, preset) - preset) / AMBIENT_SCALE
}
