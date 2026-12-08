package com.promaxx.wallpaper.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import kotlin.math.max

/** A cutout picture trimmed to its visible area. [x],[y] = where its top-left sits in the background image. */
class Cutout(val bitmap: Bitmap, val x: Int, val y: Int, val coverage: Float)

object CutoutCompose {

    /**
     * Builds the cutout from [src]. [alpha] is aw x ah values 0..255 covering [area] of [src] (soft edges welcome).
     * The result is trimmed to the visible part, which keeps layers small in memory.
     */
    fun compose(src: Bitmap, alpha: ByteArray, aw: Int, ah: Int, area: Rect, coverage: Float): Cutout? {
        var minX = aw; var minY = ah; var maxX = -1; var maxY = -1
        for (y in 0 until ah) {
            val row = y * aw
            for (x in 0 until aw) {
                if (alpha[row + x] != 0.toByte()) {
                    if (x < minX) minX = x; if (x > maxX) maxX = x
                    if (y < minY) minY = y; if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < 0) return null
        val sx = area.width() / aw.toFloat()
        val sy = area.height() / ah.toFloat()
        val pad = 2 + max(sx, sy).toInt()
        val left = ((area.left + minX * sx).toInt() - pad).coerceAtLeast(area.left)
        val top = ((area.top + minY * sy).toInt() - pad).coerceAtLeast(area.top)
        val right = ((area.left + (maxX + 1) * sx).toInt() + pad).coerceAtMost(area.right)
        val bottom = ((area.top + (maxY + 1) * sy).toInt() + pad).coerceAtMost(area.bottom)
        if (right <= left || bottom <= top) return null

        val out = Bitmap.createBitmap(right - left, bottom - top, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.translate(-left.toFloat(), -top.toFloat())
        canvas.drawBitmap(src, 0f, 0f, null)

        // The mask must be a normal ARGB picture (not ALPHA_8): with ALPHA_8 Android only blends where the mask is set,
        // so DST_IN would never clear the background.
        val maskPixels = IntArray(aw * ah) { (alpha[it].toInt() and 255) shl 24 }
        val mask = Bitmap.createBitmap(maskPixels, aw, ah, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        canvas.drawBitmap(mask, null, area, paint)   // scaled up smoothly, so edges stay soft
        mask.recycle()
        return Cutout(out, left, top, coverage)
    }

    /** The user's paint as a yes/no grid of w x h. */
    fun sampleMarks(marks: Bitmap, w: Int, h: Int): BooleanArray {
        val mw = marks.width
        val mh = marks.height
        val mp = IntArray(mw * mh)
        marks.getPixels(mp, 0, mw, 0, 0, mw, mh)
        return BooleanArray(w * h) { i ->
            val mx = ((i % w) * mw / w).coerceIn(0, mw - 1)
            val my = ((i / w) * mh / h).coerceIn(0, mh - 1)
            (mp[my * mw + mx] ushr 24) > 40
        }
    }
}
