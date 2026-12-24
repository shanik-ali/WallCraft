import com.promaxx.wallpaper.live.StrokeStack
import com.promaxx.wallpaper.live.TileOps

var failed = 0
fun check(name: String, ok: Boolean, extra: String = "") { println((if (ok) "PASS " else "FAIL ") + name + " " + extra); if (!ok) failed++ }

fun main() {
    // ---- tiles ----
    check("cols/rows round up", TileOps.cols(300) == 3 && TileOps.rows(128) == 1 && TileOps.cols(129) == 2 && TileOps.cols(0) == 0)
    check("one point touches one tile", TileOps.tilesFor(10f, 10f, 10f, 10f, 300, 300) == listOf(0))
    check("a rectangle across a tile border touches both", TileOps.tilesFor(120f, 10f, 140f, 20f, 300, 300) == listOf(0, 1))
    check("a rectangle over four tiles", TileOps.tilesFor(120f, 120f, 140f, 140f, 300, 300) == listOf(0, 1, 3, 4))
    check("exactly on a border pixel belongs to the next tile", TileOps.tilesFor(128f, 0f, 128f, 0f, 300, 300) == listOf(1))
    check("inverted corners work", TileOps.tilesFor(140f, 140f, 120f, 120f, 300, 300) == listOf(0, 1, 3, 4))
    check("clipped to the picture", TileOps.tilesFor(-50f, -50f, 1000f, 1000f, 300, 300) == (0..8).toList())
    check("fully outside gives nothing", TileOps.tilesFor(-50f, -50f, -1f, 20f, 300, 300).isEmpty() && TileOps.tilesFor(300f, 0f, 400f, 10f, 300, 300).isEmpty())
    check("NaN and zero size give nothing", TileOps.tilesFor(Float.NaN, 0f, 1f, 1f, 300, 300).isEmpty() && TileOps.tilesFor(0f, 0f, 1f, 1f, 0, 300).isEmpty())
    check("infinity is clipped, not a crash", TileOps.tilesFor(Float.NEGATIVE_INFINITY, 0f, Float.POSITIVE_INFINITY, 0f, 300, 300) == listOf(0, 1, 2))
    val last = TileOps.rectOf(8, 300, 300)!!
    check("edge tile is smaller", last.toList() == listOf(256, 256, 44, 44), last.toList().toString())
    check("tile rects cover the picture exactly once", (0 until 9).sumOf { TileOps.rectOf(it, 300, 300)!!.let { r -> r[2] * r[3] } } == 300 * 300)
    check("bad tile index", TileOps.rectOf(9, 300, 300) == null && TileOps.rectOf(-1, 300, 300) == null)

    // ---- stroke stack: Undo removes ONE stroke ----
    val s = StrokeStack<String>(maxWeight = 1000)
    check("starts empty", !s.canUndo && !s.canRedo && s.undo() == null && s.redo() == null)
    s.push("A", 10); s.push("B", 10); s.push("C", 10)
    check("three strokes", s.undoCount == 3)
    check("undo takes only the last stroke", s.undo() == "C" && s.undoCount == 2 && s.redoCount == 1)
    check("undo again takes the one before", s.undo() == "B" && s.undoCount == 1)
    check("redo brings back the most recently undone", s.redo() == "B" && s.undoCount == 2)
    val dropped = s.push("D", 10)
    check("a new stroke clears what could be redone and reports it", dropped == listOf("C") && !s.canRedo, dropped.toString())
    check("order after that is A B D", s.undo() == "D" && s.undo() == "B" && s.undo() == "A" && s.undo() == null)

    // ---- bounds ----
    val b = StrokeStack<Int>(maxWeight = 100, maxCount = 100)
    val drops = ArrayList<Int>()
    for (i in 1..5) drops.addAll(b.push(i, 40))
    check("memory budget drops the oldest", b.undoCount == 2 && drops == listOf(1, 2, 3), "count=${b.undoCount} dropped=$drops")
    val big = StrokeStack<Int>(maxWeight = 10)
    big.push(1, 500)
    check("the newest stroke is kept even if it is over budget", big.undoCount == 1 && big.undo() == 1)
    val cnt = StrokeStack<Int>(maxWeight = Long.MAX_VALUE, maxCount = 3)
    for (i in 1..6) cnt.push(i, 1)
    check("count limit", cnt.undoCount == 3 && cnt.undo() == 6)
    val neg = StrokeStack<Int>(maxWeight = 10)
    neg.push(1, -5); neg.push(2, -5)
    check("negative weight is treated as zero", neg.undoCount == 2)
    val all = b.clear()
    check("clear returns everything held", all.size == 2 && !b.canUndo && !b.canRedo)

    println(if (failed == 0) "ALL PASSED" else "$failed FAILED")
    if (failed != 0) System.exit(1)
}
