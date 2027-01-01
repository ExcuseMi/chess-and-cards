package io.github.excusemi.dungeonchess

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import io.github.excusemi.dungeonchess.fx.ui21.U
import io.github.excusemi.evo.chesscore.CardMoves
import io.github.excusemi.evo.chesscore.PlayedMove
import io.github.excusemi.evo.chesscore.PieceColor
import io.github.excusemi.evo.chesscore.pieceColor

/** The pieces a side has taken, as small letters in the order p n b r q, and how much more its pieces on the board are worth (0 when it is not ahead). */
data class Taken(val pieces: String, val lead: Int) {
    companion object {
        const val ORDER = "pnbrq"
        private val START = mapOf('p' to 8, 'n' to 2, 'b' to 2, 'r' to 2, 'q' to 1)
        fun sorted(s: String) = s.lowercase().toList().sortedBy { ORDER.indexOf(it) }.joinToString("")

        /** What [by] must have taken when only the position is known: a promoted piece stands for a pawn. */
        fun fromBoard(board: CharArray, by: PieceColor): String {
            val left = START.mapValues { (k, _) -> board.count { it != ' ' && pieceColor(it) != by && it.lowercaseChar() == k } }
            val extra = START.filterKeys { it != 'p' }.entries.sumOf { (k, n) -> (left.getValue(k) - n).coerceAtLeast(0) }
            return START.entries.joinToString("") { (k, n) -> k.toString().repeat((n - left.getValue(k) - if (k == 'p') extra else 0).coerceAtLeast(0)) }
        }

        /** [before]: taken before the first of [moves] (a continued game). */
        fun of(by: PieceColor, before: String, moves: List<PlayedMove>, board: CharArray): Taken {
            val all = StringBuilder(before)
            for (m in moves) if (m.color == by) { if (!m.missed && m.move.back == null) m.move.captured?.let(all::append) }
                // Its own piece went with it: Porcupine, or a duel that was lost.
                else if (m.move.gone) all.append(m.move.piece)
                // Back on the board with the card Resurrect.
                else if (m.move.card == CardMoves.RAISE) all.toString().lowercase().indexOf(m.move.piece.lowercaseChar()).let { if (it >= 0) all.deleteCharAt(it) }
            return Taken(sorted(all.toString()), Tactics.material(board, by).coerceAtLeast(0))
        }

        fun shown(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("taken", true)
        fun show(c: Context, on: Boolean) = c.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putBoolean("taken", on).apply()
    }
}

/** One row: the taken pieces, the same kind close together, and the lead as "+3". Fifteen pieces fit in 400 px. */
class TakenView(context: Context, private val white: Boolean, /** Under each other, on the wall. */ private val down: Boolean = false, /** Little room: each kind once with how many. */ private val brief: Boolean = false, /** Room enough: no number touches the next piece. */ private val roomy: Boolean = false) : View(context) {
    private var taken = Taken("", 0)
    private val back = Paint(Paint.ANTI_ALIAS_FLAG)
    private val num by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(context, true); textAlign = Paint.Align.CENTER } }
    /** [white]: the pieces lying here are white, so Black took them. */
    private fun piece(c: Canvas, k: Char, x: Float, y: Float, s: Float) = PieceArt.draw(c, context, if (white) k.uppercaseChar() else k, x, y, s)

    fun set(t: Taken) { if (t != taken) { taken = t; contentDescription = "taken_${if (white) "black" else "white"} ${t.pieces} +${t.lead}"; invalidate() } }
    val empty get() = taken.pieces.isEmpty() && taken.lead == 0

    override fun onDraw(c: Canvas) {
        if (empty) return
        if (down) { val s = width.toFloat(); val kinds = taken.pieces.toList().groupingBy { it }.eachCount().toList(); val lh = if (taken.lead > 0) U.px(38) else 0f
            val h = minOf(s * 1.32f, (height - lh - U.px(8)) / kinds.size.coerceAtLeast(1)); val y0 = height - lh - h * kinds.size - U.px(4)
            // Black pieces need a lighter wall behind them.
            back.color = if (white) 0xA6141218.toInt() else 0xD0705C48.toInt(); c.drawRoundRect(RectF(0f, y0 - U.px(4), s, height.toFloat()), s * 0.4f, s * 0.4f, back)
            num.textSize = U.px(26); num.color = U.BONE; num.setShadowLayer(U.px(4), 0f, 0f, 0xFF000000.toInt())
            // Each kind once, as wide as the column, with how many at its foot.
            kinds.forEachIndexed { i, (k, n) -> val y = y0 + h * (i + 0.5f); piece(c, k, if (n > 1) s * 0.40f else s / 2, y, h); if (n > 1) c.drawText("$n", s * 0.80f, y + h * 0.42f, num) }
            if (taken.lead > 0) U.display(c, context, "+${taken.lead}", s / 2, height - lh / 2 - U.px(2), U.px(if (taken.lead > 9) 26 else 32), U.LIT, Paint.Align.CENTER)
            return }
        if (brief) { val kinds = taken.pieces.toList().groupingBy { it }.eachCount().toList(); val h = height.toFloat(); val lw = if (taken.lead > 0) U.px(if (taken.lead > 9) 50 else 38) else 0f
            val w = minOf(h * (if (roomy) 1.5f else 1.12f), (width - lw - U.px(12)) / kinds.size.coerceAtLeast(1)); val x0 = (width - w * kinds.size - lw) / 2
            back.color = if (white) 0xD0141218.toInt() else 0xF0705C48.toInt(); c.drawRoundRect(RectF(x0 - U.px(6), 0f, x0 + w * kinds.size + lw + U.px(6), h), h * 0.3f, h * 0.3f, back)
            num.textSize = U.px(26); num.color = U.BONE; num.setShadowLayer(U.px(4), 0f, 0f, 0xFF000000.toInt())
            kinds.forEachIndexed { i, (k, n) -> val x = x0 + w * i; piece(c, k, x + w * (if (n > 1) 0.36f else 0.5f), h / 2, h); if (n > 1) c.drawText("$n", x + w * (if (roomy) 0.84f else 0.80f), h - U.px(4), num) }
            if (taken.lead > 0) U.display(c, context, "+${taken.lead}", x0 + w * kinds.size + lw / 2, h / 2, U.px(28), U.LIT, Paint.Align.CENTER)
            return }
        val s = height.toFloat(); val step = s * 0.26f; val gap = s * 0.78f
        var w = 0f
        taken.pieces.forEachIndexed { i, k -> w += if (i == 0) s else if (k == taken.pieces[i - 1]) step else gap }
        val lead = if (taken.lead > 0) "+${taken.lead}" else ""
        val lw = if (lead.isEmpty()) 0f else U.px(if (taken.lead > 9) 66 else 48)
        val x0 = (width - w - lw) / 2
        back.color = 0xA6141218.toInt()
        c.drawRoundRect(RectF(x0 - U.px(10), 0f, x0 + w + lw + U.px(10), s), s / 2, s / 2, back)
        var x = x0
        taken.pieces.forEachIndexed { i, k ->
            if (i > 0) x += if (k == taken.pieces[i - 1]) step else gap
            piece(c, k, x + s / 2, s / 2, s)
        }
        if (lead.isNotEmpty()) U.display(c, context, lead, x0 + w + U.px(4), s / 2, U.px(34), U.LIT, Paint.Align.LEFT)
    }
}
