package com.promaxx.wallpaper.live

import android.graphics.Bitmap
import android.graphics.Rect
import kotlin.math.max
import kotlin.math.roundToInt

/** Cuts the background away when the picture's edge is one colour (no AI). The maths is in [CutoutOps]. */
object SolidBackground {
    private const val WORK_SIDE = 1600

    /** [marks] = the user's paint; it only narrows where to look. Null result = the edge is not one colour. */
    fun cutout(src: Bitmap, tolerance: Float, marks: Bitmap?): Cutout? {
        val scale = WORK_SIDE / max(src.width, src.height).toFloat()
        val small = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                src, (src.width * scale).roundToInt().coerceAtLeast(1),
                (src.height * scale).roundToInt().coerceAtLeast(1), true
            )
        } else src
        val w = small.width
        val h = small.height
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        if (small !== src) small.recycle()

        val paint = if (marks != null) CutoutCompose.sampleMarks(marks, w, h) else null
        val r = CutoutOps.solidAlpha(px, w, h, tolerance, paint) ?: return null
        return CutoutCompose.compose(src, r.alpha, w, h, Rect(0, 0, src.width, src.height), r.count / (w * h).toFloat())
    }
}
