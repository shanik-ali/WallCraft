package com.promaxx.wallpaper.live

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * The guided tour: a dark layer with a spotlight round one control and a card that explains it.
 * [targetFor] gives the view a step points at (null = no spotlight, the card just sits there), [prepare] gets the screen ready for a step
 * (switch tab, open the panel). The words are in [TutorialContent]. Everything underneath is blocked while the tour is on.
 */
class TutorialOverlay(
    context: Context,
    private val appName: String,
    private val targetFor: (String) -> View?,
    private val prepare: (String) -> Unit,
    private val onFinish: (completed: Boolean) -> Unit,
) : FrameLayout(context) {
    private val dp = { v: Int -> Ui.dpi(context, v) }
    private val steps = TutorialContent.steps
    private var index = 0
    private var hole: RectF? = null
    private var token = 0                                      // a step that is no longer current must not finish its late measuring

    private val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2).toFloat(); color = Ui.ACCENT }
    private var pulse = 1f
    private val pulser = ValueAnimator.ofFloat(0.35f, 1f).apply {
        duration = 900; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE
        addUpdateListener { pulse = it.animatedValue as Float; if (hole != null) invalidate() }
    }

    private val titleView = Ui.text(context, "", 17f, Ui.TEXT, true)
    private val bodyView = Ui.text(context, "", 13.5f, Ui.TEXT2).apply { setPadding(0, dp(6), 0, dp(10)) }
    private val counter = Ui.text(context, "", 11.5f, Ui.TEXT2)
    private lateinit var backBtn: TextView
    private lateinit var nextBtn: TextView
    private val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(14), dp(18), dp(14))
        background = Ui.round(context, Ui.SURFACE2, 20f, Ui.ACCENT, 1f)
        elevation = dp(8).toFloat()
    }

    init {
        setWillNotDraw(false)
        isClickable = true                                      // swallow touches so the editor underneath cannot be used
        isFocusable = true
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val skip = Ui.button(context, "Skip") { finish(false) }
        backBtn = Ui.button(context, "Back") { go(index - 1) }
        nextBtn = Ui.button(context, "Next", true) { if (index == steps.lastIndex) finish(true) else go(index + 1) }
        row.addView(counter, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(skip)
        row.addView(backBtn, LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(8), 0, 0, 0) })
        row.addView(nextBtn, LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(8), 0, 0, 0) })
        card.addView(titleView)
        card.addView(bodyView)
        card.addView(row)
        addView(card, LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dp(14), dp(14), dp(14), dp(14)) })
        show()
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); pulser.start() }
    override fun onDetachedFromWindow() { pulser.cancel(); super.onDetachedFromWindow() }

    fun skip() = finish(false)

    private fun finish(completed: Boolean) { token++; onFinish(completed) }

    private fun go(i: Int) {
        if (i < 0 || i > steps.lastIndex) return
        index = i
        show()
    }

    private fun show() {
        val step = steps[index]
        val mine = ++token
        titleView.text = step.title.replace("{app}", appName)
        bodyView.text = step.body.replace("{app}", appName)
        counter.text = "${index + 1} / ${steps.size}"
        backBtn.visibility = if (index == 0) View.INVISIBLE else View.VISIBLE
        nextBtn.text = if (index == steps.lastIndex) "Done" else "Next"
        hole = null
        invalidate()
        prepare(step.id)
        // The panel may be sliding or a tab switching: measure after it has settled.
        postDelayed({ if (mine == token) locate(step.id, mine, firstTry = true) }, 420)
    }

    private fun locate(id: String, mine: Int, firstTry: Boolean) {
        val v = targetFor(id)
        if (v == null || !v.isShown || v.width == 0 || v.height == 0) { place(null); return }
        if (firstTry && scrollIntoView(v)) {
            postDelayed({ if (mine == token) locate(id, mine, firstTry = false) }, 380)
            return
        }
        val a = IntArray(2); val b = IntArray(2)
        v.getLocationInWindow(a); getLocationInWindow(b)
        val r = TutorialContent.Rect((a[0] - b[0]).toFloat(), (a[1] - b[1]).toFloat(), (a[0] - b[0] + v.width).toFloat(), (a[1] - b[1] + v.height).toFloat())
        place(r)
    }

    private fun place(target: TutorialContent.Rect?) {
        if (width == 0 || height == 0) return
        hole = target?.let { TutorialContent.spotlight(it, dp(8).toFloat(), width.toFloat(), height.toFloat()).let { s -> RectF(s.l, s.t, s.r, s.b) } }
        (card.layoutParams as LayoutParams).gravity = if (TutorialContent.cardOnTop(target, height.toFloat())) Gravity.TOP else Gravity.BOTTOM
        card.requestLayout()
        invalidate()
    }

    /** Scrolls the control into view if it is inside a scrolling tab. Returns true if it started scrolling. */
    private fun scrollIntoView(v: View): Boolean {
        var p = v.parent
        while (p != null && p !is ScrollView) p = p.parent
        val sv = p as? ScrollView ?: return false
        val a = IntArray(2); val b = IntArray(2)
        v.getLocationInWindow(a); sv.getLocationInWindow(b)
        val top = a[1] - b[1]
        val bottom = top + v.height
        return when {
            top < dp(8) -> { sv.smoothScrollBy(0, top - dp(16)); true }
            bottom > sv.height - dp(8) -> { sv.smoothScrollBy(0, minOf(bottom - sv.height + dp(16), top - dp(16))); true }
            else -> false
        }
    }

    override fun onDraw(c: Canvas) {
        val layer = c.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        c.drawColor(0xD0050508.toInt())
        val h = hole
        if (h != null) c.drawRoundRect(h, dp(14).toFloat(), dp(14).toFloat(), clear)
        c.restoreToCount(layer)
        if (h != null) {
            ring.alpha = (255 * pulse).toInt()
            c.drawRoundRect(h, dp(14).toFloat(), dp(14).toFloat(), ring)
        }
    }
}
