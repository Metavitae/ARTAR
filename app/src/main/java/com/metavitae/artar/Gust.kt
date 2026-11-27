package com.metavitae.artar

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import kotlin.math.PI
import kotlin.math.sin

/**
 * How the calm screen parts show up (founder, Nov 27): a gust of wind carries mini pixels in from the left and
 * from all around; they click into place and the panel, button or line appears where they land.
 * The pixels look 8-bit but are little shaded cubes (a lit top, a dark side), N64 style. The panel itself stays calm.
 * One see-through layer on top of the screen draws every gust; it never takes a touch.
 */
class Gust(c: Context) : View(c) {
    private class Px(val sx: Float, val sy: Float, val tx: Float, val ty: Float, val delay: Float, val col: Int, val size: Float, val spin: Float)
    private class Job(val v: View, val px: List<Px>, val start: Long, val total: Float)
    private val jobs = ArrayList<Job>()
    private val p = Paint()
    private val motion = ValueAnimator.areAnimatorsEnabled()
    init { isClickable = false; isFocusable = false; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    /** Blows the view in. colors = the pixels' colours (the screen's accents). */
    fun reveal(v: View, colors: IntArray = intArrayOf(Look.CYAN, Look.MAGENTA, Look.AMBER, Look.INK), delayMs: Long = 0) {
        if (!motion) { v.alpha = 1f; return }
        v.alpha = 0f
        v.post { postDelayed({ start(v, colors) }, delayMs) }
    }

    private fun start(v: View, colors: IntArray) {
        if (width == 0 || v.width == 0) { v.alpha = 1f; return }
        val r = Rect(); v.getGlobalVisibleRect(r)
        val me = IntArray(2); getLocationOnScreen(me); val vo = IntArray(2); v.getLocationOnScreen(vo)
        val left = (vo[0] - me[0]).toFloat(); val top = (vo[1] - me[1]).toFloat()
        val d = resources.displayMetrics.density; val cell = 5f * d
        val cols = (v.width / cell).toInt().coerceAtLeast(1); val rows = (v.height / cell).toInt().coerceAtLeast(1)
        val want = (cols * rows / 3).coerceIn(30, 240)
        val rnd = java.util.Random()
        val list = ArrayList<Px>(want)
        repeat(want) {
            val cx = rnd.nextInt(cols); val cy = rnd.nextInt(rows)
            val tx = left + cx * cell + cell / 2; val ty = top + cy * cell + cell / 2
            val fromAround = rnd.nextFloat() < 0.3f
            val sx: Float; val sy: Float
            if (fromAround) {
                val a = rnd.nextFloat() * 2 * PI.toFloat(); val far = maxOf(width, height) * (0.55f + rnd.nextFloat() * 0.3f)
                sx = width / 2f + kotlin.math.cos(a) * far; sy = height / 2f + sin(a) * far
            } else { sx = -cell * 4 - rnd.nextFloat() * width * 0.5f; sy = ty + (rnd.nextFloat() - 0.5f) * height * 0.45f }
            // the wind sweeps across the panel left to right
            val delay = cx / cols.toFloat() * 230f + rnd.nextFloat() * 130f
            list.add(Px(sx, sy, tx, ty, delay, colors[rnd.nextInt(colors.size)], cell * (0.7f + rnd.nextFloat() * 0.5f), (rnd.nextFloat() - 0.5f) * 2f))
        }
        jobs.add(Job(v, list, SystemClock.uptimeMillis(), 900f))
        invalidate()
    }

    override fun onDraw(cv: Canvas) {
        val now = SystemClock.uptimeMillis()
        val it = jobs.iterator()
        while (it.hasNext()) {
            val j = it.next(); val t = (now - j.start).toFloat()
            // the panel appears as the pixels land
            j.v.alpha = ((t - 380f) / 380f).coerceIn(0f, 1f)
            if (t > j.total + 260f || !j.v.isAttachedToWindow) { j.v.alpha = 1f; it.remove(); continue }
            for (px in j.px) {
                val q0 = ((t - px.delay) / 520f).coerceIn(0f, 1f); if (q0 <= 0f) continue
                val q = 1f - (1f - q0) * (1f - q0) * (1f - q0)
                // a gust: the path bows upward and sideways, then settles
                val bow = sin(PI.toFloat() * q0) * 46f * resources.displayMetrics.density * (1f - q0)
                val x = px.sx + (px.tx - px.sx) * q; val y = px.sy + (px.ty - px.sy) * q - bow
                val fade = if (t > j.total) 1f - (t - j.total) / 260f else if (q0 >= 1f) 0.85f else 1f
                cube(cv, x, y, px.size * (0.6f + 0.4f * q), px.col, fade.coerceIn(0f, 1f), px.spin * (1f - q))
            }
        }
        if (jobs.isNotEmpty()) postInvalidateOnAnimation()
    }

    /** A tiny shaded cube: front face, a lit top, a dark side (the N64 touch on 8-bit pixels). */
    private fun cube(cv: Canvas, x: Float, y: Float, s: Float, col: Int, a: Float, tilt: Float) {
        val h = s / 2; val dpth = s * 0.32f * (1f + tilt * 0.6f)
        val al = (a * 255).toInt()
        p.color = shade(col, 1.35f); p.alpha = al
        cv.drawRect(x - h + dpth, y - h - dpth, x + h + dpth, y - h, p)   // top
        p.color = shade(col, 0.55f); p.alpha = al
        cv.drawRect(x + h, y - h - dpth + dpth, x + h + dpth, y + h - dpth + dpth * 0.0f, p) // side
        p.color = col; p.alpha = al
        cv.drawRect(x - h, y - h, x + h, y + h, p)   // front
    }
    private fun shade(c: Int, k: Float): Int {
        val r = (((c shr 16) and 255) * k).toInt().coerceIn(0, 255); val g = (((c shr 8) and 255) * k).toInt().coerceIn(0, 255); val b = ((c and 255) * k).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    companion object {
        /** Adds the gust layer on top of a screen's root. */
        fun on(root: ViewGroup): Gust = Gust(root.context).also { root.addView(it, ViewGroup.LayoutParams(-1, -1)) }
    }
}
