package com.promaxx.wallpaper.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect

// Small helpers shared by the AI and solid-colour subject detectors.

/** Majority filter (twice): removes specks and fills pinholes. */
internal fun smooth(src: BooleanArray, w: Int, h: Int): BooleanArray {
    var cur = src
    repeat(2) {
        val out = BooleanArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var on = 0
            var total = 0
            for (dy in -1..1) for (dx in -1..1) {
                val nx = x + dx
                val ny = y + dy
                if (nx in 0 until w && ny in 0 until h) { total++; if (cur[ny * w + nx]) on++ }
            }
            out[y * w + x] = on * 2 > total
        }
        cur = out
    }
    return cur
}

/** Copy of [src] that is transparent outside [area] and wherever [alpha] (aw x ah, covering [area]) is zero. */
internal fun compose(src: Bitmap, alpha: ByteArray, aw: Int, ah: Int, area: Rect): Bitmap {
    val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawBitmap(src, 0f, 0f, null)
    if (area.left > 0 || area.top > 0 || area.right < src.width || area.bottom < src.height) {
        canvas.save()
        canvas.clipOutRect(area)
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        canvas.restore()
    }
    // The mask must be a normal ARGB picture, not ALPHA_8: with an ALPHA_8 mask Android only blends where the mask is
    // set, so DST_IN would never clear the background and the whole area stayed opaque.
    val maskPixels = IntArray(aw * ah) { if (alpha[it] != 0.toByte()) 0xFF000000.toInt() else 0 }
    val a = Bitmap.createBitmap(maskPixels, aw, ah, Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    canvas.drawBitmap(a, null, area, paint)   // scaled up smoothly, so edges are soft
    a.recycle()
    return out
}
