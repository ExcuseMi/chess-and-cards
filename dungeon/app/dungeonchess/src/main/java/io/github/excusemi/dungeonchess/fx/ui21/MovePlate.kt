package io.github.excusemi.dungeonchess.fx.ui21

import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.view.View
import io.github.excusemi.evo.chesscore.BattleCards
import io.github.excusemi.evo.chesscore.ChessMove

/** What the hands do for the boss, on an iron plate: the piece, from, an arrow, to; what is taken stands behind it with a cross. Two rows for a castle, a push or a swap. */
class MovePlate(context: Context) : View(context) {
    private val line = MoveLine(context)
    var rows: List<MoveLine.Row> = emptyList(); private set
    fun set(l: List<MoveLine.Row>, says: String) { contentDescription = says; if (l == rows) return; rows = l; requestLayout(); invalidate() }
    private fun long(r: MoveLine.Row) = 2 * PAD + line.long(r)
    /** Mockup pixels; never wider than [MAX]. */
    private fun scale() = minOf(1f, MAX / (rows.maxOfOrNull(::long) ?: 1f))
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(U.ipx((rows.maxOfOrNull(::long) ?: 0f) * scale()) + 1, U.ipx(rows.size * HIGH * scale() + 34))
    override fun onDraw(c: Canvas) {
        if (rows.isEmpty()) return
        val k = U.px(scale()); val box = RectF(0f, U.px(4), width.toFloat(), height - U.px(12)); U.shadow(c, box, U.px(10), U.px(8)); U.plate(c, box)
        val step = box.height() / rows.size
        rows.forEachIndexed { i, r -> line.draw(c, r, (width - line.long(r) * k) / 2, box.top + step * (i + 0.5f), k) }
    }

    companion object {
        private const val PAD = 40f; private const val HIGH = 116f; const val MAX = 660f
        /** [board]: before the move, for the second piece of a castle, a push or a swap. */
        fun rows(m: ChessMove, board: CharArray, check: Char? = null): List<MoveLine.Row> {
            fun at(sq: String) = board[io.github.excusemi.evo.chesscore.BoardFen.index(sq)]
            if (m.from == m.to || m.card == "resurrect") return listOf(MoveLine.Row(m.piece, null, m.to, check = check))
            val first = MoveLine.Row(m.piece, m.from, m.to, m.captured, m.promotion, check = check)
            return listOfNotNull(first, when {
                m.castle -> { val r = m.from[1]; val short = m.to[0] == 'g'; MoveLine.Row(if (m.piece.isUpperCase()) 'R' else 'r', (if (short) "h" else "a") + r, (if (short) "f" else "d") + r) }
                m.card == BattleCards.RAM -> m.via?.let { MoveLine.Row(at(m.to), m.to, it) }
                m.card == BattleCards.BODYGUARD -> MoveLine.Row(at(m.to), m.to, m.from)
                else -> null
            })
        }
    }
}
