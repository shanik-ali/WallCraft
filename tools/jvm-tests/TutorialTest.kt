import com.promaxx.wallpaper.live.TutorialContent

var fails = 0
fun check(n: String, ok: Boolean, x: String = "") { println((if (ok) "PASS " else "FAIL ") + n + " " + x); if (!ok) fails++ }

fun main() {
    val steps = TutorialContent.steps
    check("ids are unique", steps.map { it.id }.toSet().size == steps.size)
    check("every step has a title and text", steps.all { it.title.isNotBlank() && it.body.isNotBlank() })
    check("texts are short enough for a card on a phone", steps.all { it.body.length <= 420 && it.title.length <= 30 }, "longest=${steps.maxOf { it.body.length }}")
    check("starts with a welcome and ends with a done step", steps.first().id == "welcome" && steps.last().id == "done")
    val all = steps.joinToString(" ") { it.title + " " + it.body }.lowercase()
    val mustMention = listOf("undo", "redo", "library", "import", "export", "share", "set wallpaper", "align", "tolerance", "mark area", "brush", "edge softness", "apply brush", "digital", "analog",
        "number format", "font", ".ttf", "caption", "hue", "opacity", "eyedropper", "preset", "metallic", "liquid glass", "3d", "blast", "fluorescent", "gradient", "pearl", "second colour",
        "layers", "merge", "pause", "auto-save", "settings", "hide panels", "reset alignment", "roman", "arabic", "malayalam")
    val missing = mustMention.filter { it !in all }
    check("every feature is explained somewhere", missing.isEmpty(), "missing=$missing")
    check("each tab is introduced", listOf("photo", "subject", "clock", "colour", "layers").all { t -> steps.any { it.title.lowercase().startsWith(t) } })

    val screenW = 1080f; val screenH = 2400f
    val r = TutorialContent.Rect(10f, 2300f, 200f, 2380f)
    val sp = TutorialContent.spotlight(r, 24f, screenW, screenH)
    check("the spotlight is bigger than the target and stays on screen", sp.l == 0f && sp.t == 2276f && sp.r == 224f && sp.b == 2400f)
    check("a target in the lower half puts the card on top, one in the upper half puts it below", TutorialContent.cardOnTop(r, screenH) && !TutorialContent.cardOnTop(TutorialContent.Rect(0f, 100f, 100f, 200f), screenH))
    check("no target = card at the bottom", !TutorialContent.cardOnTop(null, screenH))
    println(if (fails == 0) "ALL PASSED" else "$fails FAILED")
}
