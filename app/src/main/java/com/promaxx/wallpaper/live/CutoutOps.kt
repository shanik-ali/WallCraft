package com.promaxx.wallpaper.live

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

class Labels(val ids: IntArray, val sizes: IntArray)

/** [alpha] is 0..255 per pixel (soft on the edges); [count] = pixels that are subject. */
class SolidResult(val alpha: ByteArray, val count: Int)

/**
 * Pure image maths with no Android classes, so it can be tested on a plain JVM.
 * Pixels are ARGB ints; masks are BooleanArrays of width*height.
 */
object CutoutOps {

    fun dist2(c: Int, r: Int, g: Int, b: Int): Int {
        val dr = ((c shr 16) and 255) - r
        val dg = ((c shr 8) and 255) - g
        val db = (c and 255) - b
        return dr * dr + dg * dg + db * db
    }

    /** 16 levels per channel -> 4096 colour buckets. */
    private fun bin(c: Int) = (((c shr 20) and 15) shl 8) or (((c shr 12) and 15) shl 4) or ((c shr 4) and 15)

    /** Grow a mask by [r] pixels in every direction (square), in O(pixels). */
    fun boxDilate(mask: BooleanArray, w: Int, h: Int, r: Int): BooleanArray {
        if (r <= 0) return mask.copyOf()
        val pre = IntArray(max(w, h) + 1)
        val tmp = BooleanArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) pre[x + 1] = pre[x] + (if (mask[row + x]) 1 else 0)
            for (x in 0 until w) tmp[row + x] = pre[min(w, x + r + 1)] - pre[max(0, x - r)] > 0
        }
        val out = BooleanArray(w * h)
        for (x in 0 until w) {
            for (y in 0 until h) pre[y + 1] = pre[y] + (if (tmp[y * w + x]) 1 else 0)
            for (y in 0 until h) out[y * w + x] = pre[min(h, y + r + 1)] - pre[max(0, y - r)] > 0
        }
        return out
    }

    /** Shrink a mask by [r] pixels. */
    fun boxErode(mask: BooleanArray, w: Int, h: Int, r: Int): BooleanArray {
        val d = boxDilate(BooleanArray(w * h) { !mask[it] }, w, h, r)
        return BooleanArray(w * h) { !d[it] }
    }

    /** Connected blobs of a mask (8-neighbour). ids[i] = blob number or -1. */
    fun label(mask: BooleanArray, w: Int, h: Int): Labels {
        val ids = IntArray(w * h) { -1 }
        val queue = IntArray(w * h)
        val sizes = ArrayList<Int>()
        for (s in 0 until w * h) {
            if (!mask[s] || ids[s] >= 0) continue
            val id = sizes.size
            var head = 0
            var tail = 0
            ids[s] = id; queue[tail++] = s
            while (head < tail) {
                val i = queue[head++]
                val x = i % w
                val y = i / w
                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny < 0 || ny >= h) continue
                    for (dx in -1..1) {
                        val nx = x + dx
                        if (nx < 0 || nx >= w || (dx == 0 && dy == 0)) continue
                        val j = ny * w + nx
                        if (mask[j] && ids[j] < 0) { ids[j] = id; queue[tail++] = j }
                    }
                }
            }
            sizes.add(tail)
        }
        return Labels(ids, sizes.toIntArray())
    }

    /**
     * Keep the blobs the paint points at (a blob counts if the paint overlaps it by at least 3% of the paint),
     * or, with no paint, every sizeable blob (at least 2% of the biggest, so detached parts like a sword tip stay but specks go).
     */
    fun selectComponents(mask: BooleanArray, w: Int, h: Int, paint: BooleanArray?): BooleanArray {
        val lab = label(mask, w, h)
        if (lab.sizes.isEmpty()) return BooleanArray(w * h)
        val keep = BooleanArray(lab.sizes.size)
        if (paint != null) {
            val overlap = IntArray(lab.sizes.size)
            var paintN = 0
            for (i in 0 until w * h) if (paint[i]) { paintN++; val id = lab.ids[i]; if (id >= 0) overlap[id]++ }
            val need = max(1, (0.03f * paintN).toInt())
            for (k in keep.indices) keep[k] = overlap[k] >= need
        } else {
            val big = lab.sizes.max()
            for (k in keep.indices) keep[k] = lab.sizes[k] >= max(30f, 0.02f * big)
        }
        return BooleanArray(w * h) { lab.ids[it] >= 0 && keep[lab.ids[it]] }
    }

    /**
     * Picture whose edge is one colour: learn that colour from the edge, grow it inward (following gentle gradients),
     * and call what it cannot reach the subject. [paint] only narrows the search: blobs it points at are kept and
     * anything far outside it is dropped. Returns null if the edge is not mostly one colour or the result is implausible.
     */
    fun solidAlpha(px: IntArray, w: Int, h: Int, tolerance: Float, paint: BooleanArray?): SolidResult? {
        val n = w * h
        val t = max(2, (min(w, h) * 0.012f).roundToInt())
        val ring = IntArray(min(n, 2 * t * (w + h) + 16))
        var ringCount = 0
        for (y in 0 until h) for (x in 0 until w) {
            if (x < t || y < t || x >= w - t || y >= h - t) {
                val i = y * w + x
                if (paint == null || !paint[i]) ring[ringCount++] = i
            }
        }
        if (ringCount < 20) return null
        fun median(shift: Int): Int {
            val a = IntArray(ringCount) { (px[ring[it]] shr shift) and 255 }
            a.sort()
            return a[ringCount / 2]
        }
        val mr = median(16)
        val mg = median(8)
        val mb = median(0)

        val global = 8f + tolerance * 100f     // how far from the background colour still counts as background
        val step = 6f + tolerance * 30f        // how fast the colour may change pixel to pixel (gradients)
        val g2 = (global * global).toInt()
        val s2 = (step * step).toInt()

        var near = 0
        for (k in 0 until ringCount) if (dist2(px[ring[k]], mr, mg, mb) <= g2) near++
        if (near < 0.55f * ringCount) return null

        // Grow the background inward from the edge.
        val isBg = BooleanArray(n)
        val queue = IntArray(n)
        var head = 0
        var tail = 0
        for (k in 0 until ringCount) {
            val i = ring[k]
            if (!isBg[i] && dist2(px[i], mr, mg, mb) <= g2) { isBg[i] = true; queue[tail++] = i }
        }
        val dx = intArrayOf(1, -1, 0, 0)
        val dy = intArrayOf(0, 0, 1, -1)
        while (head < tail) {
            val i = queue[head++]
            val x = i % w
            val y = i / w
            val ci = px[i]
            for (k in 0 until 4) {
                val nx = x + dx[k]
                val ny = y + dy[k]
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue
                val j = ny * w + nx
                if (isBg[j]) continue
                val cj = px[j]
                if (dist2(cj, mr, mg, mb) > g2) continue
                if (dist2(cj, (ci shr 16) and 255, (ci shr 8) and 255, ci and 255) > s2) continue
                isBg[j] = true
                queue[tail++] = j
            }
        }

        // Big background-coloured pockets the flood could not reach are see-through holes (e.g. between arm and body).
        val pocket = BooleanArray(n) { !isBg[it] && dist2(px[it], mr, mg, mb) <= g2 }
        val pl = label(pocket, w, h)
        val minHole = max(50, (0.002f * n).toInt())
        for (i in 0 until n) { val id = pl.ids[i]; if (id >= 0 && pl.sizes[id] >= minHole) isBg[i] = true }

        val selected = selectComponents(BooleanArray(n) { !isBg[it] }, w, h, paint)
        val allowed = if (paint != null) boxDilate(paint, w, h, max(3, (0.03f * max(w, h)).roundToInt())) else null

        // Alpha: solid inside; soft on the 1-pixel edge so there is no hard halo.
        val alpha = ByteArray(n)
        var count = 0
        for (i in 0 until n) {
            if (!selected[i] || (allowed != null && !allowed[i])) continue
            val x = i % w
            val y = i / w
            var edge = false
            loop@ for (ddy in -1..1) {
                val ny = y + ddy
                if (ny < 0 || ny >= h) continue
                for (ddx in -1..1) {
                    val nx = x + ddx
                    if (nx < 0 || nx >= w) continue
                    if (isBg[ny * w + nx]) { edge = true; break@loop }
                }
            }
            var a = 255
            if (edge) {
                val d = sqrt(dist2(px[i], mr, mg, mb).toFloat())
                a = ((d / (3f * global)).coerceIn(0.2f, 1f) * 255f).toInt()
            }
            alpha[i] = a.toByte()
            count++
        }
        val coverage = count / n.toFloat()
        val minCoverage = if (paint != null) 0.002f else 0.02f
        if (coverage < minCoverage || coverage > 0.92f) return null
        return SolidResult(alpha, count)
    }

    /**
     * Sharpen a rough mask (e.g. from the AI model). The mask edge becomes a band; inside the band each pixel goes to
     * whichever side (subject colours vs background colours, learned from outside the band) it looks more like.
     */
    fun refineWithColour(px: IntArray, region: BooleanArray, w: Int, h: Int): BooleanArray {
        val n = w * h
        val r = max(2, (0.012f * max(w, h)).roundToInt())
        val maybe = boxDilate(region, w, h, r)
        val sure = boxErode(region, w, h, r)
        val bins = IntArray(n) { bin(px[it]) }
        val fgH = FloatArray(4096) { 1f }
        val bgH = FloatArray(4096) { 1f }
        var fgN = 4096f
        var bgN = 4096f
        for (i in 0 until n) {
            if (sure[i]) { fgH[bins[i]]++; fgN++ } else if (!maybe[i]) { bgH[bins[i]]++; bgN++ }
        }
        if (fgN < 4096f + 50f || bgN < 4096f + 50f) return region
        return BooleanArray(n) { sure[it] || (maybe[it] && fgH[bins[it]] / fgN > bgH[bins[it]] / bgN) }
    }

    /**
     * Fallback when the AI model does not recognise the subject: learn the colours under the paint (subject) and along
     * the edge of the picture (background), label pixels by which they look more like, keep the blob the paint points at.
     */
    fun colorSegment(px: IntArray, w: Int, h: Int, paint: BooleanArray, allowed: BooleanArray): BooleanArray {
        val n = w * h
        val bins = IntArray(n) { bin(px[it]) }
        val ring = BooleanArray(n)
        for (y in 0 until h) for (x in 0 until w) {
            if (x < 3 || y < 3 || x >= w - 3 || y >= h - 3) ring[y * w + x] = !paint[y * w + x]
        }
        var label = paint.copyOf()
        var last = BooleanArray(n)
        for (iter in 0 until 4) {
            val fgH = FloatArray(4096) { 1f }
            val bgH = FloatArray(4096) { 1f }
            var fgN = 4096f
            var bgN = 4096f
            for (i in 0 until n) {
                val isFg = if (iter == 0) paint[i] else label[i]
                val isBg = if (iter == 0) ring[i] else !label[i]
                if (isFg) { fgH[bins[i]]++; fgN++ } else if (isBg) { bgH[bins[i]]++; bgN++ }
            }
            val raw = BooleanArray(n) { !ring[it] && allowed[it] && fgH[bins[it]] / fgN > bgH[bins[it]] / bgN }
            last = smoothMajority(raw, w, h)
            label = BooleanArray(n) { paint[it] || last[it] }   // the paint stays a seed while learning
        }
        return selectComponents(BooleanArray(n) { last[it] && allowed[it] }, w, h, paint)
    }

    /** Majority filter (twice): removes specks and fills pinholes. */
    fun smoothMajority(src: BooleanArray, w: Int, h: Int): BooleanArray {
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

    /** 3x3 blur of an alpha channel: turns a hard 0/255 mask into one with soft edges. */
    fun softenAlpha(a: ByteArray, w: Int, h: Int): ByteArray {
        val out = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var sum = 0
            var total = 0
            for (dy in -1..1) for (dx in -1..1) {
                val nx = x + dx
                val ny = y + dy
                if (nx in 0 until w && ny in 0 until h) { sum += a[ny * w + nx].toInt() and 255; total++ }
            }
            out[y * w + x] = (sum / total).toByte()
        }
        return out
    }
}
