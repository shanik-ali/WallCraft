import com.promaxx.wallpaper.live.*
import java.io.File

var fails = 0
fun check(n: String, ok: Boolean, x: String = "") { println((if (ok) "PASS " else "FAIL ") + n + " " + x); if (!ok) fails++ }

fun main() {
    // ---- path safety ----
    check("plain names are safe", listOf("p1700000000000", "MyFont.ttf", "a b.ttf", "p1_ab12").all { PathSafe.isSafeName(it) })
    check("traversal and separators are refused", listOf("", ".", "..", "../x", "a/b", "a\\b", "..\\..\\x", "x/../y", "a..b", "\u0000", "f\nx").none { PathSafe.isSafeName(it) })
    check("a very long name is refused", !PathSafe.isSafeName("a".repeat(500)))
    val base = File.createTempFile("safe", "dir").also { it.delete(); it.mkdirs() }
    val ok = PathSafe.resolve(base, "font.ttf")
    check("a safe name resolves inside the folder", ok != null && ok.canonicalPath.startsWith(base.canonicalPath + File.separator))
    check("user:../../etc style keys are refused", listOf("../../etc/passwd", "..", "../escape").all { PathSafe.resolve(base, it) == null })
    // a symlink inside the folder pointing outside must not be followed out
    val outside = File.createTempFile("outside", ".txt")
    val link = File(base, "link.ttf")
    val linked = try { java.nio.file.Files.createSymbolicLink(link.toPath(), outside.toPath()); true } catch (e: Exception) { false }
    if (linked) check("a symlink that leaves the folder is refused", PathSafe.resolve(base, "link.ttf") == null)
    else println("SKIP symlink test (not supported here)")

    // ---- font header ----
    check("TrueType header accepted", FontCheck.looksLikeFont(byteArrayOf(0, 1, 0, 0, 9, 9)))
    check("OpenType (OTTO), true and ttcf accepted", listOf("OTTO", "true", "ttcf").all { FontCheck.looksLikeFont(it.toByteArray(Charsets.ISO_8859_1)) })
    check("png, zip, html and empty refused", listOf(byteArrayOf(-119, 80, 78, 71), "PK\u0003\u0004".toByteArray(), "<htm".toByteArray(), ByteArray(0), byteArrayOf(0, 1)).none { FontCheck.looksLikeFont(it) })
    check("font size cap is sensible", FontCheck.MAX_BYTES in (5L * 1024 * 1024)..(30L * 1024 * 1024))

    // ---- project ids ----
    val taken = HashSet<String>()
    var clash = false
    for (i in 0 until 3000) {
        val id = ProjectIds.next(taken, 1_700_000_000_000L)       // the same millisecond every time
        if (!taken.add(id)) clash = true
        if (!PathSafe.isSafeName(id)) clash = true
    }
    check("ids made in the same millisecond never clash and are safe names", !clash)

    // ---- download progress ----
    check("0..1 progress becomes percent", ProgressOps.percent(0f) == 0 && ProgressOps.percent(0.5f) == 50 && ProgressOps.percent(1f) == 100)
    check("0..100 progress stays percent", ProgressOps.percent(42f) == 42 && ProgressOps.percent(100f) == 100)
    check("junk progress is clamped", ProgressOps.percent(Float.NaN) == 0 && ProgressOps.percent(-3f) == 0 && ProgressOps.percent(900f) == 100)

    println(if (fails == 0) "ALL PASSED" else "$fails FAILED")
}
