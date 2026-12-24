import com.promaxx.wallpaper.live.CutoutOps
import kotlin.math.abs

fun rgb(r: Int, g: Int, b: Int) = (255 shl 24) or (r shl 16) or (g shl 8) or b
var fails = 0
fun check(name: String, ok: Boolean, extra: String = "") { println((if (ok) "PASS " else "FAIL ") + name + " " + extra); if (!ok) fails++ }

fun main() {
    val w = 400; val h = 600; val n = w * h

    // 1. dilate vs a naive version
    val rnd = java.util.Random(1)
    val m = BooleanArray(n) { rnd.nextInt(400) == 0 }
    val d = CutoutOps.boxDilate(m, w, h, 5)
    var bad = 0
    for (y in 0 until h step 7) for (x in 0 until w step 5) {
        var any = false
        for (yy in maxOf(0, y - 5)..minOf(h - 1, y + 5)) for (xx in maxOf(0, x - 5)..minOf(w - 1, x + 5)) if (m[yy * w + xx]) any = true
        if (any != d[y * w + x]) bad++
    }
    check("boxDilate matches naive", bad == 0, "mismatches=$bad")

    // 2. solid background: white background with a faint gradient; black body (triangle), thin 2px spike, a see-through hole, a separate small object
    val px = IntArray(n)
    for (y in 0 until h) for (x in 0 until w) { val g = 255 - y / 60; px[y * w + x] = rgb(g, g, g) }
    fun inBody(x: Int, y: Int): Boolean { if (y < 250) return false; val half = 140.0 * (y - 250) / 350.0; return abs(x - 200) <= half }
    for (y in 0 until h) for (x in 0 until w) if (inBody(x, y)) px[y * w + x] = rgb(20 + (x % 7), 20, 25)
    for (y in 190..250) for (x in 199..200) px[y * w + x] = rgb(10, 10, 10)
    for (y in 450..479) for (x in 190..219) px[y * w + x] = rgb(250, 250, 250)
    for (y in 60..120) for (x in 300..360) px[y * w + x] = rgb(30, 30, 30)

    val r = CutoutOps.solidAlpha(px, w, h, 0.35f, null)
    check("solid: found", r != null)
    if (r != null) {
        fun a(x: Int, y: Int) = r.alpha[y * w + x].toInt() and 255
        check("solid: body opaque", a(200, 500) == 255 && a(150, 580) == 255)
        var spikeOn = 0; for (y in 195..245) for (x in 199..200) if (a(x, y) >= 200) spikeOn++
        check("solid: thin spike kept", spikeOn >= 90, "on=$spikeOn of ${51 * 2}")
        check("solid: background clear", a(20, 20) == 0 && a(380, 300) == 0 && a(30, 590) == 0)
        check("solid: hole is see-through", a(204, 464) == 0)
        check("solid: separate object kept without paint", a(330, 90) == 255)
    }
    val paint = BooleanArray(n)
    for (y in 400..500) for (x in 180..220) paint[y * w + x] = true
    val r2 = CutoutOps.solidAlpha(px, w, h, 0.35f, paint)
    check("solid+paint: found", r2 != null)
    if (r2 != null) {
        fun a(x: Int, y: Int) = r2.alpha[y * w + x].toInt() and 255
        check("solid+paint: other object dropped", a(330, 90) == 0)
        check("solid+paint: body kept near paint", a(185, 420) == 255)
        check("solid+paint: far from paint dropped", a(200, 590) == 0 || a(100, 590) == 0)
    }
    val noisy = IntArray(n) { val v = rnd.nextInt(256); rgb(v, 255 - v, (v * 7) % 256) }
    check("solid: noisy edge rejected", CutoutOps.solidAlpha(noisy, w, h, 0.35f, null) == null)

    // 3. refine a rough (too fat) mask with the photo's colours
    val truth = BooleanArray(n) { inBody(it % w, it / w) }
    val fat = CutoutOps.boxDilate(truth, w, h, 7)
    fun iou(a: BooleanArray, b: BooleanArray): Double { var i = 0; var u = 0; for (k in 0 until n) { if (a[k] && b[k]) i++; if (a[k] || b[k]) u++ }; return i.toDouble() / u }
    val refined = CutoutOps.refineWithColour(px, fat, w, h)
    check("refine improves edge accuracy", iou(refined, truth) > iou(fat, truth), "IoU before=%.4f after=%.4f".format(iou(fat, truth), iou(refined, truth)))

    // 4. colour fallback
    val cpx = IntArray(n) { rgb(200, 60, 60) }
    val shape = BooleanArray(n) { val x = it % w; val y = it / w; (x - 200) * (x - 200) + (y - 300) * (y - 300) < 120 * 120 }
    for (i in 0 until n) if (shape[i]) cpx[i] = rgb(40, 90, 200)
    val cpaint = BooleanArray(n) { val x = it % w; val y = it / w; (x - 200) * (x - 200) + (y - 300) * (y - 300) < 40 * 40 }
    val seg = CutoutOps.colorSegment(cpx, w, h, cpaint, CutoutOps.boxDilate(cpaint, w, h, 120))
    check("colorSegment recovers the disc", iou(seg, shape) > 0.9, "IoU=%.3f".format(iou(seg, shape)))
    println(if (fails == 0) "ALL PASSED" else "$fails FAILED")
}
