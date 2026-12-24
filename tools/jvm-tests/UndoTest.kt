import com.promaxx.wallpaper.live.Coalescer
import com.promaxx.wallpaper.live.FileOps
import com.promaxx.wallpaper.live.History
import java.io.File

var fails = 0
fun check(n: String, ok: Boolean, x: String = "") { println((if (ok) "PASS " else "FAIL ") + n + " " + x); if (!ok) fails++ }

fun main() {
    // The user changes a value 1 -> 2 -> 3. Each change records the state BEFORE it.
    val h = History<Int>(limit = 25)
    var state = 1
    fun change(to: Int) { h.record(state); state = to }
    fun undo(): Boolean { val p = h.undo(state) ?: return false; state = p; return true }
    fun redo(): Boolean { val n = h.redo(state) ?: return false; state = n; return true }

    check("nothing to undo or redo at the start", !h.canUndo && !h.canRedo && !undo() && !redo())
    change(2); change(3)
    check("two changes can be undone", h.canUndo && h.undoCount == 2)
    check("undo goes back one step at a time", undo() && state == 2 && undo() && state == 1 && !undo() && state == 1)
    check("redo walks forward again", h.canRedo && redo() && state == 2 && redo() && state == 3 && !redo() && state == 3)
    undo(); undo()
    change(9)
    check("a new change after undo clears what could be redone", state == 9 && !h.canRedo && !redo())
    check("and undo still returns to the state before it", undo() && state == 1)

    // limits
    val small = History<Int>(limit = 3)
    val dropped = ArrayList<Int>()
    for (i in 1..6) dropped += small.record(i)
    check("history keeps only the newest entries", small.undoCount == 3 && dropped == listOf(1, 2, 3), "dropped=$dropped")
    check("the entries that fell off are handed back for cleanup", small.undo(100) == 6 && small.undo(101) == 5 && small.undo(102) == 4 && small.undo(103) == null)
    val h2 = History<String>(5)
    h2.record("a"); h2.record("b"); h2.undo("c")
    check("a cleared redo list is handed back for cleanup", h2.record("d") == listOf("c"))
    check("clear returns everything it held", History<String>(5).also { it.record("x"); it.record("y"); it.undo("z") }.clear().toSet() == setOf("x", "z"))

    // coalescing
    val c = Coalescer(900)
    check("the first change starts a step", c.isNewStep("settings", 1000))
    check("fast changes of the same kind belong to that step", !c.isNewStep("settings", 1100) && !c.isNewStep("settings", 1900) && !c.isNewStep("settings", 2700))
    check("a pause starts a new step", c.isNewStep("settings", 3700))
    check("a different kind starts a new step", c.isNewStep("fit", 3800) && c.isNewStep("settings", 3900))
    check("reset makes the next change a step", !c.isNewStep("settings", 4000) && run { c.reset(); c.isNewStep("settings", 4100) })
    check("a clock that goes backwards starts a step", c.isNewStep("settings", 100))

    // atomic writes keep hard-linked copies intact (this is what lets Undo keep old pictures without copying them)
    val dir = File.createTempFile("undo", "d").also { it.delete(); it.mkdirs() }
    val file = File(dir, "layer.png")
    file.writeText("old picture")
    val snap = File(dir, "snapshot.png")
    val linked = try { java.nio.file.Files.createLink(snap.toPath(), file.toPath()); true } catch (e: Exception) { false }
    FileOps.writeAtomically(file) { it.write("new picture".toByteArray()) }
    check("atomic write replaces the file", file.readText() == "new picture" && !File(dir, "layer.png.tmp").exists())
    if (linked) check("a hard link to the old file still has the OLD content", snap.readText() == "old picture")
    else println("SKIP hard link test (not supported here)")
    val failing = try { FileOps.writeAtomically(file) { it.write("partial".toByteArray()); throw IllegalStateException("disk full") }; false } catch (e: IllegalStateException) { true }
    check("a failed write leaves the old file untouched and no temp file", failing && file.readText() == "new picture" && !File(dir, "layer.png.tmp").exists())

    println(if (fails == 0) "ALL PASSED" else "$fails FAILED")
}
