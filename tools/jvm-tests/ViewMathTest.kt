import com.promaxx.wallpaper.live.ImageFit
import com.promaxx.wallpaper.live.ViewMath
import kotlin.math.abs
var fails = 0
fun check(n: String, ok: Boolean, x: String = "") { println((if (ok) "PASS " else "FAIL ") + n + " " + x); if (!ok) fails++ }
fun main() {
    val r = java.util.Random(3)
    var worstRound = 0f
    var coverOk = true
    var focalOk = true
    for (k in 0 until 20000) {
        val bw = 400 + r.nextInt(3000); val bh = 400 + r.nextInt(3000)          // any photo shape
        val w = 300f + r.nextInt(900); val h = w * (1.4f + r.nextFloat() * 1.2f) // any phone shape
        val fit = ImageFit(0.5f + r.nextFloat() * 7f, (r.nextFloat() - .5f) * 3f, (r.nextFloat() - .5f) * 3f)
        val c = ViewMath.clamp(fit, bw, bh, w, h)
        // 1. round trip: photo -> frame -> photo is the identity (this is what makes the brush land under the finger)
        val ix = r.nextFloat() * bw; val iy = r.nextFloat() * bh
        val f = ViewMath.imageToFrame(ix, iy, bw, bh, w, h, c)
        val back = ViewMath.frameToImage(f[0], f[1], bw, bh, w, h, c)
        worstRound = maxOf(worstRound, abs(back[0] - ix), abs(back[1] - iy))
        // 2. the photo covers the whole frame after clamping
        val tl = ViewMath.imageToFrame(0f, 0f, bw, bh, w, h, c); val br = ViewMath.imageToFrame(bw.toFloat(), bh.toFloat(), bw, bh, w, h, c)
        if (tl[0] > 0.01f || tl[1] > 0.01f || br[0] < w - 0.01f || br[1] < h - 0.01f) coverOk = false
        // 3. zooming around a point keeps the photo point under it (when not pushed against a limit)
        val fx = w * (0.3f + 0.4f * r.nextFloat()); val fy = h * (0.3f + 0.4f * r.nextFloat())
        val before = ViewMath.frameToImage(fx, fy, bw, bh, w, h, c)
        val z = ViewMath.zoomAround(c, c.zoom * (1f + r.nextFloat() * 0.5f), fx, fy, bw, bh, w, h)
        val after = ViewMath.frameToImage(fx, fy, bw, bh, w, h, z)
        val atLimit = abs(z.ox) > 0 && (abs(z.ox) == abs(ViewMath.clamp(ImageFit(z.zoom, 9f, 9f), bw, bh, w, h).ox) || abs(z.oy) == abs(ViewMath.clamp(ImageFit(z.zoom, 9f, 9f), bw, bh, w, h).oy))
        if (!atLimit && (abs(after[0] - before[0]) > 0.5f || abs(after[1] - before[1]) > 0.5f)) focalOk = false
    }
    check("round trip photo->frame->photo", worstRound < 0.05f, "worst error = %.5f photo px".format(worstRound))
    check("photo always covers the frame", coverOk)
    check("zoom keeps the point under the fingers", focalOk)
    // Before the first layout the frame or the photo has size 0: nothing may become NaN or infinite (it would be saved into the settings).
    var finite = true
    for (sz in listOf(0 to 0, 0 to 800, 800 to 0)) {
        val bw = sz.first; val bh = sz.second
        val fit = ImageFit(2f, 0.1f, 0.1f)
        val cl = ViewMath.clamp(fit, bw, bh, 0f, 0f)
        val zm = ViewMath.zoomAround(fit, 3f, 10f, 10f, bw, bh, 0f, 0f)
        val a = ViewMath.frameToImage(5f, 5f, bw, bh, 0f, 0f, fit)
        val b = ViewMath.imageToFrame(5f, 5f, bw, bh, 0f, 0f, fit)
        val all = listOf(cl.zoom, cl.ox, cl.oy, zm.zoom, zm.ox, zm.oy, a[0], a[1], b[0], b[1], ViewMath.scale(bw, bh, 0f, 0f, fit))
        if (all.any { !it.isFinite() }) finite = false
    }
    check("zero-size frame or photo gives finite numbers", finite)
    val bad = ViewMath.clamp(ImageFit(Float.NaN, Float.POSITIVE_INFINITY, Float.NaN), 1000, 800, 300f, 500f)
    check("NaN / infinite fit is repaired", bad.zoom.isFinite() && bad.ox.isFinite() && bad.oy.isFinite())
    println(if (fails == 0) "ALL PASSED" else "$fails FAILED")
}
