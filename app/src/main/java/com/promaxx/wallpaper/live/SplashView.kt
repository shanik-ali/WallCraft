package com.promaxx.wallpaper.live

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Opening animation: a phone fans out a few wallpaper "cards" behind it, then paints itself a little sunrise scene -
 * sky, twinkling stars, a rising sun, three hills sliding in at different speeds (parallax), and a cute cloud that blinks.
 * Then the name and tagline appear. Tap to skip.
 */
class SplashView(context: Context, private val title: String, private val tagline: String, private val onDone: () -> Unit) : View(context) {
    private var t = 0f
    private var finished = false
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 3000
        interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedValue as Float; invalidate() }
        addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) { finish() }
        })
    }

    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val rect = RectF()
    private val clip = Path()
    private val hill = Path()
    private val stars = FloatArray(14 * 3).also { a ->
        val r = java.util.Random(7)
        for (i in 0 until 14) { a[i * 3] = r.nextFloat(); a[i * 3 + 1] = r.nextFloat() * 0.45f; a[i * 3 + 2] = 0.5f + r.nextFloat() }
    }
    private var glow: Shader? = null

    fun start() { anim.start() }

    private fun finish() { if (!finished) { finished = true; onDone() } }

    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP && t > 0.25f) { anim.cancel(); finish() }
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        glow = RadialGradient(w / 2f, h * 0.40f, h * 0.55f, intArrayOf(0x558E7BFF, 0x00000000), null, Shader.TileMode.CLAMP)
    }

    // ---- easing helpers ----
    private fun p(a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)
    private fun outCubic(x: Float) = 1f - (1f - x).pow(3)
    private fun outBack(x: Float): Float { val c1 = 1.70158f; val c3 = c1 + 1f; return 1f + c3 * (x - 1f).pow(3) + c1 * (x - 1f).pow(2) }
    private fun lerp(a: Float, b: Float, x: Float) = a + (b - a) * x

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        c.drawColor(Ui.BG)
        fill.shader = glow
        fill.alpha = (255 * p(0f, 0.3f)).toInt()
        c.drawRect(0f, 0f, w, h, fill)
        fill.shader = null

        val pw = min(w * 0.52f, h * 0.30f)
        val ph = pw * 2.05f
        val cx = w / 2f
        val cy = h * 0.40f
        val pop = outBack(p(0f, 0.22f))

        // Wallpaper "cards" fanning out behind the phone.
        val fan = outCubic(p(0.12f, 0.42f))
        for (i in 0 until 3) {
            val angle = (i - 1) * 13f * fan
            val shiftX = (i - 1) * pw * 0.30f * fan
            c.save()
            c.translate(cx + shiftX, cy + (1 - fan) * ph * 0.04f)
            c.rotate(angle)
            c.scale(pop * 0.93f, pop * 0.93f)
            rect.set(-pw / 2f, -ph / 2f, pw / 2f, ph / 2f)
            fill.color = intArrayOf(0xFF2A2447.toInt(), 0xFF1F2F4E.toInt(), 0xFF3A2447.toInt())[i]
            fill.alpha = (200 * fan).toInt()
            c.drawRoundRect(rect, pw * 0.14f, pw * 0.14f, fill)
            c.restore()
        }
        fill.alpha = 255

        // The phone.
        c.save()
        c.translate(cx, cy)
        c.scale(pop, pop)
        rect.set(-pw / 2f, -ph / 2f, pw / 2f, ph / 2f)
        fill.color = Ui.SURFACE
        c.drawRoundRect(rect, pw * 0.14f, pw * 0.14f, fill)
        stroke.color = 0x55FFFFFF
        stroke.strokeWidth = 1.5f * d
        c.drawRoundRect(rect, pw * 0.14f, pw * 0.14f, stroke)

        // Scene, clipped to the screen of the phone.
        val inset = 6f * d
        rect.set(-pw / 2f + inset, -ph / 2f + inset, pw / 2f - inset, ph / 2f - inset)
        clip.reset(); clip.addRoundRect(rect, pw * 0.11f, pw * 0.11f, Path.Direction.CW)
        c.save()
        c.clipPath(clip)
        c.translate(rect.left, rect.top)
        drawScene(c, rect.width(), rect.height())
        c.restore()
        c.restore()

        // Title and tagline.
        val tp = p(0.62f, 0.88f)
        val ty = cy + ph / 2f + 56f * d
        label.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        label.textSize = 30f * d / 1.0f * 0.62f
        label.letterSpacing = lerp(0.30f, 0.06f, outCubic(tp))
        label.color = Ui.TEXT
        label.alpha = (255 * tp).toInt()
        c.drawText(title, cx, ty + (1 - outCubic(tp)) * 14f * d, label)
        val gp = p(0.74f, 0.96f)
        label.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        label.textSize = 14f * d * 0.62f
        label.letterSpacing = 0.04f
        label.color = Ui.TEXT2
        label.alpha = (255 * gp).toInt()
        c.drawText(tagline, cx, ty + 30f * d, label)

        // Three little loading dots.
        val dp = p(0.05f, 0.2f) * (1f - p(0.88f, 1f))
        for (i in 0 until 3) {
            val bounce = max(0f, sin((t * 14f - i * 0.7f) * PI.toFloat())) * 6f * d
            fill.color = Ui.ACCENT
            fill.alpha = (200 * dp).toInt()
            c.drawCircle(cx + (i - 1) * 16f * d, h * 0.90f - bounce, 4f * d, fill)
        }
        fill.alpha = 255
    }

    /** The sunrise scene, drawn in the phone screen's own coordinates (0..w, 0..h). */
    private fun drawScene(c: Canvas, w: Float, h: Float) {
        val skyP = p(0.10f, 0.36f)
        fill.shader = LinearGradient(0f, 0f, 0f, h, 0xFF2A2468.toInt(), 0xFFFF9E7A.toInt(), Shader.TileMode.CLAMP)
        fill.alpha = (255 * skyP).toInt()
        c.drawRect(0f, 0f, w, h, fill)
        fill.shader = null
        fill.alpha = 255

        // Twinkling stars (fade out as the sun comes up).
        val starFade = (1f - p(0.45f, 0.7f)) * skyP
        for (i in 0 until 14) {
            val sx = stars[i * 3] * w
            val sy = stars[i * 3 + 1] * h
            val tw = 0.5f + 0.5f * sin(t * 30f * stars[i * 3 + 2] + i)
            fill.color = Color.WHITE
            fill.alpha = (255 * starFade * tw).toInt()
            c.drawCircle(sx, sy, 1.6f * d, fill)
        }
        fill.alpha = 255

        // Sun rising from behind the hills, with a soft glow.
        val sunP = outCubic(p(0.30f, 0.64f))
        val sunY = lerp(h * 0.95f, h * 0.46f, sunP)
        val sunR = w * 0.17f
        for (k in 3 downTo 1) {
            fill.color = 0xFFFFD27A.toInt()
            fill.alpha = (40 * sunP).toInt()
            c.drawCircle(w * 0.5f, sunY, sunR * (1f + k * 0.45f), fill)
        }
        fill.color = 0xFFFFE08A.toInt()
        fill.alpha = 255
        c.drawCircle(w * 0.5f, sunY, sunR, fill)

        // Three hills sliding up at different times, drifting slightly (parallax).
        val colors = intArrayOf(0xFF6A4FB6.toInt(), 0xFF4A3896.toInt(), 0xFF2E2470.toInt())
        val bases = floatArrayOf(0.64f, 0.75f, 0.87f)
        for (i in 0 until 3) {
            val hp = outCubic(p(0.20f + 0.08f * i, 0.55f + 0.08f * i))
            val drift = sin(t * 2f * PI.toFloat() * 0.5f + i) * w * 0.02f * (i + 1)
            val baseY = lerp(h * 1.1f, h * bases[i], hp)
            hill.reset()
            hill.moveTo(-10f, h + 10f)
            var x = -10f
            while (x <= w + 10f) {
                val y = baseY + sin((x + drift) / w * (3.2f + i) + i * 1.7f) * h * 0.035f
                hill.lineTo(x, y)
                x += w / 24f
            }
            hill.lineTo(w + 10f, h + 10f)
            hill.close()
            fill.color = colors[i]
            c.drawPath(hill, fill)
        }

        // A small cloud drifting across, and the cute cloud with a face.
        val drift2 = (t * 1.2f) % 1f
        drawCloud(c, lerp(-w * 0.2f, w * 1.2f, drift2), h * 0.18f, w * 0.07f, false)
        val cp = outBack(p(0.46f, 0.68f))
        val bob = sin(t * 2f * PI.toFloat() * 2f) * h * 0.008f
        c.save()
        c.translate(w * 0.34f, h * 0.31f + bob)
        c.scale(cp, cp)
        drawCloud(c, 0f, 0f, w * 0.11f, true)
        c.restore()

        // A sparkle that pops next to the sun.
        val sp = p(0.70f, 0.86f)
        if (sp > 0f) {
            val s = sin(sp * PI.toFloat()) * w * 0.07f
            fill.color = Color.WHITE
            fill.alpha = (255 * sin(sp * PI.toFloat())).toInt()
            val sx = w * 0.72f
            val sy = h * 0.33f
            hill.reset()
            hill.moveTo(sx, sy - s); hill.quadTo(sx, sy, sx + s, sy)
            hill.quadTo(sx, sy, sx, sy + s); hill.quadTo(sx, sy, sx - s, sy)
            hill.quadTo(sx, sy, sx, sy - s); hill.close()
            c.drawPath(hill, fill)
            fill.alpha = 255
        }
    }

    private fun drawCloud(c: Canvas, cx: Float, cy: Float, r: Float, face: Boolean) {
        fill.color = 0xFFFFFFFF.toInt()
        fill.alpha = if (face) 255 else 170
        c.drawCircle(cx - r * 0.8f, cy + r * 0.2f, r * 0.7f, fill)
        c.drawCircle(cx, cy, r * 0.9f, fill)
        c.drawCircle(cx + r * 0.85f, cy + r * 0.15f, r * 0.75f, fill)
        rect.set(cx - r * 1.4f, cy + r * 0.2f, cx + r * 1.55f, cy + r * 0.9f)
        c.drawRoundRect(rect, r * 0.35f, r * 0.35f, fill)
        fill.alpha = 255
        if (!face) return
        // Face: eyes (they blink), a smile and rosy cheeks.
        val blink = if (t in 0.72f..0.76f) 0.12f else 1f
        fill.color = 0xFF3A2F5C.toInt()
        for (sx in floatArrayOf(-0.38f, 0.38f)) {
            rect.set(cx + r * sx - r * 0.09f, cy + r * 0.12f - r * 0.12f * blink, cx + r * sx + r * 0.09f, cy + r * 0.12f + r * 0.12f * blink)
            c.drawOval(rect, fill)
        }
        stroke.color = 0xFF3A2F5C.toInt()
        stroke.strokeWidth = r * 0.07f
        stroke.strokeCap = Paint.Cap.ROUND
        rect.set(cx - r * 0.17f, cy + r * 0.12f, cx + r * 0.17f, cy + r * 0.42f)
        c.drawArc(rect, 20f, 140f, false, stroke)
        fill.color = 0xFFFF9EB8.toInt()
        fill.alpha = 150
        c.drawCircle(cx - r * 0.66f, cy + r * 0.34f, r * 0.13f, fill)
        c.drawCircle(cx + r * 0.66f, cy + r * 0.34f, r * 0.13f, fill)
        fill.alpha = 255
    }
}
