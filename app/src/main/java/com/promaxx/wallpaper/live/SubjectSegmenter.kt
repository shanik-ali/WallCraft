package com.promaxx.wallpaper.live

// Finds a subject with the MediaPipe Image Segmenter (open source, on-device) using the model in assets.
// The user's paint is NOT traced: it only narrows where the model looks (zoom + keep what the model found there).
// VERIFY on first build: the MediaPipe import paths and ByteBufferExtractor were written from docs/memory.

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter.ImageSegmenterOptions
import java.io.Closeable
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

class SubjectSegmenter(context: Context, modelAsset: String = "segmenter.tflite") : Closeable {

    private val segmenter: ImageSegmenter = ImageSegmenter.createFromOptions(
        context,
        ImageSegmenterOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(modelAsset).build())
            .setRunningMode(RunningMode.IMAGE)
            .setOutputCategoryMask(true)
            .setOutputConfidenceMasks(false)
            .build()
    )

    /** One class id per pixel (0 = background for the standard models) plus the image that was fed to the model. */
    private class ClassMask(val ids: ByteArray, val w: Int, val h: Int, val bg: Int, val image: Bitmap)

    private fun classMask(src: Bitmap): ClassMask? {
        val scale = INFER_SIDE / max(src.width, src.height).toFloat()
        val small = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                src, (src.width * scale).roundToInt().coerceAtLeast(1),
                (src.height * scale).roundToInt().coerceAtLeast(1), true
            )
        } else src
        val result = segmenter.segment(BitmapImageBuilder(small).build())
        val mask = result.categoryMask().orElse(null)
        if (mask == null) { if (small !== src) small.recycle(); return null }
        val mw = mask.width
        val mh = mask.height
        val buf: ByteBuffer = ByteBufferExtractor.extract(mask)
        buf.rewind()
        if (buf.remaining() < mw * mh) { if (small !== src) small.recycle(); return null }
        val ids = ByteArray(mw * mh)
        buf.get(ids, 0, ids.size)
        // Category 0 is background for the standard models; if 0 never appears, treat the most common value as background.
        val hist = IntArray(256)
        for (b in ids) hist[b.toInt() and 0xFF]++
        val bg = if (hist[0] > 0) 0 else (hist.indices.maxByOrNull { hist[it] } ?: 0)
        return ClassMask(ids, mw, mh, bg, small)
    }

    /**
     * [marks] = the user's paint (same shape as [src]) or null for "look at the whole picture".
     * With paint: crop around it (so the subject looks bigger to the model), keep the blobs of the classes the model saw
     * under the paint, and drop everything far outside the paint. If the model saw nothing there, use a colour split.
     * Finally the edge is sharpened using the picture's own colours.
     */
    fun cutout(src: Bitmap, marks: Bitmap? = null): Cutout? {
        var left = 0; var top = 0; var right = src.width; var bottom = src.height
        var mp: IntArray? = null
        var mw0 = 0
        var mh0 = 0
        if (marks != null) {
            mw0 = marks.width; mh0 = marks.height
            val pixels = IntArray(mw0 * mh0)
            marks.getPixels(pixels, 0, mw0, 0, 0, mw0, mh0)
            var minX = mw0; var minY = mh0; var maxX = -1; var maxY = -1
            for (y in 0 until mh0) for (x in 0 until mw0) {
                if ((pixels[y * mw0 + x] ushr 24) > 40) {
                    if (x < minX) minX = x; if (x > maxX) maxX = x
                    if (y < minY) minY = y; if (y > maxY) maxY = y
                }
            }
            if (maxX < 0) return null
            val sx = src.width / mw0.toFloat()
            val sy = src.height / mh0.toFloat()
            val x0 = minX * sx; val x1 = (maxX + 1) * sx
            val y0 = minY * sy; val y1 = (maxY + 1) * sy
            val pad = 0.15f * max(x1 - x0, y1 - y0)
            val minSide = 0.25f * max(src.width, src.height)
            val cx = (x0 + x1) / 2f; val cy = (y0 + y1) / 2f
            val halfW = max((x1 - x0) / 2f + pad, minSide / 2f)
            val halfH = max((y1 - y0) / 2f + pad, minSide / 2f)
            left = (cx - halfW).toInt().coerceAtLeast(0)
            top = (cy - halfH).toInt().coerceAtLeast(0)
            right = (cx + halfW).toInt().coerceAtMost(src.width)
            bottom = (cy + halfH).toInt().coerceAtMost(src.height)
            mp = pixels
        }
        val cw = right - left
        val ch = bottom - top
        if (cw < 16 || ch < 16) return null

        val crop = if (cw == src.width && ch == src.height) src else Bitmap.createBitmap(src, left, top, cw, ch)
        val m = classMask(crop)
        if (m == null) { if (crop !== src) crop.recycle(); return null }
        try {
            return finish(src, m, mp, mw0, mh0, left, top, cw, ch)
        } finally {
            if (m.image !== crop) m.image.recycle()
            if (crop !== src) crop.recycle()
        }
    }

    private fun finish(
        src: Bitmap, m: ClassMask, mp: IntArray?, mw0: Int, mh0: Int,
        left: Int, top: Int, cw: Int, ch: Int,
    ): Cutout? {
        val n = m.w * m.h
        val px = pixelsOf(m)

        // The paint, in the model's mask coordinates.
        var paint: BooleanArray? = null
        if (mp != null) {
            val sx = src.width / mw0.toFloat()
            val sy = src.height / mh0.toFloat()
            val p = BooleanArray(n)
            for (my in 0 until m.h) {
                val markY = (((top + (my + 0.5f) / m.h * ch) / sy).toInt()).coerceIn(0, mh0 - 1)
                for (mx in 0 until m.w) {
                    val markX = (((left + (mx + 0.5f) / m.w * cw) / sx).toInt()).coerceIn(0, mw0 - 1)
                    p[my * m.w + mx] = (mp[markY * mw0 + markX] ushr 24) > 40
                }
            }
            paint = p
        }
        // Search area = the paint plus a small margin. Nothing outside it can become subject.
        val allowed = if (paint != null) CutoutOps.boxDilate(paint, m.w, m.h, max(3, (0.03f * max(m.w, m.h)).roundToInt())) else null

        var region: BooleanArray? = null
        if (paint == null) {
            region = BooleanArray(n) { (m.ids[it].toInt() and 0xFF) != m.bg }
        } else {
            // Which classes did the model see under the paint?
            val hist = IntArray(256)
            var painted = 0
            for (i in 0 until n) if (paint[i]) {
                painted++
                val id = m.ids[i].toInt() and 0xFF
                if (id != m.bg) hist[id]++
            }
            val seen = hist.sum()
            if (painted > 0 && seen >= 0.15f * painted) {
                val keep = BooleanArray(256) { hist[it] >= 0.25f * seen }
                val candidates = BooleanArray(n) { keep[m.ids[it].toInt() and 0xFF] }
                val picked = CutoutOps.selectComponents(candidates, m.w, m.h, paint)
                for (i in 0 until n) if (!allowed!![i]) picked[i] = false
                region = picked
            }
        }
        // Don't trust a result that is nearly everything (or nearly nothing).
        if (region != null) {
            val frac = region.count { it } / n.toFloat()
            val minFrac = if (paint == null) 0.01f else 0.003f
            val maxFrac = if (paint == null) 0.90f else 0.85f
            if (frac < minFrac || frac > maxFrac) region = null
        }

        val result: BooleanArray
        if (region == null) {
            if (paint == null) return null                       // nothing found, nothing to fall back on
            result = CutoutOps.colorSegment(px, m.w, m.h, paint, allowed!!)   // the model saw nothing here
        } else {
            result = CutoutOps.refineWithColour(px, region, m.w, m.h)
            if (allowed != null) for (i in 0 until n) if (!allowed[i]) result[i] = false
        }

        var count = 0
        val hard = ByteArray(n)
        for (i in 0 until n) if (result[i]) { hard[i] = -1; count++ }
        if (count == 0) return null
        val alpha = CutoutOps.softenAlpha(hard, m.w, m.h)
        val coverage = count / n.toFloat() * (cw.toFloat() * ch) / (src.width.toFloat() * src.height)
        return CutoutCompose.compose(src, alpha, m.w, m.h, Rect(left, top, left + cw, top + ch), coverage)
    }

    private fun pixelsOf(m: ClassMask): IntArray {
        val img = if (m.image.width == m.w && m.image.height == m.h) m.image
                  else Bitmap.createScaledBitmap(m.image, m.w, m.h, true)
        val px = IntArray(m.w * m.h)
        img.getPixels(px, 0, m.w, 0, 0, m.w, m.h)
        if (img !== m.image) img.recycle()
        return px
    }

    override fun close() = segmenter.close()

    private companion object { const val INFER_SIDE = 1024 }
}
