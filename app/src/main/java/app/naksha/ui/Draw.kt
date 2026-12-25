package app.naksha.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** The arrow for a turn, drawn from its angle, so every turn looks like itself. */
@SuppressLint("ViewConstructor")
class TurnView(c: Context, var type: Int, var tint: Int, var exit: Int = 0) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

    override fun onDraw(k: Canvas) {
        val s = minOf(width, height).toFloat()
        k.save()
        k.translate((width - s) / 2, (height - s) / 2)
        k.scale(s / 48, s / 48)
        p.color = tint
        p.strokeWidth = 4.6f
        when (type) {
            4, 5, 6 -> { p.style = Paint.Style.FILL; k.translate(5f, 5f); k.scale(38 / 256f, 38 / 256f); k.drawPath(Kit.path("pin_on"), p); p.style = Paint.Style.STROKE }
            26, 27 -> roundabout(k)
            12, 13 -> uturn(k, if (type == 13) -1f else 1f)
            25, 37, 38 -> merge(k, if (type == 38) -1f else 1f)
            28, 29 -> { p.style = Paint.Style.FILL; k.translate(5f, 5f); k.scale(38 / 256f, 38 / 256f); k.drawPath(Kit.path("boat"), p); p.style = Paint.Style.STROKE }
            else -> bend(k, angle(type))
        }
        k.restore()
    }

    private fun angle(t: Int) = when (t) { 9, 18, 20, 23 -> 42f; 10 -> 90f; 11 -> 135f; 14 -> -135f; 15 -> -90f; 16, 19, 21, 24 -> -42f; else -> 0f }

    private fun head(k: Canvas, x: Float, y: Float, deg: Float) {
        k.save(); k.translate(x, y); k.rotate(deg)
        k.drawPath(Path().apply { moveTo(-8.4f, 8.4f); lineTo(0f, 0f); lineTo(8.4f, 8.4f) }, p)
        k.restore()
    }

    private fun bend(k: Canvas, deg: Float) {
        if (deg == 0f) { k.drawLine(24f, 43f, 24f, 7f, p); head(k, 24f, 6f, 0f); return }
        val side = if (deg > 0) 1f else -1f
        val a = Math.toRadians(deg.toDouble())
        val x0 = 24f - side * (if (kotlin.math.abs(deg) > 60) 9f else 5f)
        val y1 = if (kotlin.math.abs(deg) > 100) 14f else 23f
        val len = if (kotlin.math.abs(deg) > 100) 23f else 19f
        val ex = x0 + (sin(a) * len).toFloat()
        val ey = y1 - (cos(a) * len).toFloat()
        k.drawPath(Path().apply { moveTo(x0, 43f); lineTo(x0, y1 + 7); quadTo(x0, y1, x0 + (sin(a) * 7).toFloat(), y1 - (cos(a) * 7).toFloat()); lineTo(ex, ey) }, p)
        head(k, ex, ey, deg)
    }

    private fun uturn(k: Canvas, side: Float) {
        k.save(); k.scale(side, 1f, 24f, 24f)
        k.drawPath(Path().apply { moveTo(14f, 43f); lineTo(14f, 18f); arcTo(RectF(14f, 8f, 34f, 28f), 180f, 180f); lineTo(34f, 33f) }, p)
        head(k, 34f, 35f, 180f)
        k.restore()
    }

    private fun merge(k: Canvas, side: Float) {
        k.save(); k.scale(side, 1f, 24f, 24f)
        k.drawPath(Path().apply { moveTo(10f, 43f); quadTo(12f, 30f, 24f, 24f) }, p)
        k.drawLine(24f, 43f, 24f, 7f, p); head(k, 24f, 6f, 0f)
        k.restore()
    }

    /** Traffic goes around clockwise where people drive on the left. */
    private fun roundabout(k: Canvas) {
        val clockwise = Drive.left
        k.save(); if (!clockwise) k.scale(-1f, 1f, 24f, 24f)
        val r = 9f
        val cy = 22f
        k.drawLine(24f, 44f, 24f, cy + r, p)
        val n = if (exit in 1..6) exit else 2
        val sweep = (n * 90f).coerceAtMost(315f)
        k.drawArc(RectF(24 - r, cy - r, 24 + r, cy + r), 90f, sweep, false, p)
        val a = (90 + sweep) * PI / 180
        val x = 24 + cos(a).toFloat() * (r + 11)
        val y = cy + sin(a).toFloat() * (r + 11)
        k.drawLine(24 + cos(a).toFloat() * r, cy + sin(a).toFloat() * r, x, y, p)
        p.alpha = 90; k.drawCircle(24f, cy, r, p); p.alpha = 255
        k.save(); k.translate(x, y); k.rotate(90 + sweep + 90); k.drawPath(Path().apply { moveTo(-6.4f, 6.4f); lineTo(0f, 0f); lineTo(6.4f, 6.4f) }, p); k.restore()
        k.restore()
    }
}

/** The lanes before a turn. The ones to be in are bright. */
class LaneView(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private var lanes: List<app.naksha.core.Lane> = emptyList()

    fun set(l: List<app.naksha.core.Lane>) {
        val v = if (l.any { it.use != 0 } && l.size in 2..9) l else emptyList()
        if (v === lanes || v.isEmpty() && lanes.isEmpty()) return
        lanes = v
        visibility = if (v.isEmpty()) GONE else VISIBLE
        invalidate()
    }
    init { visibility = GONE }

    override fun onDraw(k: Canvas) {
        val w = minOf(dp(46).toFloat(), width / lanes.size.coerceAtLeast(1).toFloat())
        val u = height / 40f
        lanes.forEachIndexed { i, l ->
            val x = w * i + w / 2
            if (i > 0) { p.color = 0x40FFFFFF; p.strokeWidth = u; k.drawLine(w * i, u * 6, w * i, height - u * 6, p) }
            // Ways the route does not use first, so that the bright one lies on top.
            for (bright in listOf(false, true)) for ((bit, deg) in WAYS) if (l.ways and bit != 0 && (l.use and bit != 0) == bright) {
                p.color = if (bright) -1 else 0x5CFFFFFF
                p.strokeWidth = u * 3.2f
                k.save(); k.translate(x, height / 2f); k.scale(u, u); p.strokeWidth = 3.2f
                val a = Math.toRadians(deg.toDouble())
                val ex = (sin(a) * 11).toFloat()
                val ey = 0 - (cos(a) * 11).toFloat()
                k.drawPath(Path().apply { moveTo(0f, 15f); lineTo(0f, 4f); quadTo(0f, 0f, ex * .4f, ey * .4f); lineTo(ex, ey) }, p)
                k.translate(ex, ey); k.rotate(deg)
                k.drawPath(Path().apply { moveTo(-5f, 5f); lineTo(0f, 0f); lineTo(5f, 5f) }, p)
                k.restore()
            }
        }
    }
    private companion object { val WAYS = listOf(2 to 0f, 4 to -125f, 8 to -90f, 16 to -42f, 32 to 42f, 64 to 90f, 128 to 125f, 256 to -160f) }
}

object Drive { var left = true }

/** Ups and downs of a walk or ride. */
@SuppressLint("ViewConstructor")
class HeightView(c: Context, private val h: List<Double>) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onMeasure(w: Int, hh: Int) = setMeasuredDimension(MeasureSpec.getSize(w), dp(72))
    override fun onDraw(k: Canvas) {
        if (h.size < 2) return
        val lo = h.min()
        val range = max(h.max() - lo, 20.0)
        val top = dp(6).toFloat()
        val bh = height - top - dp(2)
        fun x(i: Int) = width * i / (h.size - 1f)
        fun y(i: Int) = top + bh * (1 - ((h[i] - lo) / range)).toFloat() * .92f
        val line = Path().apply { moveTo(0f, y(0)); for (i in 1 until h.size) lineTo(x(i), y(i)) }
        val area = Path(line).apply { lineTo(width.toFloat(), height.toFloat()); lineTo(0f, height.toFloat()); close() }
        p.style = Paint.Style.FILL; p.color = Kit.look.fill; k.drawPath(area, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = dp(2).toFloat(); p.strokeJoin = Paint.Join.ROUND; p.color = Kit.look.ink; k.drawPath(line, p)
    }
}

/** The dots and line that tie the stops of a journey together. */
@SuppressLint("ViewConstructor")
class StopDot(c: Context, private val first: Boolean, private val last: Boolean) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(k: Canvas) {
        val x = width / 2f
        val y = height / 2f
        p.color = Kit.look.ink3
        val step = dp(5).toFloat()
        var t = y + step * 2.2f
        if (!last) while (t < height) { k.drawCircle(x, t, dp(1.2).toFloat(), p); t += step }
        t = y - step * 2.2f
        if (!first) while (t > 0) { k.drawCircle(x, t, dp(1.2).toFloat(), p); t -= step }
        p.color = if (first) Kit.look.red else Kit.look.ink
        if (last) { val s = dp(5).toFloat(); k.drawRoundRect(x - s, y - s, x + s, y + s, dp(2.5).toFloat(), dp(2.5).toFloat(), p) } else k.drawCircle(x, y, dp(5.5).toFloat(), p)
        p.color = Kit.look.surface
        k.drawCircle(x, y, dp(2).toFloat(), p)
    }
}

/** A thin line that runs while something loads. */
class Busy(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var t = 0f
    private val anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply { duration = 1100; repeatCount = -1; addUpdateListener { t = it.animatedValue as Float; invalidate() } }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); anim.start() }
    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
    override fun onDraw(k: Canvas) {
        p.color = Kit.look.fill; k.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        p.color = Kit.look.ink
        val w = width * .3f
        val x = -w + (width + w) * t
        k.drawRect(x, 0f, x + w, height.toFloat(), p)
    }
}
