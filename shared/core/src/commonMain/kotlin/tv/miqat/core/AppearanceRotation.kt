@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport

@JsExport
object AppearanceRotation {
    private val allowed = UiContract.choices("appearance.cycle").map(String::toInt).toIntArray()

    fun intervals(): IntArray = allowed.copyOf()
    fun minutes(value: Int): Int = if (value in allowed) value else 0
    fun next(now: Double, value: Int): Double = if (minutes(value) == 0) 0.0 else now + minutes(value) * 60_000
    fun needsStart(now: Double, at: Double, value: Int): Boolean = minutes(value) != 0 && (at <= 0 || at > next(now, value))
    fun due(now: Double, at: Double, value: Int): Boolean = minutes(value) != 0 && at > 0 && now >= at

    fun candidateCount(count: Int, current: Int): Int = if (current in 0 until count) count - 1 else count

    fun pick(count: Int, current: Int, draw: Int): Int {
        if (count <= 1) return 0
        require(draw in 0 until candidateCount(count, current))
        return if (current in 0 until count && draw >= current) draw + 1 else draw
    }
}

@JsExport
object AppearanceLighting {
    private const val CONTROL = "appearance.lighting"

    fun resolve(saved: Int, preset: Int): Int =
        if (saved in UiContract.minimum(CONTROL)..UiContract.maximum(CONTROL)) saved else preset

    fun focusStrength(saved: Int, preset: Int, defaultLighting: Int): Int =
        if (saved < 0 && preset == 0) defaultLighting else resolve(saved, preset)

    fun ambient(saved: Int, preset: Int): Double = (resolve(saved, preset) - preset) / 350.0
}
