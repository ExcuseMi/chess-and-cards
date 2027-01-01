package io.github.excusemi.dungeonchess.fx.dice

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import io.github.excusemi.dungeonchess.Battle
import io.github.excusemi.dungeonchess.Fight
import io.github.excusemi.dungeonchess.Look
import io.github.excusemi.dungeonchess.RotateLayout
import io.github.excusemi.dungeonchess.fx.table.Boss
import io.github.excusemi.dungeonchess.fx.table.TableView
import io.github.excusemi.dungeonchess.fx.ui21.U

/**
 * The d20 on the bare table, only while a roll is due: the die lies large at the thrower's side under one plain [line],
 * rolls over the wood and comes to rest readable, with what it gives beside it. Then everything is as it was. The table
 * is one picture meanwhile ([root]'s other children do not draw), so only the die moves.
 */
class DiceStage(context: Context, root: ViewGroup, window: Window?, private val seat: Int, /** Whose table it rolls on. */ boss: Boss?,
                private val line: String, /** Maia throws from the other end. */ private val far: Boolean,
                /** Battle: both pieces and the number to throw. */ private val fight: Fight? = null, /** The other player sits opposite: the verdict for that side too. */ private val both: Boolean = false,
                /** What the numbers do, from low to high. */ private val odds: List<Pair<IntRange, String>> = emptyList(), /** An upgraded card: 2 or 3 dice, the highest counts. */ private val dice: Int = 1) : BareTable(context, root, window, boss) {
    val die = D20View(context)
    val fights get() = fight != null
    private val words = Words(context)
    private var landed = false
    /** Where the wood before the opponent begins, 0 with two players. */
    private val back = if (boss != null && boss.table > 0f) U.px(boss.table - boss.up - 90) else 0f
    private val shade = Shade(context)
    /** A low screen: the die has the left part, the words the right one, in the middle of its height. */
    private val low = io.github.excusemi.dungeonchess.Look.broad(context)
    private fun side(w: Int, x: Int) = LayoutParams(U.ipx(w), -1).apply { leftMargin = U.ipx(x) }
    private fun start(part: Float) = (root.height.takeIf { it > 0 } ?: U.ipx(1920)).toFloat().let { h -> (back + part * (h - back)) / h }

    init {
        val holder = RotateLayout(context, seat)
        val box = FrameLayout(context)
        box.addView(words, if (low) side(720, 1150) else LayoutParams(-1, -1))
        val n = fight?.rolls?.size ?: dice
        if (n > 1) List((n - 1).coerceAtMost(2)) { D20View(context) }.let { l -> if (l.size == 1) die.pair(l[0]) else die.three(l[0], l[1]); for (d in l) box.addView(d, if (low) side(1130, 0) else LayoutParams(-1, -1)) }
        box.addView(die, if (low) side(1130, 0) else LayoutParams(-1, -1))
        // The die has the whole screen. It starts on the wood before the opponent; while it rolls all that is behind the table is dark ([Shade]).
        if (back > 0f) addView(shade, LayoutParams(-1, -1))
        holder.addView(box, LayoutParams(-1, -1)); addView(holder, LayoutParams(-1, -1))
        die.startAt = start(if (far) 0.3f else 0.7f); for (d in die.others) d.startAt = die.startAt
    }

    /** The die lies still: [n] and [verdict] beside it, then away after [stayMs]; a tap is enough too. */
    fun land(n: Int, verdict: String, stayMs: Long) {
        landed = true
        words.land(n, verdict, die.diePoint())
        main.postDelayed({ leave() }, stayMs)
    }

    /** Where the words are (thrower's side up), for the QA driver. */
    fun wordsBox() = RectF(words.box)

    override fun onInterceptTouchEvent(e: MotionEvent) = landed
    override fun onTouchEvent(e: MotionEvent): Boolean { if (landed && e.actionMasked == MotionEvent.ACTION_DOWN) leave(); return true }

    /** The line before the throw, the number and its meaning after it. Draws only when it changes. */
    private inner class Words(context: Context) : View(context) {
        val box = RectF()
        private var n = 0; private var verdict = ""; private var at: PointF? = null
        private var born = 0L
        fun land(n: Int, verdict: String, at: PointF) { this.n = n; this.verdict = verdict; this.at = at; born = System.currentTimeMillis(); invalidate() }

        private fun text(s: String, size: Float, color: Int, w: Float): StaticLayout {
            val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(context, true); textSize = size; this.color = color }
            return StaticLayout.Builder.obtain(s, 0, s.length, p, w.toInt()).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        }

        /** With several dice: the free place nearest to the middle for something [h] high; null with one. */
        private fun between(h: Float): Float? { if (die.others.isEmpty() || low) return null; val at = listOf(die.diePoint()) + die.others.map { it.diePoint() }; val r = die.dieRadius * 1.2f; val n = 24; val room = height - h - U.px(60)
            return (0..n).map { U.px(30) + room * it / n }.sortedBy { kotlin.math.abs(it + h / 2 - height / 2f) }.firstOrNull { y -> at.all { y + h < it.y - r || y > it.y + r } } }
        private fun beside(h: Float, y: Float) = if (low) (height - h) / 2 else y
        /** [t] on an iron plate, [y] its top: no loose letters on the wood. */
        private fun iron(c: Canvas, t: StaticLayout, y: Float) {
            val w = (0 until t.lineCount).maxOf { t.getLineWidth(it) } / 2 + U.px(30); val m = width / 2f
            U.plate(c, RectF(maxOf(m - w, U.px(6)), y - U.px(12), minOf(m + w, width - U.px(6)), y + t.height + U.px(14)))
            c.save(); c.translate(U.px(40), y); t.draw(c); c.restore()
        }
        private val art = fight?.let { f -> listOf(f.attacker, f.target).map { p ->
            io.github.excusemi.dungeonchess.PieceArt.drawable(context, p)
        } }
        private val shape = Paint(Paint.ANTI_ALIAS_FLAG)

        /** Before the throw: who takes whom, the number, and one line. */
        private fun plate(c: Canvas, f: Fight, t: StaticLayout) {
            // The words keep their size; the pieces and the number give way when three lines need the room.
            val at = height * die.startAt; val away = die.dieRadius * 1.5f; val free = (if (far) height - (at + away + U.px(40)) else at - away - U.px(50)) - U.px(30)
            val small = if (low) 0.8f else ((free - t.height - U.px(34)) / U.px(400)).coerceIn(0.5f, 1f)
            val s = U.px(210) * small; val big = U.px(190) * small; val h = s + U.px(24) + big + U.px(10) + t.height
            val y = beside(h, if (far) height * die.startAt + die.dieRadius * 1.5f + U.px(40) else height * die.startAt - die.dieRadius * 1.5f - h - U.px(50))
            val mid = width / 2f
            shape.color = 0x2EFFF4DC
            c.drawRoundRect(RectF(mid - U.px(320), y - U.px(20), mid + U.px(320), y + s + U.px(20)), U.px(40), U.px(40), shape)
            // Second Chance: only the piece that may come back, nothing is taken.
            val one = f.move.captured == null
            for ((i, d) in art!!.withIndex()) if (!one || i == 0) (if (one) mid - s / 2 else if (i == 0) mid - U.px(75) - s else mid + U.px(75)).let { x -> d.setBounds(x.toInt(), y.toInt(), (x + s).toInt(), (y + s).toInt()); d.draw(c) }
            if (f.armour > 0) {
                // The armour round the one that is taken, and what it adds.
                val cx = mid + U.px(75) + s / 2; val cy = y + s / 2
                shape.style = Paint.Style.STROKE; shape.strokeWidth = U.px(12); shape.color = 0xFF9A5CFF.toInt()
                c.drawCircle(cx, cy, s / 2 + U.px(4), shape); shape.style = Paint.Style.FILL
                c.drawCircle(cx + s / 2 - U.px(4), cy - s / 2 + U.px(24), U.px(46), shape)
                U.display(c, context, "+${f.armour}", cx + s / 2 - U.px(4), cy - s / 2 + U.px(24), U.px(56), 0xFFFFFFFF.toInt())
            }
            shape.color = 0xFFF2CF7A.toInt()
            if (!one) c.drawPath(android.graphics.Path().apply { moveTo(mid - U.px(38), y + s / 2 - U.px(46)); lineTo(mid + U.px(46), y + s / 2); lineTo(mid - U.px(38), y + s / 2 + U.px(46)); close() }, shape)
            U.display(c, context, "${f.need}+", mid, y + s + U.px(24) + big / 2, big, 0xFFF2CF7A.toInt())
            iron(c, t, y + s + U.px(34) + big)
            box.set(U.px(40), y, width - U.px(40), y + h)
        }

        /** After it: the number, and HIT or MISS as large as fits; for the player opposite too. */
        private fun verdict(c: Canvas, a: PointF, w: Float) {
            val k = ((System.currentTimeMillis() - born) / 220f).coerceIn(0f, 1f)
            val color = if (fight!!.good(n)) io.github.excusemi.dungeonchess.Meaning.GOOD.screen else io.github.excusemi.dungeonchess.Meaning.DANGER.screen
            val size = U.px(180); val word = U.fit(context, verdict, U.px(190), w); val h = size + word
            val dice = listOf(a) + die.others.map { it.diePoint() }
            fun open(top: Float, r: Float) = dice.all { top + h < it.y - r || top > it.y + r }
            val near = if (a.y > height / 2f) a.y - die.dieRadius * 1.25f - U.px(20) - h else a.y + die.dieRadius * 1.25f + U.px(20)
            // Two dice: the free place nearest to the middle.
            val y = if (low) beside(h, 0f) else if (dice.size == 1) near else { val n = 24; val room = height - h - U.px(60)
                (0..n).map { U.px(30) + room * it / n }.sortedBy { kotlin.math.abs(it + h / 2 - height / 2f) }.let { l -> l.firstOrNull { open(it, die.dieRadius * 1.2f) } ?: near } }
            box.set(U.px(40), y, U.px(40) + w, y + h)
            fun words(top: Float) {
                U.display(c, context, "$n", width / 2f, top + size / 2, size * (0.6f + 0.4f * k), 0xFFF2CF7A.toInt())
                U.display(c, context, verdict, width / 2f, top + size + word / 2, word * (0.6f + 0.4f * k), color)
            }
            words(y)
            if (both) {
                val r = die.dieRadius * 1.15f; val pad = U.px(30)
                val free = listOf(pad, height / 2f - h / 2, height - h - pad).firstOrNull { top -> (top + h < y || top > y + h) && open(top, r) }
                if (free != null) { c.save(); c.rotate(180f, width / 2f, free + h / 2); words(free); c.restore() }
            }
            if (k < 1f) postInvalidateOnAnimation()
        }

        /** The rows of [odds] from ([x], [y]), [w] wide; at rest the one with the thrown number is lit. */
        private fun rows(c: Canvas, x: Float, y: Float, w: Float) {
            val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(context, true) }; val num = U.px(118)
            for ((i, o) in odds.withIndex()) {
                val top = y + i * ROW; val lit = n in o.first; val dim = n > 0 && !lit; val range = if (o.first.first == o.first.last) "${o.first.first}" else "${o.first.first}-${o.first.last}"
                if (lit) { shape.style = Paint.Style.FILL; shape.color = 0xFFF2CF7A.toInt(); c.drawRoundRect(RectF(x, top, x + w, top + ROW - U.px(4)), U.px(14), U.px(14), shape) }
                p.textSize = U.px(32); p.color = if (lit) 0xFF1B1408.toInt() else if (dim) 0x80FFF4DC.toInt() else 0xFFF2CF7A.toInt()
                val base = top + ROW / 2 - U.px(2) - (p.ascent() + p.descent()) / 2
                p.textAlign = Paint.Align.RIGHT; c.drawText(range, x + num - U.px(16), base, p)
                p.textAlign = Paint.Align.LEFT; if (n == 0) p.color = 0xFFFFF4DC.toInt()
                val room = w - num - U.px(14); p.measureText(o.second).let { if (it > room) p.textSize *= room / it }
                c.drawText(o.second, x + num, base, p)
            }
        }
        private val ROW = U.px(46)

        override fun onDraw(c: Canvas) {
            val w = width - U.px(80)
            val a = at
            if (a == null) {
                // While it rolls only the die is seen.
                if (!die.resting) { box.setEmpty(); return }
                val t = text(line, U.px(50), 0xFFFFF4DC.toInt(), w)
                fight?.let { plate(c, it, t); return }
                val more = if (odds.isEmpty()) 0f else U.px(18) + ROW * odds.size; val h = t.height + more
                val up = height * die.startAt - die.dieRadius * 1.5f - h - U.px(50)
                // Maia's die lies at the far end: no room above it for the rows.
                val y = if (low) beside(h, 0f) else if (odds.isNotEmpty() && up < back + U.px(10)) height * die.startAt + die.dieRadius * 1.5f + U.px(40) else up
                iron(c, t, y)
                rows(c, U.px(80), y + t.height + U.px(18), width - U.px(160))
                box.set(U.px(40), y, U.px(40) + w, y + h)
                return
            }
            if (fight != null) { verdict(c, a, w); return }
            val k = ((System.currentTimeMillis() - born) / 220f).coerceIn(0f, 1f)
            val t = text(verdict, U.px(46), 0xFFFFF4DC.toInt(), w)
            if (odds.isNotEmpty()) {
                // The number left, what each number does right, the verdict under both.
                val tall = ROW * odds.size.coerceAtLeast(4); val h = tall + U.px(12) + t.height
                val y = between(h) ?: if (low) beside(h, 0f) else (if (a.y > height / 2f) a.y - die.dieRadius * 1.25f - U.px(16) - h else a.y + die.dieRadius * 1.25f + U.px(16)).coerceIn(U.px(10), (height - h - U.px(10)).coerceAtLeast(U.px(10)))
                box.set(U.px(20), y, width - U.px(20), y + h)
                U.display(c, context, "$n", U.px(125), y + tall / 2, U.px(170) * (0.6f + 0.4f * k), if (n == 1) io.github.excusemi.dungeonchess.Meaning.DANGER.screen else 0xFFF2CF7A.toInt())
                rows(c, U.px(230), y + (tall - ROW * odds.size) / 2, width - U.px(250))
                iron(c, t, y + tall + U.px(12))
                if (k < 1f) postInvalidateOnAnimation()
                return
            }
            val size = U.px(200); val h = size + U.px(16) + t.height
            // Above the die when it lies in the lower half, else below it: never under it.
            val y = between(h) ?: beside(h, if (a.y > height / 2f) a.y - die.dieRadius * 1.25f - U.px(20) - h else a.y + die.dieRadius * 1.25f + U.px(20))
            box.set(U.px(40), y, U.px(40) + w, y + h)
            U.display(c, context, "$n", width / 2f, y + size / 2, size * (0.6f + 0.4f * k), if (n == 1) io.github.excusemi.dungeonchess.Meaning.DANGER.screen else 0xFFF2CF7A.toInt())
            iron(c, t, y + size + U.px(16))
            if (k < 1f) postInvalidateOnAnimation()
        }
    }

    /** The opponent and the wall behind, in the dark from the throw until the result is read. */
    private inner class Shade(context: Context) : View(context) {
        private val p = Paint(); init { alpha = 0f }
        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { p.shader = android.graphics.LinearGradient(0f, back, 0f, back + U.px(230), 0xC0060410.toInt(), 0x00060410, android.graphics.Shader.TileMode.CLAMP) }
        override fun onDraw(c: Canvas) = c.drawRect(0f, 0f, width.toFloat(), back + U.px(230), p)
    }

    init { die.onRelease = { words.invalidate(); if (back > 0f) shade.animate().alpha(1f).setDuration(220).start() } }
}

/** The table without anything on it, over the screen while dice are due; [leave] puts everything back. */
abstract class BareTable(context: Context, protected val root: ViewGroup, private val window: Window?, protected val boss: Boss?) : FrameLayout(context) {
    var onGone: (() -> Unit)? = null
    protected val main = Handler(Looper.getMainLooper())
    private val hidden = ArrayList<View>()
    private var picture: Bitmap? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val cover = RectF()
    protected var gone = false; private set
    init { setWillNotDraw(false); isClickable = true }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        alpha = 0f; animate().alpha(1f).setDuration(180).start()
        val w = window
        if (boss != null) { picture = TableView.load(context, boss.picture); main.postDelayed({ if (!gone) hideTable() }, 200); return }
        w ?: return
        // One frame from the screen, small (it is dark anyway).
        val all = w.decorView.width; val col = io.github.excusemi.dungeonchess.Look.span(context, all); val b = Bitmap.createBitmap((col / 3).coerceAtLeast(1), (w.decorView.height / 3).coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        runCatching {
            PixelCopy.request(w, android.graphics.Rect((all - col) / 2, 0, (all + col) / 2, w.decorView.height), b, { r ->
                if (r == PixelCopy.SUCCESS && !gone) { picture = b; invalidate(); main.postDelayed({ if (!gone) hideTable() }, 220) }
            }, main)
        }
    }

    private fun hideTable() {
        val mine = parent as? View
        for (i in 0 until root.childCount) root.getChildAt(i).let { v -> if (v !== mine && v !== this && v.visibility == VISIBLE) { v.visibility = INVISIBLE; hidden += v } }
    }

    override fun onDraw(c: Canvas) {
        if (boss != null) {
            // The bare table, a little darker so the words can be read: the die lies on the wood.
            picture?.let { b -> TableView.cover(width, height, cover); TableView.paint(c, b, cover, boss.up, paint, boss.fix); if (boss.halves.isNotEmpty()) io.github.excusemi.dungeonchess.fx.table.PairView.paint(c, context, boss, width, height, paint); io.github.excusemi.dungeonchess.fx.fire.Flames.all(c, context, boss.picture, width, height, boss.up, android.os.SystemClock.uptimeMillis()) }
            c.drawColor(0x66060410)
            return
        }
        picture?.let { b ->
            val o = Look.toWindow(this, 0f, 0f)
            c.save()
            if (o.y > height / 2f) c.rotate(180f, width / 2f, height / 2f)
            c.drawBitmap(b, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), paint)
            c.restore()
        }
        c.drawColor(0xD0060410.toInt())
    }

    fun leave() {
        if (gone) return
        gone = true
        for (v in hidden) v.visibility = VISIBLE
        hidden.clear()
        animate().alpha(0f).setDuration(200).withEndAction { (parent as? ViewGroup)?.removeView(this) }.start()
        onGone?.invoke()
    }

    override fun onDetachedFromWindow() { main.removeCallbacksAndMessages(null); for (v in hidden) v.visibility = VISIBLE; hidden.clear(); super.onDetachedFromWindow() }
}
