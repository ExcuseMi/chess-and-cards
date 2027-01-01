package io.github.excusemi.dungeonchess.fx.fire

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.os.SystemClock
import android.view.View
import android.widget.FrameLayout
import io.github.excusemi.dungeonchess.fx.ui21.U
import java.util.concurrent.FutureTask
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The torches of the painted places. The pictures have cups without a flame (dungeon/art/src/look_torches.py), so whoever shows one shows these too. */
object Flames {
    /**
     * In pixels of the 720 x 1920 picture. The fire comes out of the cup: [x], [y] is the middle of its front rim, [half] half the opening, [drop] how much lower
     * the ends of the rim are. The flame ([w], [h]) begins below that rim and is cut off along it. [front]: what stands before the flame (a horn, a mane), as corners.
     * [reach]: how far its light goes. [pace]: a small flame far away is calmer. [turned]: seen by the player on the other side of the table. [wick]: a candle, nothing is before its flame.
     */
    class Torch(val x: Float, val y: Float, val half: Float, val drop: Float, val w: Float, val h: Float, val front: FloatArray? = null, val reach: Float = 150f, val pace: Float = 1f, val turned: Boolean = false, val wick: Float = 0f) {
        val foot get() = if (wick > 0) y - wick * 0.4f else y + h * SINK
        /** Everything above the front rim, without what stands before the flame. */
        val seen: Path? by lazy {
            if (wick > 0) null else Path().apply {
                val far = reach * 2; moveTo(x - far, y - far); lineTo(x + far, y - far); lineTo(x + far, y + drop); lineTo(x + half, y + drop); quadTo(x, y - drop, x - half, y + drop); lineTo(x - far, y + drop); close()
                front?.let { f -> op(Path().apply { moveTo(f[0], f[1]); for (i in 2 until f.size step 2) lineTo(f[i], f[i + 1]); close() }, Path.Op.DIFFERENCE) }
            }
        }
        val rx get() = reach; val ry get() = reach * 1.13f
        val top get() = middle - max(ry, h * 0.75f); val middle get() = if (turned) y + h * 0.45f else y - h * 0.45f
    }
    class Place(val torches: List<Torch>, val color: Int = 0)
    /** So much of its height is a flame inside the cup; there every frame of ui21_fire_torch (art/src/fire_torch.py) is lit, and at most [FOOT] of its width to each side of the middle. */
    const val SINK = 0.085f; const val FOOT = 0.212f
    /** The picture is so much wider and higher than the flame in it is meant to be. */
    const val WIDE = 2f; const val HIGH = 1.16f

    private fun t(x: Int, y: Int, half: Int, drop: Int, h: Int, w: Int = 66, front: FloatArray? = null) = Torch(x.toFloat(), y.toFloat(), half.toFloat(), drop.toFloat(), w.toFloat(), h.toFloat(), front)
    private fun two(left: Torch, right: Torch, color: Int = 0) = Place(listOf(left, right), color)
    /** Down the corridor: smaller and calmer the further away. */
    private fun far(x: Int, y: Int, half: Float, drop: Int, w: Int, h: Int, pace: Float) = Torch(x.toFloat(), y.toFloat(), half, drop.toFloat(), w.toFloat(), h.toFloat(), reach = h * 1.25f, pace = pace)
    private fun f(vararg a: Int) = FloatArray(a.size) { a[it].toFloat() }

    val PLACES: Map<String, Place> = mapOf(
        "table_boss_rat" to two(t(87, 507, 28, 6, 142), t(635, 509, 28, 6, 142)),
        "table_boss_boar" to two(t(83, 521, 28, 7, 150), t(636, 522, 30, 7, 150)),
        "table_boss_goat" to two(t(81, 526, 29, 7, 165), t(636, 527, 31, 6, 165, front = f(540, 420, 570, 430, 581, 450, 589, 470, 594, 490, 598, 510, 602, 535, 540, 535)), 0x78BEFF),
        "table_boss_toad" to two(t(82, 517, 28, 6, 155), t(636, 518, 31, 6, 155, front = f(540, 465, 566, 470, 576, 490, 574, 515, 540, 530)), 0x82FF6E),
        "table_boss_bull" to two(t(84, 517, 28, 7, 150, front = f(200, 300, 113, 300, 105, 350, 110, 390, 122, 425, 117, 442, 135, 470, 165, 495, 200, 495)),
            t(635, 518, 31, 7, 150, front = f(540, 300, 600, 300, 618, 330, 621, 360, 620, 390, 616, 412, 607, 440, 602, 455, 607, 466, 590, 482, 568, 497, 540, 497)), 0xF03A1E),
        "table_boss_cats" to two(t(85, 520, 28, 5, 120, 58), t(640, 521, 29, 5, 120, 58)),
        "table_boss_lion" to two(t(84, 516, 28, 5, 155, front = f(200, 430, 158, 440, 150, 470, 146, 510, 136, 535, 200, 545)), t(637, 517, 30, 5, 155, front = f(540, 440, 562, 450, 575, 480, 588, 510, 598, 540, 540, 540)), 0xBE6EFF),
        "table_boss_bear" to two(t(85, 520, 28, 5, 150), t(640, 521, 29, 5, 150)),
        "table_boss_tiger" to two(t(84, 520, 28, 5, 150), t(637, 521, 29, 5, 150), 0x8CC0FF),
        "table_boss_dragon" to two(t(84, 518, 28, 5, 155), t(636, 518, 30, 5, 155), 0x8A94A6),
        // Two players: a candle on the edge for each of them, upright on his side, the screen cuts it in half.
        "table_two" to Place(listOf(Torch(3f, 683f, 8f, 0f, 20f, 66f, reach = 120f, pace = 0.7f, wick = 19f), Torch(717f, 1237f, 8f, 0f, 20f, 66f, reach = 120f, pace = 0.7f, turned = true, wick = 19f))),
        "bg_start" to two(t(61, 845, 34, 7, 120), t(664, 845, 34, 7, 120)),
        "bg_quiet" to two(t(140, 702, 16, 4, 84, 37), t(569, 712, 17, 3, 84, 40)),
        "bg_choose" to Place(listOf(t(117, 784, 19, 3, 104, 44), t(609, 786, 19, 1, 104, 44), far(203, 866, 10f, 2, 23, 50, 0.85f), far(508, 872, 9.5f, 2, 22, 50, 0.85f), far(270, 934, 6f, 1, 14, 29, 0.75f), far(451, 941, 5.5f, 1, 12, 29, 0.75f),
            far(288, 954, 4f, 0, 9, 21, 0.65f), far(432, 964, 4f, 0, 9, 18, 0.65f), far(302, 968, 3f, 0, 7, 14, 0.55f))),
        "bg_won" to two(t(73, 946, 28, 0, 130, 64), t(645, 946, 26, 0, 160, 61)),
        "bg_book" to two(t(82, 265, 32, 1, 104, 64), t(649, 270, 32, 0, 104, 64)),
        "bg_library" to two(t(174, 869, 16, 0, 104, 37), t(557, 879, 14, 0, 96, 33)),
    )

    /** The sheet and the glow in one colour, made once, away from the screen's thread. Only the last colour is kept. */
    private class Tinted(val color: Int, val made: FutureTask<Pair<Bitmap, Bitmap>?>)
    private var tinted: Tinted? = null
    fun prepare(c: Context, place: String) {
        val col = PLACES[place]?.color ?: 0; if (col == 0 || tinted?.color == col) return
        // The two sheets themselves are read here: the store of pictures belongs to this thread.
        val s = U.bmp(c, "fire_torch"); val g = U.bmp(c, "fire_glow")
        val task = FutureTask { if (s == null || g == null) null else tint(s, col, true) to tint(g, col, false) }
        tinted = Tinted(col, task); Thread(task, "tint").start()
    }
    /** The colour is there. Until then a living torch draws nothing, a moment only: the screen does not stand still for it. */
    fun ready(place: String) = (PLACES[place]?.color ?: 0).let { col -> col == 0 || tinted?.let { it.color == col && it.made.isDone } == true }
    val making get() = tinted?.made?.isDone == false
    /** Never the wrong colour: who draws a place once waits for it. */
    private fun sheets(c: Context, col: Int, place: String): Pair<Bitmap, Bitmap>? { if (col == 0) return null; if (tinted?.color != col) prepare(c, place); return runCatching { tinted?.made?.get() }.getOrNull() }

    /** [hot]: the brightest part goes to white. */
    private fun tint(b: Bitmap, col: Int, hot: Boolean): Bitmap {
        // Without a hue all of a flame is as bright as its reddest part, a flat blob: a grey one takes its shape from the yellow and white in it.
        val grey = listOf(16, 8, 0).map { col shr it and 255 }.let { it.max() - it.min() < 40 }
        val w = b.width; val h = b.height; val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        val lut = IntArray(256) { i -> val l = i / 255f; var v = 0; for (s in intArrayOf(16, 8, 0)) { val k = col shr s and 255; val x = (k * min(1f, l * 0.95f) + (if (hot) (255 - k) * (if (grey) min(1f, max(0f, l - 0.55f) * 2.6f) else max(0f, l - 0.8f) * 0.8f) else 0f)) * min(1f, l * 1.3f); v = v or (x.toInt().coerceIn(0, 255) shl s) }
            // The light lies in the alpha, so that it is right for every way of blending.
            val m = max(v shr 16 and 255, max(v shr 8 and 255, v and 255)); if (m == 0) 0 else (m shl 24) or ((v shr 16 and 255) * 255 / m shl 16) or ((v shr 8 and 255) * 255 / m shl 8) or ((v and 255) * 255 / m) }
        for (i in px.indices) { val p = px[i]; val m = (if (grey) ((p shr 16 and 255) + 4 * (p shr 8 and 255) + (p and 255)) / 6 else max(p shr 16 and 255, max(p shr 8 and 255, p and 255))) * (p ushr 24) / 255; px[i] = lut[m] }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private val wick = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xE0301810.toInt(); strokeWidth = 2.6f; strokeCap = android.graphics.Paint.Cap.ROUND }
    /** Torch [n] of [place], in pixels of the picture; [light]: how bright the place is shown. */
    fun draw(cv: Canvas, c: Context, place: String, n: Int, now: Long, light: Float) {
        val p = PLACES[place] ?: return; val t = p.torches[n]; val own = sheets(c, p.color, place)
        // Each torch at its own moment. Standing still when the system's animations are off.
        val s = if (Fire.calm) 1.3f + n else (now % 10_000_000) / 1000f + n * 3.7f + place.length
        val flicker = 0.5f + 0.28f * sin(s * 12.3f) + 0.22f * sin(s * 27.9f + n)
        Fire.glow(cv, c, t.x, t.middle, t.rx, t.ry, (0.26f + 0.20f * (0.5f + (flicker - 0.5f) * t.pace)) * light, own?.second)
        // The fire shines in the opening and on the rim, so cup and fire belong together.
        if (t.wick == 0f) Fire.glow(cv, c, t.x, t.y + t.half * 0.05f, t.half * 1.15f, t.half * 0.5f, (0.50f + 0.25f * flicker) * light, own?.second)
        val k = cv.save(); t.seen?.let { cv.clipPath(it) }; if (t.turned) cv.rotate(180f, t.x, t.y)
        val f = s * 18f * t.pace; val m = n % 2 == 1; val b = own?.first ?: U.bmp(c, "fire_torch")
        Fire.flame(cv, c, t.x, t.foot, t.w * WIDE * 0.7f, t.h * 0.7f, f + 9.4f, 0.42f * light, !m, sheet = b)
        Fire.flame(cv, c, t.x, t.foot, t.w * WIDE, t.h * HIGH, f, 0.92f * light, m, sheet = b)
        if (t.wick > 0f) cv.drawLine(t.x, t.y, t.x, t.y - t.wick, wick)
        cv.restoreToCount(k)
    }
    /** All of them at once, for a view that paints the place itself. */
    fun all(cv: Canvas, c: Context, place: String, w: Int, h: Int, up: Float, now: Long) {
        val k = max(w / 720f, h / 1920f); val s = cv.save(); cv.translate((w - 720f * k) / 2, -up * k); cv.scale(k, k)
        PLACES[place]?.torches?.indices?.forEach { draw(cv, c, place, it, now, 1f) }; cv.restoreToCount(s)
    }
}

/**
 * The living torches over the picture of [place], which fills this view: from the top and [up] higher, or in the [centred] middle.
 * Each torch is a small view of its own, so only those spots are drawn again, 22 times a second, and nothing while they are not seen.
 */
class Torches(context: Context, private val place: String, private val light: Float = 1f, private val up: Float = 0f, private val centred: Boolean = false) : FrameLayout(context) {
    private val spots = Flames.PLACES[place]?.torches.orEmpty()
    private val tick = object : Runnable { override fun run() { for (i in 0 until childCount) getChildAt(i).invalidate(); postDelayed(this, Fire.wait()) } }
    /** Something covers them, or the screen is dark. */
    var rest = false; set(v) { if (field != v) { field = v; go(isAttachedToWindow && isShown) } }
    var frames = 0; private set

    init {
        Flames.prepare(context, place); contentDescription = null
        for (n in spots.indices) addView(object : View(context) {
            override fun onDraw(c: Canvas) {
                // Another table took the colour meanwhile: then it is made again, after that one.
                if (!Flames.ready(place)) { if (!Flames.making) Flames.prepare(context, place); postInvalidateDelayed(40); return }
                val z = scale(); if (n == 0) frames++; val t = spots[n]
                c.scale(z, z); c.translate(-(t.x - t.rx), -t.top); Flames.draw(c, context, place, n, SystemClock.uptimeMillis(), light)
            }
        })
    }
    private fun scale() = max(width / 720f, height / 1920f)
    override fun onMeasure(w: Int, h: Int) { setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h)) }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val z = scale(); val x0 = (width - 720f * z) / 2; val y0 = if (centred) (height - 1920f * z) / 2 else -up * z
        for ((i, s) in spots.withIndex()) getChildAt(i).layout((x0 + (s.x - s.rx) * z).toInt(), (y0 + s.top * z).toInt(), (x0 + (s.x + s.rx) * z).toInt(), (y0 + (s.middle + s.ry) * z).toInt())
    }
    private fun go(on: Boolean) { removeCallbacks(tick); if (on && !rest && !Fire.calm) post(tick) }
    override fun onVisibilityAggregated(seen: Boolean) { super.onVisibilityAggregated(seen); go(seen) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
}
