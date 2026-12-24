import com.promaxx.wallpaper.live.SnapOps

var fails = 0
fun check(n: String, ok: Boolean, x: String = "") { println((if (ok) "PASS " else "FAIL ") + n + " " + x); if (!ok) fails++ }

fun main() {
    check("0, 45, 90, 135, 180 and negatives snap exactly", listOf(0f, 45f, 90f, 135f, 180f, -45f, -90f, -180f, 360f, 405f).all { SnapOps.snapAngle(it) == it })
    check("close to a detent snaps to it", SnapOps.snapAngle(3.9f) == 0f && SnapOps.snapAngle(-3.9f) == 0f && SnapOps.snapAngle(48f) == 45f && SnapOps.snapAngle(86.5f) == 90f && SnapOps.snapAngle(176f) == 180f)
    check("just outside the tolerance does not snap", SnapOps.snapAngle(4.1f) == null && SnapOps.snapAngle(40.5f) == null && SnapOps.snapAngle(-4.1f) == null)
    check("halfway between detents never snaps", SnapOps.snapAngle(22.5f) == null && SnapOps.snapAngle(67.5f) == null)
    check("junk angles do not snap", SnapOps.snapAngle(Float.NaN) == null && SnapOps.snapAngle(Float.POSITIVE_INFINITY) == null && SnapOps.snapAngle(10f, 0f) == null)

    // A slow twist from 20 to 70 degrees: while the raw angle is within +-4 of 45 the shown value stays at 45 (that is the "pause").
    var shown45 = 0
    var raw = 20f
    var jumpedPastSmoothly = true
    var last = raw
    while (raw < 70f) {
        val v = SnapOps.snapAngle(raw) ?: raw
        if (v == 45f) shown45++
        if (v < last - 0.001f) jumpedPastSmoothly = false      // never moves backwards on its own
        last = v
        raw += 0.5f
    }
    check("a slow twist pauses on 45 for about 8 degrees of finger travel", shown45 in 14..18, "samples=$shown45")
    check("the shown angle never goes backwards while twisting forward", jumpedPastSmoothly)

    check("slider values snap to the nearest point in range", SnapOps.snapValue(0.52f, listOf(0f, 0.5f, 1f), 0.03f) == 0.5f && SnapOps.snapValue(0.01f, listOf(0f, 0.5f, 1f), 0.03f) == 0f && SnapOps.snapValue(0.99f, listOf(0f, 0.5f, 1f), 0.03f) == 1f)
    check("slider values away from the points stay free", SnapOps.snapValue(0.3f, listOf(0f, 0.5f, 1f), 0.03f) == null && SnapOps.snapValue(0.4f, emptyList(), 0.5f) == null)
    check("when two points are in range the closer one wins", SnapOps.snapValue(0.49f, listOf(0.48f, 0.5f), 0.05f) == 0.5f)
    check("slider tolerance is a small share of the length", SnapOps.sliderTolerance(0f, 100f) in 1f..4f && SnapOps.sliderTolerance(-180f, 180f) > SnapOps.sliderTolerance(0f, 1f))
    check("wrap keeps angles in -180..180", listOf(0f to 0f, 190f to -170f, -190f to 170f, 360f to 0f, 725f to 5f, -540f to -180f).all { (a, e) -> kotlin.math.abs(SnapOps.wrap(a) - e) < 0.001f || (kotlin.math.abs(e) == 180f && kotlin.math.abs(SnapOps.wrap(a)) == 180f) })
    println(if (fails == 0) "ALL PASSED" else "$fails FAILED")
}
