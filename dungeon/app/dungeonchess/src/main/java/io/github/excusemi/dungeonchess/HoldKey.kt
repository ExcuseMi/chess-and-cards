package io.github.excusemi.dungeonchess

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import io.github.excusemi.dungeonchess.fx.ui21.Painted
import io.github.excusemi.dungeonchess.fx.ui21.U

/** When a key that must be held may act: one finger that came down on it, small, stays on it and still, for [ms]. Without Android, for the tests. */
class Hold(val ms: Long = 1000) {
    enum class Is { IDLE, HOLDING, DONE, SHORT }
    var since = 0L; private set
    var now = Is.IDLE; private set
    fun down(t: Long, fingers: Int, palm: Boolean) { now = if (fingers == 1 && !palm) Is.HOLDING.also { since = t } else Is.IDLE }
    /** The finger moved, or another one came. */
    fun move(inside: Boolean, fingers: Int, palm: Boolean) { if (now == Is.HOLDING && (!inside || fingers > 1 || palm)) now = Is.IDLE }
    fun tick(t: Long): Boolean { if (now != Is.HOLDING || t - since < ms) return false; now = Is.DONE; return true }
    /** Let go: too short is worth a hint. */
    fun up() { now = if (now == Is.HOLDING) Is.SHORT else Is.IDLE }
    fun stop() { now = Is.IDLE }
    fun part(t: Long) = if (now == Is.HOLDING) ((t - since) / ms.toFloat()).coerceIn(0f, 1f) else 0f
}

/** A small iron key on the table that only works when it is held: warm gold rises in it from below, and sinks quickly when it is let go. [said]: its word is wanted beside it (true: while holding, false: the hint, null: nothing). */
@SuppressLint("ViewConstructor")
class HoldKey(context: Context, private val icon: String, private val said: (Boolean?) -> Unit, private val act: () -> Unit) : View(context) {
    val hold = Hold()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val box = RectF()
    private val dark = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { colorFilter = android.graphics.PorterDuffColorFilter(Painted.DARK, android.graphics.PorterDuff.Mode.SRC_IN) }
    private val bone = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val hush = Runnable { said(null) }
    /** How warm it was when it was let go, and when. */
    private var warm = 0f; private var let = 0L
    override fun onDraw(c: Canvas) {
        val t = SystemClock.uptimeMillis(); val on = hold.now == Hold.Is.HOLDING
        val part = if (on) hold.part(t).also { warm = it; let = t } else (warm - (t - let) / COOL).coerceAtLeast(0f)
        val w = width.toFloat(); val dy = if (on) U.px(3) else 0f; val h = height - U.px(4); box.set(0f, dy, w, h + dy)
        val light = QUIET + (1f - QUIET) * (if (on) 1f else part)
        Painted.draw(c, context, Painted.Face.IRON, box, light, Painted.corners(Painted.Face.IRON, box))
        val b = U.bmp(context, "ic_$icon"); val s = w * 0.62f; val x = (w - s) / 2; val y = (h - s) / 2 + dy
        bone.alpha = (255 * light).toInt(); b?.let { U.draw(c, it, x, y, bone, scale = s / it.width) }
        if (part > 0f) {
            val top = h + dy - h * part
            c.save(); c.clipRect(0f, top, w, h + dy)
            Painted.draw(c, context, Painted.Face.BRONZE, box, 1.0f, Painted.corners(Painted.Face.BRONZE, box), shadow = false)
            b?.let { U.draw(c, it, x, y, dark, scale = s / it.width) }; c.restore()
            // The glowing edge of the gold.
            val g = U.px(12); p.shader = android.graphics.LinearGradient(0f, top - g, 0f, top + g * 0.5f, intArrayOf(0x00FFC460, 0xC0FFC460.toInt(), 0x00FFC460), null, android.graphics.Shader.TileMode.CLAMP)
            c.save(); c.clipRect(U.px(5), dy + U.px(5), w - U.px(5), h + dy - U.px(5)); c.drawRect(0f, top - g, w, top + g * 0.5f, p); c.restore(); p.shader = null
        }
        if (on) { if (hold.tick(t)) post { said(null); act() }  // never while drawing: it changes the screen
            else postInvalidateOnAnimation() } else if (part > 0f) postInvalidateOnAnimation()
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val palm = e.getTouchMajor(0) > U.px(PALM)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent.requestDisallowInterceptTouchEvent(true); hold.down(SystemClock.uptimeMillis(), e.pointerCount, palm); if (hold.now == Hold.Is.HOLDING) { removeCallbacks(hush); said(true) } }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_POINTER_DOWN -> { hold.move(e.x in 0f..width.toFloat() && e.y in 0f..height.toFloat(), e.pointerCount, palm); if (hold.now == Hold.Is.IDLE) said(null) }
            MotionEvent.ACTION_UP -> { hold.up(); if (hold.now == Hold.Is.SHORT) { said(false); postDelayed(hush, 1600) } }
            MotionEvent.ACTION_CANCEL -> { hold.stop(); said(null) }
        }
        invalidate(); return true
    }
    override fun onVisibilityChanged(v: View, how: Int) { super.onVisibilityChanged(v, how); if (how != VISIBLE && hold.now == Hold.Is.HOLDING) { hold.stop(); said(null) } }
    /** Wider than any fingertip, mockup pixels. */
    private companion object { const val PALM = 90
        /** Darker than the cards and the bowl while nobody touches it. */
        const val QUIET = 0.66f
        /** From full to cold, in ms. */
        const val COOL = 280f }
}
