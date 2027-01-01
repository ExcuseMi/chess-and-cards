package io.github.excusemi.dungeonchess.fx.ui21

import android.content.Context
import android.graphics.*
import android.text.TextPaint
import android.view.View
import io.github.excusemi.dungeonchess.PieceArt

/** The time of one player on a small plate of its own, large enough to read from a chair: bronze while it runs, iron while it waits, red near the end. It never blinks. */
class ClockPlate(context: Context, /** Where both lie beside each other: the king whose time it is. */ private val king: Char? = null) : View(context) {
    private var text = ""; private var runs = false; private var last = false
    fun set(text: String, runs: Boolean, last: Boolean) { if (text == this.text && runs == this.runs && last == this.last) return; this.text = text; this.runs = runs; this.last = last; invalidate() }

    private val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(context, true); textAlign = Paint.Align.CENTER }
    override fun onDraw(c: Canvas) {
        if (text.isEmpty()) return
        val w = width.toFloat(); val h = height.toFloat(); val r = RectF(0f, 0f, w, h); val face = face(runs, last); val dark = face == Painted.Face.BRONZE
        Painted.draw(c, context, face, r, if (last && !runs) WAITS else 1f, if (face == Painted.Face.RED) 0.3f else if (h < U.px(60)) 0.45f else 0.6f)
        val k = if (king == null) 0f else h * 0.74f; val edge = U.px(11); val room = w - 2 * edge - k
        // Every figure as wide as the widest: nothing moves while the seconds run.
        fun wide(s: Float): Float { p.textSize = s; return p.measureText("0") * (text.length - 1) + p.measureText(":") }
        val most = minOf(U.px(60), h * 0.84f); val size = most * minOf(1f, room / wide(most)); val total = wide(size); val cell = p.measureText("0"); val colon = p.measureText(":")
        var x = (w - total - k) / 2
        if (king != null) { PieceArt.draw(c, context, king, x + k / 2 - U.px(3), h / 2, k); x += k }
        val y = h / 2 - (p.ascent() + p.descent()) / 2 - U.px(1); val ink = if (dark) Painted.DARK else if (runs || last) Painted.CREAM else Painted.SOFT
        for (ch in text) { val cw = if (ch == ':') colon else cell; val m = x + cw / 2
            p.color = if (dark) 0x80FFF0C8.toInt() else 0xE0000000.toInt(); c.drawText(ch.toString(), m, y + U.px(2), p); p.color = ink; c.drawText(ch.toString(), m, y, p); x += cw }
    }
    companion object {
        private const val WAITS = 0.62f
        fun face(runs: Boolean, last: Boolean) = if (last) Painted.Face.RED else if (runs) Painted.Face.BRONZE else Painted.Face.IRON
    }
}
