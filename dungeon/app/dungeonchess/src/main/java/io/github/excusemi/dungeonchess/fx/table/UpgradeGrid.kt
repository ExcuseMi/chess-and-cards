package io.github.excusemi.dungeonchess.fx.table

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import io.github.excusemi.dungeonchess.CardType
import io.github.excusemi.dungeonchess.fx.hand.CardFaces
import io.github.excusemi.dungeonchess.fx.ui21.U
import java.util.concurrent.Executors

/**
 * All cards that can begin stronger, four beside each other. A tap chooses one, another tap gives it up; not more than [most].
 * A chosen one shows its stronger face in a bright frame, the others lie in the shade.
 */
class UpgradeGrid(context: Context, private val faces: CardFaces, private val cards: List<CardType>, chosen: List<CardType>, private val most: Int, private val onChange: (List<CardType>) -> Unit) : View(context) {
    private val mine = LinkedHashSet(chosen)
    private val made = HashMap<Pair<CardType, Boolean>, CardFaces.Face>(); private var madeW = 0
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rows = (cards.size + 3) / 4
    init { isClickable = true; tell() }
    private fun tell() { contentDescription = "upgrades: " + mine.joinToString { it.id } }

    private fun rect(i: Int): RectF {
        val gap = U.px(14); val w = minOf((width - gap * 5) / 4, ((height - gap * (rows + 1)) / rows) / 1.5f); val h = w * 1.5f
        val x0 = (width - 4 * w - 3 * gap) / 2; val y0 = (height - rows * h - (rows - 1) * gap) / 2
        return RectF(x0 + i % 4 * (w + gap), y0 + i / 4 * (h + gap), x0 + i % 4 * (w + gap) + w, y0 + i / 4 * (h + gap) + h)
    }
    /** For the QA driver: the middle of each card, in this view. */
    fun points() = cards.indices.map { i -> rect(i).let { it.centerX() to it.centerY() } }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w <= 0 || h <= 0) return; val wide = rect(0).width().toInt().coerceAtLeast(1); if (wide == madeW) return; madeW = wide; made.clear()
        painter.execute { for (up in listOf(false, true)) for (c in cards) { val b = runCatching { face(c, wide, up) }.getOrNull() ?: continue; post { if (madeW == wide) { made[c to up] = b; invalidate() } } } }
    }
    private fun face(c: CardType, w: Int, up: Boolean) = faces.whole(c.ordinal, w, if (up) 2 else 1)

    override fun onDraw(c: Canvas) {
        for ((i, k) in cards.withIndex()) {
            val r = rect(i); val on = k in mine; val b = made[k to on] ?: made[k to false] ?: continue
            if (on) { p.color = U.LIT; val e = U.px(6); c.drawRoundRect(r.left - e, r.top - e, r.right + e, r.bottom + e, U.px(14), U.px(14), p); p.color = -1 }
            b.draw(c, r, p)
            if (!on) { p.color = 0x8C06040C.toInt(); c.drawRoundRect(r, U.px(9), U.px(9), p); p.color = -1 }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_UP) return true
        val k = cards.getOrNull(cards.indices.firstOrNull { rect(it).contains(e.x, e.y) } ?: return true) ?: return true
        if (k in mine) mine -= k else if (mine.size < most) mine += k else return true
        tell(); invalidate(); onChange(mine.toList()); return true
    }

    private companion object { val painter = Executors.newSingleThreadExecutor { r -> Thread(r, "grid").apply { isDaemon = true } } }
}
