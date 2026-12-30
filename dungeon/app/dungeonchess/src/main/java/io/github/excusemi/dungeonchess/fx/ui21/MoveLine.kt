package io.github.excusemi.dungeonchess.fx.ui21

import android.content.Context
import android.graphics.*
import android.view.View
import io.github.excusemi.dungeonchess.PieceArt
import io.github.excusemi.evo.chesscore.ChessMove

/** A move in pictures: piece, square, arrow, square, what it takes. The same everywhere; the sentence is its content description. */
class MoveLine(private val context: Context) {
    /** [from] null: not told, or beside the board. [to] empty: only the pieces. [gone]: what it takes; [becomes]: the new piece of a pawn; [with]: the rook of a castle; [check]: the king that stands in check. */
    data class Row(val piece: Char, val from: String?, val to: String, val gone: Char? = null, val becomes: Char? = null, val with: Char? = null, val check: Char? = null)
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.cinzel(context, 900); textSize = LETTERS }
    /** Its width at full size. */
    fun long(r: Row): Float = listOfNotNull(r.piece, r.gone, r.becomes, r.with, r.check).let { l -> l.sumOf { (HIGH * PieceArt.wide(it)).toDouble() }.toFloat() + GAP * (l.size - 1) } +
        (r.from?.let { GAP + words.measureText(it.uppercase()) } ?: 0f) + (if (r.to.isEmpty()) 0f else 2 * GAP + ARROW + words.measureText(r.to.uppercase()))
    /** From [x0], around [y], in view pixels; [k]: view pixels for one of [long]. */
    fun draw(c: Canvas, r: Row, x0: Float, y: Float, k: Float, /** Of the squares. */ ink: Int = U.BONE) {
        var x = x0
        fun piece(q: Char, taken: Boolean = false, check: Boolean = false) { val s = HIGH * PieceArt.wide(q) * k; PieceArt.draw(c, context, q, x + s / 2, y, HIGH * k, taken, check); x += s + GAP * k }
        fun say(t: String) { val w = words.measureText(t) * k; U.display(c, context, t, x + w / 2, y, LETTERS * k, ink); x += w + GAP * k }
        piece(r.piece); if (r.to.isEmpty()) r.with?.let { piece(it) }
        r.from?.let { say(it.uppercase()) }
        if (r.to.isNotEmpty()) {
            Enamel.arrow(c, x, y, ARROW * k, 44f * k); x += (ARROW + GAP) * k
            say(r.to.uppercase()); r.with?.let { piece(it) }
        }
        r.becomes?.let { piece(it) }; r.gone?.let { piece(it, taken = true) }; r.check?.let { piece(it, check = true) }
    }
    companion object {
        /** How high a piece stands. The room between two things in the line is always the same. */
        const val HIGH = 104f; private const val GAP = 22f; private const val LETTERS = 66f; private const val ARROW = 38f
        /** In one line. [secret]: only the piece, where it goes and what it takes, as Three Choices tells it. */
        fun of(m: ChessMove, secret: Boolean = false): Row {
            val rook = if (!m.castle) null else if (m.piece.isUpperCase()) 'R' else 'r'
            if (m.castle && (secret || m.from == m.to)) return Row(m.piece, null, "", with = rook)
            return Row(m.piece, if (secret || m.from == m.to) null else m.from, m.to, m.captured, m.promotion?.takeIf { !secret }, rook)
        }
    }
}

/** One [MoveLine] as a view, with [lead] before it (above it when [under]); as large as fits. */
class MoveLineView(context: Context, private val size: Float, lead: String = "", private val ink: Int = U.BONE, private val letters: Float = 0f, private val under: Boolean = false, /** The colour of its arrow on the small board, as a small square before the words. */ private val sign: Int = 0) : View(context) {
    private val line = MoveLine(context); private var row: MoveLine.Row? = null
    private val q = Paint(Paint.ANTI_ALIAS_FLAG); private val box = RectF()
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(context, bold = true); textSize = U.px(letters); color = ink }
    /** Smaller where the words would not fit. */
    var lead = lead; set(v) { field = v; invalidate() }
    /** The squares in another colour: dark on bronze. */
    var squares = U.BONE; set(v) { if (v != field) { field = v; invalidate() } }
    fun set(r: MoveLine.Row, says: String) { contentDescription = says; if (r != row) { row = r; invalidate() } }
    override fun onDraw(c: Canvas) {
        val r = row ?: return; val w = (width - paddingLeft - paddingRight).toFloat(); val h = (height - paddingTop - paddingBottom).toFloat(); val x0 = paddingLeft.toFloat(); val y0 = paddingTop.toFloat()
        t.textSize = U.px(letters); if (under && lead.isNotEmpty()) t.measureText(lead).let { if (it > w) t.textSize *= w / it }
        val dot = if (sign == 0) 0f else t.textSize * 0.62f; val gap = dot * 0.6f
        val lw = if (lead.isEmpty()) 0f else t.measureText(lead) + dot + gap; val beside = if (under || lead.isEmpty()) 0f else lw + U.px(28); val top = if (under) U.px(letters * 1.25f) else 0f
        val k = minOf(U.px(size) / MoveLine.HIGH, (w - beside) / line.long(r), (h - top) / MoveLine.HIGH); val all = beside + line.long(r) * k
        val x = x0 + (w - all) / 2; val y = y0 + top + (h - top) / 2
        if (lead.isNotEmpty()) { val lx = if (under) x0 + (w - lw) / 2 else x; val base = if (under) y0 + U.px(letters) else y - (t.ascent() + t.descent()) / 2
            c.drawText(lead, lx + (if (dot == 0f) 0f else dot + gap), base, t)
            // As a marked square on the board looks.
            if (dot > 0f) { val m = base - t.textSize * 0.34f; box.set(lx, m - dot / 2, lx + dot, m + dot / 2); q.style = Paint.Style.FILL; q.color = sign; q.alpha = 77; c.drawRoundRect(box, dot * 0.15f, dot * 0.15f, q)
                q.style = Paint.Style.STROKE; q.strokeWidth = dot * 0.16f; q.alpha = 255; c.drawRoundRect(box, dot * 0.15f, dot * 0.15f, q) } }
        line.draw(c, r, x + beside, y, k, squares)
    }
}
