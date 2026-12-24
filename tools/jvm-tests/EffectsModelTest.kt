import com.promaxx.wallpaper.live.*

var fails = 0
fun check(n: String, ok: Boolean, x: String = "") { println((if (ok) "PASS " else "FAIL ") + n + " " + x); if (!ok) fails++ }

fun chan(c: Int, shift: Int) = (c shr shift) and 255

fun main() {
    val r = java.util.Random(11)
    // ---- colour maths ----
    check("mix endpoints", EffectOps.mix(0xFF102030.toInt(), 0xFFA0B0C0.toInt(), 0f) == 0xFF102030.toInt() && EffectOps.mix(0xFF102030.toInt(), 0xFFA0B0C0.toInt(), 1f) == 0xFFA0B0C0.toInt())
    check("lighten 0 = same, 1 = white", EffectOps.lighten(0xFF336699.toInt(), 0f) == 0xFF336699.toInt() && EffectOps.lighten(0xFF336699.toInt(), 1f) == 0xFFFFFFFF.toInt())
    check("darken 1 = black", EffectOps.darken(0xFF336699.toInt(), 1f) == 0xFF000000.toInt())
    var worst = 0
    for (k in 0 until 5000) {
        val c = 0xFF000000.toInt() or r.nextInt(0x1000000)
        val h = EffectOps.hsl(c)
        val back = EffectOps.fromHsl(h[0], h[1], h[2])
        worst = maxOf(worst, kotlin.math.abs(chan(c, 16) - chan(back, 16)), kotlin.math.abs(chan(c, 8) - chan(back, 8)), kotlin.math.abs(chan(c, 0) - chan(back, 0)))
    }
    check("HSL round trip", worst <= 1, "worst channel error = $worst")

    // ---- every ramp is valid for every colour and strength ----
    var rampsOk = true
    var why = ""
    for (k in 0 until 600) {
        val base = r.nextInt(0x1000000)
        val second = r.nextInt(0x1000000)
        val s = r.nextFloat()
        val all = listOf(EffectOps.metallic(base, s), EffectOps.pearl(base, s), EffectOps.liquid(base, s), EffectOps.blast(base, second, s), EffectOps.gradient(base, second))
        for (st in all) {
            val ascending = (1 until st.pos.size).all { st.pos[it] >= st.pos[it - 1] }
            val inRange = st.pos.all { it in 0f..1f }
            val opaque = st.colors.all { (it ushr 24) == 255 }
            if (st.colors.size != st.pos.size || st.colors.size < 2 || !ascending || !inRange || !opaque) { rampsOk = false; why = "size=${st.colors.size}" }
        }
    }
    check("every ramp has matching, ascending, in-range stops and opaque colours", rampsOk, why)

    val grey = 0xFF808080.toInt()
    val m = EffectOps.metallic(grey, 0.8f)
    val lum = m.colors.map { EffectOps.luma(it) }
    val horizon = m.pos.indices.minByOrNull { kotlin.math.abs(m.pos[it] - 0.5f) }!!
    val streak = m.pos.indices.minByOrNull { kotlin.math.abs(m.pos[it] - 0.46f) }!!
    check("car paint: a bright streak just above a dark horizon line", lum[streak] > 0.8f && lum[horizon] < lum[streak] - 0.3f && lum[horizon] < lum.average() )
    check("car paint: the ground reflection is lighter than the horizon", lum[horizon + 1] > lum[horizon])
    check("car paint: top edge and bottom are darker than the sky reflection", lum[0] < lum[2] && lum.last() < lum[2])
    check("metal edge is darker than the paint", EffectOps.luma(EffectOps.metalEdge(0xFFCC2222.toInt())) < EffectOps.luma(0xFFCC2222.toInt()))
    check("neon core is lighter than the colour", EffectOps.luma(EffectOps.neonCore(0xFFFF2020.toInt(), 0.5f)) > EffectOps.luma(0xFFFF2020.toInt()))
    val sat = { c: Int -> EffectOps.hsl(c)[1] }
    check("matte is less saturated than the colour", sat(EffectOps.matte(0xFFFF2020.toInt(), 0.7f)) < sat(0xFFFF2020.toInt()))
    val b0 = EffectOps.blast(0xFFFFFFFF.toInt(), 0xFFFF5A1F.toInt(), 0.5f)
    check("blast runs from a bright core to the second colour's dark edge", EffectOps.luma(b0.colors.first()) > EffectOps.luma(b0.colors.last()))

    // ---- strength behaves ----
    var mono = true
    for (e in listOf(Effect.NEON, Effect.BLAST)) {
        var prev = -1f
        for (i in 0..10) { val g = EffectOps.glowRadius(e, 100f, i / 10f); if (g < prev) mono = false; prev = g }
    }
    check("glow grows with strength", mono)
    check("solid and gradient have no glow", EffectOps.glowRadius(Effect.SOLID, 100f, 1f) == 0f && EffectOps.glowRadius(Effect.GRADIENT, 100f, 1f) == 0f)
    check("echo count is 1..4 and never shrinks", (0..10).map { EffectOps.echoCount(it / 10f) }.let { l -> l.all { it in 1..4 } && l.zipWithNext().all { (a, b) -> b >= a } && l.last() == 4 })
    check("gloss alpha is a valid alpha", (0..10).all { EffectOps.glossAlpha(it / 10f) in 0..255 })
    check("effect ids are unique and round-trip", Effect.values().map { it.id }.toSet().size == Effect.values().size && Effect.values().all { Effect.fromId(it.id) == it })
    check("unknown effect id = solid", Effect.fromId("nope") == Effect.SOLID && Effect.fromId(null) == Effect.SOLID)
    check("gradient and blast need a second colour; solid does not", Effect.GRADIENT.usesSecond && Effect.BLAST.usesSecond && !Effect.SOLID.usesSecond)

    // ---- captions ----
    var s = ClockSettings()
    check("starts with one caption", s.captionCount == 1)
    s = s.copy(captionText = "first")
    for (i in 2..MAX_CAPTIONS) s = s.addCaption()
    check("can add up to $MAX_CAPTIONS captions", s.captionCount == MAX_CAPTIONS)
    check("no more than the maximum", s.addCaption().captionCount == MAX_CAPTIONS)
    check("a new caption has words", s.captionText(ClockPart.CAPTION2).isNotBlank())
    s = s.withCaptionText(ClockPart.CAPTION3, "third")
    check("caption text is stored per caption", s.captionText(ClockPart.CAPTION3) == "third" && s.captionText(ClockPart.CAPTION) == "first")
    s = s.withPart(ClockPart.CAPTION3) { it.copy(effect = Effect.NEON, scale = 2f) }
    check("caption style is stored per caption", s.part(ClockPart.CAPTION3).effect == Effect.NEON && s.part(ClockPart.CAPTION2).effect == Effect.SOLID)
    val few = ClockSettings().addCaption()
    check("changing a caption that does not exist does nothing", few.withPart(ClockPart.CAPTION4) { it.copy(scale = 5f) } == few && few.withCaptionText(ClockPart.CAPTION5, "x") == few)
    val st = ClockStyles.byId("stack")
    check("parts include the added captions", st.partsFor(few).count { it.isCaption } == 2 && st.partsFor(ClockSettings()).count { it.isCaption } <= 1)
    var drift = true
    for (i in 1 until MAX_CAPTIONS) {
        val a = st.place(ClockPart.caption(i)!!); val b = st.place(ClockPart.caption(i - 1)!!)
        if (a.y <= b.y) drift = false
    }
    check("extra captions start below the one before", drift)

    val removed = s.removeCaption(ClockPart.CAPTION2)
    check("removing a caption moves the later ones up", removed.captionCount == MAX_CAPTIONS - 1 && removed.captionText(ClockPart.CAPTION2) == "third")
    val promoted = s.removeCaption(ClockPart.CAPTION)
    check("removing the first caption promotes the next", promoted.captionText == s.captionText(ClockPart.CAPTION2) && promoted.captionCount == MAX_CAPTIONS - 1)
    check("the last caption cannot be removed", ClockSettings().removeCaption(ClockPart.CAPTION).captionCount == 1)
    check("a non-caption cannot be removed", s.removeCaption(ClockPart.HOUR) == s)

    val applied = ClockStyles.apply(s, ClockStyles.byId("an_sport"))
    check("changing the style keeps the captions", applied.captionCount == MAX_CAPTIONS && applied.captionText(ClockPart.CAPTION3) == "third")

    // ---- styles ----
    val ids = ClockStyles.all.map { it.id }
    check("style ids are unique", ids.toSet().size == ids.size)
    val analog = ClockStyles.all.filter { it.analog != null }
    check("there are at least 10 dials", analog.size >= 10, "dials=${analog.size}")
    check("every dial has a hand style", analog.all { it.analog!!.handStyle in HandStyle.values() })
    check("dial styles use all four hand shapes", analog.map { it.analog!!.handStyle }.toSet().size == 4)
    check("dial styles use all five tick styles", analog.map { it.analog!!.ticks }.toSet().size == 5)
    check("part ids are unique", ClockPart.values().map { it.id }.toSet().size == ClockPart.values().size)
    check("part ids round-trip", ClockPart.values().all { ClockPart.fromId(it.id) == it })
    check("caption indexes run 0..${MAX_CAPTIONS - 1}", ClockPart.values().filter { it.isCaption }.map { it.captionIndex } == (0 until MAX_CAPTIONS).toList())

    // ---- liquid glass and 3D ----
    val gb = EffectOps.glassBody(0xFF3399FF.toInt(), 0.5f)
    check("glass body is translucent, brightest at the top", gb.colors.all { (it ushr 24) in 20..230 } && (gb.colors.first() ushr 24) > (gb.colors.last() ushr 24) && gb.pos.size == gb.colors.size)
    val gr = EffectOps.glassRim(0.5f)
    check("glass rim catches light at both ends and dims in the middle", (gr.colors[0] ushr 24) > (gr.colors[1] ushr 24) && (gr.colors[2] ushr 24) > (gr.colors[1] ushr 24))
    check("glass is stronger with more strength", (EffectOps.glassBody(0xFF3399FF.toInt(), 1f).colors.last() ushr 24) > (EffectOps.glassBody(0xFF3399FF.toInt(), 0f).colors.last() ushr 24))
    check("3D depth grows with strength and size", EffectOps.depth(100f, 1f) > EffectOps.depth(100f, 0f) && EffectOps.depth(200f, 0.5f) > EffectOps.depth(100f, 0.5f))
    check("3D has enough steps to leave no gaps, but a bounded number", (0..40).all { EffectOps.extrudeSteps(it * 3f) in 4..28 } && EffectOps.extrudeSteps(1000f) == 28)
    var darker = true
    var prev = 2f
    for (i in 0..10) { val l = EffectOps.luma(EffectOps.extrudeColor(0xFFCC8844.toInt(), i / 10f)); if (l > prev) darker = false; prev = l }
    check("the 3D side wall gets darker with depth", darker)
    check("3D face is lighter at the top", EffectOps.luma(EffectOps.extrudeFace(0xFF884422.toInt()).colors[0]) > EffectOps.luma(EffectOps.extrudeFace(0xFF884422.toInt()).colors[1]))
    check("new effects have unique ids and use strength", Effect.GLASS.usesStrength && Effect.EXTRUDE.usesStrength && Effect.fromId("glass") == Effect.GLASS && Effect.fromId("3d") == Effect.EXTRUDE)

    println(if (fails == 0) "ALL PASSED" else "$fails FAILED")
}
