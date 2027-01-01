package io.github.excusemi.dungeonchess.fx.table

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.view.View
import io.github.excusemi.dungeonchess.fx.ui21.U

/**
 * Who sits at the far end. Everything that depends on the picture is here, in pixels of the 720x1920 picture, so new art
 * only changes this table (art/look/README.md).
 */
class Boss(val id: String, /** The middle of what breathes ([Breath]). */ val chest: PointF,
           /** Where the table top begins, and the hands: what comes from this side comes from there. */ val table: Float, val hands: PointF, /** The scene goes this much higher than it is painted; the wood below [fix] stretches to the foot of the screen. */ val up: Float = 0f,
           /** Below this line of the picture there is only wood. */ val fix: Float = 1010f,
           /** Faces of his own; for another one the nearest, "" is calm. */ val faces: Set<String> = OWN,
           /** Two who sit there together: each his own picture over the empty room ([PairView]). */ val halves: List<Half> = emptyList()) {
    val picture = if (id.isEmpty()) "table_two" else "table_boss_$id"
    val lives get() = id.isNotEmpty()
    /** The same one, his picture [up] higher. */
    fun raised(up: Float) = Boss(id, chest, table, hands, up, fix, faces, halves)
    /** The picture of [mood], or null for calm. */
    fun face(mood: String): String? { if (halves.isNotEmpty()) return CATS[mood] ?: "calm"; val m = if (mood in faces) mood else if (mood == "sad" && "away" in faces) "away" else NEAR[mood] ?: ""; return if (m in faces) "boss_${id}_$m" else null }
    /** Where her cards are when nobody plays them, on the screen: under a paw, or fallen behind the edge of the table. */
    val behind get() = id != "rat"

    companion object {
        private val OWN = setOf("happy", "angry", "think", "shock", "sad", "laugh")
        private val NEAR = mapOf("sly" to "happy", "respect" to "happy", "worried" to "sad")
        /** What two cats show: ears flat when angry, and who loses looks away; never a sad face. */
        private val CATS = mapOf("think" to "think", "happy" to "happy", "sly" to "happy", "respect" to "happy", "laugh" to "laugh", "angry" to "angry", "sad" to "away")
        const val UP = 120f
        val RAT = Boss("rat", PointF(361f, 780f), 957f, PointF(361f, 960f), UP, faces = OWN + setOf("curious", "sly", "respect", "worried", "sleepy"))
        private fun animal(id: String, chest: PointF, fix: Float, faces: Set<String> = OWN, up: Float = UP) =
            Boss(id, chest, 965f, PointF(chest.x, 965f), up, fix, faces)
        private val ALL = listOf(RAT,
            animal("boar", PointF(365f, 870f), 1130f),
            animal("goat", PointF(370f, 880f), 1230f),
            animal("toad", PointF(368f, 830f), 1230f),
            // His horns stay under his clock and the draw sign.
            animal("bull", PointF(362f, 860f), 1230f, faces = OWN - "shock", up = 66f),
            Boss("cats", PointF(379f, 800f), 1016f, PointF(379f, 1016f), 156f, 1150f, faces = emptySet(), halves = listOf(
                Half("poe", 110f, 488f, 270f, 4300L), Half("sky", 335f, 508f, 475f, 5300L))),
            animal("lion", PointF(375f, 880f), 1200f),
            // Their heads stay clear of the keys, the clock and the draw and resign signs.
            animal("bear", PointF(365f, 800f), 1200f, faces = OWN - "sad" + "away", up = 96f),
            animal("tiger", PointF(375f, 840f), 1210f, faces = OWN - "sad" + "away", up = 96f),
            animal("dragon", PointF(368f, 800f), 1110f))
        fun of(id: String) = ALL.firstOrNull { it.id == id } ?: RAT
        /** Two players: the table from above, nobody at the end. */
        val NOBODY = Boss("", PointF(), 0f, PointF(360f, 960f))
    }
}

/** The painted table over the whole screen (0.6.2), behind everything. Fills the width; the picture is as tall as the Evo's screen. */
class TableView(context: Context, val boss: Boss) : View(context) {
    private val p = Paint(Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()
    val picture: Bitmap? by lazy { load(context, boss.picture) }
    /** A point of the picture on this view. */
    fun at(q: PointF): PointF { val r = place(width, height); return PointF(r.left + q.x / W * r.width(), r.top + onScreen(q.y, boss.up, boss.fix) / H * r.height()) }
    private fun place(w: Int, h: Int): RectF { cover(w, h, dst); return dst }
    override fun onDraw(c: Canvas) { val b = picture ?: return; paint(c, b, place(width, height), boss.up, p, boss.fix) }

    companion object {
        const val W = 720f; const val H = 1920f
        /** Where line [y] of the picture lies on the screen, both 1920 high. */
        fun onScreen(y: Float, up: Float, fix: Float = 1010f) = if (y <= fix) y - up else fix - up + (y - fix) * (H - fix + up) / (H - fix)
        private val src = android.graphics.Rect(); private val part = RectF()
        /** [b] filling [r], [up] higher. */
        fun paint(c: Canvas, b: Bitmap, r: RectF, up: Float, p: Paint, fix: Float = 1010f) {
            if (up == 0f) { c.drawBitmap(b, null, r, p); return }
            val k = b.height / H; val z = r.height() / H
            src.set(0, (up * k).toInt(), b.width, (fix * k).toInt()); part.set(r.left, r.top, r.right, r.top + (fix - up) * z); c.drawBitmap(b, src, part, p)
            src.set(0, (fix * k).toInt(), b.width, b.height); part.set(r.left, r.top + (fix - up) * z, r.right, r.bottom); c.drawBitmap(b, src, part, p)
        }
        fun load(c: Context, name: String): Bitmap? = c.resources.getIdentifier(name, "drawable", c.packageName).let { id -> if (id == 0) null
            else android.graphics.BitmapFactory.decodeResource(c.resources, id, android.graphics.BitmapFactory.Options().apply { inScaled = false }) }
        /** Fills w x h, from the top. */
        fun cover(w: Int, h: Int, out: RectF) { val k = maxOf(w / W, h / H); val x = (w - W * k) / 2; out.set(x, 0f, x + W * k, H * k) }
    }
}
