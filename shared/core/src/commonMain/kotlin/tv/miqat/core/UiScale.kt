@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport

/** One size preference for app-owned UI; rendering and persistence stay in each shell. */
@JsExport
object UiScale {
    val MIN_PERCENT get() = UiContract.minimum("display.size")
    val MAX_PERCENT get() = UiContract.maximum("display.size")
    val STEP_PERCENT get() = UiContract.numberStep("display.size")
    const val DEFAULT_PERCENT = 100

    fun percent(value: Double): Int = if (value >= MIN_PERCENT && value <= MAX_PERCENT && (value - MIN_PERCENT) % STEP_PERCENT == 0.0)
        value.toInt() else DEFAULT_PERCENT
}
