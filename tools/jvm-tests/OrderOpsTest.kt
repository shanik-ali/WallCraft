import com.promaxx.wallpaper.live.OrderOps

var fails = 0
fun check(n: String, ok: Boolean, x: String = "") { println((if (ok) "PASS " else "FAIL ") + n + " " + x); if (!ok) fails++ }

val clock = listOf("clock_f", "clock_h", "clock_m", "clock_d", "clock_t", "clock_t2", "clock_t3", "clock_t4", "clock_t5")
val captions = listOf("clock_t", "clock_t2", "clock_t3", "clock_t4", "clock_t5")
fun norm(order: List<String>, layers: List<String>) = OrderOps.normalize(order, layers, clock, "clock_f", captions)

fun main() {
    val full = listOf("L1", "clock_f", "clock_h", "clock_m", "clock_d", "clock_t", "clock_t2", "clock_t3", "clock_t4", "clock_t5", "L2")
    check("a complete order is unchanged", norm(full, listOf("L1", "L2")) == full)

    val old = listOf("L1", "clock_f", "clock_h", "clock_m", "clock_d", "clock_t", "L2")        // saved before extra captions existed
    val n = norm(old, listOf("L1", "L2"))
    check("old projects: new captions go right after the first caption, not on top of everything",
        n.indexOf("clock_t2") == n.indexOf("clock_t") + 1 && n.indexOf("clock_t3") == n.indexOf("clock_t2") + 1 && n.last() == "L2", n.toString())

    val legacy = norm(listOf("L1", "clock", "L2"), listOf("L1", "L2"))
    check("an old single 'clock' row becomes the separate parts in place", legacy.take(1) == listOf("L1") && legacy.takeLast(1) == listOf("L2") && legacy.containsAll(clock) && legacy.size == 11, legacy.toString())

    val noFace = norm(listOf("L1", "clock_h", "clock_m", "clock_d", "clock_t"), listOf("L1"))
    check("a missing dial goes behind the other clock parts", noFace.indexOf("clock_f") < noFace.indexOf("clock_h") && noFace.indexOf("clock_f") > noFace.indexOf("L1"), noFace.toString())

    val dirty = norm(listOf("ghost", "L1", "L1", "clock_h", "clock_h"), listOf("L1", "L2"))
    check("unknown ids and duplicates are removed, missing layers added", "ghost" !in dirty && dirty.count { it == "L1" } == 1 && dirty.count { it == "clock_h" } == 1 && "L2" in dirty)
    check("the result always holds every layer and clock part exactly once", (dirty.toSet() == (clock + listOf("L1", "L2")).toSet()) && dirty.size == dirty.toSet().size)

    val empty = norm(emptyList(), emptyList())
    check("an empty order is filled with the clock parts", empty.toSet() == clock.toSet() && empty.size == clock.size)

    // ---- moving a row ----
    val o = listOf("A", "x1", "x2", "B", "C")
    check("move up steps over unused ids", OrderOps.move(o, "A", +1, setOf("x1", "x2")) == listOf("x1", "x2", "B", "A", "C"))
    check("move down steps over unused ids", OrderOps.move(o, "B", -1, setOf("x1", "x2")) == listOf("B", "A", "x1", "x2", "C"))
    check("move up one step with nothing to skip", OrderOps.move(listOf("A", "B", "C"), "A", +1) == listOf("B", "A", "C"))
    check("the front row cannot move further forward", OrderOps.move(listOf("A", "B"), "B", +1) == listOf("A", "B"))
    check("the back row cannot move further back", OrderOps.move(listOf("A", "B"), "A", -1) == listOf("A", "B"))
    check("a row with only unused ids ahead stays put", OrderOps.move(listOf("A", "x"), "A", +1, setOf("x")) == listOf("A", "x"))
    check("moving keeps every id exactly once", OrderOps.move(o, "C", -1, setOf("x1")).sorted() == o.sorted())
    check("unknown id changes nothing", OrderOps.move(o, "ghost", +1) == o)

    println(if (fails == 0) "ALL PASSED" else "$fails FAILED")
}
