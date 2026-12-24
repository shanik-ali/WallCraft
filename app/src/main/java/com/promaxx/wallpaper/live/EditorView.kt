package com.promaxx.wallpaper.live

// The big preview. It shows exactly what the wallpaper will look like and doubles as the editing surface:
//  CLOCK       drag the clock, pinch/twist, corner dots scale, side squares stretch
//  PART        tap one element (hour, minute, date, caption), then drag / pinch / twist just that element
//  MARK        paint roughly where a subject is (only tells the detector where to look)
//  MARK_ERASE  rub marks out
//  REFINE_ADD / REFINE_ERASE   a real brush: add to or cut away from the selected layer, pixel by pixel
//  VIEW        just look: pan and zoom
//  PICK        eyedropper: take a colour from the photo
//  FIT         move and zoom the photo itself inside the frame (to choose what part shows)
// In every painting tool, pinch to zoom in and two fingers to pan, so edges can be brushed precisely.

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

enum class Tool { CLOCK, PART, MARK, MARK_ERASE, REFINE_ADD, REFINE_ERASE, VIEW, PICK, FIT }

/** The edited layer as an alpha channel (w x h), ready to be turned into a cutout. */
class EditExport(val alpha: ByteArray, val w: Int, val h: Int, val count: Int, val targetId: String?)

class EditorView(context: Context) : View(context) {
    val renderer = DepthClockRenderer { key -> FontStore.typeface(context, key) }
    var bg: Bitmap? = null
    var items: List<StackItem> = emptyList()
    var highlight: StackItem.Subject? = null
    var settings = WallpaperStore.settings(context)
    var showCutout = false
    var tool = Tool.VIEW
        set(v) {
            if (field != v) {
                field = v
                if (v == Tool.CLOCK || v == Tool.PART || v == Tool.FIT) resetZoom()
                invalidate()
            }
        }
    var selectedPart = ClockPart.HOUR
        set(v) { field = v; invalidate() }
    var brushDp = AppSettings.brushDp(context)   // brush diameter on screen, in dp
    var onChange: ((ClockSettings) -> Unit)? = null
    var onGestureEnd: (() -> Unit)? = null
    var onPartSelected: ((ClockPart) -> Unit)? = null
    var onZoomChanged: ((Float) -> Unit)? = null
    var onPicked: ((Int, Boolean) -> Unit)? = null
    var onEdited: (() -> Unit)? = null    // a brush stroke ended
    var fit: ImageFit = WallpaperStore.fit(context)           // where the photo sits in the frame
    var onFitChanged: ((ImageFit) -> Unit)? = null
    private val aspect: Float by lazy { ScreenInfo.aspect(context) }   // the real screen's shape

    // ---- paint for the detector (where to look) ----
    var marks: Bitmap? = null
        private set
    var hasMarks = false
        private set
    private var markCanvas: Canvas? = null

    // ---- refine session: the selected layer as a mask the brush can add to or cut from ----
    var editMask: Bitmap? = null
        private set
    var editDirty = false
        private set
    var editTargetId: String? = null
        private set
    private var editCanvas: Canvas? = null

    // ---- brush strokes, so Undo can take back ONE stroke at a time (see StrokeOps.kt) ----
    /** The pixels a stroke is about to overwrite, copied tile by tile just before the first paint on each tile. */
    private class StrokeTiles {
        val tiles = HashMap<Int, Bitmap>()
        fun bytes(): Long = tiles.values.sumOf { it.byteCount.toLong() }
        fun free() { tiles.values.forEach { it.recycle() }; tiles.clear() }
    }
    private val strokes = StrokeStack<StrokeTiles>(maxWeight = 48L * 1024 * 1024)
    private var curStroke: StrokeTiles? = null
    private val srcPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
    val canUndoStroke: Boolean get() = strokes.canUndo
    val canRedoStroke: Boolean get() = strokes.canRedo

    // ---- view (zoom / pan) ----
    var zoom = 1f
        private set
    private var panX = 0f
    private var panY = 0f

    private enum class Zone { MOVE, SCALE, STRETCH_X, STRETCH_Y }

    private val density = resources.displayMetrics.density
    private var boxL = 0f
    private var boxT = 0f
    private var boxW = 1f
    private var boxH = 1f
    private var lastCx = 0f
    private var lastCy = 0f
    private var lastDist = 0f
    private var lastAngle = 0f
    private var zone = Zone.MOVE
    private var stretchSide = 1
    private var lastCornerDist = 1f

    // brush-tool touch state
    private var touching = false
    private var multi = false
    private var stroking = false
    private var downX = 0f
    private var downY = 0f
    private var lastSX = 0f
    private var lastSY = 0f
    private var curX = 0f
    private var curY = 0f
    private var pinchDist = 0f
    private var pinchFx = 0f
    private var pinchFy = 0f
    private var pickX = 0
    private var pickY = 0
    private var pickColor = Color.WHITE

    private val matrix = Matrix()
    private val frame = RectF()
    private val clipPath = Path()
    private val cell = RectF()
    private val markOverlay = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 130 }
    private val editOverlay = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 150 }
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0, 230, 120); style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val editAddPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(140, 120, 255); style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    private val tintPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = PorterDuffColorFilter(Color.rgb(140, 120, 255), PorterDuff.Mode.SRC_ATOP)
    }
    private val ui = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
    private var glossH = -1f

    // ======================================================================== marks (detector hint)
    /** Call when a new background is loaded. */
    fun resetMarks() {
        marks?.recycle()
        val b = bg
        if (b == null) { marks = null; markCanvas = null; hasMarks = false; return }
        val sc = 384f / max(b.width, b.height)
        val m = Bitmap.createBitmap((b.width * sc).roundToInt().coerceAtLeast(1), (b.height * sc).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        marks = m; markCanvas = Canvas(m); hasMarks = false
        invalidate()
    }

    fun clearMarks() {
        marks?.eraseColor(Color.TRANSPARENT)
        hasMarks = false
        invalidate()
    }

    // ======================================================================== refine session
    /** Starts editing [subject] (null = a brand-new layer painted from nothing). */
    fun beginEdit(subject: StackItem.Subject?, targetId: String?) {
        val b = bg ?: return
        discardEdit()
        val f = min(1f, 1600f / max(b.width, b.height))
        val m = Bitmap.createBitmap((b.width * f).roundToInt().coerceAtLeast(1), (b.height * f).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val cv = Canvas(m)
        if (subject != null) {
            // The scale must be undone afterwards (save/restore). It used to be left on the canvas, so every brush stroke was
            // scaled a second time and landed at about 2/3 of where the finger was (only for photos larger than 1600 px).
            cv.save()
            cv.scale(m.width / b.width.toFloat(), m.height / b.height.toFloat())
            cv.drawBitmap(subject.bitmap, subject.x.toFloat(), subject.y.toFloat(), tintPaint)   // keeps the layer's own transparency
            cv.restore()
        }
        editMask = m; editCanvas = cv; editTargetId = targetId; editDirty = false
        invalidate()
    }

    fun discardEdit() {
        curStroke?.free(); curStroke = null
        strokes.clear().forEach { it.free() }
        editMask?.recycle()
        editMask = null; editCanvas = null; editDirty = false; editTargetId = null
        invalidate()
    }

    fun exportEdit(): EditExport? {
        val m = editMask ?: return null
        val px = IntArray(m.width * m.height)
        m.getPixels(px, 0, m.width, 0, 0, m.width, m.height)
        val a = ByteArray(px.size)
        var count = 0
        for (i in px.indices) {
            val v = px[i] ushr 24
            a[i] = v.toByte()
            if (v > 8) count++
        }
        return EditExport(a, m.width, m.height, count, editTargetId)
    }

    // ======================================================================== zoom / pan
    fun resetZoom() {
        zoom = 1f; panX = 0f; panY = 0f
        onZoomChanged?.invoke(zoom)
        invalidate()
    }

    fun zoomBy(factor: Float) {
        if (!(boxW > 1f) || !(boxH > 1f)) return
        zoomAt(boxW / 2f, boxH / 2f, zoom * factor)
        onZoomChanged?.invoke(zoom)
        invalidate()
    }

    private fun zoomAt(fx: Float, fy: Float, newZoom: Float) {
        val z = newZoom.coerceIn(1f, 12f)
        panX = fx - (fx - panX) * (z / zoom)
        panY = fy - (fy - panY) * (z / zoom)
        zoom = z
        clampPan()
    }

    private fun clampPan() {
        panX = panX.coerceIn(boxW - boxW * zoom, 0f)
        panY = panY.coerceIn(boxH - boxH * zoom, 0f)
    }

    // ======================================================================== drawing
    override fun onDraw(canvas: Canvas) {
        var pw = width.toFloat()
        var ph = pw * aspect
        if (ph > height) { ph = height.toFloat(); pw = ph / aspect }
        pw = floor(pw); ph = floor(ph)          // whole pixels, so drawing and touching use exactly the same numbers
        boxW = pw; boxH = ph
        boxL = (width - pw) / 2f; boxT = (height - ph) / 2f
        val r = 26f * density
        frame.set(boxL, boxT, boxL + pw, boxT + ph)

        canvas.save()
        clipPath.reset(); clipPath.addRoundRect(frame, r, r, Path.Direction.CW)
        canvas.clipPath(clipPath)
        canvas.translate(boxL, boxT)
        canvas.save()
        canvas.translate(panX, panY)
        canvas.scale(zoom, zoom)
        val t = ClockFormatter.now(context)
        renderer.draw(canvas, pw.toInt(), ph.toInt(), bg, items, settings, t,
            fit = fit, highlight = if (showCutout) highlight else null, showHandles = tool == Tool.CLOCK)
        if (tool == Tool.PART) renderer.drawPartBox(canvas, pw.toInt(), ph.toInt(), settings, t, selectedPart, 0xFFB7A9FF.toInt())
        if (tool == Tool.MARK || tool == Tool.MARK_ERASE) marks?.let { drawMask(canvas, it, pw, ph, markOverlay) }
        if (tool == Tool.REFINE_ADD || tool == Tool.REFINE_ERASE) editMask?.let { drawMask(canvas, it, pw, ph, editOverlay) }
        if (tool == Tool.FIT && AppSettings.grid(context)) drawThirds(canvas, pw, ph)
        canvas.restore()
        // A soft sheen along the top edge, like glass over the screen.
        if (glossH != ph) {
            glossH = ph
            gloss.shader = LinearGradient(0f, 0f, 0f, ph * 0.24f, 0x16FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, pw, ph * 0.24f, gloss)
        canvas.restore()

        // Frame: a soft violet glow, then a thin glass edge that runs from white to violet, like the rim of a phone.
        ui.style = Paint.Style.STROKE
        ui.strokeWidth = 6f * density
        ui.color = 0x129B7BFF
        canvas.drawRoundRect(frame, r, r, ui)
        ui.strokeWidth = 1.6f * density
        ui.shader = LinearGradient(frame.left, frame.top, frame.right, frame.bottom,
            intArrayOf(0x99FFFFFF.toInt(), 0x33B79CFF, 0x88705CFF.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(frame, r, r, ui)
        ui.shader = null

        if (touching) {
            if (isBrushTool()) drawBrushCursor(canvas)
            if (tool == Tool.PICK) drawLoupe(canvas)
        }
    }

    private fun isBrushTool() = tool == Tool.MARK || tool == Tool.MARK_ERASE || tool == Tool.REFINE_ADD || tool == Tool.REFINE_ERASE

    /** Rule-of-thirds guide while aligning the photo. */
    private fun drawThirds(c: Canvas, pw: Float, ph: Float) {
        ui.style = Paint.Style.STROKE
        ui.strokeWidth = 1f * density
        ui.color = 0x66FFFFFF
        for (i in 1..2) {
            c.drawLine(pw * i / 3f, 0f, pw * i / 3f, ph, ui)
            c.drawLine(0f, ph * i / 3f, pw, ph * i / 3f, ui)
        }
    }

    /** Draws a paint / edit mask exactly where the photo is, using the same maths as the picture and the touches. */
    private fun drawMask(c: Canvas, mask: Bitmap, pw: Float, ph: Float, paint: Paint) {
        val b = bg ?: return
        val f = ViewMath.clamp(fit, b.width, b.height, pw, ph)
        val s = ViewMath.scale(b.width, b.height, pw, ph, f)
        matrix.reset()
        matrix.setScale(b.width / mask.width.toFloat() * s, b.height / mask.height.toFloat() * s)
        matrix.postTranslate(ViewMath.tx(b.width, pw, s, f), ViewMath.ty(b.height, ph, s, f))
        c.drawBitmap(mask, matrix, paint)
    }

    private fun drawBrushCursor(c: Canvas) {
        ui.style = Paint.Style.STROKE
        ui.strokeWidth = 1.5f * density
        ui.color = Color.WHITE
        c.drawCircle(curX, curY, brushDp * density / 2f, ui)
        ui.color = 0x88000000.toInt()
        c.drawCircle(curX, curY, brushDp * density / 2f + 1.5f * density, ui)
    }

    /** A magnifier above the finger showing the real pixels around the point being picked. */
    private fun drawLoupe(c: Canvas) {
        val b = bg ?: return
        val rad = 46f * density
        val lx = curX.coerceIn(rad, width - rad)
        var ly = curY - rad - 44f * density
        if (ly < rad) ly = curY + rad + 44f * density
        c.save()
        clipPath.reset(); clipPath.addCircle(lx, ly, rad, Path.Direction.CW)
        c.clipPath(clipPath)
        val n = 9
        val cs = rad * 2f / n
        for (j in 0 until n) for (i in 0 until n) {
            val px = (pickX + i - n / 2).coerceIn(0, b.width - 1)
            val py = (pickY + j - n / 2).coerceIn(0, b.height - 1)
            ui.style = Paint.Style.FILL
            ui.color = b.getPixel(px, py) or 0xFF000000.toInt()
            cell.set(lx - rad + i * cs, ly - rad + j * cs, lx - rad + (i + 1) * cs, ly - rad + (j + 1) * cs)
            c.drawRect(cell, ui)
        }
        c.restore()
        ui.style = Paint.Style.STROKE
        ui.strokeWidth = 3f * density
        ui.color = Color.WHITE
        c.drawCircle(lx, ly, rad, ui)
        ui.strokeWidth = 1.5f * density
        cell.set(lx - cs / 2f, ly - cs / 2f, lx + cs / 2f, ly + cs / 2f)
        ui.color = 0xFF000000.toInt()
        c.drawRect(cell, ui)
        // chosen colour chip under the loupe
        ui.style = Paint.Style.FILL
        ui.color = pickColor
        c.drawCircle(lx, ly + rad + 14f * density, 9f * density, ui)
        ui.style = Paint.Style.STROKE
        ui.color = Color.WHITE
        c.drawCircle(lx, ly + rad + 14f * density, 9f * density, ui)
    }

    // ======================================================================== touch
    // Rotation detents: the raw twist, and whether a twist is in progress.
    private var rawRot = 0f
    private var rotActive = false
    private var snapLast: Float? = null

    override fun onTouchEvent(e: MotionEvent): Boolean = when {
        // Before the first layout the frame has no size, and every touch maths below would divide by zero.
        !(boxW > 1f) || !(boxH > 1f) -> true
        else -> routeTouch(e)
    }

    private fun routeTouch(e: MotionEvent): Boolean {
        if (e.pointerCount < 2) rotActive = false                    // a new twist starts from the current angle
        return routeTouch2(e)
    }

    private fun routeTouch2(e: MotionEvent): Boolean = when (tool) {
        Tool.CLOCK -> clockTouch(e)
        Tool.PART -> partTouch(e)
        Tool.FIT -> fitTouch(e)
        else -> brushTouch(e)
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    // ---------- move and zoom the photo inside the frame ----------
    fun resetFit() {
        fit = ImageFit()
        invalidate()
        onFitChanged?.invoke(fit)
    }

    private fun setFit(f: ImageFit, b: Bitmap) {
        fit = ViewMath.clamp(f, b.width, b.height, boxW, boxH)
        invalidate()
        onFitChanged?.invoke(fit)
    }

    private fun fitTouch(e: MotionEvent): Boolean {
        val b = bg ?: return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                multi = false; lastSX = e.x; lastSY = e.y
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multi = true
                if (e.pointerCount >= 2) {
                    pinchDist = dist(e)
                    pinchFx = (e.getX(0) + e.getX(1)) / 2f
                    pinchFy = (e.getY(0) + e.getY(1)) / 2f
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount >= 2) {
                    val d = dist(e)
                    val fx = (e.getX(0) + e.getX(1)) / 2f
                    val fy = (e.getY(0) + e.getY(1)) / 2f
                    var nf = ViewMath.clamp(fit, b.width, b.height, boxW, boxH)
                    if (pinchDist > 0f) nf = ViewMath.zoomAround(nf, nf.zoom * d / pinchDist, fx - boxL, fy - boxT, b.width, b.height, boxW, boxH)
                    setFit(nf.copy(ox = nf.ox + (fx - pinchFx) / boxW, oy = nf.oy + (fy - pinchFy) / boxH), b)
                    pinchDist = d; pinchFx = fx; pinchFy = fy
                } else if (!multi) {
                    setFit(fit.copy(ox = fit.ox + (e.x - lastSX) / boxW, oy = fit.oy + (e.y - lastSY) / boxH), b)
                }
                lastSX = e.x; lastSY = e.y
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val idx = if (e.actionIndex == 0) 1 else 0
                if (idx < e.pointerCount) { lastSX = e.getX(idx); lastSY = e.getY(idx) }
                pinchDist = 0f
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                multi = false
                onFitChanged?.invoke(fit)
            }
        }
        return true
    }

    // ---------- coordinates ----------
    /** Screen point -> photo pixels (the background picture's own coordinates). */
    private fun toImage(x: Float, y: Float, b: Bitmap): FloatArray {
        val bx = (x - boxL - panX) / zoom
        val by = (y - boxT - panY) / zoom
        return ViewMath.frameToImage(bx, by, b.width, b.height, boxW, boxH, ViewMath.clamp(fit, b.width, b.height, boxW, boxH))
    }

    // ---------- the brush tools (paint, refine, view, pick) ----------
    private fun dist(e: MotionEvent) = hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0))

    private fun brushTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                multi = false; stroking = false; touching = true
                downX = e.x; downY = e.y; lastSX = e.x; lastSY = e.y; curX = e.x; curY = e.y
                if (tool == Tool.PICK) pickAt(e.x, e.y, false)
                invalidate()
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multi = true; stroking = false
                if (e.pointerCount >= 2) {
                    pinchDist = dist(e)
                    pinchFx = (e.getX(0) + e.getX(1)) / 2f
                    pinchFy = (e.getY(0) + e.getY(1)) / 2f
                }
            }
            MotionEvent.ACTION_MOVE -> {
                curX = e.x; curY = e.y
                if (e.pointerCount >= 2) {
                    val d = dist(e)
                    val fx = (e.getX(0) + e.getX(1)) / 2f
                    val fy = (e.getY(0) + e.getY(1)) / 2f
                    if (pinchDist > 0f) zoomAt(fx - boxL, fy - boxT, zoom * d / pinchDist)
                    panX += fx - pinchFx; panY += fy - pinchFy
                    clampPan()
                    pinchDist = d; pinchFx = fx; pinchFy = fy
                    onZoomChanged?.invoke(zoom)
                } else if (!multi) {
                    when (tool) {
                        Tool.VIEW -> { panX += e.x - lastSX; panY += e.y - lastSY; clampPan() }
                        Tool.PICK -> pickAt(e.x, e.y, false)
                        else -> {
                            if (!stroking) { stroking = true; paintSegment(downX, downY, e.x, e.y) }
                            else paintSegment(lastSX, lastSY, e.x, e.y)
                        }
                    }
                }
                lastSX = e.x; lastSY = e.y
                invalidate()
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val idx = if (e.actionIndex == 0) 1 else 0
                if (idx < e.pointerCount) { lastSX = e.getX(idx); lastSY = e.getY(idx) }
                pinchDist = 0f
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (!multi) {
                    if (tool == Tool.PICK) pickAt(e.x, e.y, true)
                    else if (isBrushTool()) {
                        if (!stroking) paintSegment(downX, downY, downX, downY)   // a tap makes a dot
                        finishStroke()
                        onEdited?.invoke()
                    }
                }
                finishStroke()
                touching = false; multi = false; stroking = false
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                finishStroke()
                touching = false; multi = false; stroking = false
                invalidate()
            }
        }
        return true
    }

    private fun paintSegment(x0: Float, y0: Float, x1: Float, y1: Float) {
        val b = bg ?: return
        val mask: Bitmap
        val cv: Canvas
        val paint: Paint
        when (tool) {
            Tool.MARK -> { mask = marks ?: return; cv = markCanvas ?: return; paint = markPaint }
            Tool.MARK_ERASE -> { mask = marks ?: return; cv = markCanvas ?: return; paint = clearPaint }
            Tool.REFINE_ADD -> { mask = editMask ?: return; cv = editCanvas ?: return; paint = editAddPaint }
            Tool.REFINE_ERASE -> { mask = editMask ?: return; cv = editCanvas ?: return; paint = clearPaint }
            else -> return
        }
        val f = mask.width / b.width.toFloat()                 // mask pixels per image pixel
        val sc = ViewMath.scale(b.width, b.height, boxW, boxH, ViewMath.clamp(fit, b.width, b.height, boxW, boxH))   // screen pixels per photo pixel (before zoom)
        paint.strokeWidth = (brushDp * density / (sc * zoom)) * f   // zooming in makes the brush finer
        val a = toImage(x0, y0, b)
        val z = toImage(x1, y1, b)
        if (tool == Tool.REFINE_ADD || tool == Tool.REFINE_ERASE) backupBeforePaint(mask, a[0] * f, a[1] * f, z[0] * f, z[1] * f, paint.strokeWidth)
        if (x0 == x1 && y0 == y1) cv.drawPoint(a[0] * f, a[1] * f, paint)
        else cv.drawLine(a[0] * f, a[1] * f, z[0] * f, z[1] * f, paint)
        if (tool == Tool.MARK) hasMarks = true
        if (tool == Tool.REFINE_ADD || tool == Tool.REFINE_ERASE) editDirty = true
    }

    /** Copies the tiles this segment will touch (the ones not yet copied during this stroke) so the stroke can be taken back. */
    private fun backupBeforePaint(mask: Bitmap, x0: Float, y0: Float, x1: Float, y1: Float, width: Float) {
        val st = curStroke ?: StrokeTiles().also { curStroke = it }
        val pad = width / 2f + 2f
        for (idx in TileOps.tilesFor(min(x0, x1) - pad, min(y0, y1) - pad, max(x0, x1) + pad, max(y0, y1) + pad, mask.width, mask.height)) {
            if (st.tiles.containsKey(idx)) continue
            val r = TileOps.rectOf(idx, mask.width, mask.height) ?: continue
            try { st.tiles[idx] = Bitmap.createBitmap(mask, r[0], r[1], r[2], r[3]) } catch (e: OutOfMemoryError) { /* this tile just cannot be taken back */ }
        }
    }

    /** The finger lifted: the stroke is complete and becomes one Undo step. */
    private fun finishStroke() {
        val st = curStroke ?: return
        curStroke = null
        if (st.tiles.isEmpty()) return
        strokes.push(st, st.bytes()).forEach { it.free() }
    }

    /** Puts a stroke's saved tiles back and keeps what was there instead, so the same call works for Undo and Redo. */
    private fun swapStroke(st: StrokeTiles) {
        val m = editMask ?: return
        val cv = editCanvas ?: return
        for ((idx, saved) in st.tiles.entries.toList()) {
            val r = TileOps.rectOf(idx, m.width, m.height) ?: continue
            val now = try { Bitmap.createBitmap(m, r[0], r[1], r[2], r[3]) } catch (e: OutOfMemoryError) { continue }
            cv.drawBitmap(saved, r[0].toFloat(), r[1].toFloat(), srcPaint)
            saved.recycle()
            st.tiles[idx] = now
        }
        editDirty = strokes.canUndo
        invalidate()
    }

    /** Takes back the last brush stroke only. False when there is none. */
    fun undoStroke(): Boolean {
        finishStroke()
        val st = strokes.undo() ?: return false
        swapStroke(st)
        return true
    }

    fun redoStroke(): Boolean {
        val st = strokes.redo() ?: return false
        swapStroke(st)
        return true
    }

    private fun pickAt(x: Float, y: Float, final: Boolean) {
        val b = bg ?: return
        if (b.isRecycled) return
        val p = toImage(x, y, b)
        pickX = p[0].toInt().coerceIn(0, b.width - 1)
        pickY = p[1].toInt().coerceIn(0, b.height - 1)
        pickColor = b.getPixel(pickX, pickY) or 0xFF000000.toInt()
        onPicked?.invoke(pickColor, final)
    }

    // ---------- the clock: move / scale / stretch the whole thing ----------
    /** A screen point in the clock's own (rotated) coordinates, relative to its centre. */
    private fun toLocal(x: Float, y: Float): FloatArray {
        val a = Math.toRadians(renderer.groupRotation(settings).toDouble())
        val dx = x - (boxL + settings.x * boxW)
        val dy = y - (boxT + settings.y * boxH)
        return floatArrayOf((dx * cos(a) + dy * sin(a)).toFloat(), (-dx * sin(a) + dy * cos(a)).toFloat())
    }

    private fun hitTest(x: Float, y: Float): Zone {
        val p = toLocal(x, y)
        val b = renderer.transformedBounds(boxW.toInt(), boxH.toInt(), settings, ClockFormatter.now(context))
        val slop = 30f * density
        val mx = (b.left + b.right) / 2f
        val my = (b.top + b.bottom) / 2f
        for ((cx, cy) in listOf(b.left to b.top, b.right to b.top, b.left to b.bottom, b.right to b.bottom)) {
            if (hypot(p[0] - cx, p[1] - cy) < slop) { lastCornerDist = hypot(p[0], p[1]); return Zone.SCALE }
        }
        if (hypot(p[0] - b.right, p[1] - my) < slop) { stretchSide = 1; return Zone.STRETCH_X }
        if (hypot(p[0] - b.left, p[1] - my) < slop) { stretchSide = -1; return Zone.STRETCH_X }
        if (hypot(p[0] - mx, p[1] - b.bottom) < slop) { stretchSide = 1; return Zone.STRETCH_Y }
        if (hypot(p[0] - mx, p[1] - b.top) < slop) { stretchSide = -1; return Zone.STRETCH_Y }
        return Zone.MOVE
    }

    private fun handleDrag(x: Float, y: Float) {
        val p = toLocal(x, y)
        val b = renderer.transformedBounds(boxW.toInt(), boxH.toInt(), settings, ClockFormatter.now(context))
        var s = settings
        when (zone) {
            Zone.STRETCH_X -> {
                val edge = if (stretchSide > 0) b.right / s.stretchX else -b.left / s.stretchX
                if (edge > 1f) s = s.copy(stretchX = (abs(p[0]) / edge).coerceIn(0.3f, 4f))
            }
            Zone.STRETCH_Y -> {
                val edge = if (stretchSide > 0) b.bottom / s.stretchY else -b.top / s.stretchY
                if (edge > 1f) s = s.copy(stretchY = (abs(p[1]) / edge).coerceIn(0.3f, 4f))
            }
            Zone.SCALE -> {
                val d = hypot(p[0], p[1])
                if (lastCornerDist > 1f) s = s.copy(size = (s.size * d / lastCornerDist).coerceIn(0.03f, 0.5f))
                lastCornerDist = d
            }
            Zone.MOVE -> return
        }
        settings = s
        invalidate()
        onChange?.invoke(s)
    }

    private fun clockTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                zone = hitTest(e.x, e.y)
                resetBaseline(e, -1)
            }
            MotionEvent.ACTION_POINTER_DOWN -> { zone = Zone.MOVE; resetBaseline(e, -1) }
            MotionEvent.ACTION_POINTER_UP -> resetBaseline(e, e.actionIndex)
            MotionEvent.ACTION_MOVE -> {
                if (e.pointerCount == 1 && zone != Zone.MOVE) { handleDrag(e.x, e.y); return true }
                val ids = (0 until e.pointerCount).toList()
                val cx = ids.map { e.getX(it) }.average().toFloat()
                val cy = ids.map { e.getY(it) }.average().toFloat()
                var s = settings.copy(
                    x = (settings.x + (cx - lastCx) / boxW).coerceIn(0f, 1f),
                    y = (settings.y + (cy - lastCy) / boxH).coerceIn(0f, 1f),
                )
                if (e.pointerCount >= 2) {
                    val d = dist(e)
                    val a = Math.toDegrees(atan2((e.getY(1) - e.getY(0)).toDouble(), (e.getX(1) - e.getX(0)).toDouble())).toFloat()
                    if (lastDist > 0f) s = s.copy(size = (s.size * d / lastDist).coerceIn(0.03f, 0.5f))
                    var da = a - lastAngle
                    while (da > 180f) da -= 360f
                    while (da < -180f) da += 360f
                    // The twist is accumulated in rawRot; what is shown sticks to 0, 45, 90 ... until you twist clearly past it.
                    if (!rotActive) { rawRot = settings.rotation; rotActive = true; snapLast = null }
                    rawRot += da
                    val hit = SnapOps.snapAngle(rawRot)
                    if (hit != null && hit != snapLast) Ui.haptic(this)
                    snapLast = hit
                    s = s.copy(rotation = SnapOps.wrap(hit ?: rawRot))
                    lastDist = d; lastAngle = a
                }
                lastCx = cx; lastCy = cy
                settings = s
                invalidate()
                onChange?.invoke(s)
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                onGestureEnd?.invoke()
            }
            MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }

    // ---------- one element: tap to select, then drag / pinch / twist just that element ----------
    /** The smallest element under the finger, or null. */
    private fun hitPart(x: Float, y: Float): ClockPart? {
        val p = toLocal(x, y)
        val ux = p[0] / settings.stretchX
        val uy = p[1] / settings.stretchY
        val t = ClockFormatter.now(context)
        var best: ClockPart? = null
        var bestArea = Float.MAX_VALUE
        for (part in ClockStyles.byId(settings.style).partsFor(settings)) {
            val g = renderer.partGeometry(boxW.toInt(), boxH.toInt(), settings, t, part) ?: continue
            val a = Math.toRadians(g.rot.toDouble())
            val rx = ((ux - g.ax) * cos(a) + (uy - g.ay) * sin(a)).toFloat()
            val ry = (-(ux - g.ax) * sin(a) + (uy - g.ay) * cos(a)).toFloat()
            if (g.rect.contains(rx, ry)) {
                val area = g.rect.width() * g.rect.height()
                if (area < bestArea) { bestArea = area; best = part }
            }
        }
        return best
    }

    private fun partTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val hit = hitPart(e.x, e.y)
                if (hit != null && hit != selectedPart) { selectedPart = hit; onPartSelected?.invoke(hit) }
                resetBaseline(e, -1)
            }
            MotionEvent.ACTION_POINTER_DOWN -> resetBaseline(e, -1)
            MotionEvent.ACTION_POINTER_UP -> resetBaseline(e, e.actionIndex)
            MotionEvent.ACTION_MOVE -> {
                val ids = (0 until e.pointerCount).toList()
                val cx = ids.map { e.getX(it) }.average().toFloat()
                val cy = ids.map { e.getY(it) }.average().toFloat()
                val th = Math.toRadians(renderer.groupRotation(settings).toDouble())
                val sx = cx - lastCx
                val sy = cy - lastCy
                val lx = ((sx * cos(th) + sy * sin(th)) / settings.stretchX).toFloat()   // finger movement in the clock's own units
                val ly = ((-sx * sin(th) + sy * cos(th)) / settings.stretchY).toFloat()
                val size = boxH * settings.size * ClockStyles.byId(settings.style).sizeMul
                if (!(size > 0f)) return true
                var scaleMul = 1f
                var dRot = 0f
                if (e.pointerCount >= 2) {
                    val d = dist(e)
                    val a = Math.toDegrees(atan2((e.getY(1) - e.getY(0)).toDouble(), (e.getX(1) - e.getX(0)).toDouble())).toFloat()
                    if (lastDist > 0f) scaleMul = d / lastDist
                    var da = a - lastAngle
                    while (da > 180f) da -= 360f
                    while (da < -180f) da += 360f
                    dRot = da
                    lastDist = d; lastAngle = a
                }
                var newRot = settings.part(selectedPart).rot
                if (e.pointerCount >= 2) {
                    if (!rotActive) { rawRot = newRot; rotActive = true; snapLast = null }
                    rawRot += dRot
                    val hit = SnapOps.snapAngle(rawRot)
                    if (hit != null && hit != snapLast) Ui.haptic(this)
                    snapLast = hit
                    newRot = SnapOps.wrap(hit ?: rawRot)
                }
                settings = settings.withPart(selectedPart) {
                    it.copy(
                        dx = it.dx + lx / size, dy = it.dy + ly / size,
                        scale = (it.scale * scaleMul).coerceIn(0.2f, 5f), rot = newRot,
                    )
                }
                lastCx = cx; lastCy = cy
                invalidate()
                onChange?.invoke(settings)
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                onGestureEnd?.invoke()
            }
            MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }

    /** Re-anchor the gesture (finger added/removed) so nothing jumps. [skip] = finger that just lifted. */
    private fun resetBaseline(e: MotionEvent, skip: Int) {
        val ids = (0 until e.pointerCount).filter { it != skip }
        if (ids.isEmpty()) return
        lastCx = ids.map { e.getX(it) }.average().toFloat()
        lastCy = ids.map { e.getY(it) }.average().toFloat()
        if (ids.size >= 2) {
            val a = ids[0]; val b = ids[1]
            lastDist = hypot(e.getX(b) - e.getX(a), e.getY(b) - e.getY(a))
            lastAngle = Math.toDegrees(atan2((e.getY(b) - e.getY(a)).toDouble(), (e.getX(b) - e.getX(a)).toDouble())).toFloat()
        } else {
            lastDist = 0f
        }
    }
}

/** A small preview of one clock style, drawn with the current font and colours. Tap to choose it. */
class StyleCard(
    context: Context,
    val style: ClockStyle,
    private val settings: () -> ClockSettings,
    private val renderer: DepthClockRenderer,
) : View(context) {
    var chosen = false
    private val d = resources.displayMetrics.density
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.SURFACE3 }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE; color = Ui.ACCENT; strokeWidth = 2.5f * d
    }
    private val name = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.TEXT2; textSize = 11f * d; textAlign = Paint.Align.CENTER }
    private val clip = Path()
    private val box = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension((88 * d).roundToInt(), (132 * d).roundToInt())
    }

    override fun onDraw(canvas: Canvas) {
        box.set(0f, 0f, width.toFloat(), height.toFloat())
        val r = 16f * d
        canvas.drawRoundRect(box, r, r, bgPaint)
        val labelH = 22f * d
        canvas.save()
        clip.reset(); clip.addRoundRect(box, r, r, Path.Direction.CW)
        canvas.clipPath(clip)
        canvas.clipRect(0f, 0f, width.toFloat(), height - labelH)
        val sample = ClockStyles.apply(settings(), style)
            .copy(x = 0.5f, y = 0.5f, size = 0.11f, rotation = 0f)
        renderer.drawClockOnly(canvas, width, (height - labelH).roundToInt(), sample, ClockFormatter.now(context))
        canvas.restore()
        name.color = if (chosen) Ui.TEXT else Ui.TEXT2
        canvas.drawText(style.name, width / 2f, height - 7f * d, name)
        if (chosen) canvas.drawRoundRect(box, r, r, border)
    }
}
