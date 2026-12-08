package com.promaxx.wallpaper.live

// Design tokens and styled building blocks. The look: pure AMOLED black, near-black glass surfaces, a violet-to-indigo gradient,
// thin elegant lines, soft gloss on top edges, and a serif display face for titles. Everything is code-built (no XML).

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import kotlin.math.roundToInt

object Ui {
    val BG = 0xFF000000.toInt()              // AMOLED black
    val SURFACE = 0xFF0A0A10.toInt()
    val SURFACE2 = 0xFF121219.toInt()
    val SURFACE3 = 0xFF1B1B26.toInt()
    val STROKE = 0x1FFFFFFF
    val TEXT = 0xFFF3F1FB.toInt()
    val TEXT2 = 0xFF8E8BA6.toInt()
    val ACCENT = 0xFF9B7BFF.toInt()          // violet
    val ACCENT2 = 0xFF5A6BFF.toInt()         // indigo
    val ACCENT_SOFT = 0x339B7BFF
    val DANGER = 0xFFFF5D7A.toInt()

    private val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val LIGHT: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)

    fun dp(c: Context, v: Float): Float = v * c.resources.displayMetrics.density
    fun dpi(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).roundToInt()

    /** The elegant display face used for titles. */
    fun serif(c: Context): Typeface = FontStore.typeface(c, "asset:fonts/DMSerifDisplay-Regular.ttf")

    fun haptic(v: View, kind: Int = HapticFeedbackConstants.CLOCK_TICK) {
        if (AppSettings.haptics(v.context)) v.performHapticFeedback(kind)
    }

    // ---------- surfaces ----------
    fun round(c: Context, color: Int, radiusDp: Float, strokeColor: Int = 0, strokeDp: Float = 0f) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(c, radiusDp)
        if (strokeDp > 0f) setStroke(dp(c, strokeDp).roundToInt().coerceAtLeast(1), strokeColor)
    }

    fun gradient(c: Context, radiusDp: Float, from: Int, to: Int) =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(from, to)).apply { cornerRadius = dp(c, radiusDp) }

    /** Near-black glass: a faint violet-to-white gradient border, a dark fill, and a soft gloss along the top edge. */
    fun glass(c: Context, radiusDp: Float): Drawable {
        val r = dp(c, radiusDp)
        val border = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0x66B79CFF, 0x14FFFFFF, 0x44705CFF)).apply { cornerRadius = r }
        val fill = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFA10101A.toInt(), 0xFA08080D.toInt())).apply { cornerRadius = r - dp(c, 1f) }
        val gloss = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x1EFFFFFF, 0x00FFFFFF)).apply { cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
        val ld = LayerDrawable(arrayOf(border, fill, gloss))
        val one = dpi(c, 1)
        ld.setLayerInset(1, one, one, one, one)
        ld.setLayerInset(2, one, one, one, 0)
        ld.setLayerHeight(2, dpi(c, 54))
        ld.setLayerGravity(2, Gravity.TOP)
        return ld
    }

    /** The violet gradient with a glossy highlight on its upper half. */
    fun gradientGloss(c: Context, radiusDp: Float): Drawable {
        val r = dp(c, radiusDp)
        val base = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(ACCENT, ACCENT2)).apply { cornerRadius = r }
        val gloss = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x44FFFFFF, 0x00FFFFFF)).apply { cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
        val rim = GradientDrawable().apply { setColor(0); cornerRadius = r; setStroke(dpi(c, 1), 0x33FFFFFF) }
        val ld = LayerDrawable(arrayOf(base, gloss, rim))
        ld.setLayerHeight(1, dpi(c, 22))
        ld.setLayerGravity(1, Gravity.TOP)
        return ld
    }

    // ---------- text ----------
    fun text(c: Context, s: String, sizeSp: Float = 13f, color: Int = TEXT, medium: Boolean = false, spacing: Float = 0f) =
        TextView(c).apply {
            text = s; textSize = sizeSp; setTextColor(color); letterSpacing = spacing
            typeface = if (medium) MEDIUM else Typeface.create("sans-serif", Typeface.NORMAL)
        }

    /** Small caps label above a group of controls. */
    fun section(c: Context, s: String) = text(c, s.uppercase(), 10.5f, TEXT2, true, 0.16f).apply {
        setPadding(dpi(c, 2), dpi(c, 14), 0, dpi(c, 8))
    }

    fun title(c: Context, s: String) = text(c, s, 24f, TEXT).apply {
        typeface = serif(c)
        setPadding(0, dpi(c, 2), 0, dpi(c, 4))
    }

    fun space(c: Context, h: Int) = View(c).apply { layoutParams = LinearLayout.LayoutParams(1, dpi(c, h)) }

    /** Gentle shrink while pressed. Returns false so clicks still arrive. */
    fun press(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }
            false
        }
    }

    fun card(c: Context) = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = round(c, SURFACE2, 18f, STROKE, 1f)
        setPadding(dpi(c, 14), dpi(c, 10), dpi(c, 14), dpi(c, 12))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { setMargins(0, 0, 0, dpi(c, 8)) }
    }

    fun button(c: Context, label: String, primary: Boolean = false, onClick: () -> Unit) = TextView(c).apply {
        text = label; textSize = 13.5f; gravity = Gravity.CENTER
        setTextColor(if (primary) Color.WHITE else TEXT)
        typeface = MEDIUM
        setPadding(dpi(c, 14), dpi(c, 11), dpi(c, 14), dpi(c, 11))
        background = if (primary) gradientGloss(c, 14f) else round(c, SURFACE3, 14f, STROKE, 1f)
        isClickable = true
        setOnClickListener { haptic(this, HapticFeedbackConstants.KEYBOARD_TAP); onClick() }
        press(this)
    }

    /** A selectable pill. */
    class Chip(c: Context, label: String, private val onClick: () -> Unit) : TextView(c) {
        private val ctx = c
        init {
            text = label; textSize = 12.5f; typeface = MEDIUM
            setPadding(dpi(c, 13), dpi(c, 7), dpi(c, 13), dpi(c, 7))
            gravity = Gravity.CENTER
            isClickable = true
            setOnClickListener { haptic(this); onClick() }
            press(this)
            setOn(false)
        }
        fun setOn(on: Boolean) {
            if (on) {
                background = round(ctx, ACCENT_SOFT, 16f, ACCENT, 1f)
                setTextColor(0xFFD9CEFF.toInt())
            } else {
                background = round(ctx, SURFACE3, 16f, STROKE, 1f)
                setTextColor(TEXT2)
            }
        }
    }

    fun chipRowParams(c: Context) = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        .apply { setMargins(0, 0, dpi(c, 7), 0) }

    /** Label + switch on one row. [set] changes it without calling [onChange]. */
    class SwitchRow(c: Context, title: String, subtitle: String? = null, private val onChange: (Boolean) -> Unit) : LinearLayout(c) {
        private val sw = SwitchCompat(c)
        private var silent = false
        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val col = LinearLayout(c).apply {
                orientation = VERTICAL
                addView(text(c, title, 13.5f, TEXT))
                if (subtitle != null) addView(text(c, subtitle, 11.5f, TEXT2))
            }
            addView(col, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            sw.thumbTintList = ColorStateList.valueOf(Color.WHITE)
            sw.trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(ACCENT, SURFACE3))
            sw.setOnCheckedChangeListener { _, on -> if (!silent) { haptic(this); onChange(on) } }
            addView(sw)
            setPadding(0, dpi(c, 5), 0, dpi(c, 5))
        }
        fun set(on: Boolean) { silent = true; sw.isChecked = on; silent = false }
    }

    /** Title + value readout + a thin slider. [set] moves it without calling [onUser]. */
    class Slider(
        private val c: Context, title: String, private val min: Float, private val max: Float,
        private val fmt: (Float) -> String, private val onUser: (Float) -> Unit,
    ) {
        private val steps = 1000
        /** Values the thumb "pauses" on (see [snapTo]). */
        private var snaps: List<Float> = emptyList()
        private var lastSnap: Float? = null
        private var adjusting = false
        private val valueView = text(c, "", 11.5f, TEXT2)
        val seek = SeekBar(c)
        var onStop: (() -> Unit)? = null
        val view = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dpi(c, 3), 0, dpi(c, 3))
        }

        init {
            val head = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(text(c, title, 12.5f, TEXT), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(valueView)
            }
            view.addView(head)
            seek.max = steps
            thin(seek)
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (adjusting) return
                    var v = min + p / steps.toFloat() * (max - min)
                    if (fromUser && snaps.isNotEmpty()) {
                        // Pause on the detent: the thumb stays put until the finger has moved clearly past it, with a small tick.
                        val hit = SnapOps.snapValue(v, snaps, SnapOps.sliderTolerance(min, max))
                        if (hit != null) {
                            v = hit
                            adjusting = true
                            seek.progress = ((hit - min) / (max - min) * steps).roundToInt().coerceIn(0, steps)
                            adjusting = false
                            if (hit != lastSnap) haptic(seek)
                        }
                        lastSnap = hit
                    }
                    valueView.text = fmt(v)
                    if (fromUser) onUser(v)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) { onStop?.invoke() }
            })
            view.addView(seek, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpi(c, 26)))
        }

        /** Makes the slider pause (with a tick) at these values, for example 0 and 50%. Returns the slider so it can be chained. */
        fun snapTo(vararg points: Float): Slider { snaps = points.toList(); return this }

        /** A hairline track with a gradient fill and a small round thumb. */
        private fun thin(s: SeekBar) {
            val bg = GradientDrawable().apply { setColor(0x2EFFFFFF); cornerRadius = dp(c, 2f) }
            val fill = ClipDrawable(GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(ACCENT, ACCENT2)).apply { cornerRadius = dp(c, 2f) },
                Gravity.START, ClipDrawable.HORIZONTAL)
            val ld = LayerDrawable(arrayOf(bg, fill))
            ld.setId(0, android.R.id.background)
            ld.setId(1, android.R.id.progress)
            for (i in 0..1) { ld.setLayerHeight(i, dpi(c, 2)); ld.setLayerGravity(i, Gravity.CENTER_VERTICAL) }
            s.progressDrawable = ld
            s.thumb = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(Color.WHITE); setSize(dpi(c, 14), dpi(c, 14)); setStroke(dpi(c, 3), 0x669B7BFF)
            }
            s.splitTrack = false
            s.setPadding(dpi(c, 9), 0, dpi(c, 9), 0)
        }

        fun set(v: Float) {
            seek.progress = ((v - min) / (max - min) * steps).roundToInt().coerceIn(0, steps)
            valueView.text = fmt(v)
        }

        /** Replaces the hairline with a colour gradient (hue, lightness ...), a slim rounded bar. */
        fun gradientTrack(colors: IntArray) {
            val inner = (seek.background as? InsetDrawable)?.drawable as? GradientDrawable
            if (inner != null) {
                inner.colors = colors
            } else {
                val g = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors).apply { cornerRadius = dp(c, 6f) }
                seek.background = InsetDrawable(g, 0, dpi(c, 9), 0, dpi(c, 9))
            }
            seek.progressDrawable = ColorDrawable(Color.TRANSPARENT)
        }
    }
}

enum class Icon { PHOTO, SUBJECT, CLOCK, COLOUR, LAYERS, LIBRARY, SETTINGS, CLOSE, PLUS, BACK, UNDO, REDO, HELP }

/** Minimal line icons (1.6 dp round strokes) drawn on a 24-unit grid. */
class LineIcon(context: Context, private val icon: Icon, tintInit: Int = Ui.TEXT2) : View(context) {
    private var tintColor = tintInit
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    private val r = RectF()

    fun setTint(c: Int) { tintColor = c; invalidate() }

    override fun onDraw(c: Canvas) {
        val s = width.coerceAtMost(height) / 24f
        c.save()
        c.translate((width - 24f * s) / 2f, (height - 24f * s) / 2f)
        c.scale(s, s)
        p.color = tintColor
        p.strokeWidth = 1.6f * 24f / (24f)   // 1.6 units on the 24 grid
        p.style = Paint.Style.STROKE
        p.pathEffect = null
        when (icon) {
            Icon.PHOTO -> {
                r.set(3.5f, 4.5f, 20.5f, 19.5f); c.drawRoundRect(r, 3f, 3f, p)
                c.drawCircle(9f, 10f, 1.7f, p)
                path.reset(); path.moveTo(4f, 17.5f); path.lineTo(9.5f, 12.5f); path.lineTo(13.5f, 16f); path.lineTo(16.5f, 13.5f); path.lineTo(20f, 17f)
                c.drawPath(path, p)
            }
            Icon.SUBJECT -> {
                p.pathEffect = DashPathEffect(floatArrayOf(2.4f, 2.4f), 0f)
                r.set(3.5f, 3.5f, 20.5f, 20.5f); c.drawRoundRect(r, 4.5f, 4.5f, p)
                p.pathEffect = null
                c.drawCircle(12f, 10.2f, 2.6f, p)
                path.reset(); path.moveTo(7.3f, 17.6f); path.quadTo(12f, 11.6f, 16.7f, 17.6f)
                c.drawPath(path, p)
            }
            Icon.CLOCK -> {
                c.drawCircle(12f, 12f, 8.5f, p)
                path.reset(); path.moveTo(12f, 7.3f); path.lineTo(12f, 12f); path.lineTo(15.3f, 13.9f)
                c.drawPath(path, p)
            }
            Icon.COLOUR -> {
                path.reset()
                path.moveTo(12f, 3.5f)
                path.cubicTo(12f, 3.5f, 6f, 10f, 6f, 14.4f)
                path.cubicTo(6f, 17.9f, 8.7f, 20.5f, 12f, 20.5f)
                path.cubicTo(15.3f, 20.5f, 18f, 17.9f, 18f, 14.4f)
                path.cubicTo(18f, 10f, 12f, 3.5f, 12f, 3.5f)
                path.close()
                c.drawPath(path, p)
            }
            Icon.LAYERS -> {
                path.reset(); path.moveTo(12f, 3.5f); path.lineTo(20.5f, 8f); path.lineTo(12f, 12.5f); path.lineTo(3.5f, 8f); path.close()
                c.drawPath(path, p)
                path.reset(); path.moveTo(3.5f, 12f); path.lineTo(12f, 16.5f); path.lineTo(20.5f, 12f)
                c.drawPath(path, p)
                path.reset(); path.moveTo(3.5f, 16f); path.lineTo(12f, 20.5f); path.lineTo(20.5f, 16f)
                c.drawPath(path, p)
            }
            Icon.LIBRARY -> {
                for ((x, y) in listOf(4f to 4f, 13.5f to 4f, 4f to 13.5f, 13.5f to 13.5f)) {
                    r.set(x, y, x + 6.5f, y + 6.5f); c.drawRoundRect(r, 1.8f, 1.8f, p)
                }
            }
            Icon.SETTINGS -> {
                for ((y, x) in listOf(7f to 9f, 12f to 15f, 17f to 8f)) {
                    c.drawLine(4f, y, 20f, y, p)
                    p.style = Paint.Style.FILL; val keep = p.color; p.color = Ui.BG; c.drawCircle(x, y, 2.5f, p)
                    p.style = Paint.Style.STROKE; p.color = keep; c.drawCircle(x, y, 2.3f, p)
                }
            }
            Icon.CLOSE -> { c.drawLine(6f, 6f, 18f, 18f, p); c.drawLine(18f, 6f, 6f, 18f, p) }
            Icon.PLUS -> { c.drawLine(12f, 5f, 12f, 19f, p); c.drawLine(5f, 12f, 19f, 12f, p) }
            Icon.BACK -> {
                path.reset(); path.moveTo(14.5f, 5.5f); path.lineTo(8f, 12f); path.lineTo(14.5f, 18.5f)
                c.drawPath(path, p)
            }
            Icon.UNDO, Icon.REDO -> {
                // a curved arrow; Redo is the same drawing mirrored
                if (icon == Icon.REDO) { c.translate(24f, 0f); c.scale(-1f, 1f) }
                path.reset(); path.moveTo(9.5f, 5f); path.lineTo(4.5f, 9.5f); path.lineTo(9.5f, 14f)
                c.drawPath(path, p)
                path.reset(); path.moveTo(5f, 9.5f); path.lineTo(13.5f, 9.5f)
                path.cubicTo(17.5f, 9.5f, 20f, 12f, 20f, 15f); path.cubicTo(20f, 18f, 17.5f, 19.8f, 14f, 19.8f); path.lineTo(9f, 19.8f)
                c.drawPath(path, p)
            }
            Icon.HELP -> {
                c.drawCircle(12f, 12f, 8.5f, p)
                path.reset(); path.moveTo(9.3f, 9.6f); path.cubicTo(9.3f, 7.4f, 14.7f, 7.4f, 14.7f, 9.8f); path.cubicTo(14.7f, 11.6f, 12f, 11.6f, 12f, 13.6f)
                c.drawPath(path, p)
                p.style = Paint.Style.FILL; c.drawCircle(12f, 16.6f, 0.9f, p); p.style = Paint.Style.STROKE
            }
        }
        c.restore()
    }
}

/** A small "LIVE" pill with a softly pulsing dot: the preview is the real wallpaper, updating as you edit. */
class LiveBadge(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3DDC84.toInt() }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFEDEAF8.toInt(); textSize = 10f * d; letterSpacing = 0.14f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val r = RectF()
    private var pulse = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1600; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
        addUpdateListener { pulse = it.animatedValue as Float; invalidate() }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) { if (!anim.isStarted) anim.start() } else anim.cancel()
    }
    override fun onMeasure(w: Int, h: Int) { setMeasuredDimension((58 * d).roundToInt(), (24 * d).roundToInt()) }

    override fun onDraw(c: Canvas) {
        r.set(0f, 0f, width.toFloat(), height.toFloat())
        bg.color = 0xB0000000.toInt(); bg.style = Paint.Style.FILL
        c.drawRoundRect(r, height / 2f, height / 2f, bg)
        bg.color = 0x33FFFFFF; bg.style = Paint.Style.STROKE; bg.strokeWidth = 1f * d
        c.drawRoundRect(r, height / 2f, height / 2f, bg)
        val cx = 12f * d
        val cy = height / 2f
        dot.alpha = (255 * (1f - pulse)).toInt() / 3
        c.drawCircle(cx, cy, (3.5f + 4f * pulse) * d, dot)                      // expanding ring
        dot.alpha = 255
        c.drawCircle(cx, cy, 3.2f * d, dot)
        c.drawText("LIVE", 20f * d, cy + 3.6f * d, label)
    }
}
