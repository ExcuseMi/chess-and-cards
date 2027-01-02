package io.github.excusemi.dungeonchess.fx.table

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import io.github.excusemi.dungeonchess.CardType
import io.github.excusemi.dungeonchess.fx.hand.CardFaces
import io.github.excusemi.dungeonchess.fx.ui21.U
import java.util.concurrent.Executors

/** The cards that were drawn to begin stronger in this game ([version] 2 or 3): each lies there as it was and turns over, one after the other, into its stronger self. */
@SuppressLint("ViewConstructor")
class UpgradeShow(context: Context, private val faces: CardFaces, private val cards: List<CardType>, private val version: Int, /** A low, wide screen: small enough to see all of it at once. */ private val low: Boolean = false) : View(context) {
    private val made = HashMap<Pair<CardType, Int>, CardFaces.Face>(); private var madeW = 0; private var from = 0L
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val across = across(cards.size, low); private val rows = (cards.size + across - 1) / across
    init { contentDescription = "stronger: " + cards.joinToString { it.id } }

    override fun onMeasure(w: Int, h: Int) { val ws = MeasureSpec.getSize(w); setMeasuredDimension(ws, (rows * wide(ws) * 1.5f + (rows + 1) * gap).toInt()) }
    private val gap get() = U.px(18)
    private fun wide(w: Int) = minOf((w - gap * (across + 1)) / across, U.px(if (!low) 180 else if (cards.size <= 3) 150 else 96))
    private fun rect(i: Int): RectF { val w = wide(width); val h = w * 1.5f; val row = i / across; val n = minOf(across, cards.size - row * across)
        // A row that is not full stands in the middle.
        val x = (width - n * w - (n - 1) * gap) / 2 + i % across * (w + gap); val y = gap + row * (h + gap); return RectF(x, y, x + w, y + h) }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w <= 0) return; val wide = wide(w).toInt().coerceAtLeast(1); if (wide == madeW) return; madeW = wide; made.clear()
        painter.execute { for (c in cards) for (v in listOf(1, version)) { val b = runCatching { faces.whole(c.ordinal, wide, v) }.getOrNull() ?: continue; post { if (madeW == wide) { made[c to v] = b; invalidate() } } }
            post { if (from == 0L) { from = SystemClock.uptimeMillis(); invalidate() } } }
    }

    override fun onDraw(c: Canvas) {
        val t = if (from == 0L) 0L else SystemClock.uptimeMillis() - from
        for ((i, k) in cards.withIndex()) { val turn = ((t - WAIT - i * EACH) / TURN.toFloat()).coerceIn(0f, 1f); val b = made[k to if (turn < 0.5f) 1 else version] ?: continue
            val r = rect(i); c.save(); c.scale(kotlin.math.abs(1 - 2 * turn).coerceAtLeast(0.02f), 1f, r.centerX(), r.centerY()); b.draw(c, r, p); c.restore() }
        if (from != 0L && t < WAIT + cards.size * EACH + TURN) postInvalidateOnAnimation()
    }

    companion object { private val painter = Executors.newSingleThreadExecutor { r -> Thread(r, "stronger").apply { isDaemon = true } }
        private const val WAIT = 500L; private const val EACH = 180L; private const val TURN = 340L
        fun across(n: Int, low: Boolean) = if (n <= 6) 3 else if (n <= 12 && !low) 4 else 5 }
}
