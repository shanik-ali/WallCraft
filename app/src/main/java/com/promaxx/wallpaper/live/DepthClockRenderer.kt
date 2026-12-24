package com.promaxx.wallpaper.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The time as numbers. The text for each part is made when drawing, in the chosen number system. */
data class ClockText(val hour24: Int, val minute: Int, val is24: Boolean, val millis: Long, val batteryPercent: Int = -1, val weather: String = "")

object ClockFormatter {
    fun isCharging(c: Context): Boolean = try {
        val i = c.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        (i?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    } catch (e: Exception) { false }

    /** Battery level from the sticky battery broadcast (no permission, no listener). -1 when unknown. */
    fun batteryPercent(c: Context): Int = try {
        val i = c.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
        val level = i?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else -1
    } catch (e: Exception) { -1 }

    fun now(c: Context): ClockText {
        val cal = Calendar.getInstance()
        return ClockText(
            hour24 = cal.get(Calendar.HOUR_OF_DAY),
            minute = cal.get(Calendar.MINUTE),
            is24 = android.text.format.DateFormat.is24HourFormat(c),
            millis = cal.timeInMillis,
            batteryPercent = batteryPercent(c),
            weather = WeatherStore.text(c),
        )
    }
}

/** One thing in the stacking order. A subject's [x],[y] is where its picture sits in the background image. */
sealed interface StackItem {
    class Subject(val bitmap: Bitmap, val x: Int, val y: Int) : StackItem
    class Clock(val part: ClockPart) : StackItem
}

/**
 * Where a part sits and how big its box is. [ax],[ay] = anchor, [rot] = its own turn (degrees) around the anchor,
 * [rect] = the box relative to the anchor before turning. All in pixels, before the clock's stretch.
 */
class PartGeo(val ax: Float, val ay: Float, val rot: Float, val rect: RectF)

/**
 * Draws the background, then every item back to front: subject layers and the clock's parts in the order the user chose.
 * A digital clock has Hour, Minute, Date, Caption; an analog one also has a Dial, and its Hour and Minute are the hands.
 * Used by the live wallpaper, the in-app editor, the thumbnails and the style cards, so they always match.
 * [fonts] turns a font key into a Typeface.
 */
class DepthClockRenderer(private val fonts: (String) -> Typeface) {
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val cutoutDebugPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = PorterDuffColorFilter(Color.rgb(255, 40, 40), PorterDuff.Mode.SRC_ATOP)
        alpha = 150
    }
    private val matrix = Matrix()
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()

    /** The clock's total turn. */
    fun groupRotation(s: ClockSettings): Float = s.rotation

    /** [highlight] paints one subject layer red on top. [showHandles] draws the edit box (editor only). */
    fun draw(
        c: Canvas, w: Int, h: Int, bg: Bitmap?, items: List<StackItem>, s: ClockSettings, t: ClockText,
        fit: ImageFit = ImageFit(), highlight: StackItem.Subject? = null, showHandles: Boolean = false,
    ) {
        if (w <= 0 || h <= 0) return                    // nothing to draw into yet (also keeps every divide below safe)
        c.drawColor(Color.BLACK)
        if (bg == null) {
            if (!s.plainBackground) drawClockOnly(c, w, h, s, t)
        } else {
            // The photo and every layer share one fit, so they always line up; the fit never leaves empty edges.
            val f = ViewMath.clamp(fit, bg.width, bg.height, w.toFloat(), h.toFloat())
            drawCover(c, bg, w, h, bitmapPaint, f)
            if (!s.plainBackground) for (item in items) {
                when (item) {
                    is StackItem.Subject -> drawSubject(c, item, bg.width, bg.height, w, h, bitmapPaint, f)
                    is StackItem.Clock -> drawClockPart(c, w, h, s, t, item.part)
                }
            }
            if (highlight != null) drawSubject(c, highlight, bg.width, bg.height, w, h, cutoutDebugPaint, f)
        }
        if (showHandles && !s.plainBackground) drawHandles(c, w, h, s, t)
    }

    // ---------- pieces for the wallpaper's layer cache (the same drawing as draw(), in parts) ----------
    /** Black and the photo, exactly as the start of [draw]. */
    fun drawBackdrop(c: Canvas, w: Int, h: Int, bg: Bitmap?, fit: ImageFit) {
        if (w <= 0 || h <= 0) return
        c.drawColor(Color.BLACK)
        if (bg != null) drawCover(c, bg, w, h, bitmapPaint, ViewMath.clamp(fit, bg.width, bg.height, w.toFloat(), h.toFloat()))
    }

    /** Only the subject layers of [items] (clock parts are skipped), drawn over whatever is already on the canvas. */
    fun drawSubjectsOnly(c: Canvas, w: Int, h: Int, bg: Bitmap, items: List<StackItem>, fit: ImageFit) {
        if (w <= 0 || h <= 0) return
        val f = ViewMath.clamp(fit, bg.width, bg.height, w.toFloat(), h.toFloat())
        for (item in items) if (item is StackItem.Subject) drawSubject(c, item, bg.width, bg.height, w, h, bitmapPaint, f)
    }

    /** Subject layers and clock parts in order, without the background. */
    fun drawStack(c: Canvas, w: Int, h: Int, bg: Bitmap, items: List<StackItem>, s: ClockSettings, t: ClockText, fit: ImageFit) {
        if (w <= 0 || h <= 0) return
        val f = ViewMath.clamp(fit, bg.width, bg.height, w.toFloat(), h.toFloat())
        for (item in items) {
            when (item) {
                is StackItem.Subject -> drawSubject(c, item, bg.width, bg.height, w, h, bitmapPaint, f)
                is StackItem.Clock -> drawClockPart(c, w, h, s, t, item.part)
            }
        }
    }

    /** All parts of the current style in their default order, no background (no image loaded, style cards, thumbnails). */
    fun drawClockOnly(c: Canvas, w: Int, h: Int, s: ClockSettings, t: ClockText) {
        val st = ClockStyles.byId(s.style)
        for (p in st.partsFor(s)) drawClockPart(c, w, h, s, t, p)
    }

    // ---------- pictures ----------
    private fun drawCover(c: Canvas, b: Bitmap, w: Int, h: Int, paint: Paint, fit: ImageFit) {
        val fw = w.toFloat()
        val fh = h.toFloat()
        val s = ViewMath.scale(b.width, b.height, fw, fh, fit)
        matrix.reset()
        matrix.setScale(s, s)
        matrix.postTranslate(ViewMath.tx(b.width, fw, s, fit), ViewMath.ty(b.height, fh, s, fit))
        c.drawBitmap(b, matrix, paint)
    }

    /** Same scale and position as the background, so every layer lines up with it exactly. */
    private fun drawSubject(c: Canvas, sub: StackItem.Subject, bgW: Int, bgH: Int, w: Int, h: Int, paint: Paint, fit: ImageFit) {
        val fw = w.toFloat()
        val fh = h.toFloat()
        val s = ViewMath.scale(bgW, bgH, fw, fh, fit)
        matrix.reset()
        matrix.setScale(s, s)
        matrix.postTranslate(ViewMath.tx(bgW, fw, s, fit) + sub.x * s, ViewMath.ty(bgH, fh, s, fit) + sub.y * s)
        c.drawBitmap(sub.bitmap, matrix, paint)
    }

    // ---------- text of each part ----------
    private fun dateLocale(s: ClockSettings): Locale = s.numerals.locale?.let { Locale(it) } ?: Locale.getDefault()

    private fun partText(st: ClockStyle, s: ClockSettings, t: ClockText, part: ClockPart): String = when {
        part == ClockPart.HOUR -> {
            val h12 = if (t.hour24 % 12 == 0) 12 else t.hour24 % 12
            NumeralOps.format(if (t.is24) t.hour24 else h12, s.numerals, pad = t.is24, minute = false)
        }
        part == ClockPart.MINUTE -> NumeralOps.format(t.minute, s.numerals, pad = true, minute = true)
        part == ClockPart.DATE -> {
            val loc = dateLocale(s)
            var d = SimpleDateFormat(DateFormats.pattern(s.dateFormat, st.dateFormat), loc).format(Date(t.millis))
            if (st.dateUpper) d = d.uppercase(loc)
            NumeralOps.digits(d, s.numerals)
        }
        part.isCaption -> CaptionTokens.expand(s.captionText(part).trim(), t.batteryPercent, t.weather)
        else -> ""                                           // FACE
    }

    private fun hasArabicLetters(str: String) = str.any { it in '\u0600'..'\u06FF' && !it.isDigit() }

    private fun setupText(size: Float, st: ClockStyle, s: ClockSettings, ps: PartStyle, pl: Place, str: String = "") {
        text.typeface = fonts(ps.font ?: s.font)
        text.textSize = size * pl.scale * ps.scale
        // Letter spacing would break the joined letters of Arabic text, so it is switched off for it.
        text.letterSpacing = if (hasArabicLetters(str)) 0f else st.spacing + s.spacing + ps.spacing
        text.textAlign = when (pl.align) { Al.LEFT -> Paint.Align.LEFT; Al.CENTER -> Paint.Align.CENTER; Al.RIGHT -> Paint.Align.RIGHT }
        if (ps.outline) {
            text.style = Paint.Style.STROKE
            text.strokeWidth = max(1.5f, text.textSize * 0.025f)
        } else {
            text.style = Paint.Style.FILL
            text.strokeWidth = 0f
        }
        text.shader = null
        text.strokeJoin = Paint.Join.MITER
        text.color = ps.color
        if (st.glow) text.setShadowLayer(text.textSize * 0.12f, 0f, 0f, ps.color) else text.clearShadowLayer()
    }

    // ---------- effects (see EffectOps for the colours) ----------
    private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    private fun vRamp(st: Stops, top: Float, bottom: Float): Shader =
        LinearGradient(0f, top, 0f, if (bottom - top < 1f) top + 1f else bottom, st.colors, st.pos, Shader.TileMode.CLAMP)

    /** The shader that paints an effect over the box, or null when the effect is a flat colour. */
    private fun fxShader(ps: PartStyle, l: Float, t: Float, r: Float, b: Float): Shader? {
        val bb = if (b - t < 1f) t + 1f else b
        val rr = if (r - l < 1f) l + 1f else r
        return when (ps.effect) {
            Effect.METALLIC -> vRamp(EffectOps.metallic(ps.color, ps.strength), t, bb)
            Effect.LIQUID -> vRamp(EffectOps.liquid(ps.color, ps.strength), t, bb)
            Effect.GLASS -> vRamp(EffectOps.glassBody(ps.color, ps.strength), t, bb)
            Effect.EXTRUDE -> vRamp(EffectOps.extrudeFace(ps.color), t, bb)
            Effect.BLAST -> vRamp(EffectOps.blast(ps.color, ps.color2, ps.strength), t, bb)
            Effect.GRADIENT -> EffectOps.gradient(ps.color, ps.color2).let { LinearGradient(l, t, rr, bb, it.colors, it.pos, Shader.TileMode.CLAMP) }
            Effect.PEARL -> EffectOps.pearl(ps.color, ps.strength).let { LinearGradient(l, t, l + (rr - l) * 0.5f, bb, it.colors, it.pos, Shader.TileMode.MIRROR) }
            else -> null
        }
    }

    /** The plain colour a shape is drawn in under an effect (fluorescent has a bright core, matte is slightly greyed). */
    private fun flat(ps: PartStyle): Int = when (ps.effect) {
        Effect.NEON -> withAlpha(EffectOps.neonCore(ps.color, ps.strength), Color.alpha(ps.color))
        Effect.MATTE -> withAlpha(EffectOps.matte(ps.color, ps.strength), Color.alpha(ps.color))
        else -> ps.color
    }

    /** Gives a shape paint (hands, rings, ticks) the element's effect. The colour must already be set. Call [fxEnd] afterwards. */
    private fun fxBegin(p: Paint, ps: PartStyle, l: Float, t: Float, r: Float, b: Float, ref: Float) {
        p.shader = fxShader(ps, l, t, r, b)
        val rad = EffectOps.glowRadius(ps.effect, ref * 0.35f, ps.strength)
        when (ps.effect) {
            Effect.NEON -> p.setShadowLayer(rad, 0f, 0f, withAlpha(ps.color, 255))
            Effect.BLAST -> p.setShadowLayer(rad, 0f, 0f, EffectOps.opaque(ps.color2))
            Effect.MATTE, Effect.METALLIC, Effect.LIQUID, Effect.PEARL -> p.setShadowLayer(rad, 0f, rad * 0.5f, 0x55000000)
            Effect.GLASS -> p.setShadowLayer(rad, 0f, rad * 0.5f, 0x33000000)
            Effect.EXTRUDE -> {                                   // a hard shadow reads as depth
                val off = EffectOps.depth(ref * 0.35f, ps.strength) * 0.8f
                p.setShadowLayer(0.5f, off, off, withAlpha(EffectOps.extrudeColor(ps.color, 0.6f), 255))
            }
            else -> p.clearShadowLayer()
        }
    }

    private fun fxEnd(p: Paint) { p.shader = null; p.clearShadowLayer() }

    /** Draws [str] with the element's effect. [text] must already be set up for this element (see [setupText]). */
    private fun drawFx(c: Canvas, str: String, ps: PartStyle, x: Float, y: Float) {
        val fx = ps.effect
        if (fx == Effect.SOLID) { c.drawText(str, x, y, text); return }
        val ts = text.textSize
        val fm = text.fontMetrics
        val tw = text.measureText(str)
        val l = when (text.textAlign) { Paint.Align.LEFT -> x; Paint.Align.CENTER -> x - tw / 2f; else -> x - tw }
        val top = y + fm.ascent
        val bottom = y + fm.descent
        val alpha = Color.alpha(ps.color)
        val oldStyle = text.style
        val oldWidth = text.strokeWidth
        val rad = EffectOps.glowRadius(fx, ts, ps.strength)
        when (fx) {
            Effect.MATTE -> {
                text.color = withAlpha(EffectOps.matte(ps.color, ps.strength), alpha)
                text.setShadowLayer(rad, 0f, rad * 0.5f, 0x59000000)
                c.drawText(str, x, y, text)
            }
            Effect.LIQUID, Effect.PEARL, Effect.GRADIENT -> {
                if (rad > 0f) text.setShadowLayer(rad, 0f, rad * 0.6f, 0x66000000)
                text.shader = fxShader(ps, l, top, l + tw, bottom)
                text.color = withAlpha(-1, alpha)
                c.drawText(str, x, y, text)
                text.clearShadowLayer()
                if (fx == Effect.LIQUID) {
                    // a white gloss over the upper half of every letter
                    val g = EffectOps.glossAlpha(ps.strength)
                    text.shader = LinearGradient(0f, top, 0f, top + (bottom - top) * 0.52f, withAlpha(-1, g), 0x00FFFFFF, Shader.TileMode.CLAMP)
                    text.color = withAlpha(-1, alpha)
                    c.drawText(str, x, y, text)
                } else if (fx == Effect.PEARL) {
                    // a soft white band of light running across
                    val g = (EffectOps.glossAlpha(ps.strength) * 0.8f).toInt()
                    text.shader = LinearGradient(l, top, l + tw * 0.7f, bottom,
                        intArrayOf(0x00FFFFFF, withAlpha(-1, g), 0x00FFFFFF), floatArrayOf(0.25f, 0.5f, 0.75f), Shader.TileMode.CLAMP)
                    text.color = withAlpha(-1, alpha)
                    c.drawText(str, x, y, text)
                }
            }
            Effect.METALLIC -> {
                // car paint: a dark painted lip, the paint with its reflections, then a clear-coat gloss over the top
                text.style = Paint.Style.STROKE
                text.strokeJoin = Paint.Join.ROUND
                text.strokeWidth = max(1.5f, ts * 0.035f)
                text.color = withAlpha(EffectOps.metalEdge(ps.color), alpha)
                text.setShadowLayer(rad, 0f, rad * 0.6f, 0x66000000)
                c.drawText(str, x, y, text)
                text.clearShadowLayer()
                text.style = oldStyle
                text.strokeWidth = oldWidth
                text.shader = fxShader(ps, l, top, l + tw, bottom)
                text.color = withAlpha(-1, alpha)
                c.drawText(str, x, y, text)
                text.shader = LinearGradient(0f, top, 0f, top + (bottom - top) * 0.46f, withAlpha(-1, EffectOps.glossAlpha(ps.strength)), 0x00FFFFFF, Shader.TileMode.CLAMP)
                text.color = withAlpha(-1, alpha)
                c.drawText(str, x, y, text)
            }
            Effect.GLASS -> {
                // iOS-style liquid glass: a translucent frosted body, then a light rim that is bright at the top-left and catches again bottom-right
                text.setShadowLayer(rad, 0f, rad * 0.5f, 0x33000000)
                text.shader = fxShader(ps, l, top, l + tw, bottom)
                text.color = withAlpha(-1, alpha)
                c.drawText(str, x, y, text)
                text.clearShadowLayer()
                val rim = EffectOps.glassRim(ps.strength)
                text.style = Paint.Style.STROKE
                text.strokeJoin = Paint.Join.ROUND
                text.strokeWidth = max(1.2f, ts * 0.024f)
                text.shader = LinearGradient(l, top, l + tw, bottom, rim.colors, rim.pos, Shader.TileMode.CLAMP)
                text.color = withAlpha(-1, alpha)
                c.drawText(str, x, y, text)
                text.style = oldStyle
                text.strokeWidth = oldWidth
            }
            Effect.EXTRUDE -> {
                // 3D: layered copies pushed down-right and getting darker form the side wall, the lit face sits on top
                val depthPx = EffectOps.depth(ts, ps.strength)
                val n = EffectOps.extrudeSteps(depthPx)
                text.strokeJoin = Paint.Join.ROUND
                for (i in n downTo 1) {
                    val t = i.toFloat() / n
                    val off = depthPx * t * 0.8f
                    text.color = withAlpha(EffectOps.extrudeColor(ps.color, t), alpha)
                    if (i == n) text.setShadowLayer(ts * 0.05f, off, off, 0x66000000) else text.clearShadowLayer()
                    c.drawText(str, x + off, y + off, text)
                }
                text.clearShadowLayer()
                text.shader = fxShader(ps, l, top, l + tw, bottom)
                text.color = withAlpha(-1, alpha)
                c.drawText(str, x, y, text)
                text.shader = null
                text.style = Paint.Style.STROKE
                text.strokeWidth = max(1f, ts * 0.01f)
                text.color = withAlpha(EffectOps.lighten(ps.color, 0.75f), (alpha * 0.55f).toInt())
                c.drawText(str, x, y, text)
                text.style = oldStyle
                text.strokeWidth = oldWidth
            }
            Effect.NEON -> {
                val glow = withAlpha(EffectOps.opaque(ps.color), alpha)
                text.color = glow
                text.setShadowLayer(rad, 0f, 0f, glow)
                c.drawText(str, x, y, text)
                text.setShadowLayer(rad * 0.45f, 0f, 0f, glow)
                c.drawText(str, x, y, text)
                text.color = withAlpha(EffectOps.neonCore(ps.color, ps.strength), alpha)
                text.setShadowLayer(rad * 0.2f, 0f, 0f, glow)
                c.drawText(str, x, y, text)
            }
            Effect.BLAST -> {
                val edge = EffectOps.opaque(ps.color2)
                text.style = Paint.Style.STROKE
                text.strokeJoin = Paint.Join.ROUND
                text.clearShadowLayer()
                val n = EffectOps.echoCount(ps.strength)
                for (i in n downTo 1) {                       // shock-wave outlines, the outer ones fainter
                    text.strokeWidth = ts * 0.045f * i + max(1f, ts * 0.01f)
                    text.color = withAlpha(edge, (alpha * (0.34f / i + 0.06f)).toInt())
                    c.drawText(str, x, y, text)
                }
                text.style = oldStyle
                text.strokeWidth = oldWidth
                text.setShadowLayer(rad, 0f, 0f, withAlpha(edge, 255))
                text.shader = fxShader(ps, l, top, l + tw, bottom)
                text.color = withAlpha(-1, alpha)
                c.drawText(str, x, y, text)
            }
            else -> c.drawText(str, x, y, text)
        }
        text.shader = null
        text.clearShadowLayer()
        text.strokeJoin = Paint.Join.MITER
        text.style = oldStyle
        text.strokeWidth = oldWidth
    }

    // ---------- clock parts ----------
    /** Every part is drawn around the same centre, with the same move / rotate / stretch, so they stay together. */
    private fun drawClockPart(c: Canvas, w: Int, h: Int, s: ClockSettings, t: ClockText, part: ClockPart) {
        val ps = s.part(part)
        if (!ps.visible) return
        val st = ClockStyles.byId(s.style)
        val an = st.analog
        if (part == ClockPart.FACE && an == null) return
        val isHand = an != null && (part == ClockPart.HOUR || part == ClockPart.MINUTE || part == ClockPart.FACE)
        val str = if (isHand) "" else partText(st, s, t, part)
        if (!isHand && str.isEmpty()) return
        val size = h * s.size * st.sizeMul

        c.save()
        c.translate(s.x * w, s.y * h)
        c.rotate(groupRotation(s))
        c.scale(s.stretchX, s.stretchY)
        if (isHand) {
            drawAnalogPart(c, size, st, an!!, s, ps, part, t)
        } else {
            drawDigitalPart(c, size, st, s, ps, part, str)
        }
        c.restore()
    }

    private fun drawDigitalPart(c: Canvas, size: Float, st: ClockStyle, s: ClockSettings, ps: PartStyle, part: ClockPart, str: String) {
        val pl = st.place(part)
        if (part == ClockPart.HOUR && st.ringR > 0f) {
            val rr = st.ringR * size
            shape.style = Paint.Style.STROKE
            shape.strokeWidth = max(1.5f, size * 0.03f)
            shape.color = flat(ps)
            fxBegin(shape, ps, -rr, st.ringY * size - rr, rr, st.ringY * size + rr, size)
            c.drawCircle(0f, st.ringY * size, rr, shape)
            fxEnd(shape)
        }
        setupText(size, st, s, ps, pl, str)
        c.save()
        c.translate((pl.x + ps.dx) * size, (pl.y + ps.dy) * size)
        c.rotate(pl.rot + ps.rot)
        if (part == ClockPart.DATE && st.pill) {
            // Date in a pill: filled rounded box in the part's colour, text cut out in dark (no effect on the cut-out text).
            val tw = text.measureText(str)
            val ts = text.textSize
            val left = when (pl.align) { Al.CENTER -> -tw / 2f; Al.LEFT -> 0f; Al.RIGHT -> -tw }
            rect.set(left - ts * 0.55f, -ts * 1.0f, left + tw + ts * 0.55f, ts * 0.38f)
            shape.style = Paint.Style.FILL
            shape.color = flat(ps)
            fxBegin(shape, ps, rect.left, rect.top, rect.right, rect.bottom, ts)
            c.drawRoundRect(rect, ts * 0.7f, ts * 0.7f, shape)
            fxEnd(shape)
            text.style = Paint.Style.FILL
            text.color = Color.argb(255, 20, 20, 20)
            text.clearShadowLayer()
            c.drawText(str, 0f, 0f, text)
        } else {
            drawFx(c, str, ps, 0f, 0f)
        }
        c.restore()
        if (part == ClockPart.MINUTE) drawSeparator(c, size, st, s, ps)
    }

    private fun drawSeparator(c: Canvas, size: Float, st: ClockStyle, s: ClockSettings, ps: PartStyle) {
        val x = st.sepX * size
        val y = st.sepY * size
        when (st.sep) {
            Sep.NONE -> {}
            Sep.BAR -> {
                shape.style = Paint.Style.STROKE
                shape.strokeWidth = max(1f, size * 0.012f)
                shape.color = flat(ps)
                fxBegin(shape, ps, x - 1f, y - size * 0.32f, x + 1f, y + size * 0.32f, size)
                c.drawLine(x, y - size * 0.32f, x, y + size * 0.32f, shape)
                fxEnd(shape)
            }
            Sep.DOT -> {
                shape.style = Paint.Style.FILL
                shape.color = flat(ps)
                fxBegin(shape, ps, x - size * 0.05f, y - size * 0.05f, x + size * 0.05f, y + size * 0.05f, size)
                c.drawCircle(x, y, size * 0.045f, shape)
                fxEnd(shape)
            }
            Sep.COLON -> {
                setupText(size, st, s, ps, st.minute, ":")
                text.textAlign = Paint.Align.CENTER
                text.letterSpacing = 0f
                drawFx(c, ":", ps, x, y)
            }
        }
    }

    // ---------- analog ----------
    private fun handAngle(part: ClockPart, t: ClockText): Float =
        if (part == ClockPart.HOUR) ((t.hour24 % 12) + t.minute / 60f) * 30f else t.minute * 6f

    private fun drawAnalogPart(c: Canvas, size: Float, st: ClockStyle, an: AnalogSpec, s: ClockSettings, ps: PartStyle, part: ClockPart, t: ClockText) {
        val radius = an.radius * size
        shape.clearShadowLayer()
        c.save()
        c.translate(ps.dx * size, ps.dy * size)
        if (part == ClockPart.FACE) {
            drawDial(c, radius * ps.scale, size, an, s, ps)
        } else {
            drawHand(c, radius, size, an, ps, part, handAngle(part, t))
            if (part == ClockPart.MINUTE && an.hub) {
                val hr = size * 0.05f
                shape.style = Paint.Style.FILL
                shape.color = flat(ps)
                fxBegin(shape, ps, -hr, -hr, hr, hr, size)
                c.drawCircle(0f, 0f, hr, shape)
                fxEnd(shape)
            }
        }
        c.restore()
    }

    private fun drawDial(c: Canvas, r: Float, size: Float, an: AnalogSpec, s: ClockSettings, ps: PartStyle) {
        fxBegin(shape, ps, -r, -r, r, r, size)
        if (an.fill) {
            shape.style = Paint.Style.FILL
            shape.color = withAlpha(flat(ps), 0x2E)
            c.drawCircle(0f, 0f, r, shape)
        }
        if (an.ring) {
            shape.style = Paint.Style.STROKE
            shape.strokeWidth = max(1.5f, size * 0.022f)
            shape.color = flat(ps)
            c.drawCircle(0f, 0f, r, shape)
        }
        if (an.innerRing) {
            shape.style = Paint.Style.STROKE
            shape.strokeWidth = max(1f, size * 0.008f)
            shape.color = flat(ps)
            c.drawCircle(0f, 0f, r * 0.88f, shape)
        }
        when (an.ticks) {
            Ticks.NONE -> {}
            Ticks.LINES -> {
                shape.style = Paint.Style.STROKE
                shape.strokeCap = Paint.Cap.ROUND
                shape.color = flat(ps)
                val outer = r * 0.93f
                for (i in 0 until 60) {
                    val major = i % 5 == 0
                    val len = if (major) r * 0.1f else r * 0.045f
                    shape.strokeWidth = max(1f, if (major) size * 0.02f else size * 0.008f)
                    val a = Math.toRadians(i * 6.0)
                    val sa = sin(a).toFloat(); val ca = cos(a).toFloat()
                    c.drawLine(sa * (outer - len), -ca * (outer - len), sa * outer, -ca * outer, shape)
                }
                shape.strokeCap = Paint.Cap.BUTT
            }
            Ticks.DOTS -> {
                shape.style = Paint.Style.FILL
                shape.color = flat(ps)
                for (i in 0 until 12) {
                    val a = Math.toRadians(i * 30.0)
                    c.drawCircle(sin(a).toFloat() * r * 0.9f, -cos(a).toFloat() * r * 0.9f, if (i % 3 == 0) size * 0.034f else size * 0.018f, shape)
                }
            }
            Ticks.BARS, Ticks.QUARTERS -> {
                val count = if (an.ticks == Ticks.BARS) 12 else 4
                val step = 360.0 / count
                shape.style = Paint.Style.STROKE
                shape.strokeCap = Paint.Cap.ROUND
                shape.color = flat(ps)
                shape.strokeWidth = max(1.5f, size * (if (an.ticks == Ticks.BARS) 0.032f else 0.026f))
                val outer = r * 0.93f
                val len = r * (if (an.ticks == Ticks.BARS) 0.13f else 0.17f)
                for (i in 0 until count) {
                    val a = Math.toRadians(i * step)
                    val sa = sin(a).toFloat(); val ca = cos(a).toFloat()
                    c.drawLine(sa * (outer - len), -ca * (outer - len), sa * outer, -ca * outer, shape)
                }
                shape.strokeCap = Paint.Cap.BUTT
            }
        }
        fxEnd(shape)
        if (an.numbers != DialNumbers.NONE) {
            text.typeface = fonts(ps.font ?: s.font)
            text.textSize = size * an.numScale * ps.scale
            text.letterSpacing = 0f
            text.textAlign = Paint.Align.CENTER
            text.style = if (ps.outline) Paint.Style.STROKE else Paint.Style.FILL
            text.strokeWidth = max(1f, text.textSize * 0.03f)
            text.shader = null
            text.strokeJoin = Paint.Join.MITER
            text.color = ps.color
            text.clearShadowLayer()
            val system = if (s.numerals == Numerals.WORDS) Numerals.WESTERN else s.numerals
            for (n in 1..12) {
                if (an.numbers == DialNumbers.QUARTERS && n % 3 != 0) continue
                val a = Math.toRadians(n * 30.0)
                val rr = r * (if (an.ticks == Ticks.LINES || an.ticks == Ticks.BARS) 0.72f else 0.76f)
                drawFx(c, NumeralOps.format(n, system, false, false), ps, sin(a).toFloat() * rr, -cos(a).toFloat() * rr + text.textSize * 0.35f)
            }
        }
    }

    private fun drawHand(c: Canvas, radius: Float, size: Float, an: AnalogSpec, ps: PartStyle, part: ClockPart, angle: Float) {
        val hour = part == ClockPart.HOUR
        val len = radius * (if (hour) an.hourLen else an.minLen) * ps.scale
        val wid = size * (if (hour) an.hourW else an.minW)
        c.save()
        c.rotate(angle + ps.rot)                       // the hand is drawn pointing up, then turned
        shape.color = flat(ps)
        fxBegin(shape, ps, -wid / 2f, -len, wid / 2f, len * 0.16f, size)
        val outlineStyle = if (ps.outline) Paint.Style.STROKE else Paint.Style.FILL
        when (an.handStyle) {
            HandStyle.TAPER -> {
                path.reset()
                path.moveTo(-wid / 2f, 0f); path.lineTo(-wid * 0.15f, -len); path.lineTo(wid * 0.15f, -len)
                path.lineTo(wid / 2f, 0f); path.lineTo(wid * 0.28f, len * 0.16f); path.lineTo(-wid * 0.28f, len * 0.16f)
                path.close()
                shape.style = outlineStyle
                shape.strokeWidth = max(1.5f, size * 0.012f)
                c.drawPath(path, shape)
            }
            HandStyle.SWORD -> {                          // a leaf / diamond shape, widest a third of the way out
                path.reset()
                path.moveTo(0f, len * 0.16f); path.lineTo(-wid * 0.5f, -len * 0.26f); path.lineTo(0f, -len); path.lineTo(wid * 0.5f, -len * 0.26f)
                path.close()
                shape.style = outlineStyle
                shape.strokeWidth = max(1.5f, size * 0.012f)
                c.drawPath(path, shape)
            }
            HandStyle.ARROW -> {                          // a thin shaft with a triangular head
                val shaft = max(1.5f, wid * 0.38f)
                shape.style = Paint.Style.STROKE
                shape.strokeCap = Paint.Cap.ROUND
                shape.strokeWidth = shaft
                c.drawLine(0f, len * 0.14f, 0f, -len * 0.76f, shape)
                shape.strokeCap = Paint.Cap.BUTT
                path.reset()
                path.moveTo(0f, -len); path.lineTo(-wid * 0.62f, -len * 0.74f); path.lineTo(wid * 0.62f, -len * 0.74f)
                path.close()
                shape.style = outlineStyle
                shape.strokeWidth = max(1.5f, size * 0.012f)
                c.drawPath(path, shape)
            }
            HandStyle.BAR -> {
                shape.style = Paint.Style.STROKE
                shape.strokeCap = Paint.Cap.ROUND
                shape.strokeWidth = max(1.5f, wid)
                c.drawLine(0f, len * 0.12f, 0f, -len, shape)
                shape.strokeCap = Paint.Cap.BUTT
            }
        }
        fxEnd(shape)
        c.restore()
    }

    // ---------- geometry for editing ----------
    /** Where a part sits and how big its box is (null if it is hidden, not used by the style, or has no text). */
    fun partGeometry(w: Int, h: Int, s: ClockSettings, t: ClockText, part: ClockPart): PartGeo? {
        val ps = s.part(part)
        if (!ps.visible) return null
        val st = ClockStyles.byId(s.style)
        val an = st.analog
        val size = h * s.size * st.sizeMul
        if (part == ClockPart.FACE && an == null) return null
        if (an != null && (part == ClockPart.FACE || part == ClockPart.HOUR || part == ClockPart.MINUTE)) {
            val radius = an.radius * size
            val ax = ps.dx * size
            val ay = ps.dy * size
            if (part == ClockPart.FACE) {
                val r = radius * ps.scale
                return PartGeo(ax, ay, 0f, RectF(-r, -r, r, r))
            }
            val hour = part == ClockPart.HOUR
            val len = radius * (if (hour) an.hourLen else an.minLen) * ps.scale
            val wid = size * (if (hour) an.hourW else an.minW)
            return PartGeo(ax, ay, handAngle(part, t) + ps.rot, RectF(-wid * 0.9f - size * 0.03f, -len, wid * 0.9f + size * 0.03f, len * 0.18f))
        }
        val str = partText(st, s, t, part)
        if (str.isEmpty()) return null
        val pl = st.place(part)
        setupText(size, st, s, ps, pl, str)
        val tw = text.measureText(str)
        val th = text.textSize * 0.75f
        val pad = text.textSize * 0.06f
        val x0: Float
        val x1: Float
        when (pl.align) {
            Al.CENTER -> { x0 = -tw / 2f; x1 = tw / 2f }
            Al.LEFT -> { x0 = 0f; x1 = tw }
            Al.RIGHT -> { x0 = -tw; x1 = 0f }
        }
        return PartGeo((pl.x + ps.dx) * size, (pl.y + ps.dy) * size, pl.rot + ps.rot,
            RectF(x0 - pad, -th - pad, x1 + pad, th * 0.1f + pad))
    }

    /**
     * Box around the visible clock parts, already stretched, relative to the clock's centre (before the clock's rotation).
     * The editor uses it for the dashed edit box and for deciding which handle a finger is on.
     */
    fun transformedBounds(w: Int, h: Int, s: ClockSettings, t: ClockText): RectF {
        val st = ClockStyles.byId(s.style)
        val size = h * s.size * st.sizeMul
        var l = Float.MAX_VALUE; var tp = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        var any = false
        for (part in st.partsFor(s)) {
            val g = partGeometry(w, h, s, t, part) ?: continue
            val a = Math.toRadians(g.rot.toDouble())
            val ca = cos(a).toFloat()
            val sa = sin(a).toFloat()
            for ((cx, cy) in listOf(g.rect.left to g.rect.top, g.rect.right to g.rect.top, g.rect.left to g.rect.bottom, g.rect.right to g.rect.bottom)) {
                val px = g.ax + cx * ca - cy * sa
                val py = g.ay + cx * sa + cy * ca
                l = min(l, px); tp = min(tp, py); r = max(r, px); b = max(b, py)
            }
            any = true
        }
        if (st.ringR > 0f) {
            l = min(l, -st.ringR * size); r = max(r, st.ringR * size)
            tp = min(tp, (st.ringY - st.ringR) * size); b = max(b, (st.ringY + st.ringR) * size)
            any = true
        }
        if (!any) { l = -size * 0.5f; tp = -size * 0.5f; r = size * 0.5f; b = size * 0.5f }
        val pad = size * 0.08f
        return RectF((l - pad) * s.stretchX, (tp - pad) * s.stretchY, (r + pad) * s.stretchX, (b + pad) * s.stretchY)
    }

    /** Dashed edit box: dots on the corners scale the clock, squares on the sides stretch it. Drawn on top of everything. */
    private fun drawHandles(c: Canvas, w: Int, h: Int, s: ClockSettings, t: ClockText) {
        val b = transformedBounds(w, h, s, t)
        val unit = w * 0.004f
        c.save()
        c.translate(s.x * w, s.y * h)
        c.rotate(groupRotation(s))
        shape.style = Paint.Style.STROKE
        shape.color = Color.argb(200, 255, 255, 255)
        shape.strokeWidth = unit
        shape.pathEffect = DashPathEffect(floatArrayOf(unit * 5f, unit * 4f), 0f)
        shape.clearShadowLayer()
        c.drawRect(b, shape)
        shape.pathEffect = null
        shape.style = Paint.Style.FILL
        shape.color = Color.WHITE
        for ((px, py) in listOf(b.left to b.top, b.right to b.top, b.left to b.bottom, b.right to b.bottom)) {
            c.drawCircle(px, py, unit * 3f, shape)
        }
        val mx = (b.left + b.right) / 2f
        val my = (b.top + b.bottom) / 2f
        for ((px, py) in listOf(b.left to my, b.right to my, mx to b.top, mx to b.bottom)) {
            rect.set(px - unit * 3f, py - unit * 3f, px + unit * 3f, py + unit * 3f)
            c.drawRoundRect(rect, unit, unit, shape)
        }
        c.restore()
    }

    /** Dashed box around one element (the one being edited), in [color]. */
    fun drawPartBox(c: Canvas, w: Int, h: Int, s: ClockSettings, t: ClockText, part: ClockPart, color: Int) {
        val g = partGeometry(w, h, s, t, part) ?: return
        val unit = w * 0.004f
        c.save()
        c.translate(s.x * w, s.y * h)
        c.rotate(groupRotation(s))
        c.scale(s.stretchX, s.stretchY)
        c.translate(g.ax, g.ay)
        c.rotate(g.rot)
        shape.style = Paint.Style.STROKE
        shape.color = color
        shape.strokeWidth = unit * 1.4f / ((s.stretchX + s.stretchY) / 2f)
        shape.pathEffect = DashPathEffect(floatArrayOf(unit * 5f, unit * 3f), 0f)
        shape.clearShadowLayer()
        c.drawRect(g.rect, shape)
        shape.pathEffect = null
        c.restore()
    }
}
