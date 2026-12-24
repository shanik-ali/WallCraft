package com.promaxx.wallpaper.live

import kotlin.math.abs
import kotlin.math.roundToInt

/** Pure logic (no Android classes): "pauses" (detents) on important angles and slider values. */
object SnapOps {
    const val ANGLE_STEP = 45f          // 0, 45, 90, 135, 180 ...
    const val ANGLE_TOLERANCE = 4f      // degrees either side in which the angle sticks to the detent

    /** The detent (a multiple of [step]) that [deg] is within [tol] degrees of, or null. */
    fun snapAngle(deg: Float, step: Float = ANGLE_STEP, tol: Float = ANGLE_TOLERANCE): Float? {
        if (!deg.isFinite() || step <= 0f) return null
        val d = (deg / step).roundToInt() * step
        return if (abs(deg - d) <= tol) d else null
    }

    /** The value in [points] that [v] is within [tol] of (the closest one), or null. */
    fun snapValue(v: Float, points: List<Float>, tol: Float): Float? {
        if (!v.isFinite()) return null
        var best: Float? = null
        var bestD = Float.MAX_VALUE
        for (p in points) {
            val d = abs(v - p)
            if (d <= tol && d < bestD) { best = p; bestD = d }
        }
        return best
    }

    /** Tolerance for a slider that runs from [min] to [max]: a small share of its length. */
    fun sliderTolerance(min: Float, max: Float, fraction: Float = 0.022f): Float = abs(max - min) * fraction

    /** An angle brought into -180..180. */
    fun wrap(deg: Float): Float {
        var a = deg % 360f
        if (a > 180f) a -= 360f
        if (a < -180f) a += 360f
        return a
    }
}
