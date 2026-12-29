package io.github.excusemi.dungeonchess.fx.table

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import io.github.excusemi.dungeonchess.fx.fire.Fire
import io.github.excusemi.dungeonchess.fx.ui21.U
import kotlin.math.PI
import kotlin.math.sin

/** How a card goes from the deck to a hand: numbers only, so that they can be tested. */
object Deal {
    const val FLY = 0.7f; const val CALM = 0.35f; const val SHUFFLE = 0.8f; const val STEP = 0.25f
    /** The start of a game: when card [i] of the player with turn [order] (0 or 1) leaves, [players] of them get cards. */
    fun start(i: Int, order: Int, players: Int) = SHUFFLE + (i * players + order) * STEP
    private fun soft(q: Float) = q.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    /** Along the way at [p] 0..1. First only the front edge comes up, then it goes. */
    fun way(p: Float) = soft((p - 0.12f) / 0.88f)
    fun arc(p: Float) = sin(PI.toFloat() * way(p)).coerceAtLeast(0f)
    /** 0: face down, 1: face up. */
    fun turned(p: Float) = soft((p - 0.30f) / 0.45f)
    /** How much it still leans with the table. */
    fun lean(p: Float) = 1f - soft(p / 0.5f)
}

/** The deck your new cards come from, face down on the table; the number is how many turns until the next one. */
class Deck(context: Context, private val back: Bitmap, /** Two players: seen from right above, readable from both sides. */ private val flat: Boolean) : View(context) {
    /** Own turns until the next card; [far]: of the other side. */
    var turns = 0; set(v) { if (v != field) { field = v; invalidate() } }
    var far = 0; set(v) { if (v != field) { field = v; invalidate() } }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val dst = RectF(); private val m = Matrix()
    private val stack = if (flat) null else U.raw(context, "deck_stack")
    private var shuffleAt = -1L
    /** The width of the top card, and its middle in this view. */
    val cardW get() = if (flat) U.px(124) else U.px(SW) * 0.86f
    val midX get() = if (flat) width / 2f else U.px(SW) / 2
    val midY get() = if (flat) height / 2f else U.px(SH) * 0.42f

    /** Before the first cards: two halves slide into each other. */
    fun shuffle() { if (Fire.calm) return; shuffleAt = System.currentTimeMillis(); invalidate() }
    fun still() { shuffleAt = -1; invalidate() }

    override fun onDraw(c: Canvas) {
        val q = if (shuffleAt < 0) 1f else (System.currentTimeMillis() - shuffleAt) / (Deal.SHUFFLE * 1000)
        if (q < 1f) {
            // Twice apart and together; the half that lies on top changes.
            val o = kotlin.math.abs(sin(2 * PI * q)).toFloat() * cardW * (if (flat) 0.42f else 0.26f); val swap = q > 0.5f
            half(c, if (swap) o else -o, -0.04f); half(c, if (swap) -o else o, 0.04f); postInvalidateOnAnimation()
        } else { half(c, 0f, 0f) }
        if (turns > 0) badge(c, if (flat) width / 2f else width - U.px(24), height - U.px(24), turns)
        if (flat && far > 0) { c.save(); c.rotate(180f, width / 2f, height / 2f); badge(c, width / 2f, height - U.px(24), far); c.restore() }
    }
    private fun half(c: Canvas, dx: Float, turn: Float) {
        c.save(); c.translate(dx, 0f); val askew = turns == 1 || flat && far == 1
        if (flat) {
            c.translate(width / 2f, height / 2f); c.rotate(turn * 57)
            val w = cardW; val h = w * back.height / back.width
            for (i in 4 downTo 0) { val o = U.px(2) * i - U.px(4); dst.set(-w / 2 + o, -h / 2 + o, w / 2 + o, h / 2 + o)
                if (i == 4) { p.color = 0x60000000; c.drawRoundRect(dst.left, dst.top, dst.right + U.px(5), dst.bottom + U.px(6), U.px(6), U.px(6), p) }
                if (i > 0) { p.color = if (i % 2 == 0) 0xFF6E6152.toInt() else 0xFFB9AB94.toInt(); c.drawRoundRect(dst, U.px(5), U.px(5), p) } else { p.color = -1; if (askew) c.rotate(5f); c.drawBitmap(back, null, dst, p) } }
        } else {
            val s = stack ?: run { c.restore(); return }; val k = U.px(SW) / s.width
            p.color = 0x60000000; c.drawRoundRect(U.px(2), U.px(SH * 0.75f), U.px(SW + 4f), U.px(SH + 5f), U.px(8), U.px(8), p); p.color = -1
            c.scale(k, k); c.drawBitmap(s, 0f, 0f, p)
            val w = back.width.toFloat(); val h = back.height.toFloat()
            m.setPolyToPoly(floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h), 0, floatArrayOf(52f, 2f, 386f, 2f, 438f, 432f, 4f, 432f), 0, 4)
            if (askew) m.preRotate(5f, w / 2, h / 2)
            c.drawBitmap(back, m, p)
        }
        c.restore()
    }
    private fun badge(c: Canvas, x: Float, y: Float, n: Int) = TurnBadge.draw(c, context, x, y, n)
    companion object { const val SW = 104f; const val SH = SW * 512 / 448 }
}
