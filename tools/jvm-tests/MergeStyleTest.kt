import com.promaxx.wallpaper.live.*
var fails = 0
fun check(n: String, ok: Boolean, x: String = "") { println((if (ok) "PASS " else "FAIL ") + n + " " + x); if (!ok) fails++ }
fun main() {
    // merge geometry
    val u = MergeOps.union(listOf(MergeOps.Box(100, 50, 200, 300), MergeOps.Box(250, 20, 100, 100)))
    check("union box", u.x == 100 && u.y == 20 && u.w == 250 && u.h == 330, "${u.x},${u.y},${u.w},${u.h}")
    val one = MergeOps.union(listOf(MergeOps.Box(5, 6, 7, 8)))
    check("union of one", one.x == 5 && one.y == 6 && one.w == 7 && one.h == 8)
    // merged order: back to front, merged layer takes the frontmost merged slot
    val order = listOf("L1", "clock_f", "L2", "clock_h", "L3", "L4")
    check("merge L1+L3", MergeOps.mergedOrder(order, setOf("L1", "L3"), "L5") == listOf("clock_f", "L2", "clock_h", "L5", "L4"))
    check("merge adjacent L3+L4", MergeOps.mergedOrder(order, setOf("L3", "L4"), "L5") == listOf("L1", "clock_f", "L2", "clock_h", "L5"))
    check("nothing to merge = unchanged", MergeOps.mergedOrder(order, setOf("zzz"), "L5") == order)
    check("clean name", MergeOps.cleanName("  Dog  ", "x") == "Dog" && MergeOps.cleanName("   ", "Subject 1") == "Subject 1" && MergeOps.cleanName("a".repeat(40), "x").length == 24)
    // style ids from older versions
    val known = setOf("stack", "big", "an_classic", "an_numbers")
    check("known id kept", StyleIds.migrate("big", known) == "big")
    check("removed dials become the numbers dial", StyleIds.migrate("an_roman", known) == "an_numbers" && StyleIds.migrate("an_arabic", known) == "an_numbers")
    check("other removed styles fall back", StyleIds.migrate("neon", known) == "stack" && StyleIds.migrate("kufi", known) == "stack")
    println(if (fails == 0) "ALL PASSED" else "$fails FAILED")
}
