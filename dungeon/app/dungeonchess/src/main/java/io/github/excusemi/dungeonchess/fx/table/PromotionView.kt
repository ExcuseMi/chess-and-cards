package io.github.excusemi.dungeonchess.fx.table

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import io.github.excusemi.dungeonchess.BackKey
import io.github.excusemi.dungeonchess.PieceArt
import io.github.excusemi.dungeonchess.R
import io.github.excusemi.dungeonchess.fx.ui21.*

/**
 * A pawn becomes a piece: it stands large on the table before the boss, and from its foot up it turns into the new one.
 * [mine]: with the four pieces to choose from; else only what happened and a key to go on. [half]: two players, in the half of the one whose pawn it is.
 * [turning]: the first time it turns, for the sound.
 */
@SuppressLint("ViewConstructor")
class PromotionView(context: Context, boss: Boss, private val pawn: Char, private val mine: Boolean, private val half: Boolean, turning: () -> Unit, pick: (Char) -> Unit, on: () -> Unit, /** Mockup pixels; everything is counted from the lower edge. */ high: Int = 1920) : FrameLayout(context) {
    private val less = 1920 - high
    private val stand = Stand(context, boss, turning)
    private val title = Title(context)
    private val line = kitText(context, U.px(if (half) 31 else 38), U.BONE, true).apply { gravity = Gravity.CENTER; background = PanelDrawable(); if (half) setPadding(U.ipx(28), U.ipx(10), U.ipx(28), U.ipx(16)) else setPadding(U.ipx(34), U.ipx(18), U.ipx(34), U.ipx(26)); contentDescription = "promo_line" }
    private val hint = kitText(context, U.px(30), U.BONE, true).apply { gravity = Gravity.CENTER; setShadowLayer(U.px(5), 0f, U.px(2), 0xFF000000.toInt()) }
    private val keys = ArrayList<PieceKey>(); private val go: View?; private val back: View?

    init {
        isClickable = true; contentDescription = "promotion"
        addView(stand, LayoutParams(-1, -1))
        at(title, 134, if (half) 6 else 26, 452, if (half) 72 else 90)
        fun key(k: Char, x: Int, y: Int, h: Int) = PieceKey(context, if (pawn == 'P') k.uppercaseChar() else k).also { v -> keys += v; at(v, x, y, 161, h); v.setOnClickListener { pick(k) } }
        if (half) {
            for ((i, k) in "qrbn".withIndex()) key(k, 372 + i % 2 * 173, 84 + i / 2 * 250, 242)
            addView(line, LayoutParams(U.ipx(688), U.ipx(106), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = U.ipx(586) })
        } else {
            addView(line, LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = U.ipx(1322 - less); leftMargin = U.ipx(24); rightMargin = U.ipx(24) })
            if (mine) { for ((i, k) in "qrbn".withIndex()) key(k, 20 + i * 173, 1476 - less, 262); at(hint, 20, 1752 - less, 680, 90) }
        }
        go = if (mine) null else Key(context, Key.Kind.SLATE, context.getString(R.string.promo_on), labelSize = 48f).apply { contentDescription = "promo_on"; setOnClickListener { on() } }.also { at(it, 180, 1540 - less, 360, 120) }
        val n = childCount; BackKey.add(this) { on() }; back = getChildAt(n)
    }
    private fun at(v: View, x: Int, y: Int, w: Int, h: Int) = addView(v, LayoutParams(U.ipx(w), U.ipx(h)).apply { leftMargin = U.ipx(x); topMargin = U.ipx(y) })
    private fun TextView.say(t: String) { if (text.toString() != t) text = t }

    /** [what] null: the game ends with it, so there is only the piece to see. [closes]: there is a way on without a choice. */
    fun set(piece: Char, name: String, what: String?, or: String, closes: Boolean) {
        stand.become(piece); title.set(name.uppercase()); line.visibility = if (what == null) INVISIBLE else VISIBLE; what?.let { line.say(it) }; hint.say(or)
        for (k in keys) { k.on = k.piece == piece; k.visibility = line.visibility }; hint.visibility = line.visibility
        go?.visibility = if (closes) VISIBLE else GONE; back?.visibility = if (closes) VISIBLE else GONE
    }

    private class Title(c: Context) : View(c) {
        private var text = ""
        fun set(t: String) { if (t != text) { text = t; contentDescription = t; invalidate() } }
        override fun onDraw(cv: Canvas) = U.display(cv, context, text, width / 2f, height / 2f, U.fit(context, text, U.px(66), width.toFloat()), Painted.CREAM)
    }

    /** The table, darker, and the piece on it. */
    private inner class Stand(c: Context, private val boss: Boss, private val turning: () -> Unit) : View(c) {
        private val table = TableView.load(c, boss.picture)
        private val low = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = LightingColorFilter(Color.rgb(118, 112, 110), 0) }
        private val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG); private val soft = Paint(Paint.ANTI_ALIAS_FLAG); private val r = RectF(); private val all = RectF()
        private var from: Bitmap = PieceArt.big(c, pawn); private var to: Bitmap = from; private var now = pawn; private var t = 1f
        private var run: ValueAnimator? = null
        fun become(k: Char) {
            if (k == now) return
            run?.cancel(); from = to; to = PieceArt.big(context, k); val first = now == pawn; now = k; t = 0f
            run = ValueAnimator.ofFloat(0f, 1f).apply { startDelay = if (first) 700 else 0; duration = if (first) 1500 else 700; interpolator = android.view.animation.AccelerateDecelerateInterpolator(); addUpdateListener { t = it.animatedValue as Float; invalidate() }; start() }
            if (first) postDelayed(turning, 700)
        }
        /** Its middle, foot and size: in a half beside the keys. */
        private val mid get() = if (half) U.px(188) else width / 2f
        private val foot get() = U.px(if (half) 560f else FOOT - less)
        private val z = if (half) 0.68f else if (less > 0) 0.56f else 1f
        override fun onDetachedFromWindow() { run?.cancel(); removeCallbacks(turning); super.onDetachedFromWindow() }
        override fun onDraw(cv: Canvas) {
            TableView.cover(width, height, all); if (half) all.offset(0f, -U.px(1150)) /* only the wood: nobody sits there */; table?.let { TableView.paint(cv, it, all, boss.up, low, boss.fix) }
            // Drawn as on the whole screen, and then as large as fits.
            cv.save(); cv.translate(mid, foot); cv.scale(z, z)
            // The light of the fire behind it, so that a black piece stands out too.
            soft.shader = RadialGradient(0f, -U.px(330), U.px(430), intArrayOf(0x8CE09A50.toInt(), 0x4AA8642E, 0x00603010), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP); cv.drawCircle(0f, -U.px(330), U.px(430), soft)
            // It stands on the wood: a shadow under its foot.
            cv.save(); cv.translate(U.px(14), -U.px(8)); cv.scale(1f, 0.2f); soft.shader = RadialGradient(0f, 0f, U.px(230), intArrayOf(0xE6000000.toInt(), 0xA0000000.toInt(), 0), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP); cv.drawCircle(0f, 0f, U.px(230), soft); cv.restore()
            val top = -U.px(PieceArt.BIG_FOOT); r.set(-U.px(210), top, U.px(210), top + U.px(720)); piece(cv); cv.restore()
        }
        private fun piece(cv: Canvas) {
            if (t >= 1f) { cv.drawBitmap(to, null, r, p); return }
            val high = U.px(80) - t * U.px(830); val band = U.px(70)
            part(cv, from, high, band, below = false); part(cv, to, high, band, below = true)
            // Warm where it changes.
            val k = cv.saveLayer(r, null); cv.drawBitmap(to, null, r, p); if (t < 1f) cv.drawBitmap(from, null, r, p)
            soft.shader = LinearGradient(0f, high - band, 0f, high + band, intArrayOf(0, 0xB0FFC47A.toInt(), 0), null, Shader.TileMode.CLAMP); soft.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN); cv.drawRect(r, soft); soft.xfermode = null; cv.restoreToCount(k)
        }
        /** [b] only above or below the line [y], with a soft end. */
        private fun part(cv: Canvas, b: Bitmap, y: Float, band: Float, below: Boolean) {
            val k = cv.saveLayer(r, null); cv.drawBitmap(b, null, r, p)
            soft.shader = LinearGradient(0f, y - band / 2, 0f, y + band / 2, if (below) 0 else -0x1000000, if (below) -0x1000000 else 0, Shader.TileMode.CLAMP); soft.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN); cv.drawRect(r, soft); soft.xfermode = null; cv.restoreToCount(k)
        }
    }

    /** One piece to choose, on iron; the chosen one on bronze. */
    private class PieceKey(c: Context, val piece: Char) : View(c) {
        var on = false; set(v) { if (v != field) { field = v; isSelected = v; invalidate() } }
        private var down = false; private val art = PieceArt.big(c, piece); private val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG); private val r = RectF(); private val soft = Paint(Paint.ANTI_ALIAS_FLAG)
        private val name = c.getString(when (piece.lowercaseChar()) { 'q' -> R.string.piece_q; 'r' -> R.string.piece_r; 'b' -> R.string.piece_b; else -> R.string.piece_n })
        init { isClickable = true; isFocusable = true; contentDescription = "promo_" + piece.lowercaseChar() }
        override fun onTouchEvent(e: MotionEvent): Boolean { when (e.actionMasked) { MotionEvent.ACTION_DOWN -> { down = true; invalidate() }; MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { down = false; invalidate() } }; return super.onTouchEvent(e) }
        override fun onDraw(cv: Canvas) {
            val w = width.toFloat(); val h = height - U.px(4); val dy = if (down) U.px(4) else 0f; r.set(0f, dy, w, h + dy)
            Painted.draw(cv, context, if (on) Painted.Face.BRONZE else Painted.Face.IRON, r, if (down) 0.78f else 1f)
            val s = h - U.px(76); val foot = dy + h - U.px(60)
            if (on) { soft.shader = LinearGradient(0f, foot - U.px(6), 0f, foot + U.px(14), 0x00E8C98A, 0xB0E8C98A.toInt(), Shader.TileMode.CLAMP); cv.drawRect(U.px(12), foot - U.px(6), w - U.px(12), dy + h - U.px(12), soft) }
            soft.shader = RadialGradient(w / 2, foot - s * 0.5f, s * 0.5f, if (on) 0x60301808 else 0x70D9A766, 0, Shader.TileMode.CLAMP); cv.drawCircle(w / 2, foot - s * 0.5f, s * 0.5f, soft)
            r.set(w / 2 - s * 420 / 1440, foot - s * PieceArt.BIG_FOOT / 720, w / 2 + s * 420 / 1440, foot + s * (720 - PieceArt.BIG_FOOT) / 720); cv.drawBitmap(art, null, r, p)
            U.label(cv, context, name, w / 2, dy + h - U.px(29), U.px(32), w - U.px(22), if (on) Painted.DARK else Painted.CREAM, plain = true)
        }
    }
    private companion object { const val FOOT = 1284f }
}
