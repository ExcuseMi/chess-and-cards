package io.github.excusemi.dungeonchess.fx.table

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.widget.LinearLayout
import io.github.excusemi.dungeonchess.fx.ui21.MoveLine
import io.github.excusemi.dungeonchess.fx.ui21.MoveLineView
import io.github.excusemi.dungeonchess.fx.ui21.Painted
import io.github.excusemi.dungeonchess.fx.ui21.PanelDrawable
import io.github.excusemi.dungeonchess.fx.ui21.U
import io.github.excusemi.dungeonchess.fx.ui21.kitText

/** What the opening book shows: at most three answers under each other, or the next move alone. The one that is lit on the board is bronze, as everything that is chosen. */
class BookRow(context: Context, /** Mockup pixels. */ private val wide: Int, /** On a phone: signs beside each other, the move and the name; why is told by whoever shows it ([onPick]). */ private val signs: Boolean = false, /** On a low screen: the signs under each other, each as wide as the strip. */ private val column: Boolean = false) : LinearLayout(context) {
    private val moveWide = moveWide(wide)
    /** As large as fits in [lines] lines. */
    private fun words(t: String, sizes: IntProgression, color: Int, bold: Boolean, lines: Int, desc: String) = kitText(context, U.px(sizes.first), color, bold).apply { text = t; maxLines = lines; contentDescription = desc; val room = U.ipx(room(wide))
        for (s in sizes) { paint.textSize = U.px(s); setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(s)); if (android.text.StaticLayout.Builder.obtain(t, 0, t.length, paint, room).build().lineCount <= lines) break } }
    class Line(val move: MoveLine.Row, val says: String, val name: String, val why: String, /** Instead of [why], on one line: the first of these that fits. */ val one: List<String> = emptyList())
    var onPick: (Int?) -> Unit = {}
    var onFind: () -> Unit = {}
    private var lines: List<Line> = emptyList(); private var picked: Int? = null; private val plates = ArrayList<Plate>()
    init { orientation = if (signs && !column) HORIZONTAL else VERTICAL; contentDescription = "book_row" }

    private inner class Plate(l: Line, i: Int, high: Int) : LinearLayout(context) {
        /** Turns to bronze and back in a moment, as softly as the light on the board goes to the next one. */
        var lit = false; set(v) { if (v != field) { field = v; if (isLaidOut) android.animation.ValueAnimator.ofFloat(gold, if (v) 1f else 0f).run { fade?.cancel(); fade = this; duration = 220; addUpdateListener { gold = it.animatedValue as Float }; start() } else gold = if (v) 1f else 0f } }
        private var fade: android.animation.ValueAnimator? = null
        private var gold = 0f; set(v) { field = v; for ((t, c) in inks) { t.setTextColor(mix(c, Painted.DARK, v)); t.setShadowLayer(if (v > 0.5f) 0f else U.px(4), 0f, U.px(2), 0xCC000000.toInt()) }; moves.forEach { it.squares = mix(U.BONE, Painted.DARK, v) }; invalidate() }
        private fun mix(a: Int, b: Int, k: Float) = android.animation.ArgbEvaluator().evaluate(k, a, b) as Int
        private val inks = ArrayList<Pair<android.widget.TextView, Int>>(); private val moves = ArrayList<MoveLineView>()
        private fun find(v: android.view.View) { if (v is MoveLineView) moves += v; if (v is android.widget.TextView) inks += v to v.currentTextColor; if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i)) }
        private val box = RectF()
        init {
            // Two beside each other and a long name: the move at the left, the name in up to three lines beside it. Never cut off ([full]).
            if (signs && lines.size > 1 && !oneLine(context, l.name, wide)) { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; contentDescription = "book_$i"; background = PanelDrawable(); setPadding(U.ipx(8), U.ipx(2), U.ipx(8), U.ipx(6))
                addView(MoveLineView(context, 40f).apply { set(l.move, l.says) }, LayoutParams(U.ipx(BESIDE), -1))
                addView(kitText(context, U.px(MANY.first), U.LIT, true).apply { text = l.name; maxLines = 3; gravity = Gravity.CENTER; includeFontPadding = false; contentDescription = "book_name"; for (s in MANY) { setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(s)); if (rows(paint, l.name, U.ipx(wide - BESIDE - 22)) <= 3) break } }, LayoutParams(0, -2, 1f).apply { marginStart = U.ipx(4) }) }
            else if (signs) { orientation = VERTICAL; contentDescription = "book_$i"; background = PanelDrawable(); setPadding(U.ipx(8), U.ipx(4), U.ipx(8), U.ipx(8))
                addView(MoveLineView(context, 46f).apply { set(l.move, l.says) }, LayoutParams(-1, 0, 1f)); val room = U.px(wide - 20)
                addView(kitText(context, U.px(28), U.LIT, true).apply { text = l.name; maxLines = 1; gravity = Gravity.CENTER; contentDescription = "book_name"; for (s in 28 downTo 22) { setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, U.px(s)); if (paint.measureText(l.name) <= room) break }; ellipsize = android.text.TextUtils.TruncateAt.END }, LayoutParams(-1, -2)) }
            else { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; contentDescription = "book_$i"; background = PanelDrawable(); setPadding(U.ipx(12), U.ipx(6), U.ipx(18), U.ipx(10))
            addView(MoveLineView(context, 74f).apply { set(l.move, l.says) }, LayoutParams(U.ipx(moveWide), U.ipx(high - 18)))
            addView(LinearLayout(context).apply { orientation = VERTICAL
                // A long name with nothing under it takes two lines: never tiny, never without its last word.
                val two = l.one.isEmpty() && l.why.isEmpty() && words(l.name, 26..26, U.LIT, true, 1, "").paint.measureText(l.name) > U.ipx(room(wide))
                addView(words(l.name, NAME downTo 22, U.LIT, true, if (two) 2 else 1, "book_name")); val one = l.one.firstNotNullOfOrNull { t -> words(t, WHY downTo 24, U.BONE, false, 1, "book_why").takeIf { it.paint.measureText(t) <= U.ipx(room(wide)) } }
                if (one != null) addView(one) else if (l.why.isNotEmpty()) addView(words(l.why, WHY downTo 22, U.BONE, false, 2, "book_why")) }, LayoutParams(0, -2, 1f).apply { marginStart = U.ipx(14) }) }
            find(this)
        }
        override fun dispatchDraw(c: Canvas) {
            if (gold > 0f) { box.set(0f, 0f, width.toFloat(), height.toFloat()); val e = U.px(6); val n = if (gold < 1f) c.saveLayerAlpha(box, (255 * gold).toInt()) else c.save()
                box.inset(e, e); io.github.excusemi.dungeonchess.fx.ui21.chosenPlate(c, context, box); c.restoreToCount(n) }
            super.dispatchDraw(c)
        }
    }

    /** [turn]: lit on the board now. [pick]: touched, the others step back. [below]: under the answers. */
    fun set(l: List<Line>, turn: Int?, pick: Int?, below: String, find: String? = null, /** How high a plate is; null: by how many there are. */ high: Int? = null) {
        if (l.map { it.name + it.says } != lines.map { it.name + it.says }) { lines = l; plates.clear(); removeAllViews()
            val under = l.size + (if (find != null) 1 else 0); val low = if (column && under > 3) 71 else LOW
            fun gap(p: LayoutParams) = p.apply { if (column) topMargin = U.ipx(4) else marginStart = U.ipx(4) }
            if (signs) { l.forEachIndexed { i, x -> plates += Plate(x, i, low).also { p -> if (below.isNotEmpty()) p.setOnClickListener { onPick(if (picked == i) null else i) }; addView(p, LayoutParams(U.ipx(wide), U.ipx(low)).also { if (i > 0) gap(it) }) } }
                if (find != null) addView(io.github.excusemi.dungeonchess.fx.ui21.Key(context, io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.SLATE, icon = "book", iconSize = 48f).apply { contentDescription = "book_find"; setOnClickListener { onFind() } }, gap(LayoutParams(U.ipx(if (column) wide else 78), U.ipx(low)))) }
            else { val tall = high ?: if (l.size > 1) HIGH else ONE
            l.forEachIndexed { i, x -> plates += Plate(x, i, tall).also { p -> if (below.isNotEmpty()) p.setOnClickListener { onPick(if (picked == i) null else i) }; addView(p, LayoutParams(-1, U.ipx(tall)).apply { if (i > 0) topMargin = U.ipx(4) }) } }
            if (l.size > 1 && below.isNotEmpty()) addView(kitText(context, U.px(28), U.BONE, true).apply { text = below; gravity = Gravity.CENTER; contentDescription = "book_own"; background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = U.px(8); setColor(0xA6100C0A.toInt()) }; setPadding(U.ipx(18), U.ipx(2), U.ipx(18), U.ipx(4)) }, LayoutParams(-2, -2).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = U.ipx(4) })
            if (find != null) addView(io.github.excusemi.dungeonchess.fx.ui21.Key(context, io.github.excusemi.dungeonchess.fx.ui21.Key.Kind.SLATE, find, "book", labelSize = 32f, iconSize = 48f).apply { contentDescription = "book_find"; setOnClickListener { onFind() } }, LayoutParams(U.ipx(minOf(wide, 520)), U.ipx(92)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = U.ipx(6) }) } }
        picked = pick; plates.forEachIndexed { i, p -> p.lit = l.size > 1 && i == turn; p.alpha = if (pick == null || pick == i) 1f else 0.55f }
    }
    companion object {
        private const val BESIDE = 96; private val MANY = 24 downTo 20
        private fun rows(p: android.text.TextPaint, t: String, room: Int) = if (t.split(' ').any { p.measureText(it) > room }) 99 else android.text.StaticLayout.Builder.obtain(t, 0, t.length, p, room).build().lineCount
        private fun paint(c: Context, s: Int) = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(c, bold = true); textSize = U.px(s) }
        /** On one line of a sign this wide, in letters that can be read. */
        fun oneLine(c: Context, t: String, wide: Int) = paint(c, 22).measureText(t) <= U.px(wide - 20)
        /** On a phone: how many signs fit beside each other in [strip] with every name whole (owner, 12-29); a single one can have the whole strip. The most played come first. */
        fun full(c: Context, names: List<String>, strip: Int): Int = listOf(names.size, 2, 1).first { n -> n == 1 || n <= names.size && ((strip - (n - 1) * 4) / n).let { w -> names.take(n).all { t -> oneLine(c, t, w) || n == 2 && rows(paint(c, MANY.last), t, U.ipx(w - BESIDE - 22)) <= 3 } } }
        /** Mockup pixels. */ const val HIGH = 126; const val ONE = 100; const val NAME = 30; const val WHY = 27; const val LOW = 84
        /** How wide the plates are with one and with two players, and what is left for the words. */
        const val WIDE = 704; const val NARROW = 576; fun room(wide: Int) = wide - moveWide(wide) - 48; fun moveWide(wide: Int) = if (wide < 600) 168 else 212 }
}
