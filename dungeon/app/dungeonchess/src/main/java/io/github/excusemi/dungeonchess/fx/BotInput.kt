package io.github.excusemi.dungeonchess.fx

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import io.github.excusemi.dungeonchess.RotateLayout
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Maia's hands on the screen: a ghost finger that synthesizes the same touch-event stream a person makes and sends it
 * through the window, so the bot plays cards and throws the d20 through exactly the human code path (and every bot
 * game is a UI test). Timings are human-like; [speed] 0.5 = Fast.
 */
class BotInput(context: Context, private val stage: FrameLayout, color: Int, var speed: Float = 1f) : View(context) {
    private val main = Handler(Looper.getMainLooper())
    private val rnd = Random(System.nanoTime())
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tint = color
    private var pos: PointF? = null
    private var pressed = false
    private var busy = false

    init { isClickable = false; isFocusable = false; setLayerType(LAYER_TYPE_HARDWARE, null) }

    fun toWindow(v: View, x: Float, y: Float): PointF = io.github.excusemi.dungeonchess.Look.toWindow(v, x, y)

    private fun ms(lo: Int, hi: Int) = ((lo + rnd.nextInt(hi - lo + 1)) * speed).toLong()

    /** Hover from [start] to [card], hesitate, press, drag along a curve with a slight wobble to [drop], release. */
    fun dragCard(start: PointF, card: PointF, drop: PointF, done: () -> Unit) = run(listOf(
        Step.Move(start, card, ms(500, 800)), Step.Wait(ms(300, 900)), Step.Down(card),
        Step.Drag(card, drop, ms(400, 700), wobble = 0.06f), Step.Wait(ms(80, 160)), Step.Up(drop), Step.Leave(ms(400, 600)),
    ), done)

    /** Hovers over [target] (a card's target square) for a moment without touching. */
    fun point(target: PointF, done: () -> Unit = {}) = run(listOf(
        Step.Move(pos ?: PointF(target.x + 120f, target.y + 260f), target, ms(500, 800)), Step.Wait(ms(900, 1300)), Step.Leave(ms(300, 500)),
    ), done)

    /** Pick up the die, shake it, fling it with a random vector (the physics decides the result at release). */
    fun throwDie(start: PointF, die: PointF, w: Float, h: Float, done: () -> Unit) {
        val shake = (0 until 4).map { PointF(die.x + (rnd.nextFloat() - 0.5f) * w * 0.08f, die.y + (rnd.nextFloat() - 0.5f) * h * 0.08f) }
        val ang = rnd.nextDouble(0.0, 2 * PI)
        val far = PointF(die.x + (kotlin.math.cos(ang) * w * 0.35).toFloat(), die.y + (sin(ang) * h * 0.35).toFloat())
        run(listOf(Step.Move(start, die, ms(500, 800)), Step.Wait(ms(400, 900)), Step.Down(die)) +
            shake.zipWithNext { a, b -> Step.Drag(a, b, ms(70, 110)) } +
            listOf(Step.Drag(shake.last(), far, (90 * speed).toLong().coerceAtLeast(60)), Step.Up(far), Step.Leave(ms(300, 500))), done)
    }

    private sealed class Step {
        class Move(val a: PointF, val b: PointF, val ms: Long) : Step()
        class Wait(val ms: Long) : Step()
        class Down(val p: PointF) : Step()
        class Drag(val a: PointF, val b: PointF, val ms: Long, val wobble: Float = 0f) : Step()
        class Up(val p: PointF) : Step()
        class Leave(val ms: Long) : Step()
    }

    private var downTime = 0L

    private fun send(action: Int, p: PointF) {
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) downTime = now
        val e = MotionEvent.obtain(downTime, now, action, p.x, p.y, 0)
        rootView.dispatchTouchEvent(e)
        e.recycle()
    }

    private fun run(steps: List<Step>, done: () -> Unit) {
        if (busy) return
        busy = true
        if (parent == null) stage.addView(this, FrameLayout.LayoutParams(-1, -1))
        bringToFront()
        var i = 0
        fun next() {
            if (i >= steps.size) { busy = false; pos = null; invalidate(); done(); return }
            val s = steps[i++]
            when (s) {
                is Step.Wait -> main.postDelayed(::next, s.ms)
                is Step.Down -> { pos = s.p; pressed = true; send(MotionEvent.ACTION_DOWN, s.p); invalidate(); next() }
                is Step.Up -> { pos = s.p; pressed = false; send(MotionEvent.ACTION_UP, s.p); invalidate(); next() }
                is Step.Leave -> { val from = pos ?: PointF(0f, 0f); animate(from, PointF(from.x, -60f), s.ms, 0f, false) { next() } }
                is Step.Move -> animate(s.a, s.b, s.ms, 0f, false) { next() }
                is Step.Drag -> animate(s.a, s.b, s.ms, s.wobble, true) { next() }
            }
        }
        next()
    }

    /** Eased, slightly curved path; during a drag every frame is a real ACTION_MOVE. */
    private fun animate(a: PointF, b: PointF, ms: Long, wobble: Float, drag: Boolean, end: () -> Unit) {
        val start = SystemClock.uptimeMillis()
        val bend = (rnd.nextFloat() - 0.5f) * 0.3f
        val tick = object : Runnable {
            override fun run() {
                val t = ((SystemClock.uptimeMillis() - start).toFloat() / ms.coerceAtLeast(1)).coerceIn(0f, 1f)
                val e = if (t < 0.5f) 2 * t * t else 1 - (-2 * t + 2).let { it * it } / 2
                val dx = b.x - a.x; val dy = b.y - a.y
                val curve = sin(e * PI).toFloat() * bend
                val wob = sin(t * 18f) * wobble * (1 - t)
                val p = PointF(a.x + dx * e - dy * (curve + wob), a.y + dy * e + dx * (curve + wob))
                pos = p
                if (drag) send(MotionEvent.ACTION_MOVE, p)
                invalidate()
                if (t < 1f) main.postDelayed(this, 16) else end()
            }
        }
        main.post(tick)
    }

    override fun onDraw(c: Canvas) {
        val at = pos ?: return
        // The stage itself can be turned (Black against Maia).
        val p = io.github.excusemi.dungeonchess.Look.fromWindow(this, at.x, at.y)
        val d = resources.displayMetrics.density
        val r = (if (pressed) 16 else 20) * d
        // A translucent finger tip in Maia's colour with a soft glow.
        paint.color = tint; paint.alpha = 70
        c.drawCircle(p.x, p.y, r * 1.6f, paint)
        paint.alpha = 150
        c.drawCircle(p.x, p.y, r, paint)
        paint.color = 0xFFFFFFFF.toInt(); paint.alpha = 160
        c.drawCircle(p.x - r * 0.25f, p.y - r * 0.3f, r * 0.3f, paint)
    }

    override fun onTouchEvent(event: MotionEvent?) = false

    fun stop() { main.removeCallbacksAndMessages(null); busy = false; (parent as? FrameLayout)?.removeView(this) }
}
