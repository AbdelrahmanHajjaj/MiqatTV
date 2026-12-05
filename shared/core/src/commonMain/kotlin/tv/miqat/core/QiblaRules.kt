@file:OptIn(kotlin.js.ExperimentalJsExport::class)

package tv.miqat.core

import kotlin.js.JsExport
import kotlin.math.*

/** Great-circle initial bearing, clockwise from true north. Sensors belong to shells. */
@JsExport
object QiblaRules {
    private const val FACING = "prayer.facing"
    private const val OCTANTS = 8
    private val minimumFacing = UiContract.minimum(FACING)
    private val maximumFacing = UiContract.maximum(FACING)
    private val turn = maximumFacing - minimumFacing + 1
    private val octantSize = turn / OCTANTS

    fun bearing(latitude: Double, longitude: Double): Double? {
        require(latitude.isFinite() && latitude in -90.0..90.0 && longitude.isFinite() && longitude in -180.0..180.0)
        val radians = PI / 180.0
        val origin = latitude * radians
        // Same Kaaba coordinates as the pinned Adhan 1.2.1 adapter.
        val target = 21.4225241 * radians
        val delta = (39.8261818 - longitude) * radians
        val y = sin(delta) * cos(target)
        val x = cos(origin) * sin(target) - sin(origin) * cos(target) * cos(delta)
        // Bearing is undefined at the destination and its antipode.
        if (hypot(x, y) < 0.00001 || abs(latitude) == 90.0) return null
        return normalizeBearing(atan2(y, x) / radians)
    }

    fun normalizeBearing(degrees: Double): Double = (degrees % turn + turn) % turn

    fun bearingOctant(degrees: Double): Int = ((normalizeBearing(degrees) + octantSize / 2.0) / octantSize).toInt() % OCTANTS

    fun relativeBearing(bearing: Double, facing: Int): Double = normalizeBearing(bearing - facing)

    fun initialFacing(saved: Int): Int = if (saved < minimumFacing) minimumFacing else normalizeBearing(saved.toDouble()).toInt()

    fun adjustFacing(facing: Int, direction: Int, snapToOctant: Boolean): Int {
        require(facing in minimumFacing..maximumFacing && (direction == -1 || direction == 1))
        val next = when {
            !snapToOctant -> facing + direction * UiContract.numberStep(FACING)
            direction > 0 -> (facing / octantSize + 1) * octantSize
            else -> ((facing + octantSize - 1) / octantSize - 1) * octantSize
        }
        return normalizeBearing(next.toDouble()).toInt()
    }
}
