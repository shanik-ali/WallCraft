import com.promaxx.wallpaper.live.PaletteOps
fun rgb(r: Int, g: Int, b: Int) = (255 shl 24) or (r shl 16) or (g shl 8) or b
fun main() {
    val n = 300 * 300
    val px = IntArray(n) { i -> val y = i / 300; when { y < 100 -> rgb(220, 40, 40); y < 200 -> rgb(30, 90, 200); else -> rgb(60, 60, 60) } }
    for (i in 0 until 2000) px[i] = rgb(225, 45, 38)
    val p = PaletteOps.dominant(px, 4)
    val hasRed = p.any { ((it shr 16) and 255) > 190 && (it and 255) < 80 }
    val hasBlue = p.any { (it and 255) > 170 && ((it shr 16) and 255) < 80 }
    val reds = p.count { ((it shr 16) and 255) > 190 && (it and 255) < 80 }
    println(if (hasRed && hasBlue && reds == 1 && p.size >= 2) "PASS palette finds red + blue once each" else "FAIL palette")
}
