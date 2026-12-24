package com.promaxx.wallpaper.live

import java.util.Random

/**
 * The Remix button: a random clock look (layout, colours, surface effect) while the place, size, words, number system and date format stay.
 * Pure (no Android classes). Pass a seeded [Random] to get the same result again.
 */
object RemixOps {
    /** Main colour and accent colour pairs that look good together (opaque ARGB). */
    private val palettes: List<Pair<Int, Int>> = listOf(
        0xFFFFFFFF.toInt() to 0xFFFF5A1F.toInt(),   // white / orange
        0xFFFFF1D6.toInt() to 0xFF2BB5A0.toInt(),   // cream / teal
        0xFFFFD166.toInt() to 0xFFEF476F.toInt(),   // sun / pink
        0xFFBDE0FE.toInt() to 0xFFA06CD5.toInt(),   // sky / violet
        0xFFB7F7C8.toInt() to 0xFF118AB2.toInt(),   // mint / blue
        0xFFFF6B6B.toInt() to 0xFFFFE66D.toInt(),   // coral / yellow
        0xFFF8F9FA.toInt() to 0xFF495057.toInt(),   // snow / slate
        0xFFE0AAFF.toInt() to 0xFF7B2CBF.toInt(),   // lilac / purple
        0xFF00F5D4.toInt() to 0xFFF15BB5.toInt(),   // aqua / magenta
        0xFFFEE440.toInt() to 0xFF00BBF9.toInt(),   // lemon / cyan
    )

    private val effects: List<Effect> = listOf(
        Effect.SOLID, Effect.SOLID, Effect.MATTE, Effect.METALLIC, Effect.GRADIENT, Effect.NEON, Effect.PEARL, Effect.GLASS, Effect.EXTRUDE,
    )

    fun remix(s: ClockSettings, rnd: Random): ClockSettings {
        val styles = ClockStyles.all
        var pick = styles[rnd.nextInt(styles.size)]
        if (styles.size > 1 && pick.id == s.style) pick = styles[(styles.indexOfFirst { it.id == pick.id } + 1) % styles.size]
        val (main, accent) = palettes[rnd.nextInt(palettes.size)]
        val effect = effects[rnd.nextInt(effects.size)]
        val strength = 0.4f + rnd.nextFloat() * 0.4f
        var out = s
        for (p in ClockPart.values()) {
            out = out.withPart(p) { it.copy(color = main, color2 = accent, effect = Effect.SOLID) }    // captions that do not exist stay untouched
        }
        for (p in listOf(ClockPart.HOUR, ClockPart.MINUTE)) {
            out = out.withPart(p) { it.copy(effect = effect, strength = strength) }
        }
        return ClockStyles.apply(out, pick)      // last: it sets the layout and the minute's opacity
    }
}
