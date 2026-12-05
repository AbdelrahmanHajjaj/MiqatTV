@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport

@JsExport
object AppFocusLighting {
    const val ARTWORK_SIZE = 12

    fun alpha(strength: Int): Int = strength * 70 / 100

    // Pixel scoring adapted from Gathin's CleanYourTV AppAdapter.vividColor (MIT; docs/CLEANYOURTV-LICENSE.txt).
    fun sample(pixels: IntArray): Int? {
        var best = 0
        var bestScore = -1f
        var count = 0
        var red = 0L
        var green = 0L
        var blue = 0L
        for (pixel in pixels) {
            if (pixel ushr 24 < 128) continue
            val r = pixel ushr 16 and 255
            val g = pixel ushr 8 and 255
            val b = pixel and 255
            red += r
            green += g
            blue += b
            count++
            val peak = maxOf(r, g, b)
            val saturation = if (peak == 0) 0f else (peak - minOf(r, g, b)).toFloat() / peak
            val score = saturation * minOf(1f, peak / 255f * 1.4f)
            if (score > bestScore) {
                bestScore = score
                best = pixel
            }
        }
        if (count == 0) return null
        if (bestScore >= .25f) return best
        return (255 shl 24) or ((red / count).toInt() shl 16) or
            ((green / count).toInt() shl 8) or (blue / count).toInt()
    }
}
