package io.github.excusemi.dungeonchess.fx.ui21

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import io.github.excusemi.evo.chesscore.PieceColor

/** Two players: who sits here, his picture and his name on a small iron plate. Bright while it is his turn, else dim; it never blinks. */
class PlayerMark(context: Context) : View(context) {
    private var name = ""; private var pic: Bitmap? = null
    private var dim = -1f; private var move: ValueAnimator? = null
    init { isClickable = false }

    fun set(name: String, pic: Bitmap) { if (name == this.name && pic === this.pic) return; this.name = name; this.pic = pic; contentDescription = "player_mark: $name"; invalidate() }
    /** His turn, or nobody's any more. In 0.3 s, like his cards and gems. */
    fun light(on: Boolean) {
        val to = if (on) 0f else 1f; if (isSelected == on && dim >= 0f) return
        isSelected = on; move?.cancel()
        if (dim < 0f || !ValueAnimator.areAnimatorsEnabled()) { dim = to; invalidate(); return }
        move = ValueAnimator.ofFloat(dim, to).apply { duration = 300; addUpdateListener { dim = it.animatedValue as Float; invalidate() }; start() }
    }
    /** A card in the hand or the keys of an answer need its place. */
    fun away(on: Boolean) { val a = if (on) 0f else 1f; if (tag == a) return; tag = a; animate().cancel(); animate().alpha(a).setDuration(if (on) 90 else 220).start() }

    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val dark = Paint()
    override fun onDraw(c: Canvas) {
        val b = pic ?: return; val d = U.px(ROUND); val y = U.px(4) + d / 2; val high = U.px(62)
        val room = U.px(NAME); val caps = name.uppercase(); val size = U.fit(context, caps, U.px(34), room); val big = size >= U.px(U.MIN) * 0.99f
        val plain = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.atk(context, true); textSize = U.px(U.MIN); color = U.BONE }
        val text = if (big) caps else TextUtils.ellipsize(name, plain, room, TextUtils.TruncateAt.END).toString()
        val wide = if (big) TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = U.cinzel(context, 900); textSize = size }.measureText(text) else plain.measureText(text)
        val x = U.px(4) + d + U.px(8)
        val k = 1f - DIM * dim.coerceAtLeast(0f); dark.colorFilter = if (k >= 1f) null else ColorMatrixColorFilter(ColorMatrix().apply { setScale(k, k, k, 1f) })
        c.saveLayer(null, dark)
        Painted.draw(c, context, Painted.Face.IRON, RectF(U.px(4) + d / 2, y - high / 2, x + wide + U.px(24), y + high / 2))
        if (big) U.display(c, context, text, x, y, size, align = Paint.Align.LEFT) else c.drawText(text, x, y - (plain.ascent() + plain.descent()) / 2, plain)
        c.drawBitmap(b, null, RectF(U.px(4), y - d / 2, U.px(4) + d, y + d / 2), ink)
        c.restore()
    }

    companion object {
        const val ROUND = 100; /** Room for the name. */ const val NAME = 186
        /** The whole mark, with room for its shadow. */
        const val W = 4 + ROUND + 8 + NAME + 24 + 8; const val H = ROUND + 12
        private const val DIM = 0.45f
        /** Whose mark is bright: his whose turn it is; after the game both. */
        fun bright(side: PieceColor, turn: PieceColor, ended: Boolean) = ended || side == turn
    }
}
