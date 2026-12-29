package io.github.excusemi.dungeonchess.fx.table

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import io.github.excusemi.dungeonchess.fx.fire.Fire
import kotlin.concurrent.thread

/** One of two at the table: his own cut-outs boss_<pair>_<id>_<mood>, [W] x [H] at ([x], [y]) of the picture (art/src/look_cats.py). */
class Half(val id: String, val x: Float, val y: Float, /** The middle of what breathes. */ val chest: Float, /** ms for one breath: never in step with the other. */ val period: Long) {
    companion object { const val W = 310f; const val H = 517f; val MOODS = listOf("calm", "think", "happy", "laugh", "angry", "away") }
}

/**
 * Two at one table (Poe and Sky). Each is a whole cut-out over the empty room, so a mood changes only that cat, ears and all. The one who plays ([turn])
 * shows what he feels, his brother watches; a lost game is for both. They breathe each at his own moment, on the beat of the fires.
 */
class PairView(context: Context, private val boss: Boss) : Sitter(context) {
    private inner class Cat(val half: Half) {
        var mood = "calm"; var asked = "calm"; var face: Bitmap? = null; var old: Bitmap? = null; var changedAt = 0L; var until = 0L
        var calm: Bitmap? = null
        val verts = FloatArray((COLS + 1) * (ROWS + 1) * 2)
        fun show(m: String) {
            if (m == asked) return
            asked = m; if (m == "calm") { put(m, calm); return }
            thread(name = "cat") { val b = load(half, m); post { if (asked == m && b != null) put(m, b) } }
        }
        fun put(m: String, b: Bitmap?) { old = face; face = b; mood = m; changedAt = SystemClock.uptimeMillis(); removeCallbacks(frame); invalidate() }
    }
    private fun load(h: Half, m: String) = TableView.load(context, "boss_${boss.id}_${h.id}_$m")
    private val cats = boss.halves.map { Cat(it) }
    private val frame = Runnable { invalidate() }
    private val p = Paint(Paint.FILTER_BITMAP_FLAG); private val out = RectF(); private val area = RectF()
    override var rest = false; set(v) { if (v != field) { field = v; removeCallbacks(frame); invalidate() } }
    override var asleep = false; protected set
    override var turn = 0
        set(v) { if (v != field) { val m = cats[field]; field = v; if (m.mood != "away") { m.until = 0; m.show("calm") }; Tape(m.mood) } }

    init {
        // The table is never seen without them.
        for (c in cats) { c.calm = load(c.half, "calm"); c.face = c.calm }
    }
    @Suppress("FunctionName") private fun Tape(m: String) { io.github.excusemi.dungeonchess.Tape.on?.mood(m) }

    override fun feel(m: String, ms: Long) {
        if (asleep) return
        val f = boss.face(m) ?: "calm"
        // Offended: both look away, until the next game.
        if (f == "away") { for (c in cats) { c.until = 0; c.show(f) }; Tape(f); return }
        val c = cats[turn]; if (c.asked == "away" && (m == "respect" || m == "curious")) return
        for (o in cats) if (o !== c) { o.until = 0; o.show("calm") }
        c.until = if (ms > 0) SystemClock.uptimeMillis() + ms else 0L; c.show(f); Tape(f)
    }
    override fun sleep() { if (!asleep) { asleep = true; for (c in cats) { c.until = 0; c.show("happy") } } }
    override fun wake() { if (asleep) { asleep = false; for (c in cats) c.show("calm") } }

    override fun onVisibilityAggregated(seen: Boolean) { super.onVisibilityAggregated(seen); removeCallbacks(frame); if (seen) invalidate() }
    override fun onDetachedFromWindow() { removeCallbacks(frame); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis(); val still = Fire.calm; frames++
        TableView.cover(width, height, out); val k = out.width() / TableView.W; c.translate(out.left, -boss.up * k)
        var busy = false; var next = Long.MAX_VALUE
        // The one on the left sits in front of his brother's side.
        for (cat in cats.asReversed()) { val h = cat.half
            if (cat.until in 1..now) { cat.until = 0; cat.show("calm") }
            if (cat.until > 0) next = minOf(next, cat.until - now + 10)
            val breath = if (still) 0f else Breath.at(now, if (asleep) h.period * 3 / 2 else h.period)
            fun dx(x: Float, y: Float) = breath * Breath.out(x, y - LOW, h.chest)
            fun dy(y: Float) = breath * Breath.up(y - LOW)
            var i = 0
            for (r in 0..ROWS) { val y = h.y + r * Half.H / ROWS; for (q in 0..COLS) { val x = h.x + q * Half.W / COLS; cat.verts[i++] = (x + dx(x, y)) * k; cat.verts[i++] = (y - dy(y)) * k } }
            fun draw(b: Bitmap?, a: Float) { if (b == null || a <= 0f) return; p.alpha = (255 * a.coerceAtMost(1f)).toInt(); c.drawBitmapMesh(b, COLS, ROWS, cat.verts, 0, null, 0, p); p.alpha = 255 }
            val q = if (still) 1f else ((now - cat.changedAt) / SWITCH).coerceIn(0f, 1f)
            // First the new face comes over the old one, then the old one goes: he is never thin.
            if (q < 1f) { draw(cat.old, 2 - 2 * q); draw(cat.face, 2 * q); busy = true } else { cat.old = null; draw(cat.face, 1f) }
        }
        val wait = when { busy -> FRAME; still || rest -> next; else -> Fire.wait(1) }
        if (wait != Long.MAX_VALUE) { removeCallbacks(frame); postDelayed(frame, wait.coerceAtLeast(16L)) }
    }

    companion object {
        /** They are smaller than the others: [Breath.FLOOR] is this much higher, where their legs begin. */
        const val LOW = -45f
        private const val COLS = 12; private const val ROWS = 18; private const val SWITCH = 320f; private const val FRAME = 30L
        /** Both of them, calm, for a screen that paints the table itself. */
        fun paint(c: Canvas, context: Context, boss: Boss, w: Int, h: Int, p: Paint) {
            val r = RectF(); TableView.cover(w, h, r); val k = r.width() / TableView.W
            for (x in boss.halves.asReversed()) TableView.load(context, "boss_${boss.id}_${x.id}_calm")?.let { b -> c.drawBitmap(b, Rect(0, 0, b.width, b.height), RectF(r.left + x.x * k, (x.y - boss.up) * k, r.left + (x.x + Half.W) * k, (x.y - boss.up + Half.H) * k), p) }
        }
    }
}
