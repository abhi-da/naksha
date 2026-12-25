package app.naksha.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.abs
import kotlin.math.max

/**
 * The panel at the bottom that every screen lives in. It rests at up to three heights:
 * the head of the page alone, about half the screen, and nearly all of it.
 */
@SuppressLint("ViewConstructor")
class Sheet(c: Context, private val moved: (height: Int, settled: Boolean) -> Unit) : FrameLayout(c) {
    private val panel = object : LinearLayout(c) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun dispatchDraw(k: Canvas) {
            super.dispatchDraw(k)
            p.color = Kit.look.line
            val w = dp(36) / 2f
            k.drawRoundRect(width / 2f - w, dp(8).toFloat(), width / 2f + w, dp(12).toFloat(), dp(2).toFloat(), dp(2).toFloat(), p)
        }
    }.apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(20), 0, 0); isClickable = true }
    private val head = FrameLayout(c).apply { setPadding(0, 0, 0, dp(10)) }
    private val scroll = ScrollView(c).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; overScrollMode = View.OVER_SCROLL_NEVER }
    private var stops = intArrayOf(0)
    private var shown = 0f
    private var half = true
    private var rest = 0                    // which stop it rests at
    private var top = 0
    private var bottom = 0
    private var anim: ValueAnimator? = null

    val resting get() = stops.getOrElse(rest) { 0 }
    val isFull get() = rest == stops.size - 1 && stops.size > 1

    init {
        clipChildren = false
        panel.addView(head, LinearLayout.LayoutParams(MATCH, WRAP))
        panel.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        addView(panel, LayoutParams(MATCH, MATCH))
        paintPanel()
    }

    private fun paintPanel() {
        val r = dp(22).toFloat()
        panel.background = GradientDrawable().apply { setColor(Kit.look.surface); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f) }
        panel.elevation = dp(10).toFloat()
    }

    fun insets(top: Int, bottom: Int) {
        this.top = top
        this.bottom = bottom
        (panel.layoutParams as LayoutParams).topMargin = top + dp(8)
        scroll.setPadding(0, 0, 0, bottom + dp(16))
        panel.requestLayout()
        post { measureStops(); jump() }
    }

    /** Shows a page. [start]: 0 for the head alone, 1 for half, 2 for full. */
    fun show(h: View, b: View?, start: Int, animate: Boolean = true) {
        for (v in listOf(head, scroll)) v.removeAllViews()
        head.addView(h, LayoutParams(MATCH, WRAP))
        if (b != null) scroll.addView(b, LayoutParams(MATCH, WRAP))
        half = b != null
        scroll.scrollTo(0, 0)
        rest = start
        if (width == 0 || !animate) { post { measureStops(); jump() }; return }
        measureStops()
        head.alpha = .0f
        scroll.alpha = 0f
        head.animate().alpha(1f).setDuration(180).start()
        scroll.animate().alpha(1f).setDuration(180).start()
        settle(rest.coerceAtMost(stops.size - 1))
    }

    /** New content for the same page: no fade, and the panel stays where it is. */
    fun change(h: View, b: View?) {
        val y = scroll.scrollY
        head.removeAllViews()
        head.addView(h, LayoutParams(MATCH, WRAP))
        scroll.removeAllViews()
        if (b != null) scroll.addView(b, LayoutParams(MATCH, WRAP))
        half = b != null
        scroll.post { scroll.scrollTo(0, y) }
        refit()
    }

    /** The page changed its content: keep the resting place, but fit the new size. */
    fun refit() = post { if (drag == null) { measureStops(); settle(rest.coerceAtMost(stops.size - 1)) } }

    fun rise(to: Int) = settle(to.coerceAtMost(stops.size - 1))

    private fun measureStops() {
        if (height == 0) return
        val full = height - top - dp(8)
        val w = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
        val any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        head.measure(w, any)
        val low = (dp(20) + head.measuredHeight + bottom + dp(4)).coerceAtMost(full)
        val body = scroll.getChildAt(0)?.let { it.measure(w, any); it.measuredHeight } ?: 0
        val all = (dp(20) + head.measuredHeight + body + bottom + dp(16)).coerceAtMost(full)
        val mid = max((height * .52f).toInt(), low + dp(110)).coerceAtMost(full)
        stops = if (!half || body == 0) intArrayOf(low) else if (all <= mid + dp(40)) intArrayOf(low, all) else intArrayOf(low, mid, all)
        head.requestLayout()
    }

    private fun jump() { rest = rest.coerceIn(0, stops.size - 1); set(stops[rest].toFloat()); moved(stops[rest], true) }

    private fun set(h: Float) {
        shown = h
        panel.translationY = panel.height.coerceAtLeast(height - top - dp(8)) - h
        moved(h.toInt(), false)
    }

    private fun settle(i: Int) {
        rest = i
        val to = stops[i].toFloat()
        anim?.cancel()
        anim = ValueAnimator.ofFloat(shown, to).apply {
            duration = (200 + abs(to - shown) / Kit.density * .22f).toLong().coerceAtMost(380)
            interpolator = Kit.ease
            addUpdateListener { set(it.animatedValue as Float) }
            start()
        }
        moved(stops[i], true)
        if (i < stops.size - 1) scroll.smoothScrollTo(0, 0)
    }

    override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(ch, l, t, r, b)
        if (ch) post { measureStops(); jump() } else panel.translationY = panel.height - shown
    }

    // Dragging ------------------------------------------------------------------------------------
    private var drag: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private val slop = ViewConfiguration.get(c).scaledTouchSlop

    private fun panelTop() = height - shown

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; lastY = e.y; if (e.y >= panelTop()) anim?.cancel() }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.y - downY
                if (downY < panelTop() || abs(dy) < slop || abs(e.x - downX) > abs(dy)) return false
                val inHead = downY < panelTop() + dp(20) + head.height
                if (inHead || shown < stops.last() - 1 || (dy > 0 && scroll.scrollY == 0)) { begin(e); return true }
            }
        }
        return false
    }

    private fun begin(e: MotionEvent) { drag = VelocityTracker.obtain().also { it.addMovement(e) }; lastY = e.y; parent.requestDisallowInterceptTouchEvent(true) }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> return e.y >= panelTop()
            MotionEvent.ACTION_MOVE -> {
                if (drag == null) { if (abs(e.y - downY) < slop) return true; begin(e) }
                drag?.addMovement(e)
                var d = lastY - e.y
                lastY = e.y
                if (d < 0 && scroll.scrollY > 0) { val s = max(d.toInt(), -scroll.scrollY); scroll.scrollBy(0, s); d -= s }
                val want = shown + d
                val max = stops.last().toFloat()
                if (want > max) { if (stops.size > 1) scroll.scrollBy(0, (want - max).toInt()); set(max) } else set(want.coerceAtLeast(stops[0] * .82f))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val v = drag ?: return true
                v.computeCurrentVelocity(1000)
                val vy = v.yVelocity
                v.recycle()
                drag = null
                if (shown >= stops.last() - 1 && vy < 0) { scroll.fling((-vy).toInt()); settle(stops.size - 1); return true }
                val aim = shown - vy * .14f
                settle(stops.indices.minByOrNull { abs(stops[it] - aim) } ?: 0)
            }
        }
        return true
    }
}
