package io.github.excusemi.dungeonchess

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import io.github.excusemi.dungeonchess.fx.ui21.Painted
import io.github.excusemi.dungeonchess.fx.ui21.U

/** Where a player stands among the bosses. Without Android, for the tests. */
class Climb(val level: Int, /** The level before the first game that counted. */ val began: Int?) {
    val by: Int? get() = began?.let { level - it }?.takeIf { it != 0 }
    /** Whose level he has reached. */
    val passed = Boss.ALL.count { it.level <= level }
    val next: Boss? get() = Boss.ALL.getOrNull(passed)
    /** A medal on the road, from below; [boss] null: the player. */
    class Spot(val boss: Boss?, val x: Float, val y: Float, val size: Float)
    val spots: List<Spot> = (Boss.ALL.take(passed) + null + Boss.ALL.drop(passed)).mapIndexed { i, b -> val (x, y, s) = ROAD[i]; Spot(b, x, y, if (b == null) maxOf(118f, s * 1.33f) else s) }

    companion object {
        /** Middle and size of every place, as on a page of 720 wide: larger near the bottom. */
        val ROAD = listOf(Triple(112f, 592f, 132f), Triple(290f, 616f, 132f), Triple(470f, 544f, 132f), Triple(632f, 414f, 118f), Triple(506f, 316f, 104f),
            Triple(366f, 278f, 94f), Triple(216f, 200f, 84f), Triple(330f, 122f, 74f), Triple(442f, 86f, 66f), Triple(556f, 66f, 72f))
    }
}

/** A small board of three by three for every kind of mistake: the pieces with column and row from the top left, and the squares that matter. */
class SlipBoard(val men: List<Triple<Int, Int, Char>>, val marks: List<Pair<Int, Int>>, val good: Boolean) {
    companion object {
        fun of(s: Slip): SlipBoard? = when (s) {
            Slip.ALONE -> SlipBoard(listOf(Triple(0, 0, 'b'), Triple(2, 2, 'N')), listOf(2 to 2), false)
            Slip.CHEAP -> SlipBoard(listOf(Triple(1, 0, 'p'), Triple(2, 1, 'Q')), listOf(2 to 1), false)
            Slip.FREE -> SlipBoard(listOf(Triple(0, 2, 'R'), Triple(0, 0, 'b')), listOf(0 to 0), true)
            Slip.FORK -> SlipBoard(listOf(Triple(0, 0, 'k'), Triple(2, 0, 'r'), Triple(1, 2, 'N')), listOf(0 to 0, 2 to 0), true)
            Slip.MATE -> SlipBoard(listOf(Triple(0, 0, 'k'), Triple(1, 1, 'Q'), Triple(2, 2, 'K')), listOf(0 to 0), true)
            Slip.MATED -> SlipBoard(listOf(Triple(0, 0, 'K'), Triple(1, 1, 'q'), Triple(2, 2, 'k')), listOf(0 to 0), false)
            Slip.OTHER -> null
        }
    }
}

/** "Am I improving?" (owner, 2026-12-31): the climb past the bosses, and the [stats] of the last games. A tap on a plate says what it counts ([ask]: "slips", "help", "saved"). */
@SuppressLint("ViewConstructor")
class ImprovingView(context: Context, private val climb: Climb?, private val face: Bitmap, private val stats: Stats, private val ask: (String) -> Unit) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val word = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(context); textAlign = Paint.Align.CENTER; setShadowLayer(U.px(4), 0f, U.px(2), 0xFF000000.toInt()) }
    private val locale = resources.configuration.locales[0]
    private val dim = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0.5f); postConcat(ColorMatrix().apply { setScale(0.5f, 0.5f, 0.5f, 1f) }) })
    private val plates = ArrayList<Pair<String, RectF>>()
    /** Where the lower half begins, and how high all of it is, 720 wide. */
    private val top = if (climb == null) 20f else 754f
    private val weak = top + 54f
    private val named = stats.kinds.take(4)
    private val weakHigh = if (named.isEmpty()) 170f else if (named.size == 1) 290f else 474f
    private val pair = weak + weakHigh + 14
    private val shield = pair + 236 + 14
    private val high = if (!stats.enough) weak + 190 else if (stats.saved > 0) shield + 164 else shield - 14

    init {
        contentDescription = "improving"; isClickable = true
        if (stats.enough) {
            if (stats.help == null) plates += "slips" to RectF(190f, pair, 530f, pair + 236) else { plates += "slips" to RectF(14f, pair, 354f, pair + 236); plates += "help" to RectF(366f, pair, 706f, pair + 236) }
            if (stats.saved > 0) plates += "saved" to RectF(14f, shield, 706f, shield + 164)
        }
    }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(U.ipx(720), U.ipx(high + 14))

    private fun px(r: RectF) = RectF(U.px(r.left), U.px(r.top), U.px(r.right), U.px(r.bottom))
    /** Carved: titles and numbers. */
    private fun cut(c: Canvas, t: String, x: Float, y: Float, size: Float, room: Float, color: Int = Painted.CREAM) = U.display(c, context, t, U.px(x), U.px(y), U.fit(context, t, U.px(size), U.px(room)), color)
    private fun title(c: Canvas, id: Int, x: Float, y: Float, size: Float, room: Float) = cut(c, context.getString(id).uppercase(locale), x, y, size, room)
    private fun say(c: Canvas, t: String, x: Float, y: Float, room: Float, size: Float = 30f, color: Int = U.DIM) {
        word.color = color; word.textSize = U.px(size); word.measureText(t).let { if (it > U.px(room)) word.textSize *= U.px(room) / it }
        c.drawText(t, U.px(x), U.px(y) - (word.ascent() + word.descent()) / 2, word) }
    private fun panel(c: Canvas, r: RectF) { val q = px(r); U.shadow(c, q, U.px(8)); Painted.draw(c, context, Painted.Face.PANEL, q, 1f, if (r.height() > 300) 0.5f else 0.38f, shadow = false) }

    override fun onDraw(c: Canvas) {
        if (stats.enough) night(c, 360f, top + 20, 260f)
        climb?.let { if (it.by != null) night(c, 130f, 400f, 150f); climb(c, it) }
        if (!stats.enough) { panel(c, RectF(14f, weak, 706f, weak + 190))
            val n = Stats.FEW - stats.games; val l = resources.getQuantityString(R.plurals.stats_few, n, n).split("\n"); l.forEachIndexed { i, t -> say(c, t, 360f, weak + 95 + (i - (l.size - 1) / 2f) * 42, 600f, 32f, U.BONE) }; return }
        cut(c, context.getString(R.string.stats_last, stats.games).uppercase(locale), 360f, top + 20, 34f, 680f, U.LIT)
        weak(c)
        for ((k, r) in plates) { panel(c, r); val x = r.centerX()
            when (k) {
                "slips" -> { title(c, R.string.stats_slips, x, r.top + 52, 26f, 262f); trend(c, r, stats.slips!!) { String.format(locale, "%.1f", it) }
                    for (i in 0..2) { c.save(); c.translate(U.px(x - 76 + i * 76), U.px(r.top + 106)); c.rotate(floatArrayOf(78f, -82f, 0f)[i]); if (i < 2) fallen(c) else PieceArt.draw(c, context, 'P', 0f, 0f, U.px(62)); c.restore() } }
                "help" -> { title(c, R.string.stats_help, x, r.top + 52, 26f, 262f); trend(c, r, stats.help!!) { "${(it / 10).toInt() * 10}" }
                    for ((i, n) in listOf("card_shield_2", "card_true_colors_2", "card_spy_2").withIndex()) card(c, n, x - 40 + i * 40, r.top + 106, (i - 1) * 12f) }
                else -> { picture(c, r.left + 94, r.centerY()); title(c, R.string.stats_saved, r.left + 350, r.centerY(), 30f, 350f); cut(c, "${stats.saved}×", r.right - 96, r.centerY(), 68f, 124f, GREEN) }
            } }
    }

    private fun climb(c: Canvas, k: Climb) {
        val s = k.spots; s[k.passed].let { night(c, it.x, it.y + it.size / 2 + 30, 120f) }; s.getOrNull(k.passed + 1)?.let { night(c, it.x, it.y + it.size / 2 + 22, 78f) }
        road(c, s, k.passed, s.size - 1, false); road(c, s, 0, k.passed, true)
        for ((i, m) in s.withIndex()) { val r = RectF(m.x - m.size / 2, m.y - m.size / 2, m.x + m.size / 2, m.y + m.size / 2)
            if (m.boss == null) {
                p.shader = RadialGradient(U.px(m.x), U.px(m.y), U.px(m.size * 0.78f), intArrayOf(0xB0FFB45A.toInt(), 0x60FF9A30, 0x00FF9A30), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP); c.drawCircle(U.px(m.x), U.px(m.y), U.px(m.size * 0.78f), p); p.shader = null
                c.drawBitmap(face, null, px(r), p); continue }
            p.color = 0x90000000.toInt(); c.drawCircle(U.px(m.x), U.px(m.y + 6), U.px(m.size / 2), p); p.color = -1
            // Not reached yet: dark; the next one is lit.
            p.colorFilter = if (i > k.passed + 1) dim else null; U.raw(context, m.boss.medal)?.let { c.drawBitmap(it, null, px(r), p) }; p.colorFilter = null
            if (i < k.passed) { val z = maxOf(30f, m.size * 0.36f); U.bmp(context, "ic_check")?.let { c.drawBitmap(it, null, px(RectF(m.x + m.size * 0.22f, m.y + m.size * 0.20f, m.x + m.size * 0.22f + z, m.y + m.size * 0.20f + z)), p) } }
            if (i == k.passed + 1) cut(c, "${m.boss.level}", m.x, m.y + m.size / 2 + 22, 32f, 100f, U.DIM) }
        val me = s[k.passed]; cut(c, "${k.level}", me.x, me.y + me.size / 2 + (if (me.size > 150) 32 else 26), if (me.size > 150) 58f else 46f, 180f)
        k.by?.let { cut(c, if (it > 0) "+$it" else "−${-it}", 130f, 390f, 72f, 210f, if (it > 0) GREEN else U.DIM); say(c, context.getString(R.string.stats_start), 130f, 452f, 210f, 28f) }
    }
    /** The flames of the room do not burn behind a number. */
    private fun night(c: Canvas, x: Float, y: Float, w: Float) { c.save(); c.translate(U.px(x), U.px(y)); c.scale(1f, 0.55f)
        p.shader = RadialGradient(0f, 0f, U.px(w), intArrayOf(0xF0080A10.toInt(), 0xD0080A10.toInt(), 0x00080A10), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP); c.drawCircle(0f, 0f, U.px(w), p); p.shader = null; c.restore() }
    /** From spot [a] to [b]: set stones, warm where the player has been. */
    private fun road(c: Canvas, s: List<Climb.Spot>, a: Int, b: Int, lit: Boolean) {
        if (b <= a) return
        for (i in a until b) { val p0 = s[maxOf(0, i - 1)]; val p1 = s[i]; val p2 = s[i + 1]; val p3 = s[minOf(s.size - 1, i + 2)]
            val path = Path().apply { moveTo(U.px(p1.x), U.px(p1.y)); cubicTo(U.px(p1.x + (p2.x - p0.x) / 6), U.px(p1.y + (p2.y - p0.y) / 6), U.px(p2.x - (p3.x - p1.x) / 6), U.px(p2.y - (p3.y - p1.y) / 6), U.px(p2.x), U.px(p2.y)) }
            val w = ((p1.size + p2.size) / 2).coerceAtMost(132f) * 0.18f; p.style = Paint.Style.STROKE
            fun line(width: Float, color: Int, dash: Boolean) { p.strokeWidth = U.px(width); p.color = color; p.pathEffect = if (dash) DashPathEffect(floatArrayOf(U.px(w), U.px(w * 0.3f)), 0f) else null; c.drawPath(path, p) }
            line(w + 10, 0xB0000000.toInt(), false); line(w, if (lit) 0xFF6B3D12.toInt() else 0xFF2B2A2C.toInt(), false); line(w - 5, if (lit) 0xFFD9974A.toInt() else 0xFF58585C.toInt(), true)
            p.pathEffect = null; p.style = Paint.Style.FILL; p.color = -1 }
    }

    private fun weak(c: Canvas) {
        val r = RectF(14f, weak, 706f, weak + weakHigh); panel(c, r)
        if (named.isEmpty()) { say(c, context.getString(R.string.stats_none), 360f, r.centerY(), 600f, 32f, U.BONE); return }
        val (k, n) = named.first(); board(c, k, 62f, weak + 40, 66f)
        val x = 482f; title(c, if (stats.most != null) R.string.stats_weak else R.string.stats_mistakes, x, weak + 72, 38f, 370f); say(c, name(k), x, weak + 122, 370f, 32f); cut(c, "$n×", x, weak + 194, 84f, 200f, RED)
        for ((i, m) in named.drop(1).withIndex()) { val m0 = 152f + (i + (3 - (named.size - 1)) / 2f) * 208; board(c, m.first, m0 - 86, weak + 268, 36f); cut(c, "${m.second}×", m0 + 62, weak + 322, 44f, 72f); say(c, name(m.first), m0, weak + 408, 196f, 28f) }
    }
    private fun name(s: Slip) = context.str("slip_" + s.name.lowercase())
    private fun board(c: Canvas, k: Slip, x: Float, y: Float, s: Float) {
        val b = SlipBoard.of(k) ?: return; val q = U.px(s); val l = U.px(x); val t = U.px(y)
        p.color = 0xFF2A1C10.toInt(); c.drawRoundRect(l - U.px(6), t - U.px(6), l + 3 * q + U.px(6), t + 3 * q + U.px(6), U.px(6), U.px(6), p)
        p.style = Paint.Style.STROKE; p.strokeWidth = U.px(2); p.color = 0xFFA9793F.toInt(); c.drawRoundRect(l - U.px(6), t - U.px(6), l + 3 * q + U.px(6), t + 3 * q + U.px(6), U.px(6), U.px(6), p); p.style = Paint.Style.FILL; p.color = -1
        // The corner of the board everything is played on.
        c.save(); c.translate(l, t); c.clipRect(0f, 0f, 3 * q, 3 * q); PieceArt.board(c, context, 8 * q)
        for ((f, g) in b.marks) { val i = q * PieceArt.FRAME_IN + q * PieceArt.FRAME; val m = RectF(f * q + i, g * q + i, (f + 1) * q - i, (g + 1) * q - i); val ink = PieceArt.ink((if (b.good) Meaning.GOOD else Meaning.DANGER).screen)
            p.color = ink; p.alpha = PieceArt.fill; c.drawRoundRect(m, q * PieceArt.ROUND, q * PieceArt.ROUND, p); p.alpha = 255; p.style = Paint.Style.STROKE; p.strokeWidth = q * PieceArt.FRAME * 1.4f; c.drawRoundRect(m, q * PieceArt.ROUND, q * PieceArt.ROUND, p); p.style = Paint.Style.FILL; p.color = -1 }
        for ((f, g, m) in b.men) PieceArt.onSquare(c, context, m, (f + 0.5f) * q, (g + 0.5f) * q, q)
        c.restore()
    }

    /** Before, an arrow, and now; without a before only now. */
    private fun trend(c: Canvas, r: RectF, t: Stats.Trend, text: (Float) -> String) {
        val y = r.top + 176; val x = r.centerX(); val now = text(t.now); val was = t.before?.let(text)
        if (was == null) { cut(c, now, x, y, 60f, 240f); return }
        cut(c, was, x - 82, y + 4, 40f, 96f, 0xFFA89B80.toInt()); U.bmp(context, "ic_next")?.let { c.drawBitmap(it, null, px(RectF(x - 24, y - 16, x + 16, y + 24)), p) }
        cut(c, now, x + 76, y, 54f, 112f, if ((t.by ?: 0f) < 0) GREEN else Painted.CREAM)
    }
    private fun fallen(c: Canvas) { val a = c.saveLayerAlpha(-U.px(40), -U.px(40), U.px(40), U.px(40), 130); PieceArt.draw(c, context, 'P', 0f, 0f, U.px(62)); c.restoreToCount(a) }
    private fun card(c: Canvas, n: String, x: Float, y: Float, turn: Float) { val b = U.raw(context, n) ?: return
        c.save(); c.translate(U.px(x), U.px(y)); c.rotate(turn); val r = RectF(-U.px(23), -U.px(34), U.px(23), U.px(34)); c.drawBitmap(b, null, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = U.px(3); p.color = 0xFF8A6A3C.toInt(); c.drawRoundRect(r, U.px(4), U.px(4), p); p.style = Paint.Style.FILL; p.color = -1; c.restore() }
    private fun picture(c: Canvas, x: Float, y: Float) { val b = U.raw(context, "card_shield") ?: return; val r = px(RectF(x - 52, y - 52, x + 52, y + 52)); val top = (b.height * 0.27f).toInt()
        c.drawBitmap(b, Rect(0, top, b.width, minOf(b.height, top + b.width)), r, p); p.style = Paint.Style.STROKE; p.strokeWidth = U.px(3); p.color = 0xFFA9793F.toInt(); c.drawRoundRect(r, U.px(6), U.px(6), p); p.style = Paint.Style.FILL; p.color = -1 }

    private var x = 0f; private var y = 0f
    override fun onTouchEvent(e: MotionEvent): Boolean { if (e.actionMasked == MotionEvent.ACTION_DOWN) { x = e.x; y = e.y }; return super.onTouchEvent(e) }
    override fun performClick(): Boolean { super.performClick(); plates.firstOrNull { px(it.second).contains(x, y) }?.let { ask(it.first) }; return true }

    private companion object { val GREEN = Meaning.GOOD.screen; val RED = Meaning.DANGER.screen }
}
