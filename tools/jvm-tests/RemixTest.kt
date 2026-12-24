import com.promaxx.wallpaper.live.ClockPart
import com.promaxx.wallpaper.live.ClockSettings
import com.promaxx.wallpaper.live.ClockStyles
import com.promaxx.wallpaper.live.RemixOps
import java.util.Random

var failed = 0
fun check(name: String, ok: Boolean, extra: String = "") { println((if (ok) "PASS " else "FAIL ") + name + " " + extra); if (!ok) failed++ }

fun main() {
    val base = ClockSettings(x = 0.3f, y = 0.7f, size = 0.2f, captionText = "Hi {battery}", dateFormat = "mdy_short").addCaption()
    val a = RemixOps.remix(base, Random(1))
    check("place, size, words and date format stay", a.x == 0.3f && a.y == 0.7f && a.size == 0.2f && a.captionText == "Hi {battery}" && a.dateFormat == "mdy_short" && a.numerals == base.numerals)
    check("captions keep their count and text", a.captionCount == base.captionCount && a.moreCaptions[0].text == base.moreCaptions[0].text)
    check("same seed gives the same look", RemixOps.remix(base, Random(7)) == RemixOps.remix(base, Random(7)))
    val styles = (1..60).map { RemixOps.remix(base, Random(it.toLong())).style }.toSet()
    check("many different layouts come up", styles.size >= 5, styles.size.toString())
    check("every layout is a real one", styles.all { id -> ClockStyles.all.any { it.id == id } })
    check("the layout always changes", (1..80).all { RemixOps.remix(base, Random(it.toLong())).style != base.style })
    val colours = (1..60).map { RemixOps.remix(base, Random(it.toLong())).hour.color }.toSet()
    check("different colours come up", colours.size >= 4, colours.size.toString())
    check("hour and date share the main colour", (1..30).all { val r = RemixOps.remix(base, Random(it.toLong())); r.hour.color == r.date.color })
    val effects = (1..80).map { RemixOps.remix(base, Random(it.toLong())).hour.effect }.toSet()
    check("different effects come up", effects.size >= 4, effects.size.toString())
    check("strength stays in range", (1..50).all { val r = RemixOps.remix(base, Random(it.toLong())).hour.strength; r in 0.4f..0.8f })
    check("remixing again never crashes and keeps working", (1..50).fold(base) { acc, i -> RemixOps.remix(acc, Random(i.toLong())) }.captionCount == 2)
    check("a caption that was never added stays absent", RemixOps.remix(ClockSettings(), Random(3)).captionCount == 1)
    println(if (failed == 0) "ALL PASSED" else "$failed FAILED")
    if (failed != 0) System.exit(1)
}
