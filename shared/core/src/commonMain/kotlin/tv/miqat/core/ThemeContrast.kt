@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport
import kotlin.math.pow

@JsExport
object ThemeContrast {
    fun ratio(a: Int, b: Int): Double {
        val x = luminance(a)
        val y = luminance(b)
        return (maxOf(x, y) + .05) / (minOf(x, y) + .05)
    }

    fun onWhite(color: Int, opacity: Float): Int {
        var result = 0
        for (shift in 0..16 step 8) {
            val channel = (255 * (1 - opacity) + ((color shr shift) and 255) * opacity).toInt()
            result = result or (channel shl shift)
        }
        return result
    }

    private fun luminance(color: Int): Double {
        fun linear(shift: Int): Double {
            val value = ((color shr shift) and 255) / 255.0
            return if (value <= .04045) value / 12.92 else ((value + .055) / 1.055).pow(2.4)
        }
        return linear(16) * .2126 + linear(8) * .7152 + linear(0) * .0722
    }
}
