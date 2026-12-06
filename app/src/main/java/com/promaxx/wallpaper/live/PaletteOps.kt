package com.promaxx.wallpaper.live

import kotlin.math.max
import kotlin.math.min

/** Pure maths, no Android classes. */
object PaletteOps {
    private fun d2(a: Int, b: Int): Int {
        val dr = ((a shr 16) and 255) - ((b shr 16) and 255)
        val dg = ((a shr 8) and 255) - ((b shr 8) and 255)
        val db = (a and 255) - (b and 255)
        return dr * dr + dg * dg + db * db
    }

    /**
     * Picks up to [count] distinct colours that stand out in the picture (opaque ARGB ints).
     * Colourful areas are favoured over grey ones, and colours too close to an earlier pick are skipped.
     */
    fun dominant(px: IntArray, count: Int): List<Int> {
        val step = max(1, px.size / 40000)
        val n = IntArray(4096)
        val sr = LongArray(4096)
        val sg = LongArray(4096)
        val sb = LongArray(4096)
        var i = 0
        while (i < px.size) {
            val c = px[i]
            val r = (c shr 16) and 255
            val g = (c shr 8) and 255
            val b = c and 255
            val bin = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
            n[bin]++; sr[bin] += r.toLong(); sg[bin] += g.toLong(); sb[bin] += b.toLong()
            i += step
        }
        val scored = ArrayList<Pair<Int, Double>>()
        for (bin in 0 until 4096) {
            if (n[bin] == 0) continue
            val r = (sr[bin] / n[bin]).toInt()
            val g = (sg[bin] / n[bin]).toInt()
            val b = (sb[bin] / n[bin]).toInt()
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            val sat = if (mx == 0) 0.0 else (mx - mn).toDouble() / mx
            val color = (255 shl 24) or (r shl 16) or (g shl 8) or b
            scored.add(color to n[bin] * (0.4 + sat))
        }
        scored.sortByDescending { it.second }
        val out = ArrayList<Int>()
        for ((c, _) in scored) {
            if (out.size >= count) break
            if (out.none { d2(it, c) < 60 * 60 }) out.add(c)
        }
        return out
    }
}
