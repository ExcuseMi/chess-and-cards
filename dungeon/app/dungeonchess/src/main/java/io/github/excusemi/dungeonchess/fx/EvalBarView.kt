package io.github.excusemi.dungeonchess.fx

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import kotlin.math.abs
import kotlin.math.exp
import kotlin.random.Random

/** Pure logic: win probability for white from a [loss, draw, win] value head, and big swings. */
object Eval {
    /** [wdl] is from the side to move: loss, draw, win. Returns white's expected score 0..1. */
    fun whiteScore(loss: Float, draw: Float, win: Float, whiteToMove: Boolean): Float {
        val sum = loss + draw + win
        if (sum <= 0f) return 0.5f
        val mover = (win + draw / 2) / sum
        return if (whiteToMove) mover else 1 - mover
    }

    const val BIG_SWING = 0.25f

    /** +1 for a big rise for white, -1 for a big drop, 0 otherwise. */
    fun swing(before: Float, after: Float): Int = when {
        after - before >= BIG_SWING -> 1
        before - after >= BIG_SWING -> -1
        else -> 0
    }
}

/**
 * Vertical evaluation bar: white from the bottom, black from the top, smoothly animated.
 * API: setScore(p) or setWdl(...); [onBigSwing] (+1 rise, -1 drop) fires on a swing of 0.25 or more.
 * A big drop cracks the bar.
 */
open class EvalBarView(context: Context) : View(context) {
    /** Off in Leerling: the gauge without numbers. */
    var showNumber = true
        set(v) { field = v; invalidate() }

    var onBigSwing: ((Int) -> Unit)? = null
    private var target = 0.5f
    protected var shown = 0.5f
    private var crack = 0f
    private var glow = 0f
    private val cracks = ArrayList<FloatArray>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = io.github.excusemi.dungeonchess.fx.ui21.U.cinzel(context, 800) }
    private val path = Path()
    private val loop = FrameLoop(this) { dt ->
        shown += (target - shown) * (1 - exp(-2.2f * dt))
        crack = (crack - dt * 0.25f).coerceAtLeast(0f)
        glow = (glow - dt * 1.2f).coerceAtLeast(0f)
        abs(target - shown) > 0.001f || crack > 0 || glow > 0
    }

    val score get() = target

    fun setWdl(loss: Float, draw: Float, win: Float, whiteToMove: Boolean) = setScore(Eval.whiteScore(loss, draw, win, whiteToMove))

    open fun setScore(p: Float) {
        val before = target
        target = p.coerceIn(0f, 1f)
        val s = Eval.swing(before, target)
        if (s < 0) { crack = 1f; makeCracks() }
        if (s > 0) glow = 1f
        if (s != 0) onBigSwing?.invoke(s)
        loop.start()
    }

    private fun makeCracks() {
        cracks.clear()
        val r = Random(System.nanoTime())
        val y0 = 1 - target
        repeat(3) {
            val pts = ArrayList<Float>()
            var x = r.nextFloat(); var y = y0 + (r.nextFloat() - 0.5f) * 0.08f
            pts += x; pts += y
            repeat(6) { x = (x + (r.nextFloat() - 0.5f) * 0.7f).coerceIn(0f, 1f); y += (r.nextFloat() - 0.5f) * 0.12f; pts += x; pts += y }
            cracks += pts.toFloatArray()
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val pad = w * 0.18f
        val l = pad; val r = w - pad; val t = pad; val b = h - pad
        val split = t + (b - t) * (1 - shown)
        paint.color = 0xFF1A1622.toInt(); c.drawRoundRect(l - 4, t - 4, r + 4, b + 4, 10f, 10f, paint)
        paint.shader = LinearGradient(l, 0f, r, 0f, 0xFF2A2235.toInt(), 0xFF120E18.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(l, t, r, split, paint)
        paint.shader = LinearGradient(l, 0f, r, 0f, 0xFFF4ECD8.toInt(), 0xFFC9BEA4.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(l, split, r, b, paint)
        paint.shader = null
        paint.color = Palette.GOLD; paint.strokeWidth = 3f
        c.drawLine(l - 6, split, r + 6, split, paint)
        if (glow > 0) {
            paint.color = Color.argb((160 * glow).toInt(), 232, 181, 74)
            c.drawRoundRect(l - 10, split - 30, r + 10, split + 30, 12f, 12f, paint)
        }
        paint.style = Paint.Style.STROKE; paint.color = Palette.GOLD; paint.strokeWidth = 2f
        c.drawRoundRect(l - 4, t - 4, r + 4, b + 4, 10f, 10f, paint)
        if (crack > 0) {
            paint.color = Color.argb((255 * minOf(1f, crack * 2)).toInt(), 200, 20, 20); paint.strokeWidth = w * 0.06f
            for (pts in cracks) {
                path.reset(); path.moveTo(l + pts[0] * (r - l), t + pts[1] * (b - t))
                for (i in 1 until pts.size / 2) path.lineTo(l + pts[2 * i] * (r - l), t + pts[2 * i + 1] * (b - t))
                c.drawPath(path, paint)
            }
        }
        paint.style = Paint.Style.FILL
        text.textSize = w * 0.32f
        val pct = (shown * 100).toInt()
        text.color = if (shown >= 0.5f) Palette.INK else Palette.GOLD_PALE
        if (showNumber) c.drawText("$pct", w / 2, if (shown >= 0.5f) b - w * 0.15f else t + w * 0.4f, text)
    }
}
