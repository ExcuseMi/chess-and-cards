package io.github.excusemi.dungeonchess.fx.fire

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * The main page answers a finger on the bare wall (owner, 2026-12-30): sparks fly from the nearest torch to it, trail behind it, rise and go out; a tap strikes a few off the
 * stone. It lies between the picture and the page, so no spark ever covers a key or a letter. Nothing is drawn while there are none.
 */
class Sparks(context: Context, private val place: String) : View(context) {
    private val field = SparkField(); private var last = 0L

    /** Every touch of the page passes here, also those that something else takes. [free]: the finger came down on nothing that can be tapped. */
    fun touch(e: MotionEvent, free: Boolean) {
        if (Fire.calm) return
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { field.let(); if (free && width > 0) { val z = maxOf(width / 720f, height / 1920f); field.unit = z
                val t = Flames.PLACES[place]?.torches.orEmpty().map { (it.x - 360f) * z + width / 2f to (it.y - it.h * 0.5f - 960f) * z + height / 2f }.minByOrNull { hypot(it.first - e.x, it.second - e.y) }
                field.strike(e.x, e.y, t) } }
            MotionEvent.ACTION_MOVE -> field.drag(e.x, e.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> field.let()
        }
        if (field.alive && last == 0L) { last = SystemClock.uptimeMillis(); postInvalidateOnAnimation() }
    }

    override fun onDraw(c: Canvas) {
        if (last == 0L) return
        val now = SystemClock.uptimeMillis(); field.step(min(0.05f, (now - last) / 1000f)); last = now
        val u = field.unit
        if (field.held) Fire.glow(c, context, field.x, field.y, 170f * u, 170f * u, 0.55f + 0.08f * sin(now / 70f))
        for (s in field.sparks) {
            val k = (s.life / s.whole).coerceIn(0f, 1f); val v = hypot(s.vx, s.vy); val r = s.size * u * (0.55f + 0.45f * k); val flick = 0.8f + 0.2f * sin(now / 38f + s.turn)
            Fire.glow(c, context, s.x, s.y, r * 5f, r * 5f, 0.6f * k * flick)
            // Drawn out along its way, like a real spark: the hot middle over the glow.
            val n = c.save(); c.rotate(Math.toDegrees(atan2(s.vy, s.vx).toDouble()).toFloat(), s.x, s.y); val long = r * (1.6f + min(5f, v / (170f * u)))
            repeat(if (k > 0.35f) 5 else 3) { Fire.glow(c, context, s.x, s.y, long, r * 1.25f, min(1f, k * 1.8f) * flick) }; c.restoreToCount(n)
        }
        if (field.alive) postInvalidateOnAnimation() else last = 0L
    }
    /** Another page: at once. */
    fun gone() { field.clear(); last = 0L; invalidate() }
    override fun onDetachedFromWindow() { field.clear(); last = 0L; super.onDetachedFromWindow() }
}

/** The sparks themselves, in pixels and seconds. */
class SparkField(private val rnd: Random = Random.Default) {
    class Spark(var x: Float, var y: Float, var vx: Float, var vy: Float, val whole: Float, val size: Float, /** Flies to the finger first. */ var drawn: Boolean, val turn: Float) { var life = whole }
    val sparks = ArrayList<Spark>()
    var unit = 1f; var x = 0f; var y = 0f; var held = false; private set
    private var owed = 0f
    val alive get() = held || sparks.isNotEmpty()

    private fun f(a: Float, b: Float) = a + (b - a) * rnd.nextFloat()
    private fun add(px: Float, py: Float, vx: Float, vy: Float, life: Float, size: Float, drawn: Boolean = false) { if (sparks.size < MOST) sparks += Spark(px, py, vx, vy, life, size, drawn, f(0f, 6.28f)) }

    /** A finger on the stone at ([px], [py]); [torch]: the nearest flame. */
    fun strike(px: Float, py: Float, torch: Pair<Float, Float>?) {
        x = px; y = py; held = true; owed = 0f; val u = unit
        repeat(9) { val a = f(-2.9f, -0.24f); val v = f(140f, 430f) * u; add(px, py, kotlin.math.cos(a) * v, sin(a) * v, f(0.5f, 1.1f), f(4f, 8f)) }
        torch?.let { (tx, ty) -> repeat(8) { add(tx + f(-14f, 14f) * u, ty + f(-20f, 20f) * u, f(-120f, 120f) * u, f(-260f, -60f) * u, f(1.3f, 2f), f(4.5f, 8f), true) } }
    }
    /** The finger moves on: sparks stay behind along the whole way, however fast it goes. */
    fun drag(px: Float, py: Float) {
        if (!held) return
        val dx = px - x; val dy = py - y; val d = hypot(dx, dy); owed += min(12f, d / (15f * unit)); val n = owed.toInt(); owed -= n
        for (i in 0 until n) { val q = (i + rnd.nextFloat()) / n; add(x + dx * q + f(-7f, 7f) * unit, y + dy * q + f(-7f, 7f) * unit, f(-45f, 45f) * unit + dx * 0.8f, f(-110f, -20f) * unit + dy * 0.8f, f(0.9f, 1.9f), f(3f, 8f)) }
        x = px; y = py
    }
    fun let() { held = false; sparks.forEach { it.drawn = false } }
    fun clear() { held = false; sparks.clear() }

    fun step(dt: Float) {
        val i = sparks.iterator()
        while (i.hasNext()) { val s = i.next(); s.life -= dt; if (s.life <= 0f) { i.remove(); continue }
            if (s.drawn) { val dx = x - s.x; val dy = y - s.y; val d = hypot(dx, dy).coerceAtLeast(1f)
                if (d < 26f * unit) s.drawn = false else { val k = 1f - exp(-dt * 6f); val v = min(1500f * unit, d * 4f + 260f * unit); s.vx += (dx / d * v - s.vx) * k; s.vy += (dy / d * v - s.vy) * k } }
            // The heat takes it up, the air slows it, and it never goes straight.
            else { val k = exp(-dt * 2.6f); s.vx = s.vx * k + sin(s.life * 9f + s.turn) * 260f * unit * dt; s.vy = s.vy * k - 190f * unit * dt }
            s.x += s.vx * dt; s.y += s.vy * dt }
    }
    companion object { const val MOST = 90 }
}
