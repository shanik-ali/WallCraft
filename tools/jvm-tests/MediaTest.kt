import com.promaxx.wallpaper.live.MediaOps
import com.promaxx.wallpaper.live.MediaOps.Kind

var failed = 0
fun check(name: String, ok: Boolean, extra: String = "") { println((if (ok) "PASS " else "FAIL ") + name + " " + extra); if (!ok) failed++ }
fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
fun ascii(s: String, size: Int = 16) = ByteArray(size).also { s.toByteArray().copyInto(it) }

fun main() {
    check("gif header", MediaOps.sniff(ascii("GIF89a")) == Kind.GIF && MediaOps.sniff(ascii("GIF87a")) == Kind.GIF)
    val webp = ByteArray(16); "RIFF".toByteArray().copyInto(webp); "WEBP".toByteArray().copyInto(webp, 8)
    check("webp header", MediaOps.sniff(webp) == Kind.WEBP)
    val mp4 = ByteArray(16); "ftypisom".toByteArray().copyInto(mp4, 4)
    check("mp4 header", MediaOps.sniff(mp4) == Kind.VIDEO)
    check("webm header", MediaOps.sniff(b(0x1A, 0x45, 0xDF, 0xA3, 0, 0, 0, 0)) == Kind.VIDEO)
    check("wav is not a webp", MediaOps.sniff(ascii("RIFF....WAVEfmt ")) == null)
    check("png / jpeg / text / empty are not animations", MediaOps.sniff(b(0x89, 0x50, 0x4E, 0x47, 0, 0, 0, 0, 0, 0, 0, 0)) == null && MediaOps.sniff(b(0xFF, 0xD8, 0xFF, 0xE0, 0, 0, 0, 0, 0, 0, 0, 0)) == null && MediaOps.sniff(ascii("hello world")) == null && MediaOps.sniff(ByteArray(0)) == null)
    check("short header never crashes", MediaOps.sniff(b(1)) == null && MediaOps.sniff(b(0x47, 0x49)) == null)

    check("names", MediaOps.isMediaName("bgmedia.gif") && MediaOps.isMediaName("bgmedia.mp4") && !MediaOps.isMediaName("bg.jpg") && !MediaOps.isMediaName("../bgmedia.gif") && MediaOps.kindOfName("bgmedia.webp") == Kind.WEBP)
    check("a normal clip is fine", MediaOps.problem(Kind.VIDEO, 8L shl 20, 10_000, 1080, 1920) == null)
    check("a 30 second clip is the limit", MediaOps.problem(Kind.VIDEO, 8L shl 20, 30_000, 1080, 1920) == null && MediaOps.problem(Kind.VIDEO, 8L shl 20, 30_001, 1080, 1920) != null)
    check("too big video", MediaOps.problem(Kind.VIDEO, 61L shl 20, 10_000, 1080, 1920) != null)
    check("unreadable video", MediaOps.problem(Kind.VIDEO, 8L shl 20, 0, 1080, 1920) != null && MediaOps.problem(Kind.VIDEO, 8L shl 20, 5000, 0, 0) != null)
    check("larger than 4K", MediaOps.problem(Kind.VIDEO, 8L shl 20, 5000, 7680, 4320) != null && MediaOps.problem(Kind.VIDEO, 8L shl 20, 5000, 3840, 2160) == null)
    check("gif size limit", MediaOps.problem(Kind.GIF, 25L shl 20, 0, 0, 0) == null && MediaOps.problem(Kind.GIF, (25L shl 20) + 1, 0, 0, 0) != null)
    check("empty file", MediaOps.problem(Kind.GIF, 0, 0, 0, 0) != null)
    check("saver: off switch means never", !MediaOps.saverActive(true, 5, false, false))
    check("saver: system battery saver", MediaOps.saverActive(true, 90, false, true))
    check("saver: low and not charging", MediaOps.saverActive(false, 20, false, true) && !MediaOps.saverActive(false, 21, false, true))
    check("saver: low but charging is fine", !MediaOps.saverActive(false, 5, true, true))
    check("saver: unknown level is fine", !MediaOps.saverActive(false, -1, false, true))
    println(if (failed == 0) "ALL PASSED" else "$failed FAILED")
    if (failed != 0) System.exit(1)
}
