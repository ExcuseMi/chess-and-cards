package io.github.excusemi.dungeonchess.fx.dice

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import io.github.excusemi.dungeonchess.DuelThrow
import io.github.excusemi.dungeonchess.fx.table.Boss
import io.github.excusemi.dungeonchess.fx.ui21.U

/**
 * A Duel: the pieces in the middle, a die for each on its own side, the challenger's first. A number stays beside its piece with what is
 * added; then the winner is lit and one line says who won. [near]: which of the two (0 the challenger) sits at the bottom.
 * [turned]: the other sits opposite and reads it from there.
 */
class DuelStage(context: Context, root: ViewGroup, window: Window?, boss: Boss?, private val d: DuelThrow, private val near: Int, private val turned: Boolean,
                /** To whoever throws, or about the boss who does. */ private val prompt: (Int) -> String, private val outcome: (Int) -> String) : BareTable(context, root, window, boss) {
    private val f = d.fight
    private val numbers = listOf(f.best, f.duel!!); private val plus = listOf(f.mine, f.theirs)
    val dice = d.sides.mapIndexed { i, _ -> D20View(context, if (f.move.piece.isUpperCase() == (i == 0)) "ivory" else "obsidian").apply { part = 0.27; small = true; startAt = 0.5f; shakeTarget = this@DuelStage; contentDescription = "duel_die_$i" } }
    /** The die that is due, 2 when both lie there. */
    var turn = d.already; private set
    private var lying = d.already; private var over = false
    private val words = Words(context); private val box = Box(context)
    /** Both numbers lie there. */
    var onOver: (() -> Unit)? = null
    /** This die is the next: the finger, or the boss. */
    var onTurn: ((Int) -> Unit)? = null

    init {
        clipChildren = false; box.clipChildren = false; if (turned) dice[1 - near].rotation = 180f
        box.addView(words, LayoutParams(-1, -1)); for (v in dice) box.addView(v, LayoutParams(0, 0))
        addView(box, LayoutParams(-1, -1).apply { if (boss != null && boss.table > 0f) topMargin = U.ipx(boss.table - boss.up - 90) })
        dice.forEachIndexed { i, v ->
            v.locked = i != turn || d.auto[i]; v.alpha = if (i > turn) 0.4f else 1f; v.forceNext = numbers[i]
            v.onThrow = { d.thrown(i); words.invalidate() }
            v.onResult = { lying = i + 1; words.invalidate(); if (i == 0) main.postDelayed({ next(1) }, 700) else main.postDelayed({ end() }, 500) }
        }
        post { for (i in 0 until d.already) dice[i].lie(numbers[i]); if (turn < 2) next(turn) else main.postDelayed({ end() }, 600) }
    }

    private fun next(i: Int) { if (gone) return; turn = i; dice[i].locked = d.auto[i]; dice[i].animate().alpha(1f).setDuration(200).start(); words.invalidate(); d.turn(i); onTurn?.invoke(i) }
    private fun end() { if (gone || over) return; over = true; turn = 2; words.invalidate(); onOver?.invoke(); main.postDelayed({ leave() }, STAY_MS) }
    /** Nothing is thrown yet: the duel can still be called off. */
    val open get() = lying == 0 && dice[0].resting
    override fun onInterceptTouchEvent(e: MotionEvent) = over
    override fun onTouchEvent(e: MotionEvent): Boolean { if (over && e.actionMasked == MotionEvent.ACTION_DOWN) leave(); return true }

    /** From the far end to the near one: die, piece, line, piece, die. */
    private inner class Box(context: Context) : FrameLayout(context) {
        override fun onMeasure(w: Int, h: Int) {
            val high = View.MeasureSpec.getSize(h); val wide = View.MeasureSpec.getSize(w)
            // A low screen: the dice on the left, one above the other, the pieces and the words on the right.
            if (io.github.excusemi.dungeonchess.Look.broad(context)) {
                dice.forEachIndexed { i, v -> v.layoutParams = (v.layoutParams as LayoutParams).apply { width = wide / 2; height = high / 2; topMargin = if (i == near) high / 2 else 0 } }
                words.layoutParams = (words.layoutParams as LayoutParams).apply { width = wide / 2; leftMargin = wide / 2 }
                words.top0 = (high - U.ipx(2 * ROW + mid)) / 2f; super.onMeasure(w, h); return
            }
            val table = ((high - U.ipx(2 * ROW + mid)) / 2).coerceIn(U.ipx(240), U.ipx(460))
            val pad = (high - 2 * table - U.ipx(2 * ROW + mid)) / 2
            dice.forEachIndexed { i, v -> v.layoutParams = (v.layoutParams as LayoutParams).apply { width = wide; height = table; topMargin = if (i == near) high - pad - table else pad } }
            words.top0 = (pad + table).toFloat()
            super.onMeasure(w, h)
        }
    }
    private val mid = if (turned) 250 else 130

    private inner class Words(context: Context) : View(context) {
        var top0 = 0f
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private fun art(k: Char) = io.github.excusemi.dungeonchess.PieceArt.drawable(context, k)
        private val pieces = listOf(art(f.attacker), art(f.target))
        private val won = if (f.tie) -1 else if (f.hit) 0 else 1

        private fun row(c: Canvas, i: Int, y: Float) {
            val h = U.px(ROW); val s = U.px(130); val m = width / 2f; val lit = over && won == i; val dark = over && won == 1 - i
            val r = RectF(m - U.px(330), y + U.px(6), m + U.px(330), y + h - U.px(6))
            p.style = Paint.Style.FILL; p.color = if (lit) 0x66F2CF7A else 0x59060410; c.drawRoundRect(r, U.px(24), U.px(24), p)
            if (lit) { p.style = Paint.Style.STROKE; p.strokeWidth = U.px(6); p.color = 0xFFF2CF7A.toInt(); c.drawRoundRect(r, U.px(24), U.px(24), p) }
            val a = if (dark) 90 else 255; val cx = r.left + U.px(95); val cy = y + h / 2
            pieces[i].apply { alpha = a; setBounds((cx - s / 2).toInt(), (cy - s / 2).toInt(), (cx + s / 2).toInt(), (cy + s / 2).toInt()); draw(c) }
            // The purple ring is the armour, as on the board.
            if (plus[i].size > (if (i == 0) 1 else 0)) { p.style = Paint.Style.STROKE; p.strokeWidth = U.px(8); p.color = 0xFF9A5CFF.toInt(); p.alpha = a; c.drawCircle(cx, cy, s / 2 + U.px(1), p) }
            val add = plus[i].joinToString(" ") { "+$it" }; val left = r.left + U.px(180); val room = r.right - U.px(24) - left
            val t = if (lying > i) (if (plus[i].isEmpty()) "${numbers[i]}" else "${numbers[i]} $add = ${numbers[i] + plus[i].sum()}") else add
            if (t.isNotEmpty()) U.display(c, context, t, left + room / 2, cy, U.fit(context, t, U.px(if (lying > i) 104 else 72), room), if (dark) 0x80FFF4DC.toInt() else if (lying > i) 0xFFF2CF7A.toInt() else 0xFFB8AC94.toInt())
        }
        /** One line on iron, [y] its middle. */
        private fun line(c: Canvas, t: String, y: Float) {
            val q = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(context, true); textSize = U.px(38); color = U.BONE }
            val l = StaticLayout.Builder.obtain(t, 0, t.length, q, U.ipx(600)).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
            val w = (0 until l.lineCount).maxOf { l.getLineWidth(it) } + U.px(70); val b = RectF(width / 2f - w / 2, y - l.height / 2 - U.px(12), width / 2f + w / 2, y + l.height / 2 + U.px(12))
            U.plate(c, b); c.save(); c.translate(width / 2f - U.px(300), y - l.height / 2); l.draw(c); c.restore()
        }
        private fun says(i: Int) = if (over) outcome(i) else if (turn < 2 && lying == turn && dice[turn].resting && (i == turn || !turned)) prompt(turn) else null
        override fun onDraw(c: Canvas) {
            val far = 1 - near; val m = U.px(mid); val h = U.px(ROW); val y = top0 + h
            if (turned) { c.save(); c.rotate(180f, width / 2f, top0 + h / 2); row(c, far, top0); c.restore() } else row(c, far, top0)
            row(c, near, y + m)
            if (!turned) says(near)?.let { line(c, it, y + m / 2) }
            else { says(far)?.let { c.save(); c.rotate(180f, width / 2f, y + m / 4); line(c, it, y + m / 4); c.restore() }; says(near)?.let { line(c, it, y + m * 3 / 4) } }
            contentDescription = if (over) "duel_over: " + outcome(near) else "duel_turn $turn"
        }
    }
    private companion object { const val ROW = 160; const val STAY_MS = 2600L }
}
