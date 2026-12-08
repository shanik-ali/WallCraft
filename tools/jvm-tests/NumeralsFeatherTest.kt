import com.promaxx.wallpaper.live.*
var fails = 0
fun check(n: String, ok: Boolean, x: String = "") { println((if (ok) "PASS " else "FAIL ") + n + " " + x); if (!ok) fails++ }
fun main() {
    // numerals
    check("roman 4/9/14/40/1994", listOf(4, 9, 14, 40, 1994).map { NumeralOps.roman(it) } == listOf("IV", "IX", "XIV", "XL", "MCMXCIV"))
    check("roman hours 1..12", (1..12).joinToString(" ") { NumeralOps.roman(it) } == "I II III IV V VI VII VIII IX X XI XII")
    check("roman minute 59 / zero", NumeralOps.roman(59) == "LIX" && NumeralOps.roman(0) == "N")
    check("arabic-indic 05:36", NumeralOps.format(5, Numerals.ARABIC_INDIC, true, false) == "٠٥" && NumeralOps.format(36, Numerals.ARABIC_INDIC, true, true) == "٣٦")
    check("persian 1234567890", NumeralOps.digits("1234567890", Numerals.PERSIAN) == "۱۲۳۴۵۶۷۸۹۰")
    check("devanagari/bengali/malayalam 2026", NumeralOps.digits("2026", Numerals.DEVANAGARI) == "२०२६" && NumeralOps.digits("2026", Numerals.BENGALI) == "২০২৬" && NumeralOps.digits("2026", Numerals.MALAYALAM) == "൨൦൨൬")
    check("date text keeps letters", NumeralOps.digits("Sat, 28 Nov", Numerals.ARABIC_INDIC) == "Sat, ٢٨ Nov")
    check("western unchanged / 12h no pad", NumeralOps.format(5, Numerals.WESTERN, false, false) == "5" && NumeralOps.format(5, Numerals.WESTERN, true, true) == "05")
    check("words", NumeralOps.words(11, false) == "Eleven" && NumeralOps.words(36, true) == "Thirty-Six" && NumeralOps.words(0, true) == "O'Clock" && NumeralOps.words(5, true) == "Oh Five" && NumeralOps.words(40, true) == "Forty")

    // feather: a filled disc must stay opaque inside, fade near the edge, stay clear outside
    val w = 300; val h = 300; val cx = 150; val cy = 150; val rad = 100
    val a = ByteArray(w * h) { val x = it % w - cx; val y = it / w - cy; if (x * x + y * y <= rad * rad) (-1).toByte() else 0 }
    val f = FeatherOps.feather(a, w, h, 12)
    fun at(x: Int, y: Int) = f[y * w + x].toInt() and 255
    check("centre still opaque", at(150, 150) == 255 && at(150, 100) == 255)
    check("edge is faded", at(150 + rad - 1, 150) < 140, "edge alpha=${at(150 + rad - 1, 150)}")
    var mono = true; var prev = -1
    for (d in 0..40) { val v = at(150 + rad - 40 + d, 150); if (prev > v) mono = false; prev = v }   // from 40 px inside to the edge
    // note: walking outward alpha must never increase
    var mono2 = true; var p2 = 256
    for (x in (150 + rad - 40) until (150 + rad + 10)) { val v = at(x, 150); if (v > p2) mono2 = false; p2 = v }
    check("alpha only decreases toward the edge", mono2)
    check("outside stays transparent", at(150 + rad + 6, 150) == 0 && at(5, 5) == 0)
    val ramp = (0..30).map { at(150 + rad - 30 + it, 150) }
    check("fade is gradual (several steps, not a cliff)", ramp.distinct().size > 8, "distinct levels=${ramp.distinct().size}")
    check("radius 0 = unchanged", FeatherOps.feather(a, w, h, 0).contentEquals(a))
    // a subject touching the picture border must not fade there
    val b = ByteArray(w * h) { if (it % w >= 150) (-1).toByte() else 0 }     // right half opaque, touches the right border
    val g = FeatherOps.feather(b, w, h, 12)
    check("no fade at the picture border", (g[150 * w + w - 1].toInt() and 255) == 255)
    println(if (fails == 0) "ALL PASSED" else "$fails FAILED")
}
