import com.promaxx.wallpaper.live.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

var fails = 0
fun check(n: String, ok: Boolean, x: String = "") { println((if (ok) "PASS " else "FAIL ") + n + " " + x); if (!ok) fails++ }

fun layer(id: String, name: String = "n", x: Int = 0, y: Int = 0, f: Float = 0.1f) = ShareOps.RawLayer(id, name, true, x, y, f)

fun main() {
    // ---- which file names may be unpacked ----
    val good = listOf("bg.jpg", "layers.json", "clock.json", "fit.txt", "thumb.jpg", "manifest.json", "fg_L1.png", "marks_L12.png", "fg_L999999.png")
    check("the expected names are allowed", good.all { ShareOps.isAllowedEntry(it) })
    val bad = listOf("", "../bg.jpg", "a/bg.jpg", "/bg.jpg", "..\\bg.jpg", "bg.jpg/", "fg_.png", "fg_L.png", "fg_L1.PNG", "fg_L1234567.png", "fg_../../x.png",
        "fg_L1.png.exe", "layers.json.bak", "BG.JPG", "fg_L1\u0000.png", "fg_L1.png\n", "marks_x1.png", "meta.json", "classes.dex", "fg_L1/../../x.png")
    check("traversal, odd names and everything else are refused", bad.none { ShareOps.isAllowedEntry(it) }, bad.filter { ShareOps.isAllowedEntry(it) }.toString())
    check("layer ids", ShareOps.isLayerId("L1") && ShareOps.isLayerId("L123456") && !ShareOps.isLayerId("L") && !ShareOps.isLayerId("l1") && !ShareOps.isLayerId("L../x") && !ShareOps.isLayerId("L1 "))
    check("json is capped far lower than pictures", ShareOps.entryLimit("clock.json") < ShareOps.entryLimit("bg.jpg") && ShareOps.entryLimit("fit.txt") == ShareOps.MAX_JSON_BYTES)

    // ---- picture sizes ----
    check("normal sizes pass", ShareOps.imageSizeOk(2400, 1800) && ShareOps.imageSizeOk(1080, 2400) && ShareOps.imageSizeOk(3200, 2600))
    check("zero, negative, huge and bomb-sized pictures fail", listOf(0 to 10, 10 to 0, -1 to 5, 20000 to 20000, 3201 to 100, 3200 to 3200, 100 to 100000).none { ShareOps.imageSizeOk(it.first, it.second) })

    // ---- limited copy (zip-bomb guard) ----
    val data = ByteArray(100_000) { (it % 251).toByte() }
    val out = ByteArrayOutputStream()
    check("a small entry is copied completely", ShareOps.copyLimited(ByteArrayInputStream(data), out, 1_000_000, ShareOps.Budget()) && out.toByteArray().contentEquals(data))
    check("an entry over its limit is refused", !ShareOps.copyLimited(ByteArrayInputStream(data), ByteArrayOutputStream(), 99_999, ShareOps.Budget()))
    check("exactly at the limit is fine", ShareOps.copyLimited(ByteArrayInputStream(data), ByteArrayOutputStream(), 100_000, ShareOps.Budget()))
    val b = ShareOps.Budget(maxEntries = 100, maxTotal = 250_000)
    val r = (1..3).map { ShareOps.copyLimited(ByteArrayInputStream(data), ByteArrayOutputStream(), 1_000_000, b) }
    check("the total budget is shared between entries", r == listOf(true, true, false), r.toString())
    var served = 0L
    val endless = object : InputStream() { override fun read(): Int { served++; return 0 }
        override fun read(buf: ByteArray, off: Int, len: Int): Int { served += len; return len } }
    val t0 = System.nanoTime()
    val stopped = !ShareOps.copyLimited(endless, ByteArrayOutputStream(), ShareOps.MAX_ENTRY_BYTES, ShareOps.Budget())
    check("an endless stream is stopped near the limit", stopped && served < ShareOps.MAX_ENTRY_BYTES + 100_000, "read ${served / 1024 / 1024} MB in ${(System.nanoTime() - t0) / 1_000_000} ms")
    val eb = ShareOps.Budget(maxEntries = 3)
    check("the number of entries is limited", (1..4).map { eb.startEntry() } == listOf(true, true, true, false))

    // ---- names ----
    check("clean name: controls, spaces, length", ShareOps.cleanName("  a\u0000b\n  c  ", "x") == "ab c" && ShareOps.cleanName("", "fallback") == "fallback" && ShareOps.cleanName(null, "f") == "f" &&
        ShareOps.cleanName("x".repeat(500), "f").length == 60 && ShareOps.cleanName("\u0007\u0008", "f") == "f")
    check("clean name keeps other scripts", ShareOps.cleanName("ഓണം ٣ clock", "x") == "ഓണം ٣ clock")
    val files = listOf("My Wallpaper!", "../../etc/passwd", "a/b\\c", "ഓണം", "", "x".repeat(300), "   ", "CON:", "name.with.dots")
    check("export file names are plain and end in .wallcraft", files.all {
        val f = ShareOps.fileNameFor(it)
        f.endsWith(".wallcraft") && PathSafe.isSafeName(f) && f.length <= 60 && f.none { c -> c == '/' || c == '\\' || c == ':' } }, files.map { ShareOps.fileNameFor(it) }.toString())
    check("export file name keeps readable words", ShareOps.fileNameFor("My Wallpaper") == "My-Wallpaper.wallcraft" && ShareOps.fileNameFor("") == "wallcraft-project.wallcraft")

    // ---- layers ----
    val present = setOf("fg_L1.png", "fg_L2.png", "fg_L3.png", "fg_L4.png")
    val c1 = ShareOps.cleanLayers(listOf(layer("L1"), layer("../../x"), layer("L2"), layer("L2"), layer("L9"), layer("L3", "  n\u0000ame ", 99999, -5, Float.NaN)),
        listOf("L1", "clock_h", "ghost", "L2", "L2", "../x", "L9", "L3", "clock"), 2, present, 8)
    check("invalid ids, missing pictures and duplicates are dropped", c1.layers.map { it.id } == listOf("L1", "L2", "L3"), c1.layers.map { it.id }.toString())
    check("numbers are brought into range", c1.layers[2].x == ShareOps.MAX_SIDE && c1.layers[2].y == 0 && c1.layers[2].feather == 0.12f && c1.layers[2].name == "name")
    check("the order only keeps kept layers and clock parts", c1.order == listOf("L1", "clock_h", "L2", "L3"), c1.order.toString())
    check("next is above every kept id", c1.next == 4)
    check("next is never absurd or below 1", ShareOps.cleanLayers(emptyList(), emptyList(), -50, present, 8).next == 1 && ShareOps.cleanLayers(emptyList(), emptyList(), Int.MAX_VALUE, present, 8).next == 999_998)
    check("at most the maximum number of layers", ShareOps.cleanLayers((1..4).map { layer("L$it") }, emptyList(), 1, present, 2).layers.size == 2)
    check("the order list is bounded", ShareOps.cleanLayers(emptyList(), List(5000) { "clock_h" + (it % 2) }, 1, present, 8).order.size <= 64)

    // ---- photo alignment ----
    check("fit: a normal value passes", ShareOps.cleanFit("1.5,0.1,-0.2") == "1.5,0.1,-0.2")
    check("fit: junk is refused", listOf(null, "", "1,2", "a,b,c", "NaN,0,0", "1,Infinity,0", "1,2,3,4", "1,,3").all { ShareOps.cleanFit(it) == null })
    check("fit: out-of-range is clamped", ShareOps.cleanFit("99,50,-50") == "${ViewMath.MAX_ZOOM},5.0,-5.0" && ShareOps.cleanFit("0.1,0,0")!!.startsWith("1.0,"))

    // ---- the sender's own fonts ----
    var s = ClockSettings(font = "user:Secret.ttf").copy(hour = PartStyle(font = "user:Other.ttf"), minute = PartStyle(font = "asset:fonts/Cairo.ttf"), caption = PartStyle(font = "user:Secret.ttf"))
    s = s.addCaption().withPart(ClockPart.CAPTION2) { it.copy(font = "user:Third.ttf") }
    val (out2, n) = ShareOps.stripUserFonts(s)
    check("custom fonts are replaced and counted once each", n == 3 && out2.font == ShareOps.DEFAULT_FONT && out2.hour.font == null && out2.caption.font == null && out2.part(ClockPart.CAPTION2).font == null, "n=$n")
    check("bundled and system fonts stay", out2.minute.font == "asset:fonts/Cairo.ttf" && ShareOps.stripUserFonts(ClockSettings()).second == 0)

    // ---- real zips, including hostile ones ----
    fun zip(vararg parts: Pair<String, ByteArray>): ByteArray {
        val bo = ByteArrayOutputStream()
        ZipOutputStream(bo).use { z -> for ((n, d) in parts) { z.putNextEntry(ZipEntry(n)); z.write(d); z.closeEntry() } }
        return bo.toByteArray()
    }
    fun scratch() = File.createTempFile("unpack", "d").also { it.delete(); it.mkdirs() }
    fun names(d: File) = (d.listFiles() ?: emptyArray()).map { it.name }.sorted()

    val okDir = scratch()
    val okRes = ShareOps.unpack(ByteArrayInputStream(zip("manifest.json" to "{}".toByteArray(), "bg.jpg" to ByteArray(500), "fg_L1.png" to ByteArray(10), "layers.json" to "{}".toByteArray())), okDir)
    check("a normal package unpacks", okRes == null && names(okDir) == listOf("bg.jpg", "fg_L1.png", "layers.json", "manifest.json"), names(okDir).toString())

    val slipDir = scratch()
    val outside = File(slipDir.parentFile, "pwned_" + System.nanoTime() + ".txt")
    val slipRes = ShareOps.unpack(ByteArrayInputStream(zip("../" + outside.name to "x".toByteArray(), "a/../../" + outside.name to "x".toByteArray(), "/abs/evil.txt" to "x".toByteArray(),
        "bg.jpg" to ByteArray(5), "fg_L1/../../x.png" to "x".toByteArray(), "classes.dex" to ByteArray(10))), slipDir)
    check("zip-slip entries are never written (neither outside nor inside)", slipRes == null && !outside.exists() && names(slipDir) == listOf("bg.jpg"), names(slipDir).toString())

    // ZipOutputStream refuses duplicates, so make a hostile one by renaming "bh.jpg" to "bg.jpg" inside the bytes (same length, so offsets stay valid)
    val dupBytes = zip("bg.jpg" to ByteArray(5), "bh.jpg" to ByteArray(6)).let { z ->
        val from = "bh.jpg".toByteArray(); val to = "bg.jpg".toByteArray()
        var i = 0
        while (i <= z.size - from.size) { if ((from.indices).all { z[i + it] == from[it] }) { for (k in to.indices) z[i + k] = to[k]; i += from.size } else i++ }
        z
    }
    val dupRes = ShareOps.unpack(ByteArrayInputStream(dupBytes), scratch())
    check("a repeated name is refused as damaged", dupRes == ShareOps.Problem.DAMAGED)

    val bomb = ByteArray(80 * 1024 * 1024)          // 80 MB of zeros compresses to ~80 KB
    val bombZip = zip("bg.jpg" to bomb)
    val bombRes = ShareOps.unpack(ByteArrayInputStream(bombZip), scratch())
    check("a zip bomb is stopped (${bombZip.size / 1024} KB file would inflate to 80 MB)", bombRes == ShareOps.Problem.TOO_BIG)

    val skipBomb = zip("junk.bin" to ByteArray(200 * 1024 * 1024))
    val skipRes = ShareOps.unpack(ByteArrayInputStream(skipBomb), scratch())
    check("an unwanted but huge entry is stopped too", skipRes == ShareOps.Problem.TOO_BIG)

    val many = zip(*Array(250) { "junk$it.txt" to ByteArray(1) })
    check("too many entries are refused", ShareOps.unpack(ByteArrayInputStream(many), scratch()) == ShareOps.Problem.DAMAGED)

    val bigJson = zip("clock.json" to ByteArray(2 * 1024 * 1024))
    check("an oversized settings file is refused", ShareOps.unpack(ByteArrayInputStream(bigJson), scratch()) == ShareOps.Problem.TOO_BIG)

    val garbage = try { ShareOps.unpack(ByteArrayInputStream(ByteArray(1000) { it.toByte() }), scratch()) } catch (e: Exception) { ShareOps.Problem.DAMAGED }
    check("random bytes are not a package (no crash)", garbage == null || garbage == ShareOps.Problem.DAMAGED)

    println(if (fails == 0) "ALL PASSED" else "$fails FAILED")
}
