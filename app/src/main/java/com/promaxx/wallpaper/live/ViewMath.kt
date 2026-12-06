package com.promaxx.wallpaper.live

import kotlin.math.max

/**
 * How the photo sits in the frame. [zoom] >= 1 zooms in beyond "fill the frame"; [ox],[oy] move it, as a fraction of the
 * frame's width / height. The photo always covers the whole frame (see [ViewMath.clamp]).
 */
data class ImageFit(val zoom: Float = 1f, val ox: Float = 0f, val oy: Float = 0f)

/**
 * The ONE place that maps between photo pixels and frame pixels. The picture, the layers, the paint overlays and every touch
 * all use these functions, so what you see and where you touch can never disagree. Pure maths (no Android classes).
 */
object ViewMath {
    const val MAX_ZOOM = 6f

    /** True when the photo or the frame has no size yet (before the first layout): every function below then returns a harmless answer. */
    private fun empty(bw: Int, bh: Int, w: Float, h: Float) = bw <= 0 || bh <= 0 || !(w > 0f) || !(h > 0f)

    fun scale(bw: Int, bh: Int, w: Float, h: Float, fit: ImageFit): Float =
        if (empty(bw, bh, w, h)) 1f else max(w / bw, h / bh) * fit.zoom
    fun tx(bw: Int, w: Float, s: Float, fit: ImageFit): Float = (w - bw * s) / 2f + fit.ox * w
    fun ty(bh: Int, h: Float, s: Float, fit: ImageFit): Float = (h - bh * s) / 2f + fit.oy * h

    /** Keeps the photo covering the frame: no empty edges at any zoom or offset. */
    fun clamp(fit: ImageFit, bw: Int, bh: Int, w: Float, h: Float): ImageFit {
        if (empty(bw, bh, w, h)) return ImageFit()
        val z = (if (fit.zoom.isFinite()) fit.zoom else 1f).coerceIn(1f, MAX_ZOOM)
        val s = max(w / bw, h / bh) * z
        val mx = max(0f, (bw * s - w) / 2f) / w
        val my = max(0f, (bh * s - h) / 2f) / h
        val ox = if (fit.ox.isFinite()) fit.ox else 0f
        val oy = if (fit.oy.isFinite()) fit.oy else 0f
        return ImageFit(z, ox.coerceIn(-mx, mx), oy.coerceIn(-my, my))
    }

    /** Frame pixel -> photo pixel. */
    fun frameToImage(x: Float, y: Float, bw: Int, bh: Int, w: Float, h: Float, fit: ImageFit): FloatArray {
        val s = scale(bw, bh, w, h, fit).let { if (it > 0f) it else 1f }
        return floatArrayOf((x - tx(bw, w, s, fit)) / s, (y - ty(bh, h, s, fit)) / s)
    }

    /** Photo pixel -> frame pixel. */
    fun imageToFrame(ix: Float, iy: Float, bw: Int, bh: Int, w: Float, h: Float, fit: ImageFit): FloatArray {
        val s = scale(bw, bh, w, h, fit)
        return floatArrayOf(ix * s + tx(bw, w, s, fit), iy * s + ty(bh, h, s, fit))
    }

    /** New zoom, keeping the photo point under frame point ([fx],[fy]) where it is (as far as the limits allow). */
    fun zoomAround(fit: ImageFit, newZoom: Float, fx: Float, fy: Float, bw: Int, bh: Int, w: Float, h: Float): ImageFit {
        if (empty(bw, bh, w, h)) return ImageFit()
        val old = clamp(fit, bw, bh, w, h)
        val p = frameToImage(fx, fy, bw, bh, w, h, old)
        val z = newZoom.coerceIn(1f, MAX_ZOOM)
        val s = max(w / bw, h / bh) * z
        val newTx = fx - p[0] * s
        val newTy = fy - p[1] * s
        val ox = (newTx - (w - bw * s) / 2f) / w
        val oy = (newTy - (h - bh * s) / 2f) / h
        return clamp(ImageFit(z, ox, oy), bw, bh, w, h)
    }
}
