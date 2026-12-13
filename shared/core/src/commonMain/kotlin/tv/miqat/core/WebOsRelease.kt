@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport

@JsExport
object WebOsRelease {
    val packageRetryWindowMillis: Int = 10 * 60 * 1000

    fun canRetryPackage(elapsedMillis: Double): Boolean =
        elapsedMillis >= 0.0 && elapsedMillis < packageRetryWindowMillis

    private fun parts(version: String, minParts: Int, maxParts: Int, maxDigits: Int): IntArray? {
        val parts = IntArray(maxParts)
        var index = 0
        var digits = 0
        for (i in version.indices) {
            val char = version[i]
            if (char == '.') {
                if (digits == 0 || index + 1 == maxParts) return null
                index++
                digits = 0
            } else {
                if (char !in '0'..'9' || digits == maxDigits) return null
                parts[index] = parts[index] * 10 + (char - '0')
                digits++
            }
        }
        return parts.takeIf { digits > 0 && index + 1 >= minParts }
    }

    fun validVersion(version: String): Boolean = parts(version, 2, 4, 8) != null

    fun compareVersions(left: String, right: String): Int? {
        val a = parts(left, 2, 4, 8) ?: return null
        val b = parts(right, 2, 4, 8) ?: return null
        for (i in a.indices) {
            val order = a[i].compareTo(b[i])
            if (order != 0) return order
        }
        return 0
    }

    fun canInstallPackage(installed: String, candidate: String, updateOnly: Boolean): Boolean {
        if (installed.isEmpty()) return !updateOnly && validVersion(candidate)
        val order = compareVersions(candidate, installed) ?: return false
        return order > 0 || (!updateOnly && order == 0)
    }

    fun stableVersion(tag: String, asset: String): String? {
        if (tag.isEmpty() || tag[0] != 'v') return null
        val version = tag.substring(1)
        return version.takeIf { parts(it, 3, 3, 6) != null && asset == "tv.miqat.webos_${it}_all.ipk" }
    }
}
