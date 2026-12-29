package io.github.excusemi.dungeonchess.fx.table

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import io.github.excusemi.dungeonchess.fx.fire.Fire
import kotlin.concurrent.thread

/**
 * How an opponent breathes, in pixels of his picture: the chest lifts and widens, the head goes up a little less, the hands, the
 * table and the room stay. Numbers only, so that they can be tested.
 */
object Breath {
    /** The chest rises this much; nothing below [FLOOR] moves: there lie the hands, on the edge of the table. */
    const val CHEST = 5f; const val HEAD = 3.4f; const val WIDE = 2f; const val FLOOR = 930f
    /** Each at his own pace: ms for one breath. */
    fun period(id: String, asleep: Boolean) = if (asleep) 6400L else when (id) { "rat" -> 3600L; "toad" -> 4200L; "boar" -> 4400L; "goat" -> 5000L; "bull" -> 5000L; "lion", "tiger" -> 5200L; "bear" -> 5600L; else -> 6000L }
    /** 0: out, 1: in. In is a little quicker than out. */
    fun at(now: Long, period: Long): Float { val q = (now % period) / period.toFloat(); return if (q < 0.42f) soft(q / 0.42f) else 1f - soft((q - 0.42f) / 0.58f) }
    private fun soft(q: Float) = q.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    fun up(y: Float) = soft((FLOOR - y) / 230f) * (HEAD + (CHEST - HEAD) * soft((y - 420f) / 260f))
    fun out(x: Float, y: Float, middle: Float) = WIDE * ((x - middle) / 200f).coerceIn(-1.2f, 1.2f) * soft((y - 560f) / 140f) * soft((FLOOR - y) / 130f)
}

/** Whoever sits at the far end and lives: one ([BossView]) or two ([PairView]). */
abstract class Sitter(context: Context) : View(context) {
    /** Something covers him: he waits. */
    abstract var rest: Boolean
    /** Asleep: until [wake]. */
    abstract val asleep: Boolean
    /** Which of two plays. */
    open var turn = 0
    /** For the QA log: frames drawn since the start. */
    var frames = 0; protected set
    /** This face for [ms] (0: until the next one), "" is calm. */
    abstract fun feel(m: String, ms: Long)
    abstract fun sleep()
    abstract fun wake()
    companion object { fun of(c: Context, b: Boss, calm: Bitmap?): Sitter? = if (!b.lives) null else if (b.halves.isEmpty()) BossView(c, b, calm) else PairView(c, b) }
}

/**
 * The living part of the table: the boss breathes and changes his face; he never blinks (owner 2026-12-29: creepy). He is cut out of his picture
 * (dungeon/art/src/look_boss_cut.py) and only he is bent a little, over the still picture; nothing is drawn new. On the beat of the
 * fires, and only while it is seen. With the system's animations off nothing moves, only the face changes.
 */
class BossView(context: Context, private val boss: Boss, private val calm: Bitmap?) : Sitter(context) {
    /** He himself, without the room. */
    private var body: Bitmap? = null
    override var rest = false; set(v) { if (v != field) { field = v; removeCallbacks(frame); invalidate() } }
    private val p = Paint(Paint.FILTER_BITMAP_FLAG); private val out = RectF()
    private val verts = FloatArray((COLS + 1) * (ROWS + 1) * 2)
    private var mood = ""; private var face: Bitmap? = null; private var old: Bitmap? = null
    private var changedAt = 0L; private var until = 0L; private var asked = ""
    private val frame = Runnable { invalidate() }
    override var asleep = false; private set

    init {
        if (boss.lives && !Fire.calm) thread(name = "body") { cut()?.let { post { body = it; invalidate() } } }
    }

    override fun feel(m: String, ms: Long) {
        if (asleep) return
        until = if (ms > 0) SystemClock.uptimeMillis() + ms else 0L; show(m)
    }
    override fun sleep() { if (!asleep) { asleep = true; until = 0; show("sleepy") } }
    override fun wake() { if (asleep) { asleep = false; feel("shock", 900) } }

    private fun show(m: String) {
        if (m == asked) return
        asked = m
        if (m.isEmpty()) { put(m, null); return }
        val file = boss.face(m); if (file == null) { put("", null); return }
        thread(name = "face") { val b = TableView.load(context, file); post { if (asked == m) put(m, b) } }
    }
    private fun put(m: String, b: Bitmap?) { io.github.excusemi.dungeonchess.Tape.on?.mood(m); old = face; face = b; mood = m; changedAt = SystemClock.uptimeMillis(); removeCallbacks(frame); invalidate() }

    override fun onVisibilityAggregated(seen: Boolean) { super.onVisibilityAggregated(seen); removeCallbacks(frame); if (seen) invalidate() }
    override fun onDetachedFromWindow() { removeCallbacks(frame); super.onDetachedFromWindow() }

    private fun cut(): Bitmap? {
        val from = calm ?: return null; val mask = TableView.load(context, "boss_${boss.id}_cut") ?: return null; val k = from.width / TableView.W
        val b = Bitmap.createBitmap(from.width, (TALL * k).toInt(), Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawBitmap(from, 0f, 0f, null)
        c.drawBitmap(mask, null, RectF(0f, 0f, b.width.toFloat(), 1000f * k), Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }); return b
    }

    /** Where each point of him is now, [k] and [x0]: of the picture on the screen. */
    private fun bend(breath: Float, k: Float, x0: Float) {
        var i = 0
        for (r in 0..ROWS) { val y = r * TALL / ROWS; val dy = breath * Breath.up(y)
            for (c in 0..COLS) { val x = c * TableView.W / COLS; verts[i++] = x0 + (x + breath * Breath.out(x, y, boss.chest.x)) * k; verts[i++] = (y - dy) * k } }
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis(); val calm = Fire.calm; frames++
        if (until in 1..now) { until = 0; show("") }
        TableView.cover(width, height, out); val k = out.width() / TableView.W
        c.translate(0f, -boss.up * k)
        val b = body.takeIf { !calm }; val breath = if (b == null) 0f else Breath.at(now, Breath.period(boss.id, asleep))
        if (b != null) { bend(breath, k, out.left); c.drawBitmapMesh(b, COLS, ROWS, verts, 0, null, 0, p) }
        val q = if (calm) 1f else ((now - changedAt) / SWITCH).coerceIn(0f, 1f); area.set(out.left, 0f, out.left + out.width(), FACE_H * k)
        // The faces are 720 x 900: the same grid, fewer rows.
        fun face(f: Bitmap?, a: Float) { if (f == null || a <= 0f) return; p.alpha = (255 * a).toInt(); if (b == null) c.drawBitmap(f, null, area, p) else c.drawBitmapMesh(f, COLS, FACE_ROWS, verts, 0, null, 0, p); p.alpha = 255 }
        if (q < 1f) { face(old, if (face == null) 1f - q else 1f); face(face, q) } else { old = null; face(face, 1f) }
        if (calm) { if (until > 0) postDelayed(frame, until - now + 10); return }
        if (rest) { if (until > 0 || q < 1f) postDelayed(frame, if (q < 1f) FRAME else until - now + 10); return }
        val next = when { q < 1f -> FRAME; b != null -> Fire.wait(BEATS); else -> until.takeIf { it > 0 }?.let { (it - now + 5).coerceAtLeast(16L) } }
        if (next != null) { removeCallbacks(frame); postDelayed(frame, next) }
    }
    private val area = RectF()

    companion object {
        private const val FACE_H = 900f; private const val COLS = 20; private const val ROWS = 32; private const val FACE_ROWS = 30; private const val TALL = 960f; private const val SWITCH = 260f; private const val FRAME = 30L; private const val BEATS = 1
    }
}
