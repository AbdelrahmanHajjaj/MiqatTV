@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport
import kotlin.math.pow

@JsExport
object ThemeContrast {
    internal const val MINIMUM_TEXT_RATIO = 4.5

    fun ratio(a: Int, b: Int): Double = ratio(luminance(a), luminance(b))

    private fun ratio(a: Double, b: Double): Double = (maxOf(a, b) + .05) / (minOf(a, b) + .05)

    fun onWhite(color: Int, opacity: Float): Int {
        var result = 0
        for (shift in 0..16 step 8) {
            val channel = (255 * (1 - opacity) + ((color shr shift) and 255) * opacity).toInt()
            result = result or (channel shl shift)
        }
        return result
    }

    internal fun artworkOpacity(ground: Int, text: IntArray, minimum: Int): Int {
        return backdropOpacity(ground, ground, text, minimum, 0, 0)
    }

    internal fun backdropOpacity(darkGround: Int, lightGround: Int, text: IntArray, minimum: Int,
                                 highlight: Int, highlightAlpha: Int): Int {
        val foregrounds = text.map(::luminance)
        fun readable(opacity: Int): Boolean {
            val dark = luminance(blend(highlight, artworkExtreme(darkGround, opacity, false), highlightAlpha, false))
            val light = luminance(blend(highlight, artworkExtreme(lightGround, opacity, true), highlightAlpha, true))
            return foregrounds.all { (it < dark && ratio(it, dark) >= MINIMUM_TEXT_RATIO) ||
                (it > light && ratio(it, light) >= MINIMUM_TEXT_RATIO) }
        }
        var low = minimum
        var high = 256
        while (low < high) {
            val opacity = (low + high) / 2
            if (readable(opacity)) high = opacity else low = opacity + 1
        }
        return low
    }

    internal fun artworkExtreme(ground: Int, opacity: Int, white: Boolean): Int =
        blend(ground, if (white) 0xFFFFFF else 0, opacity, white)

    private fun blend(color: Int, ground: Int, opacity: Int, roundUp: Boolean): Int {
        var result = 0
        for (shift in 0..16 step 8) {
            val weighted = ((color shr shift) and 255) * opacity + ((ground shr shift) and 255) * (255 - opacity)
            val channel = (weighted + if (roundUp) 254 else 0) / 255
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
