package com.promaxx.wallpaper.live

import kotlin.math.max

/** Pure maths (no Android classes): a soft fade of a cutout's opacity toward its edge. */
object FeatherOps {
    /**
     * Fades the alpha channel [a] (w x h, 0..255) inward over about [radius] pixels, so the subject melts into the photo
     * instead of ending in a hard line. Pixels deep inside are untouched; the outside stays transparent.
     */
    fun feather(a: ByteArray, w: Int, h: Int, radius: Int): ByteArray {
        if (radius < 1) return a
        // Three whole-picture buffers in total, reused by both passes (it used to allocate a fresh pair per pass).
        var cur = IntArray(w * h) { a[it].toInt() and 255 }
        var other = IntArray(w * h)
        val tmp = IntArray(w * h)
        repeat(2) {                                           // two passes ~ a smooth bell-shaped blur
            boxBlur(cur, other, tmp, w, h, radius)
            val t = cur; cur = other; other = t
        }
        val out = ByteArray(w * h)
        for (i in out.indices) {
            val orig = a[i].toInt() and 255
            val u = ((cur[i] / 255f - LO) / (HI - LO)).coerceIn(0f, 1f)
            val soft = u * u * (3f - 2f * u)                       // smoothstep
            out[i] = minOf(orig, (soft * 255f + 0.5f).toInt()).toByte()
        }
        return out
    }

    private const val LO = 0.30f
    private const val HI = 0.92f

    /** Separable box blur from [src] into [out] (via [tmp]) with edge pixels repeated outward (a subject touching the border is not faded there). */
    private fun boxBlur(src: IntArray, out: IntArray, tmp: IntArray, w: Int, h: Int, r: Int) {
        val win = 2 * r + 1
        for (y in 0 until h) {
            val row = y * w
            var sum = 0
            for (k in -r..r) sum += src[row + k.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                tmp[row + x] = sum / win
                sum += src[row + (x + r + 1).coerceIn(0, w - 1)] - src[row + (x - r).coerceIn(0, w - 1)]
            }
        }
        for (x in 0 until w) {
            var sum = 0
            for (k in -r..r) sum += tmp[k.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                out[y * w + x] = sum / win
                sum += tmp[(y + r + 1).coerceIn(0, h - 1) * w + x] - tmp[(y - r).coerceIn(0, h - 1) * w + x]
            }
        }
    }

    /** Feather radius in pixels for a layer whose softness is [softness] (0..1) on a photo whose long side is [longSide] px. */
    fun radiusFor(softness: Float, longSide: Int): Int = max(0, (softness.coerceIn(0f, 1f) * 0.025f * longSide).toInt())
}
