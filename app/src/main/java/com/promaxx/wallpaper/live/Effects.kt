package com.promaxx.wallpaper.live

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The surface look of a clock element. Every effect starts from the element's colour; GRADIENT and BLAST also use the
 * element's second colour. [strength] (0..1) is how strong the effect is.
 */
enum class Effect(val id: String, val label: String, val usesSecond: Boolean, val usesStrength: Boolean) {
    SOLID("solid", "Solid", false, false),
    MATTE("matte", "Matte", false, true),
    METALLIC("metal", "Metallic", false, true),
    GRADIENT("grad", "Gradient", true, false),
    NEON("neon", "Fluorescent", false, true),
    PEARL("pearl", "Pearl", false, true),
    LIQUID("liquid", "Liquid", false, true),
    GLASS("glass", "Liquid glass", false, true),
    EXTRUDE("3d", "3D", false, true),
    BLAST("blast", "Blast", true, true);

    companion object {
        fun fromId(id: String?): Effect = values().firstOrNull { it.id == id } ?: SOLID
    }
}

/** A colour ramp: [colors] (opaque ARGB) at [pos] (0..1, ascending). */
class Stops(val colors: IntArray, val pos: FloatArray)

/**
 * Pure maths (no Android classes): the colours each effect is built from. The renderer turns them into shaders and glows.
 * All colours returned are opaque; the element's own opacity is applied by the paint.
 */
object EffectOps {
    private const val OPAQUE = 0xFF000000.toInt()

    fun opaque(c: Int): Int = c or OPAQUE

    /** Blend of two colours, [t] = 0 gives [a], 1 gives [b]. The result is opaque. */
    fun mix(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        fun ch(shift: Int): Int {
            val x = (a shr shift) and 255
            val y = (b shr shift) and 255
            return (x + (y - x) * k).roundToInt().coerceIn(0, 255)
        }
        return OPAQUE or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    fun lighten(c: Int, t: Float): Int = mix(c, 0xFFFFFF, t)
    fun darken(c: Int, t: Float): Int = mix(c, 0x000000, t)

    fun luma(c: Int): Float {
        val r = (c shr 16) and 255
        val g = (c shr 8) and 255
        val b = c and 255
        return (0.299f * r + 0.587f * g + 0.114f * b) / 255f
    }

    /** [h] 0..360, [s] and [l] 0..1. */
    fun hsl(c: Int): FloatArray {
        val r = ((c shr 16) and 255) / 255f
        val g = ((c shr 8) and 255) / 255f
        val b = (c and 255) / 255f
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val l = (mx + mn) / 2f
        val d = mx - mn
        if (d < 1e-6f) return floatArrayOf(0f, 0f, l)
        val s = d / (1f - abs(2f * l - 1f))
        val h = when (mx) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        return floatArrayOf((h + 360f) % 360f, s.coerceIn(0f, 1f), l)
    }

    fun fromHsl(h: Float, s: Float, l: Float): Int {
        val hh = ((h % 360f) + 360f) % 360f
        val ss = s.coerceIn(0f, 1f)
        val ll = l.coerceIn(0f, 1f)
        val c = (1f - abs(2f * ll - 1f)) * ss
        val x = c * (1f - abs((hh / 60f) % 2f - 1f))
        val m = ll - c / 2f
        val (r, g, b) = when {
            hh < 60f -> Triple(c, x, 0f)
            hh < 120f -> Triple(x, c, 0f)
            hh < 180f -> Triple(0f, c, x)
            hh < 240f -> Triple(0f, x, c)
            hh < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun f(v: Float) = ((v + m) * 255f).roundToInt().coerceIn(0, 255)
        return OPAQUE or (f(r) shl 16) or (f(g) shl 8) or f(b)
    }

    // ---- ramps (top to bottom unless noted) ----

    /**
     * Car paint under a glossy clear coat (think of a red sports car in the sun): a dark top edge, a sky reflection, a bright streak,
     * a dark horizon line, a lighter reflection of the ground and a deep bottom. Eight opaque stops, top to bottom.
     */
    fun metallic(base: Int, strength: Float): Stops {
        val k = 0.35f + 0.55f * strength.coerceIn(0f, 1f)
        val c = opaque(base)
        return Stops(
            intArrayOf(
                darken(c, 0.38f * k),              // dark top edge
                lighten(c, 0.05f),                 // the paint colour
                lighten(c, 0.42f * k),             // sky reflection
                lighten(c, 0.88f),                 // the bright streak
                darken(c, 0.68f * k),              // horizon line
                lighten(c, 0.26f * k),             // ground reflection
                c,
                darken(c, 0.5f * k),               // deep bottom
            ),
            floatArrayOf(0f, 0.16f, 0.38f, 0.46f, 0.5f, 0.58f, 0.8f, 1f),
        )
    }

    /** The dark edge drawn under metallic letters, so they have a body (a painted-metal lip). */
    fun metalEdge(base: Int): Int = darken(opaque(base), 0.7f)

    /** Soft pastel colours that slide round the colour wheel, like the sheen of a pearl. Meant to be tiled mirrored. */
    fun pearl(base: Int, strength: Float): Stops {
        val s = strength.coerceIn(0f, 1f)
        val c = opaque(base)
        val h = hsl(c)
        val amount = 0.25f + 0.6f * s
        val n = 6
        val colors = IntArray(n) { i ->
            val tint = fromHsl(h[0] + i * 55f, 0.55f, 0.84f)
            lighten(mix(c, tint, amount), 0.18f)
        }
        return Stops(colors, FloatArray(n) { it / (n - 1).toFloat() })
    }

    /** Glossy liquid: light at the top, the colour in the middle, deeper at the bottom. */
    fun liquid(base: Int, strength: Float): Stops {
        val s = strength.coerceIn(0f, 1f)
        val c = opaque(base)
        return Stops(
            intArrayOf(lighten(c, 0.48f), c, darken(c, 0.28f + 0.22f * s)),
            floatArrayOf(0f, 0.5f, 1f),
        )
    }

    /** Fire: a white-hot core in the colour, running out to the second colour. */
    fun blast(base: Int, second: Int, strength: Float): Stops {
        val s = strength.coerceIn(0f, 1f)
        val c = opaque(base)
        val e = opaque(second)
        return Stops(
            intArrayOf(lighten(c, 0.55f + 0.2f * s), c, e, darken(e, 0.35f)),
            floatArrayOf(0f, 0.3f, 0.66f, 1f),
        )
    }

    fun gradient(base: Int, second: Int): Stops =
        Stops(intArrayOf(opaque(base), opaque(second)), floatArrayOf(0f, 1f))

    // ---- single values ----

    /** The bright centre of a glowing tube; the glow itself is in the element's colour. */
    fun neonCore(base: Int, strength: Float): Int = lighten(opaque(base), 0.55f + 0.35f * strength.coerceIn(0f, 1f))

    /** Matte: the colour pulled a little toward grey so nothing looks shiny. */
    fun matte(base: Int, strength: Float): Int {
        val c = opaque(base)
        val l = luma(c)
        val grey = OPAQUE or ((l * 255f).roundToInt().coerceIn(0, 255) * 0x010101)
        return mix(c, grey, 0.12f + 0.38f * strength.coerceIn(0f, 1f))
    }

    /** Blur radius of the glow (or soft shadow) in pixels, for text that is [textSize] tall. 0 = none. */
    fun glowRadius(effect: Effect, textSize: Float, strength: Float): Float {
        val s = strength.coerceIn(0f, 1f)
        return when (effect) {
            Effect.NEON -> textSize * (0.10f + 0.30f * s)
            Effect.BLAST -> textSize * (0.14f + 0.30f * s)
            Effect.MATTE -> textSize * 0.05f
            Effect.METALLIC, Effect.LIQUID, Effect.PEARL -> textSize * 0.035f
            Effect.GLASS -> textSize * 0.06f
            else -> 0f
        }
    }

    /** How many outward shock-wave outlines a BLAST draws (1..4). */
    fun echoCount(strength: Float): Int = 1 + (strength.coerceIn(0f, 1f) * 3f + 0.0001f).toInt()

    /** Opacity (0..255) of the white gloss on LIQUID and the sheen on PEARL. */
    fun glossAlpha(strength: Float): Int = (255f * (0.30f + 0.45f * strength.coerceIn(0f, 1f))).roundToInt()

    // ---- liquid glass ----

    private fun argb(a: Int, rgb: Int) = (a.coerceIn(0, 255) shl 24) or (rgb and 0x00FFFFFF)

    /**
     * The body of liquid glass, top to bottom. Unlike the other ramps these colours carry transparency (that is the point of glass):
     * a bright frosted top fading to a faint tint of the element's colour, so the photo shows through.
     */
    fun glassBody(base: Int, strength: Float): Stops {
        val s = strength.coerceIn(0f, 1f)
        val c = opaque(base)
        return Stops(
            intArrayOf(
                argb((255 * (0.45f + 0.30f * s)).roundToInt(), lighten(c, 0.75f)),
                argb((255 * (0.20f + 0.12f * s)).roundToInt(), lighten(c, 0.35f)),
                argb((255 * (0.16f + 0.16f * s)).roundToInt(), c),
            ),
            floatArrayOf(0f, 0.45f, 1f),
        )
    }

    /** The light edge of glass, running diagonally: bright top-left, dim middle, a second brighter catch bottom-right. */
    fun glassRim(strength: Float): Stops {
        val s = strength.coerceIn(0f, 1f)
        return Stops(
            intArrayOf(
                argb((255 * (0.80f + 0.2f * s)).roundToInt(), 0xFFFFFF),
                argb((255 * (0.10f + 0.12f * s)).roundToInt(), 0xFFFFFF),
                argb((255 * (0.30f + 0.35f * s)).roundToInt(), 0xFFFFFF),
            ),
            floatArrayOf(0f, 0.55f, 1f),
        )
    }

    // ---- 3D (extruded) ----

    /** How far the letters are pushed back, in pixels, for text that is [textSize] tall. */
    fun depth(textSize: Float, strength: Float): Float = textSize * (0.035f + 0.085f * strength.coerceIn(0f, 1f))

    /** How many layered copies draw the depth (enough that no gaps show). */
    fun extrudeSteps(depthPx: Float): Int = kotlin.math.ceil(depthPx / 1.2f).toInt().coerceIn(4, 28)

    /** Colour of the side wall at [t] (0 = next to the face, 1 = the far end): darker the deeper it goes. */
    fun extrudeColor(base: Int, t: Float): Int = darken(opaque(base), 0.20f + 0.50f * t.coerceIn(0f, 1f))

    /** The lit front face of 3D letters: lighter at the top. */
    fun extrudeFace(base: Int): Stops = Stops(intArrayOf(lighten(opaque(base), 0.30f), opaque(base)), floatArrayOf(0f, 1f))
}
