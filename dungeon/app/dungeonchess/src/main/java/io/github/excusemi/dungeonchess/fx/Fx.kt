package io.github.excusemi.dungeonchess.fx

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** Dungeon palette: charcoal stone, deep purple, torch orange and gold, parchment and wax. */
object Palette {
    const val CHARCOAL = 0xFF141218.toInt()
    const val STONE = 0xFF211D26.toInt()
    const val STONE_LIGHT = 0xFF3B3542.toInt()
    const val PURPLE = 0xFF3A1F5C.toInt()
    const val TORCH = 0xFFFF8A2B.toInt()
    const val GOLD = 0xFFE8B54A.toInt()
    const val GOLD_PALE = 0xFFFFE6A8.toInt()
    const val PARCHMENT = 0xFFD9C49A.toInt()
    const val PARCHMENT_DARK = 0xFF9C8058.toInt()
    const val INK = 0xFF2B1D12.toInt()
    const val WAX = 0xFF8E1B1B.toInt()
}

object Ease {
    fun outCubic(t: Float) = 1 - (1 - t).pow(3)
    fun inCubic(t: Float) = t * t * t
    fun inOut(t: Float) = if (t < 0.5f) 4 * t * t * t else 1 - (-2 * t + 2).pow(3) / 2
    fun outBack(t: Float, s: Float = 1.70158f): Float { val u = t - 1; return 1 + (s + 1) * u * u * u + s * u * u }
    fun clamp(t: Float) = t.coerceIn(0f, 1f)
}

/** Shakes any view (usually the whole stage) with a decaying random offset. */
object Shake {
    fun shake(view: View, intensityPx: Float, durationMs: Long = 350) {
        val r = Random(System.nanoTime())
        ValueAnimator.ofFloat(1f, 0f).apply {
            duration = durationMs
            addUpdateListener {
                val k = it.animatedValue as Float
                view.translationX = (r.nextFloat() * 2 - 1) * intensityPx * k
                view.translationY = (r.nextFloat() * 2 - 1) * intensityPx * k
            }
            start()
        }
    }
}

/** Short haptic ticks scaled by strength 0..1. */
class Haptics(context: Context) {
    private val vib: Vibrator? = if (Build.VERSION.SDK_INT >= 31)
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    else @Suppress("DEPRECATION") (context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)

    fun tick(strength: Float) {
        val v = vib ?: return
        if (!v.hasVibrator()) return
        val amp = (40 + 215 * strength.coerceIn(0f, 1f)).toInt()
        v.vibrate(VibrationEffect.createOneShot((8 + 18 * strength).toLong(), if (v.hasAmplitudeControl()) amp else VibrationEffect.DEFAULT_AMPLITUDE))
    }
}

/** A simple particle system: sparks, embers, dust, debris. Times in seconds. */
class Particles {
    class P(var x: Float, var y: Float, var vx: Float, var vy: Float, var life: Float, val maxLife: Float,
            val size: Float, val color: Int, val gravity: Float, val drag: Float, val streak: Boolean)

    private val list = ArrayList<P>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    val alive get() = list.isNotEmpty()

    fun burst(x: Float, y: Float, n: Int, speed: Float, color: Int, size: Float, life: Float = 1f,
              gravity: Float = 0f, drag: Float = 1.5f, streak: Boolean = false, spread: Float = (2 * PI).toFloat(), dir: Float = 0f) {
        val r = Random(System.nanoTime())
        repeat(n) {
            val a = dir + (r.nextFloat() - 0.5f) * spread
            val s = speed * (0.3f + 0.7f * r.nextFloat())
            val l = life * (0.5f + 0.5f * r.nextFloat())
            list += P(x, y, cos(a) * s, sin(a) * s, l, l, size * (0.5f + r.nextFloat()), color, gravity, drag, streak)
        }
    }

    fun add(p: P) { list += p }

    fun step(dt: Float) {
        val it = list.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life -= dt
            if (p.life <= 0) { it.remove(); continue }
            val d = 1 - p.drag * dt
            p.vx *= d; p.vy = p.vy * d + p.gravity * dt
            p.x += p.vx * dt; p.y += p.vy * dt
        }
    }

    fun draw(c: Canvas) {
        for (p in list) {
            val k = p.life / p.maxLife
            paint.color = p.color
            paint.alpha = (255 * k.coerceIn(0f, 1f)).toInt()
            if (p.streak) {
                paint.strokeWidth = p.size * k + 1
                c.drawLine(p.x, p.y, p.x - p.vx * 0.04f, p.y - p.vy * 0.04f, paint)
            } else {
                c.drawCircle(p.x, p.y, p.size * (0.4f + 0.6f * k), paint)
            }
        }
    }
}

/** Runs [frame] every display frame with the elapsed seconds until it returns false. [rest]: how many ms the next one may wait, 0 for not at all. */
class FrameLoop(private val view: View, private val rest: (() -> Long)? = null, private val frame: (dt: Float) -> Boolean) {
    private var last = 0L
    private var on = false; private var waits = false
    private val tick = object : Runnable {
        override fun run() {
            if (!on) return
            val now = System.nanoTime()
            val dt = ((now - last) / 1e9f).coerceIn(0f, 0.1f)
            last = now
            val r = if (frame(dt)) rest?.invoke() ?: 0L else -1L; waits = r > 0
            if (r > 0) view.postDelayed(this, r) else if (r == 0L) view.postOnAnimation(this) else on = false
            view.invalidate()
        }
    }
    fun start() { if (on) { if (waits) { waits = false; view.removeCallbacks(tick); view.postOnAnimation(tick) }; return }; on = true; last = System.nanoTime(); view.postOnAnimation(tick) }
    fun stop() { on = false }
}
